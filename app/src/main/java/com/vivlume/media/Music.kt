package com.vivlume.media

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * موزیک‌پلیر آزمایشی (۱٫۱۰٫۰): مدل داده، کتابخانهٔ MediaStore،
 * پلی‌لیست/علاقه‌مندی (JSON در حافظهٔ خصوصی برنامه) و متن ترانهٔ LRC.
 * خاموش‌کردن قابلیت هیچ داده‌ای را پاک نمی‌کند؛ حذف داده جدا است.
 */
data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val path: String
) {
    val uri: Uri get() = ContentUris.withAppendedId(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    val artUri: Uri? get() = if (albumId > 0) ContentUris.withAppendedId(
        Uri.parse("content://media/external/audio/albumart"), albumId) else null
    val folder: String get() = path.substringBeforeLast('/', "")
        .substringAfterLast('/').ifBlank { "حافظهٔ داخلی" }
}

data class Playlist(val id: Long, var name: String, val songIds: MutableList<Long>)

object MusicSort {
    const val TITLE = 0
    const val ARTIST = 1
    const val ALBUM = 2
    const val DATE_DESC = 3
    const val DURATION = 4
    fun sort(songs: List<Song>, mode: Int): List<Song> = when (mode) {
        ARTIST -> songs.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
        ALBUM -> songs.sortedWith(compareBy({ it.album.lowercase() }, { it.title.lowercase() }))
        DATE_DESC -> songs.sortedByDescending { it.dateAddedSec }
        DURATION -> songs.sortedByDescending { it.durationMs }
        else -> songs.sortedBy { it.title.lowercase() }
    }
}

object MusicLibrary {
    fun permission(): String =
        if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO
        else android.Manifest.permission.READ_EXTERNAL_STORAGE

    fun query(ctx: Context): List<Song> {
        val cols = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATA
        )
        val out = mutableListOf<Song>()
        try {
            ctx.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols,
                "${MediaStore.Audio.Media.IS_MUSIC} != 0", null,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val dur = c.getLong(5)
                    if (dur < 1000) continue
                    out.add(Song(
                        id = c.getLong(0),
                        title = c.getString(1)?.takeIf { it.isNotBlank() } ?: "بدون عنوان",
                        artist = c.getString(2)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                            ?: "هنرمند ناشناس",
                        album = c.getString(3)?.takeIf { it.isNotBlank() } ?: "آلبوم ناشناس",
                        albumId = c.getLong(4), durationMs = dur,
                        sizeBytes = c.getLong(6), dateAddedSec = c.getLong(7),
                        path = c.getString(8) ?: ""
                    ))
                }
            }
        } catch (e: Exception) {
            AppLog.w("Music", "خواندن کتابخانهٔ موسیقی ناموفق: ${e.message}")
        }
        return out
    }
}

/** نام فایل‌های کاور کنار آهنگ (وقتی کاور داخل خود فایل نیست) */
object CoverFiles {
    val names = listOf(
        "cover.jpg", "cover.jpeg", "cover.png", "cover.webp",
        "folder.jpg", "folder.jpeg", "folder.png", "folder.webp",
        "albumart.jpg", "album.jpg", "front.jpg", "artwork.jpg"
    )
    /** مسیرهای کاور کنار فایل آهنگ + فایل هم‌نام آهنگ با پسوند عکس */
    fun candidates(songPath: String): List<String> {
        if (songPath.isBlank()) return emptyList()
        val dir = songPath.substringBeforeLast('/', "")
        if (dir.isBlank()) return emptyList()
        val base = songPath.substringAfterLast('/').substringBeforeLast('.')
        val out = mutableListOf<String>()
        for (ext in listOf("jpg", "jpeg", "png", "webp")) out.add("$dir/$base.$ext")
        for (n in names) out.add("$dir/$n")
        return out
    }
}

/**
 * کش کاور آهنگ (حافظه‌ای، کلید آهنگ+اندازه).
 *
 * ۱٫۱۰٫۵: قبلاً کاور فقط از آدرس قدیمی `albumart` خوانده می‌شد که در
 * اندروید ۱۰ به بالا (از جمله MIUI اندروید ۱۲) برای بیشتر آهنگ‌ها خالی
 * برمی‌گردد و هیچ کاوری دیده نمی‌شد. حالا چند مسیر به ترتیب امتحان می‌شود:
 * ۱) بندانگشتی خود آهنگ در MediaStore (کاور جاسازی‌شده، اندروید ۱۰+)
 * ۲) آدرس albumart آلبوم (بندانگشتی و جریان مستقیم)
 * ۳) عکس جاسازی‌شده داخل خود فایل با MediaMetadataRetriever
 *    (هم از روی آدرس MediaStore و هم از روی مسیر فایل)
 * ۴) فایل عکس کنار آهنگ (هم‌نام آهنگ یا cover/folder و مانند آن)
 * نتیجهٔ منفی هم نگه داشته می‌شود تا اسکرول فهرست برای آهنگ بی‌کاور
 * هر بار فایل را از اول نخواند.
 */
object CoverCache {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val misses = mutableSetOf<String>()

    fun get(ctx: Context, song: Song, sizePx: Int): Bitmap? {
        val target = sizePx.coerceIn(48, 1024)
        val key = "${song.id}|$target"
        cache.get(key)?.let { return it }
        synchronized(misses) { if (key in misses) return null }
        val bmp = load(ctx, song, target)
        if (bmp != null) cache.put(key, bmp)
        else synchronized(misses) { misses.add(key) }
        return bmp
    }

    /** فقط کش، بدون خواندن فایل؛ برای مسیرهای روی نخ رابط کاربری */
    fun peek(song: Song, sizePx: Int): Bitmap? =
        cache.get("${song.id}|${sizePx.coerceIn(48, 1024)}")

    private fun load(ctx: Context, song: Song, target: Int): Bitmap? {
        val resolver = ctx.contentResolver
        // ۱) بندانگشتی خود آهنگ در MediaStore
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                return resolver.loadThumbnail(
                    song.uri, android.util.Size(target, target), null)
            } catch (e: Exception) { /* مسیر بعدی */ }
        }
        // ۲) آدرس albumart آلبوم
        val art = song.artUri
        if (art != null) {
            if (Build.VERSION.SDK_INT >= 29) {
                try {
                    return resolver.loadThumbnail(
                        art, android.util.Size(target, target), null)
                } catch (e: Exception) { /* مسیر بعدی */ }
            }
            try {
                resolver.openInputStream(art)?.use { input ->
                    decodeScaled(input.readBytes(), target)?.let { return it }
                }
            } catch (e: Exception) { /* مسیر بعدی */ }
        }
        // ۳) عکس جاسازی‌شده داخل خود فایل
        embeddedPicture(ctx, song, target)?.let { return it }
        // ۴) فایل عکس کنار آهنگ
        for (path in CoverFiles.candidates(song.path)) {
            try {
                val f = File(path)
                if (f.isFile && f.length() in 1..(32L * 1024 * 1024)) {
                    decodeScaled(f.readBytes(), target)?.let { return it }
                }
            } catch (e: Exception) { /* نام بعدی */ }
        }
        return null
    }

    private fun embeddedPicture(ctx: Context, song: Song, target: Int): Bitmap? {
        // اول از روی آدرس MediaStore (مجوز خواندن موسیقی کافی است)
        try {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(ctx, song.uri)
                r.embeddedPicture?.let { bytes ->
                    decodeScaled(bytes, target)?.let { return it }
                }
            } finally { try { r.release() } catch (e: Exception) { } }
        } catch (e: Exception) { /* مسیر فایل را امتحان کن */ }
        // بعد از روی مسیر مستقیم فایل
        if (song.path.isNotBlank()) {
            try {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(song.path)
                    r.embeddedPicture?.let { bytes ->
                        decodeScaled(bytes, target)?.let { return it }
                    }
                } finally { try { r.release() } catch (e: Exception) { } }
            } catch (e: Exception) { /* کاوری نیست */ }
        }
        return null
    }

    /** دیکد با نمونه‌برداری تا کاور بزرگ حافظه را پر نکند */
    private fun decodeScaled(bytes: ByteArray, target: Int): Bitmap? {
        if (bytes.isEmpty()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= target &&
                bounds.outHeight / (sample * 2) >= target) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (e: Exception) { null }
    }

    fun clear() {
        cache.evictAll()
        synchronized(misses) { misses.clear() }
    }
}

/**
 * دادهٔ موسیقی کاربر: پلی‌لیست‌ها، علاقه‌مندی‌ها و آخرین پخش
 * (برای کارت «ادامهٔ پخش»). فایل JSON در حافظهٔ خصوصی برنامه؛
 * با خاموش‌کردن قابلیت می‌ماند و فقط با «حذف داده‌های موسیقی» پاک می‌شود.
 */
class MusicStore(ctx: Context) {
    private val file = File(ctx.filesDir, "music_data.json")
    // شمارش پخش فایل جدا دارد (0.0.28): سرویس پخش هنگام شروع هر آهنگ
    // می‌نویسد و صفحهٔ موسیقی می‌خواند؛ جدا بودنش از music_data.json
    // نمی‌گذارد ذخیرهٔ هم‌زمان دو نمونه، شمارش یا پلی‌لیست را برگرداند
    private val playCountsFile = File(ctx.filesDir, "music_play_counts.json")
    var favorites: MutableSet<Long> = mutableSetOf()
    /** هنرمندان علاقه‌مند (صفحهٔ هنرمند، 0.0.28) */
    var favoriteArtists: MutableSet<String> = mutableSetOf()
    var playlists: MutableList<Playlist> = mutableListOf()
    var lastSongId: Long = -1
    var lastPositionMs: Long = 0
    var lastQueueIds: List<Long> = emptyList()
    var lastQueueIndex: Int = 0
    private var playCounts: MutableMap<Long, Int> = mutableMapOf()
    private var playCountsStamp: Long = -1

    init { load(); loadPlayCounts() }

    private fun load() {
        try {
            if (!file.exists()) return
            val o = JSONObject(file.readText())
            val fav = o.optJSONArray("favorites") ?: JSONArray()
            for (i in 0 until fav.length()) favorites.add(fav.optLong(i))
            val favArtists = o.optJSONArray("favoriteArtists") ?: JSONArray()
            for (i in 0 until favArtists.length()) {
                val name = favArtists.optString(i)
                if (name.isNotBlank()) favoriteArtists.add(name)
            }
            val pls = o.optJSONArray("playlists") ?: JSONArray()
            for (i in 0 until pls.length()) {
                val p = pls.optJSONObject(i) ?: continue
                val ids = mutableListOf<Long>()
                val arr = p.optJSONArray("songs") ?: JSONArray()
                for (j in 0 until arr.length()) ids.add(arr.optLong(j))
                playlists.add(Playlist(p.optLong("id"), p.optString("name"), ids))
            }
            lastSongId = o.optLong("lastSongId", -1)
            lastPositionMs = o.optLong("lastPositionMs", 0)
            val q = o.optJSONArray("lastQueue") ?: JSONArray()
            lastQueueIds = (0 until q.length()).map { q.optLong(it) }
            lastQueueIndex = o.optInt("lastQueueIndex", 0)
        } catch (e: Exception) {
            AppLog.w("Music", "خواندن دادهٔ موسیقی ناموفق: ${e.message}")
        }
    }

    fun save() {
        try {
            val o = JSONObject()
            o.put("favorites", JSONArray(favorites.toList()))
            o.put("favoriteArtists", JSONArray(favoriteArtists.toList()))
            val pls = JSONArray()
            for (p in playlists) pls.put(JSONObject()
                .put("id", p.id).put("name", p.name)
                .put("songs", JSONArray(p.songIds)))
            o.put("playlists", pls)
            o.put("lastSongId", lastSongId)
            o.put("lastPositionMs", lastPositionMs)
            o.put("lastQueue", JSONArray(lastQueueIds))
            o.put("lastQueueIndex", lastQueueIndex)
            file.writeText(o.toString())
        } catch (e: Exception) {
            AppLog.w("Music", "ذخیرهٔ دادهٔ موسیقی ناموفق: ${e.message}")
        }
    }

    fun toggleFavorite(id: Long): Boolean {
        val now = if (favorites.contains(id)) { favorites.remove(id); false }
            else { favorites.add(id); true }
        save(); return now
    }

    fun toggleFavoriteArtist(name: String): Boolean {
        val now = if (favoriteArtists.contains(name)) {
            favoriteArtists.remove(name); false
        } else { favoriteArtists.add(name); true }
        save(); return now
    }

    // ---------- شمارش پخش (چارت محلی، 0.0.28) ----------

    private fun loadPlayCounts() {
        try {
            playCountsStamp = if (playCountsFile.exists())
                playCountsFile.lastModified() else -1
            playCounts = if (playCountsFile.exists())
                PlayCountsCodec.decode(playCountsFile.readText())
            else mutableMapOf()
        } catch (e: Exception) {
            AppLog.w("Music", "خواندن شمارش پخش ناموفق: ${e.message}")
            playCounts = mutableMapOf()
        }
    }

    /** اگر سرویس پخش از آخرین خواندن شمرده باشد، تازه‌ترین شمارش خوانده می‌شود */
    private fun refreshPlayCounts() {
        val stamp = if (playCountsFile.exists()) playCountsFile.lastModified() else -1
        if (stamp != playCountsStamp) loadPlayCounts()
    }

    /** عکس فوری شمارش‌ها برای رتبه‌بندی چارت/میکس/هنرمند */
    fun playCountsSnapshot(): Map<Long, Int> {
        refreshPlayCounts()
        return playCounts.toMap()
    }

    fun playCount(id: Long): Int {
        refreshPlayCounts()
        return playCounts[id] ?: 0
    }

    /**
     * یک شروع واقعی پخش شمرده و همان لحظه ذخیره می‌شود؛ تصمیم
     * «شروع تازه است یا ادامهٔ مکث» با PlayCountTracker در سرویس است.
     */
    @Synchronized
    fun recordPlay(id: Long) {
        refreshPlayCounts()
        playCounts[id] = (playCounts[id] ?: 0) + 1
        try {
            playCountsFile.writeText(PlayCountsCodec.encode(playCounts))
            playCountsStamp = playCountsFile.lastModified()
        } catch (e: Exception) {
            AppLog.w("Music", "ذخیرهٔ شمارش پخش ناموفق: ${e.message}")
        }
    }

    fun createPlaylist(name: String): Playlist {
        val p = Playlist(System.currentTimeMillis(), name, mutableListOf())
        playlists.add(p); save(); return p
    }

    fun deleteAllData() {
        favorites.clear(); favoriteArtists.clear(); playlists.clear()
        playCounts.clear(); playCountsStamp = -1
        lastSongId = -1; lastPositionMs = 0; lastQueueIds = emptyList(); lastQueueIndex = 0
        try { file.delete() } catch (e: Exception) { }
        try { playCountsFile.delete() } catch (e: Exception) { }
        CoverCache.clear()
    }
}

/** متن ترانهٔ هم‌گام LRC کنار فایل آهنگ (همان نام با پسوند .lrc) */
data class LrcLine(val timeMs: Long, val text: String)

object Lrc {
    private val stamp = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    fun parse(text: String): List<LrcLine> {
        val out = mutableListOf<LrcLine>()
        for (raw in text.lineSequence()) {
            val matches = stamp.findAll(raw).toList()
            if (matches.isEmpty()) continue
            val lyric = raw.substring(matches.last().range.last + 1).trim()
            for (m in matches) {
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val frac = m.groupValues[3]
                val ms = when (frac.length) {
                    0 -> 0L; 1 -> frac.toLong() * 100; 2 -> frac.toLong() * 10
                    else -> frac.take(3).toLong()
                }
                out.add(LrcLine((min * 60 + sec) * 1000 + ms, lyric))
            }
        }
        return out.sortedBy { it.timeMs }
    }
    fun lineAt(lines: List<LrcLine>, posMs: Long): Int {
        var idx = -1
        for ((i, l) in lines.withIndex()) {
            if (l.timeMs <= posMs) idx = i else break
        }
        return idx
    }
    fun loadFor(song: Song): List<LrcLine> {
        if (song.path.isBlank()) return emptyList()
        val lrcPath = song.path.substringBeforeLast('.') + ".lrc"
        return try {
            val f = File(lrcPath)
            if (f.exists()) parse(f.readText()) else emptyList()
        } catch (e: Exception) { emptyList() }
    }
}
