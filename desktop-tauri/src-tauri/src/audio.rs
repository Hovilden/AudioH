use colored::*;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{self, Receiver, Sender};
use std::sync::Arc;
use std::time::{Duration, Instant};

pub enum CaptureEvent {
    Data(Vec<f32>),
    DeviceChanged(String),
    Error(String),
}

pub const OUTPUT_SAMPLE_RATE: u32 = 48_000;
const OUT_RATE: u32 = OUTPUT_SAMPLE_RATE;
#[cfg_attr(windows, allow(dead_code))]
const FRAME_SAMPLES: usize = 1920; // 20 ms of 48 kHz stereo

/// Smooth gain envelope used on start, stop and device changes. Without it,
/// starting or stopping the capture stream produces an audible click.
pub struct Fader {
    current_volume: f32,
    target_volume: f32,
    step: f32,
}

impl Fader {
    pub fn new() -> Self {
        Self {
            current_volume: 1.0,
            target_volume: 1.0,
            step: 0.0,
        }
    }

    pub fn fade_to(&mut self, target: f32, duration_ms: f32, sample_rate: f32) {
        self.target_volume = target;
        let total_samples = (duration_ms / 1000.0) * sample_rate;
        if total_samples > 0.0 {
            self.step = (target - self.current_volume) / total_samples;
        } else {
            self.current_volume = target;
            self.step = 0.0;
        }
    }

    pub fn process(&mut self, samples: &mut [f32]) {
        if self.step == 0.0 && self.current_volume == self.target_volume {
            if self.current_volume != 1.0 {
                for s in samples.iter_mut() {
                    *s *= self.current_volume;
                }
            }
            return;
        }

        for s in samples.iter_mut() {
            *s *= self.current_volume;
            if (self.step > 0.0 && self.current_volume < self.target_volume)
                || (self.step < 0.0 && self.current_volume > self.target_volume)
            {
                self.current_volume += self.step;
            } else {
                self.current_volume = self.target_volume;
                self.step = 0.0;
            }
        }
    }
}

/// Applies pre-encode gain with a soft limiter.
///
/// Quiet material gets the full gain. Peaks above 0.95 are compressed towards
/// 1.0 with a tanh curve, so +12 dB never produces hard clipping. Below the
/// knee the signal is untouched, which keeps 0 dB completely transparent.
pub fn apply_boost(samples: &mut [f32], gain_db: f32) {
    if gain_db <= 0.0 {
        return;
    }
    const KNEE: f32 = 0.95;
    let gain = 10f32.powf(gain_db / 20.0);
    for sample in samples.iter_mut() {
        let boosted = *sample * gain;
        let magnitude = boosted.abs();
        let shaped = if magnitude <= KNEE {
            magnitude
        } else {
            KNEE + (1.0 - KNEE) * ((magnitude - KNEE) / (1.0 - KNEE)).tanh()
        };
        *sample = shaped.copysign(boosted);
    }
}

/// Converts any input format into interleaved stereo at 48 kHz.
///
/// The resampler is deliberately small and allocation-free after warm-up:
/// 48 kHz input is passed through untouched, downsampling uses a short box
/// filter (cheap anti-aliasing for 96/192 kHz system mixes), and upsampling
/// uses linear interpolation. This is more than enough for Opus at 160 kbps
/// and keeps the capture callback short.
#[cfg(windows)]
struct StereoResampler {
    input_rate: u32,
    channels: usize,
    phase: f64,
    step: f64,
    pending: Vec<[f32; 2]>,
}

#[cfg(windows)]
impl StereoResampler {
    fn new(input_rate: u32, channels: usize) -> Self {
        let channels = channels.max(1);
        Self {
            input_rate,
            channels,
            phase: 0.0,
            step: input_rate as f64 / OUT_RATE as f64,
            pending: Vec::with_capacity(4096),
        }
    }

    fn frame(&self, interleaved: &[f32], frame_index: usize) -> [f32; 2] {
        let base = frame_index * self.channels;
        match self.channels {
            1 => {
                let mono = interleaved.get(base).copied().unwrap_or(0.0);
                [mono, mono]
            }
            2 => [
                interleaved.get(base).copied().unwrap_or(0.0),
                interleaved.get(base + 1).copied().unwrap_or(0.0),
            ],
            6 => {
                // 5.1: FL, FR, FC, LFE, BL, BR. Fold the centre and surrounds in
                // at -3 dB so dialogue is not lost when the PC mixes 5.1.
                let fl = interleaved.get(base).copied().unwrap_or(0.0);
                let fr = interleaved.get(base + 1).copied().unwrap_or(0.0);
                let fc = interleaved.get(base + 2).copied().unwrap_or(0.0) * 0.707;
                let lfe = interleaved.get(base + 3).copied().unwrap_or(0.0) * 0.5;
                let bl = interleaved.get(base + 4).copied().unwrap_or(0.0) * 0.707;
                let br = interleaved.get(base + 5).copied().unwrap_or(0.0) * 0.707;
                [fl + fc + lfe + bl, fr + fc + lfe + br]
            }
            _ => {
                let mut left = 0.0;
                let mut right = 0.0;
                let mut left_count = 0.0;
                let mut right_count = 0.0;
                for ch in 0..self.channels {
                    let sample = interleaved.get(base + ch).copied().unwrap_or(0.0);
                    if ch % 2 == 0 {
                        left += sample;
                        left_count += 1.0;
                    } else {
                        right += sample;
                        right_count += 1.0;
                    }
                }
                [
                    if left_count > 0.0 {
                        left / left_count
                    } else {
                        0.0
                    },
                    if right_count > 0.0 {
                        right / right_count
                    } else {
                        0.0
                    },
                ]
            }
        }
    }

    /// Returns interleaved 48 kHz stereo samples.
    ///
    /// Input frames are appended to a small pending queue. Output positions
    /// advance by `step` input frames; only positions whose full interpolation
    /// window is available are emitted. The undrained tail is carried into the
    /// next callback, which makes arbitrary callback sizes seamless.
    fn process(&mut self, interleaved: &[f32]) -> Vec<f32> {
        let frames = interleaved.len() / self.channels;
        if frames == 0 {
            return Vec::new();
        }
        // Guard against a bogus channel count from a driver.
        let frames = frames.min(self.input_rate as usize);
        for i in 0..frames {
            self.pending.push(self.frame(interleaved, i));
        }

        let mut out = Vec::with_capacity((frames as f64 / self.step) as usize * 2 + 8);

        if self.step >= 1.0 {
            // Downsample: average the input interval that maps to each output
            // sample. This is a box low-pass, not studio mastering, but it
            // prevents obvious aliasing from 96 kHz and 192 kHz mixes.
            let mut position = self.phase;
            loop {
                let need = (position + self.step).ceil() as usize;
                if need > self.pending.len() {
                    break;
                }
                let start = position.floor() as usize;
                let end = need.max(start + 1).min(self.pending.len());
                let mut acc = [0.0f32; 2];
                for frame in &self.pending[start..end] {
                    acc[0] += frame[0];
                    acc[1] += frame[1];
                }
                let count = (end - start) as f32;
                out.push(acc[0] / count);
                out.push(acc[1] / count);
                position += self.step;
            }
            let consumed = (position.floor() as usize).min(self.pending.len());
            if consumed > 0 {
                self.pending.drain(0..consumed);
            }
            self.phase = position - consumed as f64;
        } else {
            // Upsample: linear interpolation. The current input frame is kept
            // in `pending` until the next callback so the last output of one
            // block can interpolate into the first frame of the next.
            let mut position = self.phase;
            loop {
                let index = position.floor() as usize;
                if index >= self.pending.len() {
                    break;
                }
                let fraction = position - index as f64;
                if fraction > 1e-9 && index + 1 >= self.pending.len() {
                    break;
                }
                let a = self.pending[index];
                let b = if index + 1 < self.pending.len() {
                    self.pending[index + 1]
                } else {
                    a
                };
                out.push(a[0] + (b[0] - a[0]) * fraction as f32);
                out.push(a[1] + (b[1] - a[1]) * fraction as f32);
                position += self.step;
            }
            let consumed = (position.floor() as usize).min(self.pending.len());
            if consumed > 0 {
                self.pending.drain(0..consumed);
            }
            self.phase = position - consumed as f64;
        }

        out
    }
}

fn clamp_stereo(samples: &mut [f32]) {
    for sample in samples.iter_mut() {
        if *sample > 1.0 {
            *sample = 1.0;
        } else if *sample < -1.0 {
            *sample = -1.0;
        }
    }
}

#[cfg(windows)]
mod windows_capture {
    use super::*;
    use cpal::traits::{DeviceTrait, HostTrait, StreamTrait};

    pub struct CpalCapture {
        _stream: cpal::Stream,
        name: String,
        stop: Arc<AtomicBool>,
    }

    impl CpalCapture {
        #[allow(deprecated)]
        pub fn new(
            tx: Sender<Vec<f32>>,
            failed: Arc<AtomicBool>,
            needs_restart: Arc<AtomicBool>,
            debug: bool,
        ) -> Result<Self, String> {
            let host = cpal::default_host();
            let device = host
                .default_output_device()
                .ok_or_else(|| "No default output device".to_string())?;
            #[allow(deprecated)]
            let name = device
                .name()
                .unwrap_or_else(|_| "Unknown output".to_string());

            // WASAPI loopback is exposed by cpal as an input stream on the
            // output device. The device's output config is the authoritative
            // sample rate and channel count for the loopback stream.
            let config = device
                .default_output_config()
                .map_err(|e| format!("No output config: {e}"))?;
            let sample_format = config.sample_format();
            let stream_config: cpal::StreamConfig = config.clone().into();
            let input_rate = config.sample_rate();
            let channels = config.channels() as usize;

            if debug {
                println!(
                    "{} Windows loopback: {} ({} Hz, {} ch, {:?})",
                    "[AUDIO]".green(),
                    name.cyan(),
                    input_rate,
                    channels,
                    sample_format
                );
            }

            let stream = match sample_format {
                cpal::SampleFormat::F32 => build::<f32>(
                    &device,
                    &stream_config,
                    tx,
                    input_rate,
                    channels,
                    failed,
                    |v| v,
                ),
                cpal::SampleFormat::I16 => build::<i16>(
                    &device,
                    &stream_config,
                    tx,
                    input_rate,
                    channels,
                    failed,
                    |v| v as f32 / 32_768.0,
                ),
                cpal::SampleFormat::U16 => build::<u16>(
                    &device,
                    &stream_config,
                    tx,
                    input_rate,
                    channels,
                    failed,
                    |v| (v as f32 - 32_768.0) / 32_768.0,
                ),
                cpal::SampleFormat::I32 => build::<i32>(
                    &device,
                    &stream_config,
                    tx,
                    input_rate,
                    channels,
                    failed,
                    |v| v as f32 / 2_147_483_648.0,
                ),
                cpal::SampleFormat::F64 => build::<f64>(
                    &device,
                    &stream_config,
                    tx,
                    input_rate,
                    channels,
                    failed,
                    |v| v as f32,
                ),
                other => {
                    return Err(format!("Unsupported sample format: {other:?}"));
                }
            }?;

            stream
                .play()
                .map_err(|e| format!("Could not start loopback stream: {e}"))?;

            // WASAPI does not tell us when the user changes the default
            // output. Poll it and ask the owner to rebuild the stream.
            let watcher_name = name.clone();
            let stop = Arc::new(AtomicBool::new(false));
            let watcher_stop = stop.clone();
            std::thread::spawn(move || {
                let mut last_name = watcher_name;
                while !watcher_stop.load(Ordering::SeqCst) {
                    std::thread::sleep(Duration::from_secs(2));
                    if watcher_stop.load(Ordering::SeqCst) {
                        break;
                    }
                    let host = cpal::default_host();
                    if let Some(device) = host.default_output_device() {
                        if let Ok(current) = device.name() {
                            if current != last_name {
                                last_name = current;
                                needs_restart.store(true, Ordering::SeqCst);
                            }
                        }
                    }
                }
            });

            Ok(Self {
                _stream: stream,
                name,
                stop,
            })
        }

        pub fn name(&self) -> &str {
            &self.name
        }
    }

    impl Drop for CpalCapture {
        fn drop(&mut self) {
            self.stop.store(true, Ordering::SeqCst);
        }
    }

    fn build<T>(
        device: &cpal::Device,
        config: &cpal::StreamConfig,
        tx: Sender<Vec<f32>>,
        input_rate: u32,
        channels: usize,
        failed: Arc<AtomicBool>,
        convert: fn(T) -> f32,
    ) -> Result<cpal::Stream, String>
    where
        T: cpal::SizedSample + Send + 'static,
    {
        let mut resampler = StereoResampler::new(input_rate, channels);
        device
            .build_input_stream::<T, _, _>(
                config,
                move |data: &[T], _: &cpal::InputCallbackInfo| {
                    let mut interleaved = Vec::with_capacity(data.len());
                    for sample in data {
                        interleaved.push(convert(*sample));
                    }
                    let mut out = resampler.process(&interleaved);
                    clamp_stereo(&mut out);
                    let _ = tx.send(out);
                },
                move |err| {
                    eprintln!("{} Windows capture error: {err}", "[ERROR]".red());
                    failed.store(true, Ordering::SeqCst);
                },
                None,
            )
            .map_err(|e| format!("Could not open loopback stream: {e}"))
    }
}

#[cfg(target_os = "linux")]
mod linux_capture {
    use super::*;
    use std::io::{Read, Write};
    use std::process::{Child, Command, Stdio};

    pub struct PulseCapture {
        child: Child,
        name: String,
        stop: Arc<AtomicBool>,
        _reader: std::thread::JoinHandle<()>,
        _watcher: std::thread::JoinHandle<()>,
    }

    fn command_output(program: &str, args: &[&str]) -> Option<String> {
        let output = Command::new(program).args(args).output().ok()?;
        if !output.status.success() {
            return None;
        }
        Some(String::from_utf8_lossy(&output.stdout).trim().to_string())
    }

    fn default_sink() -> Option<String> {
        command_output("pactl", &["get-default-sink"]).filter(|s| !s.is_empty())
    }

    fn find_monitor() -> String {
        if let Some(sink) = default_sink() {
            return format!("{sink}.monitor");
        }
        if let Some(list) = command_output("pactl", &["list", "short", "sources"]) {
            for line in list.lines() {
                let fields: Vec<&str> = line.split_whitespace().collect();
                if let Some(name) = fields.get(1) {
                    if name.contains(".monitor") {
                        return (*name).to_string();
                    }
                }
            }
        }
        // PulseAudio 13+ and pipewire-pulse understand this alias.
        "@DEFAULT_MONITOR@".to_string()
    }

    impl PulseCapture {
        pub fn new(
            tx: Sender<Vec<f32>>,
            failed: Arc<AtomicBool>,
            needs_restart: Arc<AtomicBool>,
            debug: bool,
        ) -> Result<Self, String> {
            let monitor = find_monitor();
            let stop = Arc::new(AtomicBool::new(false));

            // parec ships with PulseAudio and pipewire-pulse. Raw float32 is
            // the format Opus wants, so no decoding or conversion is needed.
            let mut child = Command::new("parec")
                .args([
                    "--raw",
                    "--format=float32le",
                    "--rate=48000",
                    "--channels=2",
                    "--latency-msec=20",
                ])
                .arg(format!("--device={monitor}"))
                .stdout(Stdio::piped())
                .stderr(Stdio::null())
                .spawn()
                .map_err(|e| {
                    format!(
                        "parec not available ({e}). Install pulseaudio-utils or pipewire-pulse."
                    )
                })?;

            let mut stdout = child
                .stdout
                .take()
                .ok_or_else(|| "parec did not expose stdout".to_string())?;

            if debug {
                println!(
                    "{} Linux monitor capture: {} (48 kHz, stereo)",
                    "[AUDIO]".green(),
                    monitor.cyan()
                );
            }

            let reader_stop = stop.clone();
            let reader_failed = failed.clone();
            let reader = std::thread::spawn(move || {
                let mut raw = vec![0u8; FRAME_SAMPLES * 4 * 2];
                loop {
                    if reader_stop.load(Ordering::SeqCst) {
                        break;
                    }
                    match stdout.read_exact(&mut raw) {
                        Ok(()) => {
                            let mut pcm = Vec::with_capacity(FRAME_SAMPLES * 2);
                            for chunk in raw.chunks_exact(4) {
                                pcm.push(f32::from_le_bytes([
                                    chunk[0], chunk[1], chunk[2], chunk[3],
                                ]));
                            }
                            clamp_stereo(&mut pcm);
                            if tx.send(pcm).is_err() {
                                break;
                            }
                        }
                        Err(_) => {
                            // A reader stopped on purpose (device switch or
                            // teardown) must not mark the new capture as failed.
                            if !reader_stop.load(Ordering::SeqCst) {
                                reader_failed.store(true, Ordering::SeqCst);
                            }
                            break;
                        }
                    }
                }
            });

            // Track PulseAudio's default sink. When the user switches output
            // devices, its monitor source disappears and parec exits.
            let watcher_stop = stop.clone();
            let watcher_needs_restart = needs_restart.clone();
            let watcher_failed = failed.clone();
            let watcher = std::thread::spawn(move || {
                let mut last = default_sink();
                while !watcher_stop.load(Ordering::SeqCst) {
                    std::thread::sleep(Duration::from_secs(2));
                    if watcher_stop.load(Ordering::SeqCst) {
                        break;
                    }
                    if watcher_failed.load(Ordering::SeqCst) {
                        break;
                    }
                    let current = default_sink();
                    if current != last {
                        last = current;
                        watcher_needs_restart.store(true, Ordering::SeqCst);
                    }
                }
            });

            Ok(Self {
                child,
                name: monitor,
                stop,
                _reader: reader,
                _watcher: watcher,
            })
        }

        pub fn name(&self) -> &str {
            &self.name
        }
    }

    impl Drop for PulseCapture {
        fn drop(&mut self) {
            self.stop.store(true, Ordering::SeqCst);
            let _ = self.child.kill();
            // Closing stdin lets parec exit promptly even on older builds.
            if let Some(stdin) = self.child.stdin.as_mut() {
                let _ = stdin.flush();
            }
            let _ = self.child.wait();
        }
    }
}

enum Backend {
    #[cfg(windows)]
    Windows(windows_capture::CpalCapture),
    #[cfg(target_os = "linux")]
    Linux(linux_capture::PulseCapture),
    #[cfg(not(any(windows, target_os = "linux")))]
    Unsupported,
}

impl Backend {
    fn new(
        tx: Sender<Vec<f32>>,
        failed: Arc<AtomicBool>,
        needs_restart: Arc<AtomicBool>,
        debug: bool,
    ) -> Result<Self, String> {
        #[cfg(windows)]
        {
            return windows_capture::CpalCapture::new(tx, failed, needs_restart, debug)
                .map(Backend::Windows);
        }
        #[cfg(target_os = "linux")]
        {
            return linux_capture::PulseCapture::new(tx, failed, needs_restart, debug)
                .map(Backend::Linux);
        }
        #[cfg(not(any(windows, target_os = "linux")))]
        {
            let _ = (tx, failed, needs_restart, debug);
            Err("AudioH supports Windows and Linux.".to_string())
        }
    }

    fn name(&self) -> &str {
        match self {
            #[cfg(windows)]
            Backend::Windows(capture) => capture.name(),
            #[cfg(target_os = "linux")]
            Backend::Linux(capture) => capture.name(),
            #[cfg(not(any(windows, target_os = "linux")))]
            Backend::Unsupported => "Unsupported",
        }
    }
}

pub struct AudioCapturer {
    backend: Backend,
    receiver: Receiver<Vec<f32>>,
    sender: Sender<Vec<f32>>,
    pub current_device_name: String,
    stream_failed: Arc<AtomicBool>,
    pub needs_restart: Arc<AtomicBool>,
    fader: Fader,
    debug_enabled: bool,
    last_reinit_at: Option<Instant>,
}

impl AudioCapturer {
    pub fn new(debug: bool) -> Result<Self, String> {
        let (tx, rx) = mpsc::channel();
        let failed = Arc::new(AtomicBool::new(false));
        let needs_restart = Arc::new(AtomicBool::new(false));
        let backend = Backend::new(tx.clone(), failed.clone(), needs_restart.clone(), debug)?;
        let name = backend.name().to_string();

        if debug {
            println!("{} Capture ready: {}", "[AUDIO]".green(), name.cyan());
        }

        Ok(Self {
            backend,
            receiver: rx,
            sender: tx,
            current_device_name: name,
            stream_failed: failed,
            needs_restart,
            fader: Fader::new(),
            debug_enabled: debug,
            last_reinit_at: None,
        })
    }

    pub fn start_fade_out(&mut self) {
        if self.debug_enabled {
            println!("{}", "[AUDIO] Fade-out (10 ms)".yellow());
        }
        self.fader.fade_to(0.0, 10.0, OUT_RATE as f32);
    }

    pub fn reinitialize(&mut self) -> Result<(), String> {
        // Each backend owns fresh failure/restart flags so a thread from the
        // previous capture can never mark the replacement as failed or dirty.
        let failed = Arc::new(AtomicBool::new(false));
        let needs_restart = Arc::new(AtomicBool::new(false));
        self.fader.current_volume = 0.0;
        self.fader.fade_to(1.0, 10.0, OUT_RATE as f32);

        let backend = Backend::new(
            self.sender.clone(),
            failed.clone(),
            needs_restart.clone(),
            self.debug_enabled,
        )?;
        self.backend = backend;
        self.stream_failed = failed;
        self.needs_restart = needs_restart;
        self.current_device_name = self.backend.name().to_string();
        Ok(())
    }

    pub fn next_event(&mut self) -> CaptureEvent {
        if self.needs_restart.load(Ordering::SeqCst) || self.stream_failed.load(Ordering::SeqCst) {
            // Do not hammer the audio backend when reopening keeps failing
            // (missing parec, no output device, policy errors). One attempt per
            // second lets the server count consecutive errors and end cleanly.
            let now = Instant::now();
            if self
                .last_reinit_at
                .is_some_and(|last| now.duration_since(last) < Duration::from_secs(1))
            {
                return CaptureEvent::Data(Vec::new());
            }
            self.last_reinit_at = Some(now);
            match self.reinitialize() {
                Ok(_) => {
                    self.last_reinit_at = None;
                    return CaptureEvent::DeviceChanged(self.current_device_name.clone());
                }
                Err(e) => return CaptureEvent::Error(e),
            }
        }

        match self.receiver.try_recv() {
            Ok(mut data) => {
                if data.is_empty() {
                    return CaptureEvent::Data(Vec::new());
                }
                self.fader.process(&mut data);
                CaptureEvent::Data(data)
            }
            // Silence is generated by the sender's real-time frame clock, not
            // here. Emitting fallback frames from both places doubled the wire
            // rate when the loopback callback was sparse.
            Err(_) => CaptureEvent::Data(Vec::new()),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[cfg(windows)]
    #[test]
    fn resampler_preserves_stereo_at_48k() {
        let mut resampler = StereoResampler::new(48_000, 2);
        let input: Vec<f32> = (0..1920).map(|i| (i as f32 / 1920.0) * 0.5).collect();
        let output = resampler.process(&input);
        assert_eq!(output.len(), input.len());
        assert!((output[0] - input[0]).abs() < 1e-6);
    }

    #[cfg(windows)]
    #[test]
    fn resampler_upsamples_44100_to_48k() {
        let mut resampler = StereoResampler::new(44_100, 2);
        let input = vec![0.25f32; 4410 * 2];
        let output = resampler.process(&input);
        let expected = 4410.0 * (48_000.0 / 44_100.0) * 2.0;
        assert!((output.len() as f64 - expected).abs() < 8.0);
    }

    #[cfg(windows)]
    #[test]
    fn resampler_downmixes_mono_to_stereo() {
        let mut resampler = StereoResampler::new(48_000, 1);
        let output = resampler.process(&[0.5, -0.5]);
        assert_eq!(output, vec![0.5, 0.5, -0.5, -0.5]);
    }

    #[test]
    fn fader_reaches_target_without_overshoot() {
        let mut fader = Fader::new();
        fader.current_volume = 0.0;
        fader.fade_to(1.0, 10.0, 48_000.0);
        let mut samples = vec![1.0f32; 480];
        fader.process(&mut samples);
        assert!(samples[0] < 0.01);
        assert!((samples[479] - 1.0).abs() < 0.02);
    }

    #[test]
    fn zero_db_boost_is_transparent() {
        let mut samples = vec![0.12f32, -0.4, 0.9, -1.2];
        let original = samples.clone();
        apply_boost(&mut samples, 0.0);
        assert_eq!(samples, original);
    }

    #[test]
    fn boost_raises_quiet_material() {
        let mut samples = vec![0.1f32, -0.1];
        apply_boost(&mut samples, 12.0);
        // +12 dB is roughly 4x. 0.1 * 4 stays well below the limiter knee.
        assert!(samples[0] > 0.38 && samples[0] < 0.41);
        assert!(samples[1] < -0.38 && samples[1] > -0.41);
    }

    #[test]
    fn boost_never_clips_above_full_scale() {
        let mut samples = vec![0.4f32, -0.8, 1.0, -2.0, 8.0];
        apply_boost(&mut samples, 12.0);
        for sample in samples {
            assert!(sample.abs() <= 1.0, "{sample} exceeded full scale");
        }
    }
}
