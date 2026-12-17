use crate::audio::{apply_boost, AudioCapturer, CaptureEvent};
use crate::crypto::{self, SessionCipher, SessionKeys};
use crate::encoder::{configure_encoder, create_encoder, encode_frame, validate_config};
use crate::network::{parse_resend_request, ResendCache, UdpSender};
use crate::spectrum;
use colored::*;
use crossbeam_channel::Sender as CrossbeamSender;
use socket2::{Domain, Protocol, SockAddr, Socket, Type};
use std::collections::HashMap;
use std::net::{IpAddr, Ipv4Addr, SocketAddr};
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};
use tokio::net::UdpSocket;
use tokio::sync::mpsc as tokio_mpsc;

#[derive(Clone, Copy, Debug)]
pub enum ServerCommand {
    ToggleServer,
    SetRedundancy(bool),
    SetAllowedIp(Option<Ipv4Addr>),
    SetRemoteVolume(u8),
}

#[derive(Clone, Debug)]
pub enum UiMessage {
    State {
        server_on: bool,
        connected: bool,
        client_ip: Option<String>,
    },
    Stats {
        bitrate_kbps: u32,
        latency_ms: u32,
        packets: u64,
        level: f32,
    },
    Spectrum {
        level: f32,
        bands: Vec<f32>,
    },
    /// Current system media volume reported by the phone. `None` means the
    /// session ended and the desktop slider should go back to "—".
    RemoteVolume(Option<u8>),
    Notice(String),
}

#[derive(Clone)]
pub struct ServerConfig {
    pub debug: bool,
    pub drop_rate: f32,
    pub port: u16,
    pub autostart: bool,
    pub spectrum_enabled: Arc<AtomicBool>,
    pub allowed_ip: Option<Ipv4Addr>,
    pub identity: Arc<crypto::Identity>,
    /// Pre-encode gain in dB, stored as f32 bits.
    pub boost_gain: Arc<AtomicU32>,
}

#[derive(PartialEq, Debug)]
enum ServerState {
    Idle,
    Listening,
    Streaming,
    Stopping,
}

enum WorkerCommand {
    Reconfigure(i32, i32),
    SetRedundancy(bool),
    Resend(u64),
}

#[derive(Default)]
struct StreamStats {
    packets_sent: AtomicU64,
    bytes_sent: AtomicU64,
    resend_requests: AtomicU64,
    resends_served: AtomicU64,
    resend_misses: AtomicU64,
    client_max_latency_ms: AtomicU32,
    client_avg_latency_ms: AtomicU32,
    client_late_percent_x100: AtomicU32,
    client_loss_percent_x100: AtomicU32,
    client_underflows: AtomicU32,
}

const STATS_PREFIX: &[u8] = b"AS2P_STATS";
const STATS_LEN: usize = 10 + 5 * 4;

const VOLUME_SET_PREFIX: &[u8] = b"AS2P_VOLSET";
const VOLUME_STATE_PREFIX: &[u8] = b"AS2P_VOLSTATE";

fn volume_set_packet(percent: u8) -> Vec<u8> {
    let mut packet = Vec::with_capacity(VOLUME_SET_PREFIX.len() + 1);
    packet.extend_from_slice(VOLUME_SET_PREFIX);
    packet.push(percent.min(100));
    packet
}

fn parse_volume_state(buf: &[u8]) -> Option<u8> {
    if buf.len() < VOLUME_STATE_PREFIX.len() + 1
        || &buf[..VOLUME_STATE_PREFIX.len()] != VOLUME_STATE_PREFIX
    {
        return None;
    }
    Some(buf[VOLUME_STATE_PREFIX.len()].min(100))
}

fn parse_client_stats(buf: &[u8]) -> Option<[u32; 5]> {
    if buf.len() < STATS_LEN || &buf[0..10] != STATS_PREFIX {
        return None;
    }
    let mut out = [0u32; 5];
    for (i, slot) in out.iter_mut().enumerate() {
        let start = 10 + i * 4;
        *slot = u32::from_le_bytes(buf[start..start + 4].try_into().ok()?);
    }
    Some(out)
}

fn send_state(
    ui: &CrossbeamSender<UiMessage>,
    server_on: bool,
    connected: bool,
    client: Option<String>,
) {
    let _ = ui.send(UiMessage::State {
        server_on,
        connected,
        client_ip: client,
    });
}

/// Only local-network peers may drive the sender. This keeps a misconfigured
/// firewall from exposing the UDP control channel to the Internet.
pub fn is_lan_ipv4(ip: Ipv4Addr) -> bool {
    let octets = ip.octets();
    ip.is_private()
        || ip.is_loopback()
        || ip.is_link_local()
        // Carrier-grade NAT / hotspot range.
        || (octets[0] == 100 && (64..=127).contains(&octets[1]))
}

/// Tiny fixed-window limiter for the control channel. The audio path is paced
/// separately; this only protects discover/config/stats/resend packets.
struct RateLimiter {
    window: Instant,
    count: u32,
    max: u32,
}

impl RateLimiter {
    fn new(max: u32) -> Self {
        Self {
            window: Instant::now(),
            count: 0,
            max,
        }
    }

    fn allow(&mut self) -> bool {
        if self.window.elapsed() >= Duration::from_secs(1) {
            self.window = Instant::now();
            self.count = 0;
        }
        if self.count >= self.max {
            return false;
        }
        self.count += 1;
        true
    }
}

fn bind_socket(port: u16) -> Result<UdpSocket, String> {
    let socket =
        Socket::new(Domain::IPV4, Type::DGRAM, Some(Protocol::UDP)).map_err(|e| e.to_string())?;
    #[cfg(windows)]
    socket.set_reuse_address(false).map_err(|e| e.to_string())?;
    let addr: SockAddr = format!("0.0.0.0:{port}")
        .parse::<SocketAddr>()
        .map_err(|e| e.to_string())?
        .into();
    socket.bind(&addr).map_err(|e| e.to_string())?;
    let std_socket: std::net::UdpSocket = socket.into();
    std_socket
        .set_nonblocking(true)
        .map_err(|e| e.to_string())?;
    UdpSocket::from_std(std_socket).map_err(|e| e.to_string())
}

pub fn spawn(
    config: ServerConfig,
    mut cmd_rx: tokio_mpsc::Receiver<ServerCommand>,
    ui: CrossbeamSender<UiMessage>,
    running: Arc<AtomicBool>,
) {
    std::thread::spawn(move || {
        let rt = tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .worker_threads(2)
            .build()
            .expect("tokio runtime");
        rt.block_on(async move {
            let mut state = if config.autostart {
                ServerState::Listening
            } else {
                ServerState::Idle
            };
            let mut redundancy = false;
            let mut allowed_ip = config.allowed_ip;
            if config.debug {
                println!(
                    "{}",
                    ">>> AudioH server (debug) <<<"
                        .bold()
                        .bright_white()
                        .on_red()
                );
            }

            loop {
                match state {
                    ServerState::Idle => {
                        running.store(false, Ordering::SeqCst);
                        send_state(&ui, false, false, None);
                        let mut toggled = false;
                        while let Some(cmd) = cmd_rx.recv().await {
                            match cmd {
                                ServerCommand::ToggleServer => {
                                    toggled = true;
                                    break;
                                }
                                ServerCommand::SetRedundancy(value) => redundancy = value,
                                ServerCommand::SetAllowedIp(value) => allowed_ip = value,
                                ServerCommand::SetRemoteVolume(_) => {}
                            }
                        }
                        if !toggled {
                            return;
                        }
                        state = ServerState::Listening;
                    }

                    ServerState::Listening => {
                        let port = config.port;
                        let socket = match bind_socket(port) {
                            Ok(socket) => Arc::new(socket),
                            Err(error) => {
                                running.store(false, Ordering::SeqCst);
                                send_state(&ui, false, false, None);
                                let _ = ui.send(UiMessage::Notice(format!(
                                    "No se pudo abrir UDP {port}: {error}"
                                )));
                                if config.debug {
                                    eprintln!("{} Bind failed: {error}", "[NET]".red());
                                }
                                tokio::time::sleep(Duration::from_secs(2)).await;
                                continue;
                            }
                        };
                        running.store(true, Ordering::SeqCst);
                        send_state(&ui, true, false, None);

                        let mut flush_buf = [0u8; 2048];
                        while socket.try_recv(&mut flush_buf).is_ok() {}

                        if config.debug {
                            println!("{} Listening on UDP {port}…", "[CONN]".blue());
                        }

                        let ephemeral = match crypto::ServerEphemeral::new() {
                            Ok(value) => value,
                            Err(error) => {
                                let _ = ui.send(UiMessage::Notice(format!(
                                    "No se pudo crear la sesión segura: {error}"
                                )));
                                state = ServerState::Idle;
                                continue;
                            }
                        };
                        let offer = match crypto::build_offer(&config.identity, &ephemeral) {
                            Ok(value) => value,
                            Err(error) => {
                                let _ = ui.send(UiMessage::Notice(format!(
                                    "No se pudo firmar la oferta segura: {error}"
                                )));
                                state = ServerState::Idle;
                                continue;
                            }
                        };

                        let mut buf = [0u8; 2048];
                        let mut target_addr: Option<SocketAddr> = None;
                        let mut pending_keys: Option<SessionKeys> = None;
                        // Recently seen DISCOVER senders. A CONNECT is only
                        // accepted from an IP that asked for the offer, but any
                        // LAN device cannot overwrite another device's target.
                        let mut discovered: HashMap<Ipv4Addr, Instant> = HashMap::new();
                        let mut control_limiter = RateLimiter::new(300);
                        let mut last_ui = Instant::now();
                        let mut initial_bitrate = 160_000i32;
                        let mut initial_complexity = 7i32;

                        loop {
                            tokio::select! {
                                msg = cmd_rx.recv() => {
                                    match msg {
                                        Some(ServerCommand::ToggleServer) => {
                                            state = ServerState::Idle;
                                            break;
                                        }
                                        Some(ServerCommand::SetRedundancy(value)) => redundancy = value,
                                        Some(ServerCommand::SetAllowedIp(value)) => allowed_ip = value,
                                        Some(ServerCommand::SetRemoteVolume(_)) => {}
                                        None => return,
                                    }
                                }
                                result = socket.recv_from(&mut buf) => {
                                    if let Ok((len, addr)) = result {
                                        let IpAddr::V4(ip) = addr.ip() else { continue };
                                        if !is_lan_ipv4(ip) {
                                            continue;
                                        }
                                        if allowed_ip.is_some_and(|allowed| allowed != ip) {
                                            continue;
                                        }
                                        // Rate-limit only after the LAN and
                                        // allow-list filters so an unrelated
                                        // host cannot starve the paired phone.
                                        if !control_limiter.allow() {
                                            continue;
                                        }
                                        if len >= 13 && &buf[0..13] == b"AS2P_DISCOVER" {
                                            let now = Instant::now();
                                            discovered.retain(|_, seen| {
                                                now.duration_since(*seen) < Duration::from_secs(30)
                                            });
                                            if discovered.len() >= 16
                                                && !discovered.contains_key(&ip)
                                            {
                                                if let Some(oldest) = discovered
                                                    .iter()
                                                    .min_by_key(|(_, seen)| **seen)
                                                    .map(|(old_ip, _)| *old_ip)
                                                {
                                                    discovered.remove(&oldest);
                                                }
                                            }
                                            discovered.insert(ip, now);
                                            let fixed = SocketAddr::new(addr.ip(), port);
                                            let _ = socket.send_to(&offer, fixed).await;
                                            if config.debug {
                                                println!("{} Secure offer sent to {fixed}", "[CONN]".blue());
                                            }
                                        } else if &buf[..len.min(12)] == b"AS2P_CONNECT" {
                                            let recent = discovered
                                                .get(&ip)
                                                .is_some_and(|seen| seen.elapsed() < Duration::from_secs(30));
                                            if !recent {
                                                continue;
                                            }
                                            let Some(info) = crypto::parse_connect(&buf[..len]) else {
                                                continue;
                                            };
                                            if info.server_nonce != ephemeral.nonce {
                                                continue;
                                            }
                                            let keys = match crypto::derive_session_keys(
                                                &ephemeral,
                                                &info.client_public,
                                                &ephemeral.nonce,
                                                &info.client_nonce,
                                            ) {
                                                Ok(value) => value,
                                                Err(error) => {
                                                    if config.debug {
                                                        println!("{} Handshake rejected: {error}", "[NET]".red());
                                                    }
                                                    continue;
                                                }
                                            };
                                            let (bitrate, complexity) = validate_config(
                                                info.bitrate,
                                                info.complexity as i32,
                                            );
                                            let fixed = SocketAddr::new(addr.ip(), port);
                                            let cipher = SessionCipher::new(&keys.server_to_client);
                                            match cipher.encrypt_control(crypto::READY_COMMAND) {
                                                Ok(ready) => {
                                                    let _ = socket.send_to(&ready, fixed).await;
                                                }
                                                Err(error) => {
                                                    if config.debug {
                                                        println!("{} Ready packet failed: {error}", "[NET]".red());
                                                    }
                                                    continue;
                                                }
                                            }
                                            target_addr = Some(fixed);
                                            pending_keys = Some(keys);
                                            initial_bitrate = bitrate;
                                            initial_complexity = complexity;
                                            if config.debug {
                                                println!("{} Encrypted session with {fixed}", "[CONN]".blue());
                                            }
                                            state = ServerState::Streaming;
                                            break;
                                        }
                                    }
                                }
                                _ = tokio::time::sleep(Duration::from_millis(100)) => {
                                    if last_ui.elapsed() >= Duration::from_millis(500) {
                                        let _ = ui.send(UiMessage::Stats {
                                            bitrate_kbps: 0,
                                            latency_ms: 0,
                                            packets: 0,
                                            level: 0.0,
                                        });
                                        last_ui = Instant::now();
                                    }
                                }
                            }
                        }

                        if state == ServerState::Streaming {
                            if let (Some(target), Some(keys)) = (target_addr, pending_keys) {
                                state = stream(
                                    &config,
                                    &socket,
                                    target,
                                    initial_bitrate,
                                    initial_complexity,
                                    keys,
                                    allowed_ip,
                                    &mut cmd_rx,
                                    &ui,
                                    &mut redundancy,
                                    &running,
                                )
                                .await;
                            } else {
                                state = ServerState::Listening;
                            }
                        }
                    }

                    ServerState::Streaming => state = ServerState::Listening,
                    ServerState::Stopping => state = ServerState::Idle,
                }
            }
        });
    });
}

#[allow(clippy::too_many_arguments)]
async fn stream(
    config: &ServerConfig,
    socket: &Arc<UdpSocket>,
    target: SocketAddr,
    initial_bitrate: i32,
    initial_complexity: i32,
    keys: SessionKeys,
    mut allowed_ip: Option<Ipv4Addr>,
    cmd_rx: &mut tokio_mpsc::Receiver<ServerCommand>,
    ui: &CrossbeamSender<UiMessage>,
    redundancy: &mut bool,
    running: &Arc<AtomicBool>,
) -> ServerState {
    let debug = config.debug;
    running.store(true, Ordering::SeqCst);
    send_state(ui, true, true, Some(target.ip().to_string()));

    let (worker_cmd_tx, mut worker_cmd_rx) = tokio_mpsc::channel::<WorkerCommand>(32);
    let (worker_stop_tx, worker_stop_rx) = tokio::sync::oneshot::channel::<()>();

    let sequence = Arc::new(AtomicU64::new(0));
    let current_bitrate = Arc::new(AtomicU32::new(initial_bitrate as u32));
    let current_complexity = Arc::new(AtomicU32::new(initial_complexity as u32));
    let level = Arc::new(AtomicU32::new(0f32.to_bits()));
    let stats = Arc::new(StreamStats::default());

    let socket_worker = socket.clone();
    let sequence_worker = sequence.clone();
    let level_worker = level.clone();
    let stats_worker = stats.clone();
    let initial_redundancy = *redundancy;
    let drop_rate = config.drop_rate;

    let spectrum_enabled = config.spectrum_enabled.clone();
    let ui_spectrum = ui.clone();
    let audio_key = keys.server_to_client;
    let boost_gain = config.boost_gain.clone();
    let audio_handle = tokio::spawn(async move {
        let mut udp_sender =
            UdpSender::new(socket_worker, target, debug, initial_redundancy, drop_rate);
        let audio_cipher = SessionCipher::new(&audio_key);
        let mut analyzer = spectrum::Analyzer::new();

        let mut capturer = match AudioCapturer::new(debug) {
            Ok(capturer) => capturer,
            Err(error) => {
                eprintln!("{} Audio capture failed: {error}", "[ERROR]".red());
                return;
            }
        };
        let mut encoder = match create_encoder() {
            Ok(encoder) => encoder,
            Err(error) => {
                eprintln!("{} Opus encoder failed: {error:?}", "[ERROR]".red());
                return;
            }
        };
        let _ = configure_encoder(&mut encoder, initial_bitrate, initial_complexity);

        let mut pcm_buffer: Vec<f32> = Vec::with_capacity(1920 * 10);
        let mut resend_cache = ResendCache::new();
        let start_time = Instant::now();
        let mut media_tick: u64 = 0;
        let mut worker_stop_rx = worker_stop_rx;

        let mut interval = tokio::time::interval(Duration::from_millis(5));
        interval.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Skip);

        // Warm up the receiver's jitter buffer with ten silent frames.
        let silence = vec![0.0f32; 1920];
        let silence_data = encode_frame(&mut encoder, &silence);
        if !silence_data.is_empty() {
            for _ in 0..10 {
                let ts = start_time.elapsed().as_millis() as u64;
                let Ok(encrypted) = audio_cipher.encrypt_audio(media_tick, ts, &silence_data)
                else {
                    break;
                };
                let seq = sequence_worker.load(Ordering::SeqCst) as u32;
                let _ = udp_sender
                    .send_audio(seq, media_tick, ts, encrypted.clone())
                    .await;
                resend_cache.store(media_tick, ts, &encrypted);
                stats_worker.packets_sent.fetch_add(1, Ordering::Relaxed);
                stats_worker
                    .bytes_sent
                    .fetch_add(encrypted.len() as u64, Ordering::Relaxed);
                media_tick += 1;
                sequence_worker.fetch_add(1, Ordering::SeqCst);
            }
        }
        let mut next_frame = Instant::now();
        let mut capture_errors = 0u32;

        'audio: loop {
            tokio::select! {
                _ = interval.tick() => {
                    // Read the live boost once per tick so dragging the slider
                    // takes effect on the next captured chunk.
                    let boost_db = f32::from_bits(boost_gain.load(Ordering::Relaxed));
                    // Drain capture events into the PCM buffer, but send on a
                    // fixed 20 ms media clock. Sending whenever the buffer was
                    // full made the wire rate depend on the driver callback
                    // size (and doubled it when fallback silence overlapped).
                    for _ in 0..10 {
                        match capturer.next_event() {
                            CaptureEvent::Data(mut pcm) => {
                                if pcm.is_empty() {
                                    break;
                                }
                                capture_errors = 0;
                                apply_boost(&mut pcm, boost_db);
                                update_level(&level_worker, &pcm);
                                // Analyze the freshest capture chunk, not the
                                // oldest frame waiting in pcm_buffer. This keeps
                                // the visual in time with what is playing.
                                if spectrum_enabled.load(Ordering::Relaxed) {
                                    if let Some((spectrum_level, bands)) = analyzer.push(&pcm) {
                                        let _ = ui_spectrum.send(UiMessage::Spectrum {
                                            level: spectrum_level,
                                            bands: bands.to_vec(),
                                        });
                                    }
                                }
                                pcm_buffer.extend(pcm);
                            }
                            CaptureEvent::DeviceChanged(name) => {
                                if debug {
                                    println!("{} Capture device: {}", "[AUDIO]".green(), name.cyan());
                                }
                                pcm_buffer.clear();
                            }
                            CaptureEvent::Error(error) => {
                                eprintln!("{} Audio error: {error}", "[ERROR]".red());
                                capture_errors += 1;
                                if capture_errors >= 3 {
                                    // AudioCapturer retries at most once per
                                    // second; three failures in a row mean the
                                    // output cannot be captured. Exit so the
                                    // session ends with a clear notice instead
                                    // of streaming silence forever.
                                    break 'audio;
                                }
                                break;
                            }
                        }
                    }

                    // Keep at most 100 ms of queued audio. This bounds latency
                    // if a driver suddenly releases a large burst.
                    let max_buffered = 1920 * 5;
                    if pcm_buffer.len() > max_buffered {
                        let drop = pcm_buffer.len() - max_buffered;
                        pcm_buffer.drain(0..drop);
                    }

                    let now = Instant::now();
                    let mut sent = 0;
                    while now >= next_frame && sent < 4 {
                        let take = pcm_buffer.len().min(1920);
                        let mut frame: Vec<f32> = pcm_buffer.drain(0..take).collect();
                        if frame.len() < 1920 {
                            frame.resize(1920, 0.0);
                        }
                        if take == 0 {
                            level_worker.store(0f32.to_bits(), Ordering::Relaxed);
                            // No new capture data: let the spectrum decay to
                            // zero instead of freezing on the last bars.
                            if spectrum_enabled.load(Ordering::Relaxed) {
                                let silence = [0.0f32; 1920];
                                if let Some((spectrum_level, bands)) = analyzer.push(&silence) {
                                    let _ = ui_spectrum.send(UiMessage::Spectrum {
                                        level: spectrum_level,
                                        bands: bands.to_vec(),
                                    });
                                }
                            }
                        }
                        let data = encode_frame(&mut encoder, &frame);
                        if !data.is_empty() {
                            let ts = start_time.elapsed().as_millis() as u64;
                            let Ok(encrypted) = audio_cipher.encrypt_audio(media_tick, ts, &data)
                            else {
                                break;
                            };
                            let seq = sequence_worker.load(Ordering::SeqCst) as u32;
                            let _ = udp_sender
                                .send_audio(seq, media_tick, ts, encrypted.clone())
                                .await;
                            resend_cache.store(media_tick, ts, &encrypted);
                            stats_worker.packets_sent.fetch_add(1, Ordering::Relaxed);
                            stats_worker
                                .bytes_sent
                                .fetch_add(encrypted.len() as u64, Ordering::Relaxed);
                            media_tick += 1;
                            sequence_worker.fetch_add(1, Ordering::SeqCst);
                        }
                        next_frame += Duration::from_millis(20);
                        sent += 1;
                    }
                    if Instant::now() > next_frame + Duration::from_millis(100) {
                        next_frame = Instant::now();
                    }
                }
                cmd = worker_cmd_rx.recv() => {
                    match cmd {
                        Some(WorkerCommand::Reconfigure(bitrate, complexity)) => {
                            if debug {
                                println!("{} Reconfiguring encoder to {bitrate} bps", "[AUDIO]".green());
                            }
                            capturer.start_fade_out();
                            tokio::time::sleep(Duration::from_millis(20)).await;
                            encoder = match create_encoder() {
                                Ok(encoder) => encoder,
                                Err(_) => break,
                            };
                            let _ = configure_encoder(&mut encoder, bitrate, complexity);
                            let _ = capturer.reinitialize();
                            pcm_buffer.clear();
                            resend_cache.clear();

                            // The old cache was encoded with the old bitrate;
                            // serving it after a reconfigure would mix rates.
                            let silence = vec![0.0f32; 1920];
                            let data = encode_frame(&mut encoder, &silence);
                            if !data.is_empty() {
                                for _ in 0..10 {
                                    let ts = start_time.elapsed().as_millis() as u64;
                                    let Ok(encrypted) =
                                        audio_cipher.encrypt_audio(media_tick, ts, &data)
                                    else {
                                        break;
                                    };
                                    let seq = sequence_worker.load(Ordering::SeqCst) as u32;
                                    let _ = udp_sender
                                        .send_audio(seq, media_tick, ts, encrypted.clone())
                                        .await;
                                    resend_cache.store(media_tick, ts, &encrypted);
                                    stats_worker.packets_sent.fetch_add(1, Ordering::Relaxed);
                                    stats_worker
                                        .bytes_sent
                                        .fetch_add(encrypted.len() as u64, Ordering::Relaxed);
                                    media_tick += 1;
                                    sequence_worker.fetch_add(1, Ordering::SeqCst);
                                }
                            }
                            next_frame = Instant::now() + Duration::from_millis(20);
                        }
                        Some(WorkerCommand::SetRedundancy(value)) => {
                            udp_sender.redundancy_enabled = value;
                        }
                        Some(WorkerCommand::Resend(tick)) => {
                            stats_worker.resend_requests.fetch_add(1, Ordering::Relaxed);
                            let cached = resend_cache.get(tick).map(|entry| {
                                crate::network::CachedPacket {
                                    tick: entry.tick,
                                    send_ts_ms: entry.send_ts_ms,
                                    payload: entry.payload.clone(),
                                }
                            });
                            match cached {
                                Some(entry) => {
                                    let seq = sequence_worker.fetch_add(1, Ordering::SeqCst) as u32;
                                    let _ = udp_sender.send_retransmission(seq, &entry).await;
                                    stats_worker.resends_served.fetch_add(1, Ordering::Relaxed);
                                }
                                None => {
                                    stats_worker.resend_misses.fetch_add(1, Ordering::Relaxed);
                                }
                            }
                        }
                        None => break,
                    }
                }
                _ = &mut worker_stop_rx => break,
            }
        }

        capturer.start_fade_out();
        tokio::time::sleep(Duration::from_millis(20)).await;
    });

    let c2s_cipher = SessionCipher::new(&keys.client_to_server);
    let s2c_cipher = SessionCipher::new(&keys.server_to_client);
    let mut last_activity = Instant::now();
    let mut last_ui = Instant::now();
    let mut last_diag = Instant::now();
    let mut control_limiter = RateLimiter::new(300);
    let mut buf = [0u8; 2048];
    let result: ServerState;
    let mut slow_tick = tokio::time::interval(Duration::from_millis(100));
    slow_tick.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Skip);

    loop {
        tokio::select! {
            cmd = cmd_rx.recv() => {
                match cmd {
                    Some(ServerCommand::ToggleServer) => {
                        result = ServerState::Stopping;
                        break;
                    }
                    Some(ServerCommand::SetRedundancy(value)) => {
                        *redundancy = value;
                        let _ = worker_cmd_tx.send(WorkerCommand::SetRedundancy(value)).await;
                    }
                    Some(ServerCommand::SetAllowedIp(value)) => {
                        allowed_ip = value;
                        if let (Some(allowed), IpAddr::V4(current)) = (allowed_ip, target.ip()) {
                            if allowed != current {
                                result = ServerState::Listening;
                                break;
                            }
                        }
                    }
                    Some(ServerCommand::SetRemoteVolume(percent)) => {
                        if debug {
                            println!("{} Remote volume requested: {percent}%", "[VOL]".magenta());
                        }
                        if let Ok(sealed) = s2c_cipher.encrypt_control(&volume_set_packet(percent)) {
                            let _ = socket.send_to(&sealed, target).await;
                        }
                    }
                    None => {
                        // The UI is gone: close the worker and the session.
                        result = ServerState::Stopping;
                        break;
                    }
                }
            }
            received = socket.recv_from(&mut buf) => {
                if let Ok((len, addr)) = received {
                    // The media target is fixed by the handshake. Android
                    // sends stats/resend from short-lived sockets, so accept
                    // any source port but only the paired IP.
                    if addr.ip() != target.ip() {
                        continue;
                    }
                    if let (Some(allowed), IpAddr::V4(current)) = (allowed_ip, addr.ip()) {
                        if allowed != current {
                            continue;
                        }
                    }
                    if !control_limiter.allow() {
                        continue;
                    }
                    // After the handshake every control packet is AEAD-sealed.
                    // Plaintext CONFIG/GOODBYE from a legacy client is ignored.
                    if len < crypto::CONTROL_PREFIX.len()
                        || &buf[..crypto::CONTROL_PREFIX.len()] != crypto::CONTROL_PREFIX
                    {
                        continue;
                    }
                    let plain = match c2s_cipher.decrypt_control(&buf[..len]) {
                        Ok(value) => value,
                        Err(_) => continue,
                    };
                    last_activity = Instant::now();
                    let plain = plain.as_slice();
                    if plain.len() >= 10 && &plain[0..10] == b"AS2P_ALIVE" {
                        continue;
                    } else if let Some(percent) = parse_volume_state(plain) {
                        if debug {
                            println!("{} Phone volume: {percent}%", "[VOL]".magenta());
                        }
                        let _ = ui.send(UiMessage::RemoteVolume(Some(percent)));
                    } else if let Some(tick) = parse_resend_request(plain) {
                        let _ = worker_cmd_tx.try_send(WorkerCommand::Resend(tick));
                    } else if let Some(client) = parse_client_stats(plain) {
                        stats.client_max_latency_ms.store(client[0], Ordering::Relaxed);
                        stats.client_avg_latency_ms.store(client[1], Ordering::Relaxed);
                        stats.client_late_percent_x100.store(client[2], Ordering::Relaxed);
                        stats.client_loss_percent_x100.store(client[3], Ordering::Relaxed);
                        stats.client_underflows.store(client[4], Ordering::Relaxed);
                    } else if plain.len() >= 16 && &plain[0..11] == b"AS2P_CONFIG" {
                        let raw_bitrate = i32::from_le_bytes(plain[11..15].try_into().unwrap());
                        let raw_complexity = plain[15] as i32;
                        let (bitrate, complexity) = validate_config(raw_bitrate, raw_complexity);
                        if bitrate != current_bitrate.load(Ordering::SeqCst) as i32
                            || complexity != current_complexity.load(Ordering::SeqCst) as i32
                        {
                            current_bitrate.store(bitrate as u32, Ordering::SeqCst);
                            current_complexity.store(complexity as u32, Ordering::SeqCst);
                            let _ = worker_cmd_tx
                                .send(WorkerCommand::Reconfigure(bitrate, complexity))
                                .await;
                        }
                    } else if plain.len() >= 12 && &plain[0..12] == b"AS2P_GOODBYE" {
                        if debug {
                            println!("{} Phone disconnected.", "[CONN]".blue());
                        }
                        result = ServerState::Listening;
                        break;
                    }
                }
            }
            _ = slow_tick.tick() => {
                if last_activity.elapsed() > Duration::from_secs(5) {
                    if debug {
                        println!("{} Client timed out.", "[CONN]".red());
                    }
                    result = ServerState::Listening;
                    break;
                }
                if audio_handle.is_finished() {
                    let _ = ui.send(UiMessage::Notice(
                        "La captura de audio se detuvo. Revisa el dispositivo de salida.".into(),
                    ));
                    result = ServerState::Listening;
                    break;
                }
                if last_ui.elapsed() >= Duration::from_millis(200) {
                    let bitrate = current_bitrate.load(Ordering::SeqCst) / 1000;
                    let _ = ui.send(UiMessage::Stats {
                        bitrate_kbps: bitrate,
                        latency_ms: stats.client_avg_latency_ms.load(Ordering::Relaxed),
                        packets: sequence.load(Ordering::SeqCst),
                        level: f32::from_bits(level.load(Ordering::Relaxed)),
                    });
                    last_ui = Instant::now();
                }
                if debug && last_diag.elapsed() >= Duration::from_secs(5) {
                    println!(
                        "{} sent={} bytes={} resend {}/{}/{} late={:.2}% underruns={}",
                        "[DIAG]".bright_black(),
                        stats.packets_sent.load(Ordering::Relaxed),
                        stats.bytes_sent.load(Ordering::Relaxed),
                        stats.resend_requests.load(Ordering::Relaxed),
                        stats.resends_served.load(Ordering::Relaxed),
                        stats.resend_misses.load(Ordering::Relaxed),
                        stats.client_late_percent_x100.load(Ordering::Relaxed) as f32 / 100.0,
                        stats.client_underflows.load(Ordering::Relaxed),
                    );
                    last_diag = Instant::now();
                }
            }
        }
    }

    level.store(0f32.to_bits(), Ordering::SeqCst);
    let _ = ui.send(UiMessage::RemoteVolume(None));
    let _ = worker_stop_tx.send(());
    let _ = tokio::time::timeout(Duration::from_millis(500), audio_handle).await;

    if result == ServerState::Stopping {
        if debug {
            println!("{} Stopping stream gracefully.", "[CONN]".blue());
        }
        if let Ok(goodbye) = s2c_cipher.encrypt_control(crypto::GOODBYE_COMMAND) {
            let _ = socket.send_to(&goodbye, target).await;
        }
        running.store(false, Ordering::SeqCst);
        send_state(ui, false, false, None);
        let _ = ui.send(UiMessage::Stats {
            bitrate_kbps: 0,
            latency_ms: 0,
            packets: 0,
            level: 0.0,
        });
        ServerState::Idle
    } else {
        running.store(true, Ordering::SeqCst);
        send_state(ui, true, false, None);
        ServerState::Listening
    }
}

fn update_level(level: &Arc<AtomicU32>, pcm: &[f32]) {
    let frames = pcm.len() / 2;
    if frames == 0 {
        return;
    }
    let mut energy = 0.0f32;
    for frame in pcm.chunks_exact(2) {
        let mono = (frame[0] + frame[1]) * 0.5;
        energy += mono * mono;
    }
    let rms = (energy / frames as f32).sqrt();
    // 3.5x makes normal programme material fill the meter while leaving room
    // for peaks; a full-scale sine still reaches the top.
    let target = (rms * 3.5).min(1.0);
    let previous = f32::from_bits(level.load(Ordering::Relaxed));
    let smoothed = previous * 0.72 + target * 0.28;
    level.store(smoothed.to_bits(), Ordering::Relaxed);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn lan_filter_accepts_private_and_loopback_only() {
        for ip in [
            "192.168.1.20",
            "10.0.0.8",
            "172.16.4.9",
            "169.254.10.2",
            "127.0.0.2",
            "100.64.1.2",
        ] {
            assert!(is_lan_ipv4(ip.parse().unwrap()), "{ip} should be LAN");
        }
        for ip in ["8.8.8.8", "1.1.1.1", "203.0.113.7", "0.0.0.0"] {
            assert!(!is_lan_ipv4(ip.parse().unwrap()), "{ip} should be rejected");
        }
    }

    #[test]
    fn control_limiter_caps_a_burst() {
        let mut limiter = RateLimiter::new(2);
        assert!(limiter.allow());
        assert!(limiter.allow());
        assert!(!limiter.allow());
    }

    #[test]
    fn volume_set_packet_clamps_and_encodes() {
        let packet = volume_set_packet(63);
        assert_eq!(&packet[..11], b"AS2P_VOLSET");
        assert_eq!(packet[11], 63);

        let clamped = volume_set_packet(200);
        assert_eq!(clamped[11], 100);
    }

    #[test]
    fn volume_state_requires_prefix_and_valid_length() {
        let mut packet = b"AS2P_VOLSTATE".to_vec();
        packet.push(48);
        assert_eq!(parse_volume_state(&packet), Some(48));

        assert_eq!(parse_volume_state(b"AS2P_VOLSTATE"), None);
        assert_eq!(parse_volume_state(b"AS2P_VOLSTAT\x30"), None);

        let mut too_high = b"AS2P_VOLSTATE".to_vec();
        too_high.push(255);
        assert_eq!(parse_volume_state(&too_high), Some(100));
    }
}
