package com.bookphone.app.data.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import com.bookphone.app.BookPhoneApplication
import com.bookphone.app.MainActivity
import com.bookphone.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Foreground MediaPlayback service enabling uninterrupted screen-off Immersion Audiobook playback:
 *  - Holds a PARTIAL_WAKE_LOCK strictly while audio is playing (released immediately on pause/stop)
 *    so Android Doze cannot throttle Kokoro-82M ONNX neural synthesis while the screen is locked.
 *  - Publishes a MediaSessionCompat + MediaStyle notification with book cover artwork, chapter/speaker
 *    subtitle, and lock-screen / Bluetooth headset Play-Pause, Previous, Next, and Stop controls.
 *  - Listens for ACTION_AUDIO_BECOMING_NOISY to pause immediately when headphones disconnect.
 */
class ImmersionAudioService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var notificationManager: NotificationManager
    private lateinit var mediaSession: MediaSessionCompat
    private var wakeLock: PowerManager.WakeLock? = null
    private var noisyReceiverRegistered = false
    private var isInForeground = false

    private var cachedCoverKey: String? = null
    private var cachedCoverBitmap: Bitmap? = null

    private val audioController: ImmersionAudioController
        get() = (application as BookPhoneApplication).immersionAudioController

    private data class NotificationSignature(
        val isActive: Boolean,
        val isPlaying: Boolean,
        val isSynthesizing: Boolean,
        val bookTitle: String,
        val bookAuthor: String,
        val chapterTitle: String,
        val activeEngineLabel: String,
        val isDialogueTurn: Boolean,
        val activeSpeakerName: String,
        val coverPath: String?
    )

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                audioController.pauseFromSystemEvent("Headphones disconnected")
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createNotificationChannel()

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
            setReferenceCounted(false)
        }

        mediaSession = MediaSessionCompat(this, "BookPhoneImmersionAudio").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    audioController.resumeFromExternal()
                }

                override fun onPause() {
                    audioController.pauseFromSystemEvent("MediaSession pause")
                }

                override fun onSkipToNext() {
                    audioController.nextSentence()
                }

                override fun onSkipToPrevious() {
                    audioController.prevSentence()
                }

                override fun onStop() {
                    audioController.stop()
                }
            })
            isActive = true
        }

        val noisyFilter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        ContextCompat.registerReceiver(
            this,
            becomingNoisyReceiver,
            noisyFilter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        noisyReceiverRegistered = true

        // Observe only notification-relevant state transitions (ignores 30 ms karaoke word ticks!)
        serviceScope.launch {
            audioController.state
                .map { st ->
                    NotificationSignature(
                        isActive = st.isActive,
                        isPlaying = st.isPlaying,
                        isSynthesizing = st.isSynthesizing,
                        bookTitle = st.bookTitle,
                        bookAuthor = st.bookAuthor,
                        chapterTitle = st.chapterTitle,
                        activeEngineLabel = st.activeEngineLabel,
                        isDialogueTurn = st.isDialogueTurn,
                        activeSpeakerName = st.activeSpeakerName,
                        coverPath = st.coverPath
                    )
                }
                .distinctUntilChanged()
                .collectLatest { sig ->
                    applyPlaybackSignature(sig)
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> audioController.togglePlayPause()
            ACTION_NEXT -> audioController.nextSentence()
            ACTION_PREV -> audioController.prevSentence()
            ACTION_STOP -> {
                audioController.stop()
                stopServiceCleanly()
                return START_NOT_STICKY
            }
        }

        val current = audioController.state.value
        val sig = toSignature(current)
        val initialArt = cachedCoverBitmap ?: buildEditorialCoverBitmap(current.bookTitle)
        val notification = buildNotification(sig, initialArt)
        promoteForegroundSafe(notification)

        if (!current.isActive) {
            stopServiceCleanly()
        } else {
            syncWakeLock(current.isPlaying)
            updateMediaSession(sig, initialArt)
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        releaseWakeLock()
        if (noisyReceiverRegistered) {
            runCatching { unregisterReceiver(becomingNoisyReceiver) }
            noisyReceiverRegistered = false
        }
        runCatching {
            mediaSession.isActive = false
            mediaSession.release()
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private suspend fun applyPlaybackSignature(sig: NotificationSignature) {
        if (!sig.isActive) {
            stopServiceCleanly()
            return
        }

        syncWakeLock(sig.isPlaying)

        val coverBmp = loadCoverOrFallback(sig.coverPath, sig.bookTitle)
        updateMediaSession(sig, coverBmp)
        val notification = buildNotification(sig, coverBmp)

        if (sig.isPlaying) {
            promoteForegroundSafe(notification)
        } else {
            // Keep media notification visible & MediaSession ready to resume, but drop active FGS hold
            if (isInForeground) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
                isInForeground = false
            }
            runCatching { notificationManager.notify(NOTIFICATION_ID, notification) }
        }
    }

    private fun promoteForegroundSafe(notification: Notification) {
        runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                } else {
                    0
                }
            )
            isInForeground = true
        }.onFailure { err ->
            android.util.Log.w("BookPhoneKokoro", "startForeground fallback notify: ${err.message}")
            runCatching { notificationManager.notify(NOTIFICATION_ID, notification) }
        }
    }

    private fun stopServiceCleanly() {
        releaseWakeLock()
        runCatching { mediaSession.isActive = false }
        if (isInForeground) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            isInForeground = false
        }
        runCatching { notificationManager.cancel(NOTIFICATION_ID) }
        stopSelf()
    }

    private fun syncWakeLock(playing: Boolean) {
        val wl = wakeLock ?: return
        if (playing) {
            if (!wl.isHeld) {
                runCatching { wl.acquire(WAKE_LOCK_TIMEOUT_MS) }
            }
        } else {
            releaseWakeLock()
        }
    }

    private fun releaseWakeLock() {
        val wl = wakeLock ?: return
        if (wl.isHeld) {
            runCatching { wl.release() }
        }
    }

    private fun toSignature(st: AudioPlaybackState): NotificationSignature {
        return NotificationSignature(
            isActive = st.isActive,
            isPlaying = st.isPlaying,
            isSynthesizing = st.isSynthesizing,
            bookTitle = st.bookTitle,
            bookAuthor = st.bookAuthor,
            chapterTitle = st.chapterTitle,
            activeEngineLabel = st.activeEngineLabel,
            isDialogueTurn = st.isDialogueTurn,
            activeSpeakerName = st.activeSpeakerName,
            coverPath = st.coverPath
        )
    }

    private suspend fun loadCoverOrFallback(coverPath: String?, bookTitle: String): Bitmap {
        val cacheKey = "${coverPath.orEmpty()}|${bookTitle}"
        if (cacheKey == cachedCoverKey && cachedCoverBitmap != null) {
            return cachedCoverBitmap!!
        }
        val decoded = if (!coverPath.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(coverPath)
                    if (!file.exists()) return@runCatching null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, bounds)
                    val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
                    var sample = 1
                    while (maxDim / (sample * 2) >= 256) {
                        sample *= 2
                    }
                    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                    BitmapFactory.decodeFile(file.absolutePath, opts)
                }.getOrNull()
            }
        } else {
            null
        }
        val resolved = decoded ?: buildEditorialCoverBitmap(bookTitle)
        cachedCoverKey = cacheKey
        cachedCoverBitmap = resolved
        return resolved
    }

    /**
     * Generates a rich editorial artwork bitmap for books without an embedded cover image so
     * Android 13-16 SystemUI MediaStyle always derives a high-contrast dark scrim with crisp white text.
     */
    private fun buildEditorialCoverBitmap(bookTitle: String): Bitmap {
        val size = 256
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                intArrayOf(0xFF2B211C.toInt(), 0xFF4E3427.toInt(), 0xFF8C4E32.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bgPaint)

        // Subtle editorial inner border frame
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0x55F3D7C4
            strokeWidth = 3f
        }
        canvas.drawRect(18f, 18f, size - 18f, size - 18f, framePaint)

        // Centered serif monogram from book title
        val monogram = bookTitle.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "B"
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF7ECE3.toInt()
            textSize = 112f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val fm = textPaint.fontMetrics
        val baseline = (size / 2f) - (fm.ascent + fm.descent) / 2f
        canvas.drawText(monogram, size / 2f, baseline, textPaint)
        return bmp
    }

    private fun formatSubtitle(sig: NotificationSignature): String {
        val ch = sig.chapterTitle.ifBlank { "Reading aloud" }
        return when {
            sig.isDialogueTurn && sig.activeSpeakerName.isNotBlank() -> "$ch · ${sig.activeSpeakerName}"
            sig.bookAuthor.isNotBlank() -> "${sig.bookAuthor} · $ch"
            else -> ch
        }
    }

    private fun updateMediaSession(sig: NotificationSignature, coverBitmap: Bitmap?) {
        val playbackStateCode = when {
            !sig.isActive -> PlaybackStateCompat.STATE_STOPPED
            sig.isPlaying && sig.isSynthesizing -> PlaybackStateCompat.STATE_BUFFERING
            sig.isPlaying -> PlaybackStateCompat.STATE_PLAYING
            else -> PlaybackStateCompat.STATE_PAUSED
        }
        val actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_STOP

        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(playbackStateCode, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, if (sig.isPlaying) 1.0f else 0.0f)
                .build()
        )

        val metaBuilder = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, sig.bookTitle.ifBlank { "BookPhone Audio" })
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, formatSubtitle(sig))
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, sig.activeEngineLabel)
            .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, sig.activeEngineLabel)
        if (coverBitmap != null) {
            metaBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, coverBitmap)
            metaBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON, coverBitmap)
        }
        mediaSession.setMetadata(metaBuilder.build())
        mediaSession.isActive = sig.isActive
    }

    private fun buildNotification(sig: NotificationSignature, coverBitmap: Bitmap?): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            100,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevAction = NotificationCompat.Action(
            R.drawable.ic_notif_prev,
            "Previous",
            actionPendingIntent(ACTION_PREV, 101, foreground = true)
        )
        val toggleAction = if (sig.isPlaying) {
            NotificationCompat.Action(
                R.drawable.ic_notif_pause,
                "Pause",
                actionPendingIntent(ACTION_TOGGLE, 102, foreground = true)
            )
        } else {
            NotificationCompat.Action(
                R.drawable.ic_notif_play,
                "Play",
                actionPendingIntent(ACTION_TOGGLE, 102, foreground = true)
            )
        }
        val nextAction = NotificationCompat.Action(
            R.drawable.ic_notif_next,
            "Next",
            actionPendingIntent(ACTION_NEXT, 103, foreground = true)
        )
        val stopAction = NotificationCompat.Action(
            R.drawable.ic_notif_close,
            "Stop",
            actionPendingIntent(ACTION_STOP, 104, foreground = false)
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_headphones)
            .setColor(0xFFC47A53.toInt())
            .setColorized(true)
            .setContentTitle(sig.bookTitle.ifBlank { "BookPhone Audio" })
            .setContentText(formatSubtitle(sig))
            .setSubText(sig.activeEngineLabel)
            .setContentIntent(contentPendingIntent)
            .setDeleteIntent(actionPendingIntent(ACTION_STOP, 105, foreground = false))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(sig.isPlaying)
            .addAction(prevAction)
            .addAction(toggleAction)
            .addAction(nextAction)
            .addAction(stopAction)
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )

        if (coverBitmap != null) {
            builder.setLargeIcon(coverBitmap)
        }
        return builder.build()
    }

    private fun actionPendingIntent(action: String, requestCode: Int, foreground: Boolean): PendingIntent {
        val intent = Intent(this, ImmersionAudioService::class.java).apply {
            this.action = action
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (foreground) {
            PendingIntent.getForegroundService(this, requestCode, intent, flags)
        } else {
            PendingIntent.getService(this, requestCode, intent, flags)
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Audiobook Playback",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Lock-screen and background playback controls for Kokoro-82M narration"
            setShowBadge(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        notificationManager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "bookphone_immersion_audio"
        const val NOTIFICATION_ID = 4201
        private const val WAKE_LOCK_TAG = "BookPhone:ImmersionAudio"
        private const val WAKE_LOCK_TIMEOUT_MS = 4L * 60L * 60L * 1000L // 4-hour safety cap

        const val ACTION_SYNC = "com.bookphone.app.audio.SYNC"
        const val ACTION_TOGGLE = "com.bookphone.app.audio.TOGGLE"
        const val ACTION_NEXT = "com.bookphone.app.audio.NEXT"
        const val ACTION_PREV = "com.bookphone.app.audio.PREV"
        const val ACTION_STOP = "com.bookphone.app.audio.STOP"

        fun start(context: Context) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, ImmersionAudioService::class.java).apply {
                action = ACTION_SYNC
            }
            runCatching {
                ContextCompat.startForegroundService(appCtx, intent)
            }.onFailure { err ->
                android.util.Log.w("BookPhoneKokoro", "Could not start ImmersionAudioService: ${err.message}")
            }
        }
    }
}
