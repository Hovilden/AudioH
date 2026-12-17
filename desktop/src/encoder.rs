#[cfg(windows)]
use audiopus::{Application, Bitrate, Channels, SampleRate, Signal};
#[cfg(target_os = "linux")]
use std::ffi::c_void;

/// Minimal cross-platform Opus encoder.
///
/// Windows keeps using the audiopus bindings. Linux links the vendored Xiph
/// `libopus.a` directly, which makes the Linux build independent of system
/// audio development packages and lets the AppImage bundle one encoder.
pub struct Encoder {
    #[cfg(windows)]
    inner: audiopus::coder::Encoder,
    #[cfg(target_os = "linux")]
    ptr: *mut c_void,
}

#[cfg(target_os = "linux")]
#[allow(non_camel_case_types)]
type OpusEncoder = c_void;

#[cfg(target_os = "linux")]
mod ffi {
    use super::OpusEncoder;

    pub const OPUS_APPLICATION_AUDIO: i32 = 2049;
    pub const OPUS_SET_BITRATE_REQUEST: i32 = 4002;
    pub const OPUS_SET_VBR_REQUEST: i32 = 4006;
    pub const OPUS_SET_COMPLEXITY_REQUEST: i32 = 4010;
    pub const OPUS_SET_SIGNAL_REQUEST: i32 = 4024;
    pub const OPUS_SIGNAL_MUSIC: i32 = 3002;

    extern "C" {
        pub fn opus_encoder_create(
            fs: i32,
            channels: i32,
            application: i32,
            error: *mut i32,
        ) -> *mut OpusEncoder;
        pub fn opus_encoder_destroy(encoder: *mut OpusEncoder);
        pub fn opus_encoder_ctl(encoder: *mut OpusEncoder, request: i32, ...) -> i32;
        pub fn opus_encode_float(
            encoder: *mut OpusEncoder,
            pcm: *const f32,
            frame_size: i32,
            data: *mut u8,
            max_data_bytes: i32,
        ) -> i32;
    }
}

impl Encoder {
    fn new() -> Result<Self, String> {
        #[cfg(windows)]
        {
            let inner = audiopus::coder::Encoder::new(
                SampleRate::Hz48000,
                Channels::Stereo,
                Application::Audio,
            )
            .map_err(|error| format!("Opus: {error:?}"))?;
            let mut encoder = Self { inner };
            encoder.set_vbr(false)?;
            encoder.set_bitrate(160_000)?;
            encoder.set_signal_music()?;
            Ok(encoder)
        }

        #[cfg(target_os = "linux")]
        {
            use ffi::*;
            let mut error = 0;
            let ptr = unsafe { opus_encoder_create(48_000, 2, OPUS_APPLICATION_AUDIO, &mut error) };
            if ptr.is_null() || error != 0 {
                return Err(format!("Opus encoder init failed (error {error})"));
            }
            let mut encoder = Self { ptr };
            encoder.set_vbr(false)?;
            encoder.set_bitrate(160_000)?;
            encoder.set_signal_music()?;
            Ok(encoder)
        }

        #[cfg(not(any(windows, target_os = "linux")))]
        {
            Err("Opus is only available on Windows and Linux".to_string())
        }
    }

    fn set_bitrate(&mut self, bitrate: i32) -> Result<(), String> {
        #[cfg(windows)]
        {
            self.inner
                .set_bitrate(Bitrate::BitsPerSecond(bitrate))
                .map_err(|error| format!("Opus bitrate: {error:?}"))
        }
        #[cfg(target_os = "linux")]
        {
            use ffi::*;
            let result =
                unsafe { opus_encoder_ctl(self.ptr, OPUS_SET_BITRATE_REQUEST, bitrate as i32) };
            if result < 0 {
                Err(format!("Opus bitrate ctl failed ({result})"))
            } else {
                Ok(())
            }
        }
        #[cfg(not(any(windows, target_os = "linux")))]
        {
            let _ = bitrate;
            Err("Opus is only available on Windows and Linux".to_string())
        }
    }

    fn set_complexity(&mut self, complexity: u8) -> Result<(), String> {
        #[cfg(windows)]
        {
            self.inner
                .set_complexity(complexity)
                .map_err(|error| format!("Opus complexity: {error:?}"))
        }
        #[cfg(target_os = "linux")]
        {
            use ffi::*;
            let result = unsafe {
                opus_encoder_ctl(
                    self.ptr,
                    OPUS_SET_COMPLEXITY_REQUEST,
                    complexity.min(10) as i32,
                )
            };
            if result < 0 {
                Err(format!("Opus complexity ctl failed ({result})"))
            } else {
                Ok(())
            }
        }
        #[cfg(not(any(windows, target_os = "linux")))]
        {
            let _ = complexity;
            Err("Opus is only available on Windows and Linux".to_string())
        }
    }

    fn set_signal_music(&mut self) -> Result<(), String> {
        #[cfg(windows)]
        {
            self.inner
                .set_signal(Signal::Music)
                .map_err(|error| format!("Opus signal: {error:?}"))
        }
        #[cfg(target_os = "linux")]
        {
            use ffi::*;
            let result =
                unsafe { opus_encoder_ctl(self.ptr, OPUS_SET_SIGNAL_REQUEST, OPUS_SIGNAL_MUSIC) };
            if result < 0 {
                Err(format!("Opus signal ctl failed ({result})"))
            } else {
                Ok(())
            }
        }
        #[cfg(not(any(windows, target_os = "linux")))]
        {
            Err("Opus is only available on Windows and Linux".to_string())
        }
    }

    fn set_vbr(&mut self, enabled: bool) -> Result<(), String> {
        #[cfg(windows)]
        {
            self.inner
                .set_vbr(enabled)
                .map_err(|error| format!("Opus VBR: {error:?}"))
        }
        #[cfg(target_os = "linux")]
        {
            use ffi::*;
            let result = unsafe {
                opus_encoder_ctl(self.ptr, OPUS_SET_VBR_REQUEST, if enabled { 1 } else { 0 })
            };
            if result < 0 {
                Err(format!("Opus VBR ctl failed ({result})"))
            } else {
                Ok(())
            }
        }
        #[cfg(not(any(windows, target_os = "linux")))]
        {
            let _ = enabled;
            Err("Opus is only available on Windows and Linux".to_string())
        }
    }

    fn encode_float(&mut self, pcm: &[f32], output: &mut [u8]) -> Result<usize, String> {
        #[cfg(windows)]
        {
            self.inner
                .encode_float(pcm, output)
                .map_err(|error| format!("Opus encode: {error:?}"))
        }
        #[cfg(target_os = "linux")]
        {
            use ffi::*;
            let frame_size = (pcm.len() / 2) as i32;
            let encoded = unsafe {
                opus_encode_float(
                    self.ptr,
                    pcm.as_ptr(),
                    frame_size,
                    output.as_mut_ptr(),
                    output.len() as i32,
                )
            };
            if encoded < 0 {
                Err(format!("Opus encode failed ({encoded})"))
            } else {
                Ok(encoded as usize)
            }
        }
        #[cfg(not(any(windows, target_os = "linux")))]
        {
            let _ = (pcm, output);
            Err("Opus is only available on Windows and Linux".to_string())
        }
    }
}

// The raw Opus pointer is only ever used by the single audio worker task.
#[cfg(target_os = "linux")]
unsafe impl Send for Encoder {}

#[cfg(target_os = "linux")]
impl Drop for Encoder {
    fn drop(&mut self) {
        if !self.ptr.is_null() {
            unsafe { ffi::opus_encoder_destroy(self.ptr) };
        }
    }
}

pub fn create_encoder() -> Result<Encoder, String> {
    Encoder::new()
}

pub fn configure_encoder(
    encoder: &mut Encoder,
    bitrate: i32,
    complexity: i32,
) -> Result<(), String> {
    let (valid_bitrate, valid_complexity) = validate_config(bitrate, complexity);
    encoder.set_bitrate(valid_bitrate)?;
    encoder.set_complexity(valid_complexity.clamp(0, 10) as u8)?;
    encoder.set_signal_music()?;
    Ok(())
}

/// Validates and clamps audio configuration.
pub fn validate_config(bitrate: i32, complexity: i32) -> (i32, i32) {
    let valid_bitrate = bitrate.clamp(16_000, 512_000);
    let valid_complexity = complexity.clamp(0, 10);
    (valid_bitrate, valid_complexity)
}

pub fn encode_frame(encoder: &mut Encoder, pcm: &[f32]) -> Vec<u8> {
    // Opus rejects out-of-range floats; clamp before encoding.
    let mut clipped = pcm.to_vec();
    for sample in clipped.iter_mut() {
        if *sample > 1.0 {
            *sample = 1.0;
        } else if *sample < -1.0 {
            *sample = -1.0;
        }
    }

    let mut output = vec![0u8; 4000];
    match encoder.encode_float(&clipped, &mut output) {
        Ok(size) => {
            output.truncate(size);
            output
        }
        Err(error) => {
            eprintln!("Encode error: {error}");
            Vec::new()
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_validate_config_normal() {
        let (br, comp) = validate_config(160_000, 5);
        assert_eq!(br, 160_000);
        assert_eq!(comp, 5);
    }

    #[test]
    fn test_validate_config_too_low() {
        let (br, comp) = validate_config(500, -1);
        assert_eq!(br, 16_000);
        assert_eq!(comp, 0);
    }

    #[test]
    fn test_validate_config_too_high() {
        let (br, comp) = validate_config(1_000_000, 15);
        assert_eq!(br, 512_000);
        assert_eq!(comp, 10);
    }
}
