package com.audioh.app

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.bluetooth.BluetoothDevice
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.*
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.BindException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt
import com.audioh.app.latency.LatencyManager
import com.audioh.app.latency.LatencyMode
import com.audioh.app.latency.AudioConfig

data class LinkStats(
    val bufferFrames: Int = 0,
    val maxFrames: Int = 0,
    val underflows: Int = 0,
    val plc: Int = 0,
    val discarded: Int = 0
)

/** A verified offer from a PC that is not in the compatibility history yet. */
data class PendingTrustRequest(
    val fingerprint: String,
    val address: String,
    val knownDevices: Int
)

class AudioService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    @Volatile private var isRunning = false
    private var udpSocket: DatagramSocket? = null
    @Volatile private var serverAddress: InetAddress? = null
    @Volatile private var handshakeTarget: InetAddress? = null
    @Volatile private var handshakeStartedAt = 0L
    @Volatile private var sessionKeys: SecureSession.Keys? = null
    @Volatile private var lastReportedVolumePercent = -1
    @Volatile private var pendingIdentity: ByteArray? = null
    private val trustLock = Any()
    @Volatile private var pendingTrustOffer: SecureSession.Offer? = null
    @Volatile private var pendingTrustAddress: InetAddress? = null
    private val sessionApprovedIdentities = mutableSetOf<String>()
    private val rejectedIdentities = mutableSetOf<String>()
    private val latencyManager = LatencyManager()
    private val connectionManager = ConnectionManager()
    private lateinit var audioManager: AudioManager
    private var mediaSession: MediaSessionCompat? = null
    @Volatile private var currentActiveConfig: AudioConfig? = null
    @Volatile private var isUiVisible = false
    private var lastNotificationContent: String? = null
    @Volatile private var currentNotification: Notification? = null
    @Volatile private var smoothedLatencyMs = 0

    // Power management. The CPU must stay awake while streaming, and the Wi-Fi
    // stack drops multicast/broadcast frames unless a MulticastLock is held â€”
    // without it the discovery packets stop arriving once the screen turns off.
    private var wakeLock: PowerManager.WakeLock? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    // Set while the service is streaming, so the native resend callback can find
    // the socket and server address without racing against onDestroy.
    @Volatile private var resendSocket: DatagramSocket? = null
    @Volatile private var resendTarget: InetAddress? = null
    private val pendingResendTicks = AtomicInteger(0)
    
    companion object {
        private val _serviceState = MutableStateFlow(false)
        val serviceState = _serviceState.asStateFlow()

        private val _latencyModeFlow = MutableStateFlow(LatencyMode.BALANCE)
        val latencyModeFlow = _latencyModeFlow.asStateFlow()

        private val _latencyFlow = MutableStateFlow(0.0f)
        val latencyFlow = _latencyFlow.asStateFlow()

        private val _latencyHistoryFlow = MutableStateFlow<List<Float>>(emptyList())
        val latencyHistoryFlow = _latencyHistoryFlow.asStateFlow()

        private val _isSearchingFlow = MutableStateFlow(false)
        val isSearchingFlow = _isSearchingFlow.asStateFlow()

        private val _serverAddressFlow = MutableStateFlow<String?>(null)
        val serverAddressFlow = _serverAddressFlow.asStateFlow()

        private val _securityNoticeFlow = MutableStateFlow<String?>(null)
        val securityNoticeFlow = _securityNoticeFlow.asStateFlow()

        private val _pendingTrustFlow = MutableStateFlow<PendingTrustRequest?>(null)
        val pendingTrustFlow = _pendingTrustFlow.asStateFlow()

        fun clearSecurityNotice() {
            _securityNoticeFlow.value = null
        }

        fun respondToPendingTrust(context: Context, accept: Boolean) {
            context.startService(Intent(context, AudioService::class.java).apply {
                action = ACTION_TRUST_DECISION
                putExtra(EXTRA_TRUST_ACCEPT, accept)
            })
        }

        private val _linkStatsFlow = MutableStateFlow(LinkStats())
        val linkStatsFlow = _linkStatsFlow.asStateFlow()

        const val ACTION_START = "ACTION_START"
        const val ACTION_STOP = "ACTION_STOP"
        const val ACTION_UPDATE_MODE = "ACTION_UPDATE_MODE"
        const val ACTION_UPDATE_PLC = "ACTION_UPDATE_PLC"
        const val ACTION_UPDATE_ADVANCED = "ACTION_UPDATE_ADVANCED"
        const val ACTION_UI_VISIBLE = "ACTION_UI_VISIBLE"
        const val ACTION_UI_HIDDEN = "ACTION_UI_HIDDEN"
        const val ACTION_TRUST_DECISION = "ACTION_TRUST_DECISION"
        const val EXTRA_TRUST_ACCEPT = "EXTRA_TRUST_ACCEPT"
        const val EXTRA_MODE = "EXTRA_MODE"
        const val EXTRA_PLC = "EXTRA_PLC"
        const val EXTRA_BITRATE = "EXTRA_BITRATE"
        const val EXTRA_COMPLEXITY = "EXTRA_COMPLEXITY"
        const val EXTRA_BUFFER_SIZE = "EXTRA_BUFFER_SIZE"
        const val EXTRA_PCM_TARGET = "EXTRA_PCM_TARGET"
        const val EXTRA_CATCHUP = "EXTRA_CATCHUP"
        private const val CHANNEL_ID = "audio_stream_channel"

        // Server packet header (v9), measured after the 10-byte "AS2P_AUDIO" prefix.
        // tick(8) + send_ts_ms(8) + flags(8) + seq(4)
        const val AUDIO_HEADER_LEN = 28 + 10
        private const val PACKET_HEADER_LEN = 28
        private const val FLAG_RETRANSMIT = 1L

        // Client -> server: "AS2P_RESEND" + tick(8)
        private const val RESEND_PREFIX = "AS2P_RESEND"
        // Client -> server: "AS2P_STATS" + 5 x u32 (max latency ms, avg latency ms,
        // late percent x100, loss percent x100, underflow count)
        private const val STATS_PREFIX = "AS2P_STATS"
        private const val STATS_INTERVAL_MS = 1000L
        // Server -> client: "AS2P_VOLSET" + u8 (0..100)
        // Client -> server: "AS2P_VOLSTATE" + u8 (0..100)
        private const val VOLSET_PREFIX = "AS2P_VOLSET"
        private const val VOLSTATE_PREFIX = "AS2P_VOLSTATE"
        private const val FRAME_MS = 20.0f

        /** Cap on concurrently outstanding resend requests. */
        private const val MAX_INFLIGHT_RESENDS = 16

        fun setModeOffline(mode: LatencyMode) { _latencyModeFlow.value = mode }
        
        fun updatePlcEnabled(enabled: Boolean) {
            serviceInstance?.let {
                val intent = Intent(it, AudioService::class.java).apply {
                    action = ACTION_UPDATE_PLC
                    putExtra(EXTRA_PLC, enabled)
                }
                it.startService(intent)
            }
        }

        fun applyAdvancedSettings(bitrate: Int, complexity: Int, bufferSize: Int, pcmTarget: Int, catchup: Int) {
            serviceInstance?.let {
                val intent = Intent(it, AudioService::class.java).apply {
                    action = ACTION_UPDATE_ADVANCED
                    putExtra(EXTRA_BITRATE, bitrate)
                    putExtra(EXTRA_COMPLEXITY, complexity)
                    putExtra(EXTRA_BUFFER_SIZE, bufferSize)
                    putExtra(EXTRA_PCM_TARGET, pcmTarget)
                    putExtra(EXTRA_CATCHUP, catchup)
                }
                it.startService(intent)
            }
        }
        
        // Internal reference to the service instance for notification updates
        @Volatile private var serviceInstance: AudioService? = null

        // Decoded once and reused by every notification rebuild.
        @Volatile private var cachedAppIcon: android.graphics.Bitmap? = null

        @Synchronized
        fun appIcon(context: Context): android.graphics.Bitmap? {
            cachedAppIcon?.let { return it }
            return android.graphics.BitmapFactory
                .decodeResource(context.resources, R.drawable.app_icon)
                ?.also { cachedAppIcon = it }
        }

        fun log(msg: String) {
            Log.i("AS2P_Service", msg)
            // Only update notification for non-stats messages to avoid spamming the UI with detailed logs
            // unless it is a state change we want to show.
            if (!msg.startsWith("[Stats]")) {
                serviceInstance?.updateNotification(msg)
            }
        }

        fun updateNotificationState(content: String) {
            serviceInstance?.updateNotification(content)
        }
    }

    @Synchronized
    private fun updateNotification(content: String) {
        // Power Optimization: Skip update if content is identical
        if (content == lastNotificationContent) return
        lastNotificationContent = content

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        
        // ä½¿ç”¨ MediaStyle
        val mediaStyle = androidx.media.app.NotificationCompat.MediaStyle()
            .setMediaSession(mediaSession?.sessionToken)
            .setShowActionsInCompactView(0) // é¡¯ç¤ºç¬¬ä¸€å€‹æŒ‰éˆ• (Stop)

        val stopIntent = Intent(this, AudioService::class.java).apply { action = ACTION_STOP }
        val stopPendingIntent = PendingIntent.getService(this, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE)

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("AudioH")
            .setContentText(content)
            .setSmallIcon(android.R.drawable.ic_media_play) // Status bar icon
            .setLargeIcon(appIcon(this)) // Album art
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(isRunning)
            .setStyle(mediaStyle)
            .addAction(R.drawable.ic_stop, "Stop", stopPendingIntent) // Custom Stop Icon
            .build()

        nm.notify(1, notification)
        currentNotification = notification
    }

    /**
     * Puts the service in the foreground with the notification we last built.
     * Must be called once for every startForegroundService() request, see the
     * ACTION_START branch in onStartCommand().
     */
    private fun promoteToForeground(notification: Notification) {
        currentNotification = notification
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else startForeground(1, notification)
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action
            if (BluetoothDevice.ACTION_ACL_DISCONNECTED == action || AudioManager.ACTION_AUDIO_BECOMING_NOISY == action) {
                if (isRunning) {
                    log("Audio Device Disconnected. Terminating Service...")
                    // onDestroy() sends the encrypted goodbye once the service
                    // stops, so it is not sent twice.
                    stopSelf()
                }
            }
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            if (isRunning) {
                log("Audio Device Added: Resetting Buffer...")
                NativeBridge.resetAudio()
                // Re-sync current config to server
                currentActiveConfig?.let { sendConfigToServer(it) }
            }
        }
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            if (isRunning) {
                log("Audio Device Removed: Resetting Buffer...")
                NativeBridge.resetAudio()
                // Re-sync current config to server
                currentActiveConfig?.let { sendConfigToServer(it) }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        serviceInstance = this
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        createNotificationChannel()
        
        // Register Bluetooth and Audio Noisy monitors. Both are system
        // broadcasts, so NOT_EXPORTED still receives them on Android 13+.
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        }
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            bluetoothReceiver,
            filter,
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
        )
        
        // Listen for audio device changes
        audioManager.registerAudioDeviceCallback(audioDeviceCallback, null)

        mediaSession = MediaSessionCompat(this, "AudioH").apply {
            setPlaybackState(PlaybackStateCompat.Builder().setState(PlaybackStateCompat.STATE_PLAYING, 0, 1.0f).build())
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> if (!isRunning) {
                // stopSelf() tears the service instance down, so a reconnect runs on a brand
                // new instance whose isUiVisible is back to its false default. ACTION_START
                // only ever comes from the CONNECT button, so the UI is on screen by
                // definition here â€” re-assert it, otherwise the stats loop never runs and
                // the latency readout stays at 0.
                isUiVisible = true
                startAudioService()
            } else {
                // Already streaming. A second ACTION_START still reaches us whenever the
                // CONNECT button is tapped twice before Compose recomposes, and Android
                // requires a startForeground() for *every* startForegroundService() call:
                // skipping it crashes the app ~5s later with
                // ForegroundServiceDidNotStartInTimeException. Re-asserting the
                // foreground state is harmless when it is already foreground.
                currentNotification?.let { promoteToForeground(it) }
            }
            ACTION_STOP -> {
                // Do not clear serverAddress here, as it's needed by sendGoodbyeToServer() in onDestroy()
                //
                // A stop can also be delivered through startForegroundService(), which creates a
                // fresh instance that has never been foreground. Android enforces the
                // startForeground() contract per request and tears such a service down with
                // "Bringing down service while still waiting for start foreground", then kills
                // the app ~5s later with ForegroundServiceDidNotStartInTimeException. Satisfy
                // the contract before stopping.
                if (!isRunning) {
                    updateNotification("Stopping...")
                    currentNotification?.let { promoteToForeground(it) }
                }
                stopSelf()
            }
            ACTION_UPDATE_MODE -> {
                val modeName = intent.getStringExtra(EXTRA_MODE)
                modeName?.let { updateLatencyMode(LatencyMode.valueOf(it)) }
            }
            ACTION_UPDATE_PLC -> {
                val enabled = intent.getBooleanExtra(EXTRA_PLC, true)
                NativeBridge.setPlcEnabled(enabled)
                log("PLC ${if (enabled) "Enabled" else "Disabled"}")
            }
            ACTION_UPDATE_ADVANCED -> {
                val br = intent.getIntExtra(EXTRA_BITRATE, 160000)
                val comp = intent.getIntExtra(EXTRA_COMPLEXITY, 8)
                val buf = intent.getIntExtra(EXTRA_BUFFER_SIZE, 4)
                val pcmT = intent.getIntExtra(EXTRA_PCM_TARGET, 2)
                val cup = intent.getIntExtra(EXTRA_CATCHUP, 1)
                
                NativeBridge.setBufferSize(buf)
                NativeBridge.updateAdvancedSettings(pcmT, cup)
                sendConfigToServer(AudioConfig(buf, br, comp))
                log("Advanced Settings Applied")
            }
            ACTION_UI_VISIBLE -> isUiVisible = true
            ACTION_UI_HIDDEN -> isUiVisible = false
            ACTION_TRUST_DECISION -> {
                handleTrustDecision(intent.getBooleanExtra(EXTRA_TRUST_ACCEPT, false))
            }
        }
        return START_NOT_STICKY
    }

    private fun startAudioService() {
        createNotificationChannel()
        _securityNoticeFlow.value = null
        synchronized(trustLock) {
            pendingTrustOffer = null
            pendingTrustAddress = null
            sessionApprovedIdentities.clear()
            rejectedIdentities.clear()
            _pendingTrustFlow.value = null
        }
        handshakeTarget = null
        pendingIdentity = null
        sessionKeys = null

        // Initial MediaStyle Notification
        val mediaStyle = androidx.media.app.NotificationCompat.MediaStyle()
            .setMediaSession(mediaSession?.sessionToken)
            .setShowActionsInCompactView(0)

        val stopIntent = Intent(this, AudioService::class.java).apply { action = ACTION_STOP }
        val stopPendingIntent = PendingIntent.getService(this, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE)

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("AudioH")
            .setContentText("Buscando tu PC en la red...")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setLargeIcon(appIcon(this))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setStyle(mediaStyle)
            .addAction(R.drawable.ic_stop, "Stop", stopPendingIntent)
            .build()
            
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else startForeground(1, notification)
        currentNotification = notification
        
        isRunning = true
        _serviceState.value = true
        _isSearchingFlow.value = true

        // Keep the CPU and the Wi-Fi multicast filter awake for the whole session.
        acquirePowerLocks()
        if (!requestAudioFocus()) {
            log("Audio focus denied. Stopping...")
            stopSelf()
            return
        }

        // Dedicated socket for resend requests and stats. The receiver socket is
        // parked in a blocking receive() and must not be shared.
        try {
            resendSocket = DatagramSocket()
        } catch (e: Exception) {
            Log.w("AS2P_Service", "Resend socket unavailable: ${e.message}")
            resendSocket = null
        }

        NativeBridge.initNative()
        NativeBridge.setResendCallback(ResendRequester { tick -> requestResend(tick) })
        
        // --- Sync Settings to Native layer ---
        // Custom overrides only apply to the custom mode; standard presets must
        // ignore stale adv_* values left in prefs from an earlier custom session.
        val prefs = getSharedPreferences("AudioH_Prefs", Context.MODE_PRIVATE)
        val mode = _latencyModeFlow.value
        val config = latencyManager.getConfigForMode(mode)
        val custom = mode == LatencyMode.CUSTOM_SETTING

        val buf = if (custom) prefs.getInt("adv_buffer_size", config.bufferSize) else config.bufferSize
        val bitrate = if (custom) prefs.getInt("adv_bitrate", config.bitrate) else config.bitrate
        val complexity = if (custom) prefs.getInt("adv_complexity", config.complexity) else config.complexity
        val pcmT = if (custom) prefs.getInt("adv_pcm_target", 2) else 2
        val cup = if (custom) prefs.getInt("adv_catchup", 1) else 1
        val plc = if (custom) prefs.getBoolean("plc_enabled", true) else true

        NativeBridge.setBufferSize(buf)
        NativeBridge.updateAdvancedSettings(pcmT, cup)
        NativeBridge.setPlcEnabled(plc)
        
        currentActiveConfig = AudioConfig(buf, bitrate, complexity)
        Log.i("AS2P_Diag", "[Init] Synced Settings: Buf=$buf, BR=$bitrate, Cmp=$complexity, PCM=$pcmT, Catchup=+$cup, PLC=$plc")

        // --- Config & Audio Watchdog ---
        val lastAudioTime = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
        val configRetryCount = java.util.concurrent.atomic.AtomicInteger(0)
        serviceScope.launch {
            while (isRunning) {
                val currentTime = System.currentTimeMillis()
                if (serverAddress == null && handshakeTarget != null &&
                    currentTime - handshakeStartedAt > 5000
                ) {
                    log("Secure handshake timed out. Searching...")
                    handshakeTarget = null
                    pendingIdentity = null
                    sessionKeys = null
                    _isSearchingFlow.value = true
                }
                if (serverAddress != null) {
                    // å¦‚æžœå·²é€£ç·šä½†è¶…éŽ 1.5 ç§’æ²’æ”¶åˆ°éŸ³è¨Š
                    if (currentTime - lastAudioTime.get() > 1500) {
                                                    if (configRetryCount.get() < 3) {
                                                        log("No audio received. Retrying Config (${configRetryCount.incrementAndGet()}/3)...")
                                                        mediaSession?.setPlaybackState(PlaybackStateCompat.Builder().setState(PlaybackStateCompat.STATE_BUFFERING, 0, 1.0f).build())
                                                        currentActiveConfig?.let { sendConfigToServer(it) }
                                                        lastAudioTime.set(currentTime) // çµ¦ Server ä¸€é»žåæ‡‰æ™‚é–“
                                                    } else {
                                                        log("Connection lost (Timeout). Back to searching...")
                                                        mediaSession?.setPlaybackState(PlaybackStateCompat.Builder().setState(PlaybackStateCompat.STATE_PAUSED, 0, 1.0f).build())
                                                        clearServerConnection()
                                                        _isSearchingFlow.value = true
                                                        configRetryCount.set(0)
                                                    }
                        
                    }
                }
                delay(500)
            }
        }
        
        // Stats Thread
        var lastLinkStatsTime = 0L
        serviceScope.launch {
            while (isRunning) {
                if (isUiVisible) {
                    val latency = NativeBridge.getBufferDepth() * FRAME_MS
                    _latencyFlow.value = latency
                    val history = _latencyHistoryFlow.value.toMutableList()
                    history.add(latency)
                    if (history.size > 60) history.removeAt(0)
                    _latencyHistoryFlow.value = history

                    val now = System.currentTimeMillis()
                    if (now - lastLinkStatsTime > 500) {
                        lastLinkStatsTime = now
                        _linkStatsFlow.value = LinkStats(
                            bufferFrames = NativeBridge.getBufferDepth(),
                            maxFrames = NativeBridge.getMaxBufferedFrames(),
                            underflows = NativeBridge.getUnderflowCount(),
                            plc = NativeBridge.getPLCCount(),
                            discarded = NativeBridge.getDiscardedFrames()
                        )
                    }
                }
                delay(100)
            }
        }

        // Client-side link report. The server has no way to observe latency, loss
        // or underruns on this side of the link.
        serviceScope.launch(Dispatchers.IO) {
            while (isRunning) {
                if (resendTarget != null) {
                    sendStatsToServer()
                    // Catches hardware-button changes within one second so the
                    // desktop slider stays in sync.
                    reportVolumeState()
                }
                delay(STATS_INTERVAL_MS)
            }
        }

        // Receiver Loop
                var duplicateCount = 0
                var lastLogTime = 0L
                var lastReceivedSeq = -1L

        serviceScope.launch(Dispatchers.IO) {
            val socket = bindReceiverSocket()
            if (socket == null) return@launch
            try {
                val buffer = ByteArray(2048)
                val packet = DatagramPacket(buffer, buffer.size)
                
                log("Service Started. Listening on UDP 12345...")

                while (isRunning) {
                    socket.soTimeout = 3000
                    try {
                        socket.receive(packet)
                        val len = packet.length
                        val data = packet.data
                        
                        // Encrypted AS2P v10 control/media
                        val prefix = if (len >= 10) String(data, 0, 10, Charsets.US_ASCII) else ""
                        if (prefix == "AS2P_OFFER") {
                            // Ignore new offers while already paired or while a
                            // handshake is in flight; the server rotates its
                            // ephemeral key per listening session.
                            if (serverAddress == null && handshakeTarget == null) {
                                val offer = SecureSession.parseOffer(data, len)
                                if (offer == null || !SecureSession.verifyOffer(offer)) {
                                    log("Oferta segura inválida. Ignorada.")
                                } else if (isTrustedOrApproved(offer.identityPublic)) {
                                    if (beginHandshake(offer, packet.address)) {
                                        lastAudioTime.set(System.currentTimeMillis())
                                        configRetryCount.set(0)
                                    }
                                } else if (!isRejected(offer.identityPublic)) {
                                    offerForUserConfirmation(offer, packet.address)
                                }
                            }
                        } else if (SecureSession.hasControlPrefix(data, len)) {
                            val keys = sessionKeys
                            if (keys != null) {
                                val plain = SecureSession.decryptControl(keys, data, len)
                                if (plain != null) {
                                    if (plain.size >= 10 && String(plain, 0, 10, Charsets.US_ASCII) == "AS2P_READY") {
                                        lastAudioTime.set(System.currentTimeMillis())
                                        configRetryCount.set(0)
                                        if (serverAddress == null) {
                                            handshakeTarget = null
                                            adoptServer(packet.address)
                                            NativeBridge.resetAudio()
                                            connectionManager.reset()
                                            lastReceivedSeq = -1L
                                            currentActiveConfig?.let { sendConfigToServer(it) }
                                            log("Secure session ready: ${packet.address}")
                                        }
                                        reportVolumeState(force = true)
                                    } else if (
                                        plain.size >= 12 &&
                                        String(plain, 0, 11, Charsets.US_ASCII) == "AS2P_VOLSET"
                                    ) {
                                        applyRemoteVolume(plain[11].toInt() and 0xFF)
                                    } else if (
                                        plain.size >= 12 &&
                                        String(plain, 0, 12, Charsets.US_ASCII) == "AS2P_GOODBYE"
                                    ) {
                                        log("Server Stopped. Resetting...")
                                        mediaSession?.setPlaybackState(
                                            PlaybackStateCompat.Builder()
                                                .setState(PlaybackStateCompat.STATE_PAUSED, 0, 1.0f)
                                                .build()
                                        )
                                        clearServerConnection()
                                        _isSearchingFlow.value = true
                                        NativeBridge.resetAudio()
                                        connectionManager.reset()
                                    }
                                }
                            }
                        } else if (prefix == "AS2P_AUDIO") {
                            val keys = sessionKeys
                            if (keys != null) {
                                val decrypted = SecureSession.decryptAudio(keys, data, len)
                                if (decrypted != null) {
                                    _isSearchingFlow.value = false
                                    lastAudioTime.set(System.currentTimeMillis())
                                    configRetryCount.set(0)

                                    // Authenticated audio also proves the
                                    // server is streaming, even if READY was
                                    // lost on the way.
                                    if (serverAddress == null) {
                                        handshakeTarget = null
                                        adoptServer(packet.address)
                                        NativeBridge.resetAudio()
                                        connectionManager.reset()
                                        lastReceivedSeq = -1L
                                        currentActiveConfig?.let { sendConfigToServer(it) }
                                    }

                                    // v9 header without the prefix:
                                    // tick(8) + send_ts_ms(8) + flags(8) + seq(4)
                                    val hdr = ByteBuffer
                                        .wrap(decrypted, 0, PACKET_HEADER_LEN)
                                        .order(ByteOrder.LITTLE_ENDIAN)
                                    hdr.long   // media_tick: the native layer parses it again
                                    hdr.long   // send_ts_ms: informational
                                    val flags = hdr.long
                                    val seq = hdr.int.toLong() and 0xFFFFFFFFL

                                    val isRetransmit = (flags and FLAG_RETRANSMIT) != 0L

                                    if (lastReceivedSeq != -1L && seq > lastReceivedSeq + 1) {
                                        Log.w("AS2P_Diag", "[Network] Gap: ${lastReceivedSeq + 1} to ${seq - 1}")
                                    }
                                    lastReceivedSeq = seq

                                    // Retransmissions legitimately repeat a tick, so they must not
                                    // be treated as duplicates of the original.
                                    if (!isRetransmit && connectionManager.isDuplicate(seq)) {
                                        duplicateCount++
                                        continue
                                    }

                                    val now = System.currentTimeMillis()
                                    if (now - lastLogTime > 2000) {
                                        val plcCount = NativeBridge.getPLCCount()
                                        val underflows = NativeBridge.getUnderflowCount()
                                        val discarded = NativeBridge.getDiscardedFrames()
                                        val decodeLag = NativeBridge.getDecodeLagCount()
                                        if (duplicateCount > 0 || plcCount > 0 || underflows > 0 || decodeLag > 0 || discarded > 0) {
                                            // Counters are cumulative since the last reset, not
                                            // per-interval.
                                            Log.i("AS2P_Service", "[Stats] Dupes: $duplicateCount (2s), PLC: $plcCount, Underflows: $underflows, DecodeLag: $decodeLag, Discarded: $discarded (session)")
                                            val modeName = _latencyModeFlow.value.name.replace("_", " ")
                                            updateNotificationState("$modeName - Streaming")
                                        }
                                        duplicateCount = 0
                                        lastLogTime = now
                                    }

                                    // The native layer parses the header itself (it
                                    // needs the tick to key its jitter buffer).
                                    NativeBridge.writeToNativeBuffer(decrypted, decrypted.size)
                                }
                            }
                        }
                    } catch (e: java.net.SocketTimeoutException) {
                        if (serverAddress != null) {
                            log("Connection Timeout. Searching...")
                            clearServerConnection()
                            _isSearchingFlow.value = true
                        }
                    } catch (e: Exception) {
                        if (isRunning) {
                            log("Error: ${e.message}")
                        } else {
                            // Service is stopping, socket close is expected.
                            Log.i("AS2P_Service", "Socket closed gracefully.")
                        }
                    }
                }
            } finally {
                socket.close()
                if (udpSocket === socket) udpSocket = null
            }
        }

        // Heartbeat Loop
        serviceScope.launch(Dispatchers.IO) {
            while (isRunning) {
                serverAddress?.let { addr ->
                    sendSecureControl("AS2P_ALIVE".toByteArray(), addr)
                }
                delay(2000)
            }
        }

        // Discovery Loop
        serviceScope.launch(Dispatchers.IO) {
            val msg = "AS2P_DISCOVER".toByteArray()
            log("Discovery Loop Started (Interval: 1000ms)")

            while (isRunning) {
                if (serverAddress == null && handshakeTarget == null) {
                    broadcastDiscovery(msg)
                }
                delay(1000)
            }
        }
    }

    /**
     * Binds the UDP receiver socket, waiting out a port that a previous service
     * instance has not released yet.
     *
     * A rapid STOP -> CONNECT cycle starts the new service instance while the
     * previous one is still tearing down. Its receiver coroutine is parked in a
     * blocking receive(), and a blocked recvfrom keeps its own reference to the
     * socket, so the kernel does not free port 12345 until that thread unwinds -
     * tens of milliseconds after onDestroy() closed it. A single bind attempt
     * loses that race with "EADDRINUSE", and giving up would leave the service
     * running with no socket at all: no discovery, no audio, and the UI stuck on
     * "SEARCHING FOR SERVER..." until the user toggles again.
     *
     * So keep retrying for as long as the service is meant to be running. The
     * first attempt is immediate and the delay then backs off, so a port that is
     * genuinely taken does not spin.
     *
     * @return the bound socket, or null if the service stopped while waiting.
     */
    private suspend fun bindReceiverSocket(): DatagramSocket? {
        val maxDelayMs = 1000L
        var retryDelayMs = 150L
        var failures = 0
        var lastLogTime = 0L

        while (isRunning) {
            // Drop a socket left over from an earlier start in this same instance.
            udpSocket?.close()
            udpSocket = null
            try {
                val socket = DatagramSocket(12345)
                socket.receiveBufferSize = 1024 * 1024
                udpSocket = socket
                if (failures > 0) log("Port 12345 acquired after $failures retries")
                return socket
            } catch (e: Exception) {
                // Only a taken port is worth waiting for; anything else is a real
                // failure and retrying would just spin on it.
                if (e !is BindException && e.message?.contains("EADDRINUSE") != true) {
                    log("Socket Error: ${e.message}")
                    return null
                }
                failures++
                val now = System.currentTimeMillis()
                if (failures == 1 || now - lastLogTime > 10_000) {
                    log(if (failures == 1) "Port 12345 busy, retrying..."
                        else "Port 12345 still busy, retrying...")
                    lastLogTime = now
                }
                delay(retryDelayMs)
                retryDelayMs = (retryDelayMs * 2).coerceAtMost(maxDelayMs)
            }
        }
        return null
    }

    /**
     * Sends the discovery packet through both discovery paths, so whichever
     * network the PC ends up on is covered automatically:
     *   1. Limited broadcast (255.255.255.255) on the default network.
     *   2. Subnet broadcast on every usable interface.
     * Path 2 is what makes a second network work (e.g. USB tethering): an
     * unbound socket sending to 255.255.255.255 is routed via the default
     * network only, while an interface's own broadcast address follows that
     * interface's route.
     */
    private fun broadcastDiscovery(msg: ByteArray) {
        val targets = LinkedHashSet<InetAddress>()
        try { targets.add(InetAddress.getByName("255.255.255.255")) } catch (e: Exception) {}
        try {
            for (nif in NetworkInterface.getNetworkInterfaces()) {
                if (!nif.isUp || nif.isLoopback) continue
                for (ia in nif.interfaceAddresses) {
                    ia.broadcast?.let { targets.add(it) }
                }
            }
        } catch (e: Exception) {}
        for (addr in targets) {
            try {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    socket.send(DatagramPacket(msg, msg.size, addr, 12345))
                }
            } catch (e: Exception) {}
        }
    }

    private fun updateLatencyMode(mode: LatencyMode) {
        _latencyModeFlow.value = mode
        val prefs = getSharedPreferences("AudioH_Prefs", Context.MODE_PRIVATE)
        
        if (mode == LatencyMode.CUSTOM_SETTING) {
            // Load and apply the saved advanced settings
            val br = prefs.getInt("adv_bitrate", 160000)
            val comp = prefs.getInt("adv_complexity", 8)
            val buf = prefs.getInt("adv_buffer_size", 4)
            val pcmT = prefs.getInt("adv_pcm_target", 2)
            val cup = prefs.getInt("adv_catchup", 1)
            val plc = prefs.getBoolean("plc_enabled", true)

            NativeBridge.setBufferSize(buf)
            NativeBridge.updateAdvancedSettings(pcmT, cup)
            NativeBridge.setPlcEnabled(plc)
            sendConfigToServer(AudioConfig(buf, br, comp))
            log("Custom Settings Applied")
        } else {
            // Standard Preset: Use defaults and enforce standard stability logic
            val config = latencyManager.getConfigForMode(mode)
            
            // Force Standard Logic: PCM Target = 2, Catch-up = +1, PLC = Enabled
            NativeBridge.setBufferSize(config.bufferSize)
            NativeBridge.updateAdvancedSettings(2, 1) 
            NativeBridge.setPlcEnabled(true)
            
            sendConfigToServer(config)
            log("Mode Updated: ${mode.name}")
        }
    }

    private fun sendConfigToServer(config: AudioConfig) {
        currentActiveConfig = config
        val target = serverAddress ?: return
        if (sessionKeys == null) return
        serviceScope.launch(Dispatchers.IO) {
            val prefix = "AS2P_CONFIG".toByteArray()
            val buffer = ByteBuffer.allocate(prefix.size + 5) // Prefix + Bitrate(4) + Complexity(1)
            buffer.put(prefix)
            buffer.order(ByteOrder.LITTLE_ENDIAN)
            buffer.putInt(config.bitrate)
            buffer.put(config.complexity.toByte())
            if (sendSecureControl(buffer.array(), target, null)) {
                log("Config Sent: ${config.bitrate}bps, Cmp:${config.complexity}")
            } else {
                log("Config Send Failed")
            }
        }
    }

    /**
     * Seals a control command with the client->server key. Passing a null
     * socket creates a short-lived one, like the previous plaintext path.
     */
    private fun sendSecureControl(
        plaintext: ByteArray,
        target: InetAddress,
        socket: DatagramSocket? = resendSocket
    ): Boolean {
        val keys = sessionKeys ?: return false
        val sealed = SecureSession.encryptControl(keys, plaintext) ?: return false
        return try {
            val packet = DatagramPacket(sealed, sealed.size, target, 12345)
            if (socket != null) {
                socket.send(packet)
            } else {
                DatagramSocket().use { it.send(packet) }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Marks the authenticated sender as connected and exposes its IP to the UI. */
    private fun adoptServer(address: InetAddress) {
        // Pin only after authenticated control/audio proves the sender holds
        // the ephemeral key behind the signed offer. Pinning on the first
        // unauthenticated offer would let any LAN host lock out the real PC.
        pendingIdentity?.let { identity ->
            // Every authenticated connection refreshes the compatible-device
            // history (last IP, last time, connection count). First use is
            // only saved once READY/audio proves the server owns the key.
            TrustStore.remember(this, identity, address.hostAddress)
        }
        pendingIdentity = null
        serverAddress = address
        resendTarget = address
        handshakeTarget = null
        handshakeStartedAt = 0L
        _serverAddressFlow.value = address.hostAddress
        _isSearchingFlow.value = false
        mediaSession?.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setState(PlaybackStateCompat.STATE_PLAYING, 0, 1.0f)
                .build()
        )
    }

    /** True when this PC is in the compatibility history or was approved now. */
    private fun isTrustedOrApproved(identity: ByteArray): Boolean {
        if (TrustStore.isTrusted(this@AudioService, identity)) return true
        val key = TrustStore.key(identity)
        return synchronized(trustLock) { sessionApprovedIdentities.contains(key) }
    }

    private fun isRejected(identity: ByteArray): Boolean {
        val key = TrustStore.key(identity)
        return synchronized(trustLock) { rejectedIdentities.contains(key) }
    }

    /**
     * Starts the encrypted handshake with a verified offer. Safe to call from
     * the receiver loop or from the UI thread after the user approves a new PC.
     */
    private fun beginHandshake(
        offer: SecureSession.Offer,
        address: InetAddress
    ): Boolean {
        synchronized(trustLock) {
            if (!isRunning || serverAddress != null || handshakeTarget != null) return false
            val activeConfig = currentActiveConfig ?: AudioConfig(4, 160000, 8)
            val handshake = SecureSession.createHandshake(
                offer,
                activeConfig.bitrate,
                activeConfig.complexity
            )
            if (handshake == null) {
                log("No se pudo iniciar el cifrado.")
                return false
            }
            // First use enters the history only once authenticated READY/audio
            // proves the server holds the ephemeral key behind this signed offer.
            pendingIdentity = handshake.identityPublic
            val connect = DatagramPacket(
                handshake.connectPacket,
                handshake.connectPacket.size,
                address,
                12345
            )
            return try {
                // The server binds replies to its listening port and the
                // receiver socket is parked in receive(), so send the CONNECT
                // from a short-lived socket. Any source port is accepted from
                // the already discovered phone IP.
                DatagramSocket().use { it.send(connect) }
                sessionKeys = handshake.keys
                handshakeTarget = address
                handshakeStartedAt = System.currentTimeMillis()
                _isSearchingFlow.value = true
                Log.i("AS2P_Diag", "[Conn] Secure handshake sent to $address")
                true
            } catch (e: Exception) {
                log("No se pudo enviar el saludo seguro: ${e.message}")
                false
            }
        }
    }

    /**
     * Holds a verified offer from a PC that is not in the history and asks the
     * user whether to trust it. Discovery stays active while the dialog is open.
     */
    private fun offerForUserConfirmation(offer: SecureSession.Offer, address: InetAddress) {
        synchronized(trustLock) {
            if (pendingTrustOffer != null) return
            pendingTrustOffer = offer
            pendingTrustAddress = address
            val fingerprint = TrustStore.fingerprint(offer.identityPublic) ?: "desconocida"
            _pendingTrustFlow.value = PendingTrustRequest(
                fingerprint = fingerprint,
                address = address.hostAddress ?: "red local",
                knownDevices = TrustStore.devices(this@AudioService).size
            )
        }
        log("Ordenador nuevo detectado; esperando confirmación del usuario")
    }

    /** Applies the user's answer to the unknown-PC dialog. */
    private fun handleTrustDecision(accept: Boolean) {
        val offer: SecureSession.Offer?
        val address: InetAddress?
        synchronized(trustLock) {
            offer = pendingTrustOffer
            address = pendingTrustAddress
            pendingTrustOffer = null
            pendingTrustAddress = null
            _pendingTrustFlow.value = null
            if (offer != null) {
                val key = TrustStore.key(offer.identityPublic)
                if (accept) {
                    sessionApprovedIdentities.add(key)
                    rejectedIdentities.remove(key)
                } else {
                    rejectedIdentities.add(key)
                }
            }
        }
        if (offer == null || address == null) return
        if (!accept) {
            log("Ordenador nuevo rechazado por el usuario")
            return
        }
        if (beginHandshake(offer, address)) {
            log("Conectando al ordenador autorizado ${address.hostAddress}")
        }
    }

    /**
     * Drops the server association.
     *
     * `resendTarget` must be cleared alongside `serverAddress`: the native
     * decode thread keeps requesting resends as long as it has a target, and a
     * stale one would spray requests at a server that is no longer streaming.
     */
    private fun clearServerConnection() {
        serverAddress = null
        resendTarget = null
        handshakeTarget = null
        handshakeStartedAt = 0L
        pendingIdentity = null
        sessionKeys = null
        lastReportedVolumePercent = -1
        smoothedLatencyMs = 0
        _serverAddressFlow.value = null
    }

    /**
     * Asks the server to resend the packet carrying [tick].
     *
     * Called from the native decode thread as soon as a later packet reveals a
     * missing tick ahead of playback, so this must not block. It reuses a
     * dedicated socket instead of the receiver, because the receiver is parked
     * in a blocking `receive()`.
     *
     * A small in-flight budget keeps a long burst of gaps from flooding the
     * server; the native side already caps each gap at 8 requests.
     */
    private fun requestResend(tick: Long) {
        val target = resendTarget ?: return
        val socket = resendSocket ?: return
        if (pendingResendTicks.get() >= MAX_INFLIGHT_RESENDS) return
        pendingResendTicks.incrementAndGet()
        try {
            val packet = ByteBuffer.allocate(RESEND_PREFIX.length + 8)
                .order(ByteOrder.LITTLE_ENDIAN)
                .put(RESEND_PREFIX.toByteArray())
                .putLong(tick)
                .array()
            if (sendSecureControl(packet, target, socket)) {
                Log.i("AS2P_Diag", "[Net] Resend requested for tick $tick")
            }
        } catch (e: Exception) {
            // Losing a resend request only costs one concealed frame.
            Log.w("AS2P_Diag", "[Net] Resend request failed: ${e.message}")
        } finally {
            pendingResendTicks.decrementAndGet()
        }
    }

    /**
     * Reports the client's own view of the link to the server.
     *
     * None of this is derivable from the server's send path: latency, loss and
     * underruns all happen on the receiving side. Without it there is no way to
     * tell whether the adaptive buffer is helping or just adding delay.
     */
    private fun sendStatsToServer() {
        val target = resendTarget ?: return
        val socket = resendSocket ?: return
        try {
            val depthFrames = NativeBridge.getBufferDepth()
            val maxFrames = NativeBridge.getMaxBufferedFrames()
            val lateX100 = NativeBridge.getLatePercentX100()
            val underflows = NativeBridge.getUnderflowCount()
            // The server labels the second field average latency, so send a
            // smoothed value instead of the instantaneous depth.
            val currentLatencyMs = depthFrames * 20
            smoothedLatencyMs = if (smoothedLatencyMs == 0) currentLatencyMs
                else (smoothedLatencyMs * 3 + currentLatencyMs) / 4

            val packet = ByteBuffer.allocate(STATS_PREFIX.length + 5 * 4)
                .order(ByteOrder.LITTLE_ENDIAN)
                .put(STATS_PREFIX.toByteArray())
                .putInt(maxFrames * 20)          // peak buffered latency ms
                .putInt(smoothedLatencyMs)       // smoothed average latency ms
                .putInt(lateX100)                // late packet percent x100
                .putInt(0)                       // packet loss percent x100 (not measured here)
                .putInt(underflows)
                .array()
            sendSecureControl(packet, target, socket)
        } catch (e: Exception) {
            // Stats are best-effort.
        }
    }

    /**
     * Current media volume as 0..100, independent of the device's step count.
     * Android often exposes only 15 steps, so mapping to percent keeps the
     * desktop slider smooth and consistent across phones.
     */
    private fun volumePercent(): Int {
        val min = audioManager.getStreamMinVolume(AudioManager.STREAM_MUSIC)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= min) return 0
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return (((current - min) * 100f) / (max - min)).roundToInt().coerceIn(0, 100)
    }

    /**
     * Applies the PC slider to the phone's real media stream, so it also moves
     * the volume the hardware buttons control. Errors (for example a policy
     * blocking volume changes) are logged without interrupting playback.
     */
    @Synchronized
    private fun applyRemoteVolume(percent: Int) {
        val targetPercent = percent.coerceIn(0, 100)
        try {
            val min = audioManager.getStreamMinVolume(AudioManager.STREAM_MUSIC)
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (max <= min) return
            val index = min + ((targetPercent / 100f) * (max - min)).roundToInt()
            audioManager.setStreamVolume(
                AudioManager.STREAM_MUSIC,
                index.coerceIn(min, max),
                0
            )
            lastReportedVolumePercent = -1
            reportVolumeState(force = true)
        } catch (e: Exception) {
            log("No se pudo cambiar el volumen del teléfono: ${e.message}")
            // Re-sync the desktop slider on the next stats tick if the system
            // rejected the change (for example an OEM volume policy).
            lastReportedVolumePercent = -1
        }
    }

    /** Sends the current media volume to the PC when it differs from the last report. */
    @Synchronized
    private fun reportVolumeState(force: Boolean = false) {
        val target = resendTarget ?: return
        if (sessionKeys == null) return
        val percent = volumePercent()
        if (!force && percent == lastReportedVolumePercent) return
        lastReportedVolumePercent = percent
        try {
            val packet = ByteBuffer.allocate(VOLSTATE_PREFIX.length + 1)
                .put(VOLSTATE_PREFIX.toByteArray())
                .put(percent.toByte())
                .array()
            if (!sendSecureControl(packet, target)) {
                lastReportedVolumePercent = -1
            }
        } catch (_: Exception) {
            // Best effort; the next poll retries.
            lastReportedVolumePercent = -1
        }
    }

    private fun acquirePowerLocks() {
        if (wakeLock == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AS2P::StreamWakeLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        if (multicastLock == null) {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            // Discovery relies on broadcast/multicast reception, which the Wi-Fi
            // stack filters out once the device dozes unless this lock is held.
            multicastLock = wm.createMulticastLock("AS2P::MulticastLock").apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releasePowerLocks() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        multicastLock?.let { if (it.isHeld) it.release() }
        multicastLock = null
    }

    private fun requestAudioFocus(): Boolean {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setOnAudioFocusChangeListener { change ->
                // The phone is the speaker: another app briefly or permanently
                // taking focus (video, game, notification beep) must not kill
                // the PC stream, so this only observes. Audio mixes instead.
                Log.i("AS2P_Service", "Audio focus change ($change); stream continues")
            }
            .build()
        audioFocusRequest = request
        return am.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonAudioFocus() {
        audioFocusRequest?.let {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.abandonAudioFocusRequest(it)
        }
        audioFocusRequest = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "AudioH", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Reproductor de audio del PC en el teléfono"
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun sendGoodbyeToServer() {
        val target = serverAddress ?: return
        val keys = sessionKeys ?: return
        // Use a raw Thread to ensure it outlives the Service context
        Thread {
            try {
                val sealed = SecureSession.encryptControl(keys, "AS2P_GOODBYE".toByteArray())
                if (sealed != null) {
                    DatagramSocket().use { socket ->
                        socket.send(DatagramPacket(sealed, sealed.size, target, 12345))
                    }
                }
                Log.i("AS2P_Service", "Goodbye Sent to Server (Thread)")
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }.start()
    }

    override fun onDestroy() {
        isRunning = false
        if (serviceInstance === this) serviceInstance = null
        // stopSelf() only schedules the teardown: without this the coroutines
        // launched by this instance keep running after onDestroy returns, and the
        // receiver loop can still be parked in receive() holding UDP 12345 when
        // the next instance tries to bind it (EADDRINUSE).
        serviceScope.cancel()
        sendGoodbyeToServer()
        // Stop and join the native decode thread before dropping the JNI
        // callback reference it invokes from that thread.
        NativeBridge.stopNative()
        NativeBridge.setResendCallback(null)
        udpSocket?.close()
        resendSocket?.close()
        resendSocket = null
        resendTarget = null
        synchronized(trustLock) {
            pendingTrustOffer = null
            pendingTrustAddress = null
            _pendingTrustFlow.value = null
        }
        releasePowerLocks()
        abandonAudioFocus()
        _serviceState.value = false
        _isSearchingFlow.value = false
        _latencyFlow.value = 0.0f
        _latencyHistoryFlow.value = emptyList()
        _linkStatsFlow.value = LinkStats()
        _serverAddressFlow.value = null
        mediaSession?.release()
        
        try { unregisterReceiver(bluetoothReceiver) } catch (e: Exception) {}
        try { audioManager.unregisterAudioDeviceCallback(audioDeviceCallback) } catch (e: Exception) {}
        super.onDestroy()
    }
        override fun onBind(intent: Intent?) = null
    
        override fun onTaskRemoved(rootIntent: Intent?) {
            log("Task Removed. Stopping Service...")
            stopSelf()
            super.onTaskRemoved(rootIntent)
        }
    }
    