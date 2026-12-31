package com.vivlume.media

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.audiofx.Equalizer
import android.os.Handler
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * سرویس پخش موسیقی در پس‌زمینه (۱٫۱۰٫۰): MediaSessionService مدیا۳
 * با اعلان و کنترل قفل صفحه/هدست. پخش بدون فاصله (gapless) از صف
 * ExoPlayer می‌آید.
 */
class MusicService : MediaSessionService() {
    private var session: MediaSession? = null
    private var player: ExoPlayer? = null
    private var equalizer: Equalizer? = null
    private var eqSessionId: Int = 0

    /** اکولایزر روی نشست صوتی خود پلیر سرویس (۱٫۱۰٫۳) */
    private fun ensureEqualizer(): Equalizer? {
        val sid = player?.audioSessionId ?: 0
        if (sid == 0) {
            AppLog.w("Music", "اکولایزر: نشست صوتی هنوز ساخته نشده")
            return null
        }
        if (equalizer != null && eqSessionId == sid) return equalizer
        try { equalizer?.release() } catch (e: Exception) { }
        equalizer = try {
            Equalizer(0, sid).apply { enabled = true }.also {
                eqSessionId = sid
                AppLog.i("Music", "اکولایزر وصل شد (نشست $sid، ${it.numberOfBands} باند)")
            }
        } catch (e: Exception) {
            AppLog.w("Music", "اکولایزر در دسترس نیست: ${e.message}")
            null
        }
        return equalizer
    }

    private fun eqExtras(): Bundle? {
        val eq = ensureEqualizer() ?: return null
        return try {
            val bands = eq.numberOfBands.toInt()
            Bundle().apply {
                putInt("bands", bands)
                putInt("rangeMin", eq.bandLevelRange[0].toInt())
                putInt("rangeMax", eq.bandLevelRange[1].toInt())
                putIntArray("levels", IntArray(bands) { eq.getBandLevel(it.toShort()).toInt() })
                putIntArray("freqs", IntArray(bands) { eq.getCenterFreq(it.toShort()) / 1000 })
                putStringArray("presets", Array(eq.numberOfPresets.toInt()) {
                    try { eq.getPresetName(it.toShort()) } catch (e: Exception) { "Preset $it" }
                })
            }
        } catch (e: Exception) {
            AppLog.w("Music", "خواندن اکولایزر ناموفق: ${e.message}")
            null
        }
    }

    companion object {
        @Volatile var audioSessionId: Int = 0
        const val CMD_EQ_GET = "com.vivlume.media.EQ_GET"
        const val CMD_EQ_SET = "com.vivlume.media.EQ_SET"
        const val CMD_EQ_PRESET = "com.vivlume.media.EQ_PRESET"
    }

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        val exo = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        // شمارش پخش چارت محلی (0.0.28) در خود سرویس انجام می‌شود تا
        // پخش از اعلان/هدست/صفحهٔ اصلی هم شمرده شود؛ مکث و ادامه
        // دوباره نمی‌شمارد (PlayCountTracker)
        val playStore = MusicStore(this)
        val playTracker = PlayCountTracker()
        fun countPlay(songId: Long?) {
            if (songId != null) {
                playStore.recordPlay(songId)
                AppLog.i("Music", "شمارش پخش آهنگ $songId: ${playStore.playCount(songId)}")
            }
        }
        exo.addListener(object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                AppLog.w("Music", "خطای سرویس موسیقی: ${error.errorCodeName} ${error.message}")
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                countPlay(playTracker.onTransition(
                    mediaItem?.mediaId?.toLongOrNull(),
                    exo.currentMediaItemIndex, exo.playWhenReady))
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) countPlay(playTracker.onPlayStarted(
                    exo.currentMediaItem?.mediaId?.toLongOrNull(),
                    exo.currentMediaItemIndex))
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) playTracker.onEnded()
            }
        })
        player = exo
        audioSessionId = exo.audioSessionId
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MusicActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, exo)
            .setSessionActivity(openIntent)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo
                ): MediaSession.ConnectionResult =
                    MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(
                            MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                                .buildUpon()
                                .add(SessionCommand(CMD_EQ_GET, Bundle.EMPTY))
                                .add(SessionCommand(CMD_EQ_SET, Bundle.EMPTY))
                                .add(SessionCommand(CMD_EQ_PRESET, Bundle.EMPTY))
                                .build())
                        .build()

                override fun onCustomCommand(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand,
                    args: Bundle
                ): ListenableFuture<SessionResult> {
                    val result = when (customCommand.customAction) {
                        CMD_EQ_GET -> eqExtras()?.let {
                            SessionResult(SessionResult.RESULT_SUCCESS, it)
                        } ?: SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED)
                        CMD_EQ_SET -> try {
                            ensureEqualizer()?.setBandLevel(
                                args.getInt("band").toShort(),
                                args.getInt("level").toShort())
                            SessionResult(SessionResult.RESULT_SUCCESS)
                        } catch (e: Exception) {
                            SessionResult(SessionResult.RESULT_ERROR_UNKNOWN)
                        }
                        CMD_EQ_PRESET -> try {
                            ensureEqualizer()?.usePreset(args.getInt("preset").toShort())
                            SessionResult(SessionResult.RESULT_SUCCESS)
                        } catch (e: Exception) {
                            SessionResult(SessionResult.RESULT_ERROR_UNKNOWN)
                        }
                        else -> SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED)
                    }
                    return Futures.immediateFuture(result)
                }
            })
            .build()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build())
        AppLog.i("Music", "سرویس موسیقی ساخته شد")
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        try { equalizer?.release() } catch (e: Exception) { }
        equalizer = null
        session?.run { player.release(); release() }
        session = null; player = null; audioSessionId = 0
        MusicEq.release()
        super.onDestroy()
    }
}

/** اکولایزر سیستم روی نشست صوتی پخش موسیقی */
object MusicEq {
    private var eq: Equalizer? = null
    fun obtain(): Equalizer? {
        val sid = MusicService.audioSessionId
        if (sid == 0) return null
        if (eq == null) {
            eq = try { Equalizer(0, sid).apply { enabled = true } }
                catch (e: Exception) {
                    AppLog.w("Music", "اکولایزر در دسترس نیست: ${e.message}"); null
                }
        }
        return eq
    }
    fun release() {
        try { eq?.release() } catch (e: Exception) { }
        eq = null
    }
}

/**
 * کنترل‌کنندهٔ مشترک موسیقی برای صفحهٔ اصلی (مینی‌پلیر) و صفحهٔ موسیقی.
 * صف و آهنگ جاری از MediaController خوانده می‌شود تا با اعلان/هدست
 * همیشه هم‌گام بماند.
 */
object MusicPlayer {
    private var controller: MediaController? = null
    private var connecting = false
    /** درخواست‌های منتظر اتصال (۱٫۱۰٫۱: قبلاً اگر اتصال در جریان بود،
     *  درخواست پخش بی‌صدا گم می‌شد و آهنگ پخش نمی‌شد) */
    private val pendingReady = mutableListOf<() -> Unit>()
    private val listeners = mutableSetOf<() -> Unit>()
    /** آهنگ‌های شناخته‌شده برای نگاشت شناسهٔ صف به اطلاعات کامل */
    val registry = mutableMapOf<Long, Song>()
    private val handler = Handler(Looper.getMainLooper())
    var sleepTimerEndMs: Long = 0
        private set
    private var sleepRunnable: Runnable? = null

    val isConnected: Boolean get() = controller != null
    val player: Player? get() = controller

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    private fun notifyListeners() { listeners.toList().forEach { it() } }

    fun connect(ctx: Context, onReady: (() -> Unit)? = null) {
        if (controller != null) { onReady?.invoke(); return }
        if (onReady != null) pendingReady.add(onReady)
        if (connecting) {
            AppLog.i("Music", "درخواست موسیقی در صف اتصال ماند")
            return
        }
        connecting = true
        val token = SessionToken(ctx.applicationContext,
            ComponentName(ctx.applicationContext, MusicService::class.java))
        val future = MediaController.Builder(ctx.applicationContext, token).buildAsync()
        future.addListener({
            connecting = false
            try {
                controller = future.get()
                controller?.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) =
                        notifyListeners()
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        AppLog.w("Music", "خطای پخش موسیقی: ${error.errorCodeName} ${error.message}")
                    }
                    override fun onPlaybackStateChanged(state: Int) {
                        AppLog.i("Music", "وضعیت پخش موسیقی: " + when (state) {
                            Player.STATE_BUFFERING -> "در حال بارگذاری"
                            Player.STATE_READY -> "آماده"
                            Player.STATE_ENDED -> "تمام شد"
                            else -> "بیکار"
                        })
                    }
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        AppLog.i("Music", if (isPlaying) "پخش موسیقی شروع شد"
                            else "پخش موسیقی متوقف/مکث شد")
                    }
                })
                AppLog.i("Music", "کنترل‌کنندهٔ موسیقی وصل شد")
                val waiting = pendingReady.toList(); pendingReady.clear()
                waiting.forEach { it() }
                notifyListeners()
            } catch (e: Exception) {
                pendingReady.clear()
                AppLog.w("Music", "اتصال کنترل‌کنندهٔ موسیقی ناموفق: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(ctx.applicationContext))
    }

    private fun itemOf(song: Song): MediaItem = MediaItem.Builder()
        .setMediaId(song.id.toString())
        .setUri(song.uri)
        .setMediaMetadata(MediaMetadata.Builder()
            .setTitle(song.title)
            .setArtist(song.artist)
            .setAlbumTitle(song.album)
            .setArtworkUri(song.artUri)
            .build())
        .build()

    fun register(songs: List<Song>) { for (s in songs) registry[s.id] = s }

    /** پخش صف تازه از آهنگ [index]؛ ادامه از [startPosMs] اگر داده شود */
    fun playQueue(ctx: Context, songs: List<Song>, index: Int, startPosMs: Long = 0) {
        if (songs.isEmpty()) {
            AppLog.w("Music", "درخواست پخش با صف خالی")
            return
        }
        AppLog.i("Music", "درخواست پخش: «${songs[index.coerceIn(0, songs.lastIndex)].title}»" +
            " (صف ${songs.size} آهنگ، وصل=${controller != null})")
        register(songs)
        connect(ctx) {
            val c = controller ?: return@connect
            val prefs = Prefs(ctx)
            c.setMediaItems(songs.map { itemOf(it) }, index.coerceIn(0, songs.lastIndex), startPosMs)
            c.shuffleModeEnabled = prefs.musicShuffle
            c.repeatMode = when (prefs.musicRepeat) {
                1 -> Player.REPEAT_MODE_ALL
                2 -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            c.setPlaybackSpeed(prefs.musicSpeed)
            c.volume = 1f
            c.prepare()
            c.play()
            val audio = ctx.getSystemService(Context.AUDIO_SERVICE)
                as android.media.AudioManager
            AppLog.i("Music", "صدای دستگاه: " +
                "${audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)}/" +
                "${audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)}" +
                "، playWhenReady=${c.playWhenReady}")
            AppLog.i("Music", "پخش صف موسیقی: ${songs.size} آهنگ از شمارهٔ ${index + 1}")
        }
    }

    fun playNext(ctx: Context, song: Song) {
        register(listOf(song))
        connect(ctx) {
            val c = controller ?: return@connect
            if (c.mediaItemCount == 0) { playQueue(ctx, listOf(song), 0); return@connect }
            c.addMediaItem((c.currentMediaItemIndex + 1).coerceAtMost(c.mediaItemCount), itemOf(song))
        }
    }

    fun addToQueue(ctx: Context, song: Song) {
        register(listOf(song))
        connect(ctx) {
            val c = controller ?: return@connect
            if (c.mediaItemCount == 0) { playQueue(ctx, listOf(song), 0); return@connect }
            c.addMediaItem(itemOf(song))
        }
    }

    fun togglePlayPause() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    fun currentSong(): Song? {
        val c = controller ?: return null
        val id = c.currentMediaItem?.mediaId?.toLongOrNull() ?: return null
        return registry[id]
    }

    fun queueSongs(): List<Song> {
        val c = controller ?: return emptyList()
        val out = mutableListOf<Song>()
        for (i in 0 until c.mediaItemCount) {
            val id = c.getMediaItemAt(i).mediaId.toLongOrNull() ?: continue
            registry[id]?.let { out.add(it) }
        }
        return out
    }

    fun setSleepTimer(minutes: Int) {
        sleepRunnable?.let { handler.removeCallbacks(it) }
        sleepRunnable = null
        if (minutes <= 0) { sleepTimerEndMs = 0; notifyListeners(); return }
        sleepTimerEndMs = System.currentTimeMillis() + minutes * 60_000L
        val r = Runnable {
            controller?.pause()
            sleepTimerEndMs = 0
            AppLog.i("Music", "تایمر خواب موسیقی تمام شد؛ پخش متوقف شد")
            notifyListeners()
        }
        sleepRunnable = r
        handler.postDelayed(r, minutes * 60_000L)
        notifyListeners()
    }

    /** خواندن وضعیت اکولایزر از سرویس (۱٫۱۰٫۳) */
    fun eqGet(ctx: Context, onResult: (Bundle?) -> Unit) {
        connect(ctx) {
            val c = controller
            if (c == null) { onResult(null); return@connect }
            val future = c.sendCustomCommand(
                SessionCommand(MusicService.CMD_EQ_GET, Bundle.EMPTY), Bundle.EMPTY)
            future.addListener({
                val extras = try {
                    val r = future.get()
                    if (r.resultCode == SessionResult.RESULT_SUCCESS) r.extras else null
                } catch (e: Exception) {
                    AppLog.w("Music", "درخواست اکولایزر ناموفق: ${e.message}")
                    null
                }
                onResult(extras)
            }, ContextCompat.getMainExecutor(ctx.applicationContext))
        }
    }

    fun eqSetLevel(band: Int, level: Int) {
        controller?.sendCustomCommand(
            SessionCommand(MusicService.CMD_EQ_SET, Bundle.EMPTY),
            Bundle().apply { putInt("band", band); putInt("level", level) })
    }

    fun eqUsePreset(preset: Int) {
        controller?.sendCustomCommand(
            SessionCommand(MusicService.CMD_EQ_PRESET, Bundle.EMPTY),
            Bundle().apply { putInt("preset", preset) })
    }

    /** توقف کامل و خالی‌کردن صف (خاموش‌کردن قابلیت/حذف داده) */
    fun stopAndClear() {
        setSleepTimer(0)
        controller?.run { stop(); clearMediaItems() }
        notifyListeners()
    }
}
