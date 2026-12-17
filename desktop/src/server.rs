use crate::audio::{AudioCapturer, CaptureEvent};
use crate::encoder::{configure_encoder, create_encoder, encode_frame, validate_config};
use crate::network::{parse_resend_request, ResendCache, UdpSender};
use colored::*;
use crossbeam_channel::Sender as CrossbeamSender;
use socket2::{Domain, Protocol, SockAddr, Socket, Type};
use std::net::SocketAddr;
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};
use tokio::net::UdpSocket;
use tokio::sync::mpsc as tokio_mpsc;

#[derive(Clone, Copy, Debug)]
pub enum ServerCommand {
    ToggleServer,
    SetRedundancy(bool),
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
    Notice(String),
}

#[derive(Clone, Debug)]
pub struct ServerConfig {
    pub debug: bool,
    pub drop_rate: f32,
    pub port: u16,
    pub autostart: bool,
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

fn bind_socket(port: u16) -> Result<UdpSocket, String> {
    let socket =
        Socket::new(Domain::IPV4, Type::DGRAM, Some(Protocol::UDP)).map_err(|e| e.to_string())?;
    socket.set_reuse_address(true).map_err(|e| e.to_string())?;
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
                        while let Some(cmd) = cmd_rx.recv().await {
                            match cmd {
                                ServerCommand::ToggleServer => {
                                    state = ServerState::Listening;
                                    break;
                                }
                                ServerCommand::SetRedundancy(value) => redundancy = value,
                            }
                        }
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

                        let mut buf = [0u8; 2048];
                        let mut target_addr: Option<SocketAddr> = None;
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
                                        None => break,
                                    }
                                }
                                result = socket.recv_from(&mut buf) => {
                                    if let Ok((len, addr)) = result {
                                        if len >= 13 && &buf[0..13] == b"AS2P_DISCOVER" {
                                            let fixed = SocketAddr::new(addr.ip(), port);
                                            target_addr = Some(fixed);
                                            let _ = socket.send_to(b"AS2P_OFFER", fixed).await;
                                            if config.debug {
                                                println!("{} Offer sent to {fixed}", "[CONN]".blue());
                                            }
                                        } else if len >= 16 && &buf[0..11] == b"AS2P_CONFIG" {
                                            if target_addr.is_none() {
                                                target_addr = Some(SocketAddr::new(addr.ip(), port));
                                            }
                                            let raw_bitrate = i32::from_le_bytes(buf[11..15].try_into().unwrap());
                                            let raw_complexity = buf[15] as i32;
                                            (initial_bitrate, initial_complexity) =
                                                validate_config(raw_bitrate, raw_complexity);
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
                            if let Some(target) = target_addr {
                                state = stream(
                                    &config,
                                    &socket,
                                    target,
                                    initial_bitrate,
                                    initial_complexity,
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

    let audio_handle = tokio::spawn(async move {
        let mut udp_sender =
            UdpSender::new(socket_worker, target, debug, initial_redundancy, drop_rate);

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
                let seq = sequence_worker.load(Ordering::SeqCst) as u32;
                let _ = udp_sender
                    .send_audio(seq, media_tick, ts, silence_data.clone())
                    .await;
                resend_cache.store(media_tick, ts, &silence_data);
                stats_worker.packets_sent.fetch_add(1, Ordering::Relaxed);
                stats_worker
                    .bytes_sent
                    .fetch_add(silence_data.len() as u64, Ordering::Relaxed);
                media_tick += 1;
                sequence_worker.fetch_add(1, Ordering::SeqCst);
            }
        }

        loop {
            tokio::select! {
                _ = interval.tick() => {
                    for _ in 0..10 {
                        match capturer.next_event() {
                            CaptureEvent::Data(pcm) => {
                                if pcm.is_empty() {
                                    break;
                                }
                                update_level(&level_worker, &pcm);
                                pcm_buffer.extend(pcm);
                                while pcm_buffer.len() >= 1920 {
                                    let frame: Vec<f32> = pcm_buffer.drain(0..1920).collect();
                                    let data = encode_frame(&mut encoder, &frame);
                                    if data.is_empty() {
                                        continue;
                                    }
                                    let ts = start_time.elapsed().as_millis() as u64;
                                    let seq = sequence_worker.load(Ordering::SeqCst) as u32;
                                    let _ = udp_sender
                                        .send_audio(seq, media_tick, ts, data.clone())
                                        .await;
                                    resend_cache.store(media_tick, ts, &data);
                                    stats_worker.packets_sent.fetch_add(1, Ordering::Relaxed);
                                    stats_worker
                                        .bytes_sent
                                        .fetch_add(data.len() as u64, Ordering::Relaxed);
                                    media_tick += 1;
                                    sequence_worker.fetch_add(1, Ordering::SeqCst);
                                }
                            }
                            CaptureEvent::DeviceChanged(name) => {
                                if debug {
                                    println!("{} Capture device: {}", "[AUDIO]".green(), name.cyan());
                                }
                                pcm_buffer.clear();
                            }
                            CaptureEvent::Error(error) => {
                                eprintln!("{} Audio error: {error}", "[ERROR]".red());
                                break;
                            }
                        }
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
                                    let seq = sequence_worker.load(Ordering::SeqCst) as u32;
                                    let _ = udp_sender
                                        .send_audio(seq, media_tick, ts, data.clone())
                                        .await;
                                    resend_cache.store(media_tick, ts, &data);
                                    media_tick += 1;
                                    sequence_worker.fetch_add(1, Ordering::SeqCst);
                                }
                            }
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
                                    let seq = sequence_worker.load(Ordering::SeqCst) as u32;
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

    let mut last_activity = Instant::now();
    let mut last_ui = Instant::now();
    let mut last_diag = Instant::now();
    let mut buf = [0u8; 2048];
    let mut result = ServerState::Listening;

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
                    None => break,
                }
            }
            received = socket.recv_from(&mut buf) => {
                if let Ok((len, _)) = received {
                    last_activity = Instant::now();
                    if len >= 10 && &buf[0..10] == b"AS2P_ALIVE" {
                        continue;
                    } else if let Some(tick) = parse_resend_request(&buf[..len]) {
                        let _ = worker_cmd_tx.try_send(WorkerCommand::Resend(tick));
                    } else if let Some(client) = parse_client_stats(&buf[..len]) {
                        stats.client_max_latency_ms.store(client[0], Ordering::Relaxed);
                        stats.client_avg_latency_ms.store(client[1], Ordering::Relaxed);
                        stats.client_late_percent_x100.store(client[2], Ordering::Relaxed);
                        stats.client_loss_percent_x100.store(client[3], Ordering::Relaxed);
                        stats.client_underflows.store(client[4], Ordering::Relaxed);
                    } else if len >= 16 && &buf[0..11] == b"AS2P_CONFIG" {
                        let raw_bitrate = i32::from_le_bytes(buf[11..15].try_into().unwrap());
                        let raw_complexity = buf[15] as i32;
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
                    } else if len >= 12 && &buf[0..12] == b"AS2P_GOODBYE" {
                        if debug {
                            println!("{} Phone disconnected.", "[CONN]".blue());
                        }
                        result = ServerState::Listening;
                        break;
                    }
                }
            }
            _ = tokio::time::sleep(Duration::from_millis(100)) => {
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
    let _ = worker_stop_tx.send(());
    let _ = tokio::time::timeout(Duration::from_millis(500), audio_handle).await;

    if result == ServerState::Stopping {
        if debug {
            println!("{} Stopping stream gracefully.", "[CONN]".blue());
        }
        let mut sender = UdpSender::new(socket.clone(), target, false, false, 0.0);
        let _ = sender.send_control("AS2P_GOODBYE").await;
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
