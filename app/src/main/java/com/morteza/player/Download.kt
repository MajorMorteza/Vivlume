package com.morteza.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min

/**
 * دانلود فایل استریم با چند اتصال هم‌زمان مثل IDM (نسخهٔ ۱٫۱۳٫۰):
 * فایل به بخش‌ها تقسیم و هر بخش با درخواست Range جدا دانلود می‌شود؛
 * مکث/ادامه برای هر بخش از روی فایل تکه‌ای روی دیسک است تا بعد از
 * بسته‌شدن برنامه هم ادامه ممکن باشد. توابع [DownloadMath] خالص و
 * قابل تست واحدند؛ موتور در [DownloadManager] و اعلان در
 * [DownloadService] (سرویس پیش‌زمینه) است.
 */
object DownloadMath {
    const val MIN_MULTI_BYTES = 5L * 1024 * 1024
    val CONNECTION_OPTIONS = listOf(1, 4, 8, 16)

    data class Segment(val index: Int, val start: Long, val endInclusive: Long) {
        val length: Long get() = endInclusive - start + 1
    }

    /** تقسیم [total] بایت به [connections] بخش تقریباً هم‌اندازه و پیوسته */
    fun segments(total: Long, connections: Int): List<Segment> {
        if (total <= 0) return listOf(Segment(0, 0, -1))
        val n = connections.coerceIn(1, 16).coerceAtMost(total.toInt().coerceAtLeast(1))
        val base = total / n
        val extra = (total % n).toInt()
        val out = mutableListOf<Segment>()
        var start = 0L
        for (i in 0 until n) {
            val len = base + if (i < extra) 1 else 0
            out.add(Segment(i, start, start + len - 1))
            start += len
        }
        return out
    }

    /** تعداد اتصال واقعی: بدون Range/حجم نامعلوم/فایل کوچک = تک‌رشته‌ای */
    fun chooseConnections(total: Long, requested: Int, rangeSupported: Boolean): Int {
        if (!rangeSupported || total < MIN_MULTI_BYTES) return 1
        return requested.coerceIn(1, 16)
    }

    /** نام فایل از Content-Disposition یا آخرین بخش مسیر URL؛ امن‌سازی‌شده */
    fun fileNameFrom(url: String, contentDisposition: String? = null): String {
        val fromHeader = contentDisposition?.let { cd ->
            Regex("filename\\*?=(?:UTF-8''|\\\")?([^\\\";]+)", RegexOption.IGNORE_CASE)
                .find(cd)?.groupValues?.get(1)?.trim()?.trim('"')
        }
        val raw = fromHeader?.takeIf { it.isNotBlank() } ?: try {
            URI(url).path?.trimEnd('/')?.substringAfterLast('/') ?: ""
        } catch (e: Exception) { "" }
        val decoded = try { URLDecoder.decode(raw, "UTF-8") } catch (e: Exception) { raw }
        return sanitizeFileName(decoded).ifBlank { "download.mp4" }
    }

    fun sanitizeFileName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_")
            .trim().trim('.').take(180)

    /** هدر Content-Range مثل bytes 0-99/1234 ← (شروع، پایان، کل) */
    fun parseContentRange(header: String?): Triple<Long, Long, Long>? {
        if (header.isNullOrBlank()) return null
        val m = Regex("bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)", RegexOption.IGNORE_CASE)
            .find(header.trim()) ?: return null
        val total = m.groupValues[3].toLongOrNull() ?: -1L
        return Triple(m.groupValues[1].toLong(), m.groupValues[2].toLong(), total)
    }

    fun mimeOf(fileName: String, contentType: String? = null): String {
        val ct = contentType?.substringBefore(';')?.trim()?.lowercase()
        if (!ct.isNullOrBlank() && ct != "application/octet-stream") return ct
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "mp4", "m4v" -> "video/mp4"; "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"; "mov" -> "video/quicktime"
            "avi" -> "video/x-msvideo"; "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"; "flac" -> "audio/flac"; "ogg", "opus" -> "audio/ogg"
            "wav" -> "audio/wav"; "aac" -> "audio/aac"
            else -> "application/octet-stream"
        }
    }

    fun isAdaptive(url: String, contentType: String? = null): Boolean {
        val kind = StreamUrl.kindOf(url)
        if (kind != StreamUrl.Kind.PROGRESSIVE) return true
        val ct = contentType?.lowercase() ?: return false
        return "mpegurl" in ct || "dash+xml" in ct
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "نامعلوم"
        val units = listOf("بایت", "KB", "MB", "GB", "TB")
        var v = bytes.toDouble(); var u = 0
        while (v >= 1024 && u < units.lastIndex) { v /= 1024; u++ }
        return if (u == 0) "$bytes ${units[u]}"
        else String.format(java.util.Locale.US, "%.1f %s", v, units[u])
    }

    fun formatSpeed(bytesPerSec: Long): String =
        if (bytesPerSec <= 0) "—" else formatBytes(bytesPerSec) + "/s"

    fun etaSeconds(remaining: Long, bytesPerSec: Long): Long =
        if (remaining <= 0) 0 else if (bytesPerSec <= 0) -1 else remaining / bytesPerSec

    fun formatEta(sec: Long): String = when {
        sec < 0 -> "—"; sec < 60 -> "$sec ثانیه"
        sec < 3600 -> "${sec / 60} دقیقه"; else -> "${sec / 3600} ساعت و ${(sec % 3600) / 60} دقیقه"
    }

    /** آدرس بدون اطلاعات حساس برای لاگ: فقط میزبان و پسوند فایل */
    fun safeUrlForLog(url: String): String = try {
        val uri = URI(url)
        val ext = uri.path?.substringAfterLast('.', "")?.take(8) ?: ""
        "${uri.scheme}://${uri.host}/…${if (ext.isNotBlank()) ".$ext" else ""}"
    } catch (e: Exception) { "(آدرس نامعتبر)" }
}

enum class DownloadState { QUEUED, RUNNING, PAUSED, DONE, FAILED, CANCELED }

data class DownloadItem(
    val id: String,
    val url: String,
    var fileName: String,
    var totalBytes: Long = -1,
    var downloadedBytes: Long = 0,
    var state: DownloadState = DownloadState.QUEUED,
    var connections: Int = 8,
    var outputUri: String = "",
    var error: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    var speedBps: Long = 0
) {
    val percent: Int get() =
        if (totalBytes > 0) ((downloadedBytes * 100) / totalBytes).toInt().coerceIn(0, 100) else -1
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("url", url).put("name", fileName)
        .put("total", totalBytes).put("done", downloadedBytes)
        .put("state", state.name).put("conn", connections)
        .put("out", outputUri).put("err", error).put("ts", createdAt)
    companion object {
        fun fromJson(o: JSONObject): DownloadItem = DownloadItem(
            id = o.optString("id"), url = o.optString("url"),
            fileName = o.optString("name", "download.mp4"),
            totalBytes = o.optLong("total", -1),
            downloadedBytes = o.optLong("done", 0),
            state = try { DownloadState.valueOf(o.optString("state", "PAUSED")) }
                catch (e: Exception) { DownloadState.PAUSED },
            connections = o.optInt("conn", 8),
            outputUri = o.optString("out"), error = o.optString("err"),
            createdAt = o.optLong("ts", System.currentTimeMillis())
        ).apply {
            // دانلودی که هنگام بستن برنامه در حال اجرا بوده، مکث‌شده برمی‌گردد
            if (state == DownloadState.RUNNING || state == DownloadState.QUEUED)
                state = DownloadState.PAUSED
        }
    }
}

/** نگه‌داری فهرست دانلودها در SharedPreferences (JSON) */
object DownloadStore {
    private const val PREFS = "downloads"
    @Synchronized fun load(ctx: Context): MutableList<DownloadItem> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("items", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        val out = mutableListOf<DownloadItem>()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(DownloadItem.fromJson(it)) }
        return out
    }
    @Synchronized fun save(ctx: Context, items: List<DownloadItem>) {
        val arr = JSONArray(); items.forEach { arr.put(it.toJson()) }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("items", arr.toString()).apply()
    }
}

data class ProbeResult(val totalBytes: Long, val rangeSupported: Boolean,
                       val fileName: String, val contentType: String?)

object DownloadManager {
    private val lock = Any()
    private var items: MutableList<DownloadItem>? = null
    private val listeners = ConcurrentHashMap.newKeySet<() -> Unit>()
    private class Control {
        val paused = AtomicBoolean(false)
        val canceled = AtomicBoolean(false)
        @Volatile var threads: List<Thread> = emptyList()
    }
    private val controls = ConcurrentHashMap<String, Control>()
    private val executor = Executors.newCachedThreadPool()

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    private fun notifyListeners() { listeners.forEach { try { it() } catch (e: Exception) {} } }

    fun items(ctx: Context): List<DownloadItem> = synchronized(lock) {
        if (items == null) items = DownloadStore.load(ctx.applicationContext)
        items!!.toList()
    }
    private fun persist(ctx: Context) = synchronized(lock) {
        items?.let { DownloadStore.save(ctx.applicationContext, it) }
    }
    private fun find(ctx: Context, id: String): DownloadItem? =
        items(ctx).firstOrNull { it.id == id }

    fun isActive(id: String): Boolean = controls.containsKey(id)
    fun anyActive(): Boolean = controls.isNotEmpty()

    /** بررسی سرور: حجم، پشتیبانی Range، نام فایل (HEAD و در صورت نیاز GET تکه‌ای) */
    fun probe(ctx: Context, url: String): ProbeResult {
        val prefs = Prefs(ctx)
        fun open(method: String, range: String?): HttpURLConnection {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = method
            conn.connectTimeout = 15_000; conn.readTimeout = 20_000
            conn.instanceFollowRedirects = true
            applyHeaders(conn, prefs)
            if (range != null) conn.setRequestProperty("Range", range)
            return conn
        }
        var total = -1L; var rangeOk = false; var name: String? = null; var type: String? = null
        try {
            val head = open("HEAD", null)
            val code = head.responseCode
            if (code in 200..299) {
                total = head.contentLengthLong
                rangeOk = head.getHeaderField("Accept-Ranges")?.contains("bytes", true) == true
                name = head.getHeaderField("Content-Disposition")
                type = head.contentType
            }
            head.disconnect()
        } catch (e: Exception) { /* با GET تکه‌ای ادامه می‌دهیم */ }
        if (total <= 0 || !rangeOk) {
            try {
                val get = open("GET", "bytes=0-0")
                val code = get.responseCode
                if (code == 206) {
                    rangeOk = true
                    DownloadMath.parseContentRange(get.getHeaderField("Content-Range"))
                        ?.let { if (it.third > 0) total = it.third }
                } else if (code in 200..299 && total <= 0) {
                    total = get.contentLengthLong
                }
                if (name == null) name = get.getHeaderField("Content-Disposition")
                if (type == null) type = get.contentType
                try { get.inputStream.close() } catch (e: Exception) {}
                get.disconnect()
            } catch (e: Exception) {
                if (total <= 0) throw IOException("سرور پاسخ نداد: ${e.message}")
            }
        }
        if (DownloadMath.isAdaptive(url, type))
            throw IOException("HLS/DASH")
        return ProbeResult(total, rangeOk, DownloadMath.fileNameFrom(url, name), type)
    }

    private fun applyHeaders(conn: HttpURLConnection, prefs: Prefs) {
        conn.setRequestProperty("User-Agent",
            prefs.streamUserAgent.ifBlank { "VibePlayer/1.13 (Android)" })
        for ((k, v) in StreamHeaders.parse(prefs.streamHeaders)) {
            if (!k.equals("Range", true) && !k.equals("Host", true))
                conn.setRequestProperty(k, v)
        }
    }

    fun freeBytes(ctx: Context): Long = try {
        StatFs(ctx.filesDir.absolutePath).availableBytes
    } catch (e: Exception) { -1 }

    /** ساخت دانلود تازه و شروع آن در سرویس پیش‌زمینه */
    fun enqueue(ctx: Context, url: String, fileName: String, probe: ProbeResult): DownloadItem {
        val prefs = Prefs(ctx)
        val item = DownloadItem(
            id = UUID.randomUUID().toString().take(12), url = url,
            fileName = DownloadMath.sanitizeFileName(fileName).ifBlank { probe.fileName },
            totalBytes = probe.totalBytes,
            connections = DownloadMath.chooseConnections(
                probe.totalBytes, prefs.downloadConnections, probe.rangeSupported)
        )
        synchronized(lock) {
            if (items == null) items = DownloadStore.load(ctx.applicationContext)
            items!!.add(0, item)
        }
        persist(ctx); notifyListeners()
        AppLog.i("Download", "دانلود تازه: ${DownloadMath.safeUrlForLog(url)} " +
            "حجم=${DownloadMath.formatBytes(probe.totalBytes)} اتصال=${item.connections}")
        start(ctx, item.id)
        return item
    }

    fun start(ctx: Context, id: String) {
        val app = ctx.applicationContext
        val item = find(app, id) ?: return
        if (controls.containsKey(id)) return
        val control = Control(); controls[id] = control
        item.state = DownloadState.RUNNING; item.error = ""
        persist(app); notifyListeners()
        DownloadService.start(app)
        executor.execute {
            try { runDownload(app, item, control) }
            catch (e: Exception) {
                if (!control.paused.get() && !control.canceled.get()) {
                    item.state = DownloadState.FAILED
                    item.error = e.message ?: e.javaClass.simpleName
                    AppLog.e("Download", "دانلود ناموفق: ${item.error}", e)
                }
            } finally {
                item.speedBps = 0
                controls.remove(id)
                persist(app); notifyListeners()
                DownloadService.refresh(app)
            }
        }
    }

    fun pause(ctx: Context, id: String) {
        val item = find(ctx, id) ?: return
        controls[id]?.paused?.set(true)
        item.state = DownloadState.PAUSED
        persist(ctx); notifyListeners(); DownloadService.refresh(ctx.applicationContext)
        AppLog.i("Download", "دانلود مکث شد: ${item.fileName}")
    }

    fun cancel(ctx: Context, id: String) {
        val item = find(ctx, id) ?: return
        controls[id]?.let { it.canceled.set(true); it.paused.set(false) }
        item.state = DownloadState.CANCELED
        executor.execute {
            Thread.sleep(400)
            partDir(ctx, id).deleteRecursively()
            item.downloadedBytes = 0
            persist(ctx); notifyListeners()
        }
        persist(ctx); notifyListeners(); DownloadService.refresh(ctx.applicationContext)
        AppLog.i("Download", "دانلود لغو شد: ${item.fileName}")
    }

    /** حذف از فهرست؛ [deleteFile] فایل نهایی را هم پاک می‌کند */
    fun remove(ctx: Context, id: String, deleteFile: Boolean) {
        val item = find(ctx, id) ?: return
        controls[id]?.let { it.canceled.set(true); it.paused.set(false) }
        executor.execute {
            Thread.sleep(400); partDir(ctx, id).deleteRecursively()
            if (deleteFile && item.outputUri.isNotBlank()) {
                try { ctx.contentResolver.delete(Uri.parse(item.outputUri), null, null) }
                catch (e: Exception) { AppLog.w("Download", "حذف فایل دانلود ناموفق: ${e.message}") }
            }
        }
        synchronized(lock) { items?.removeAll { it.id == id } }
        persist(ctx); notifyListeners(); DownloadService.refresh(ctx.applicationContext)
    }

    private fun partDir(ctx: Context, id: String): File =
        File(ctx.filesDir, "downloads/$id").apply { mkdirs() }

    private fun runDownload(ctx: Context, item: DownloadItem, control: Control) {
        val prefs = Prefs(ctx)
        // اگر حجم/اتصال معلوم نیست (ادامهٔ دانلود قدیمی) دوباره بررسی کن
        if (item.totalBytes <= 0) {
            val probe = probe(ctx, item.url)
            item.totalBytes = probe.totalBytes
            item.connections = DownloadMath.chooseConnections(
                probe.totalBytes, prefs.downloadConnections, probe.rangeSupported)
        }
        val segments = DownloadMath.segments(item.totalBytes, item.connections)
        val dir = partDir(ctx, item.id)
        val segDone = LongArray(segments.size) { i ->
            val f = File(dir, "part$i")
            if (item.totalBytes > 0) min(f.length(), segments[i].length) else f.length()
        }
        val downloaded = AtomicLong(segDone.sum())
        item.downloadedBytes = downloaded.get()
        val errors = ConcurrentHashMap<Int, Exception>()
        val startTime = System.currentTimeMillis()
        val startBytes = downloaded.get()
        var lastNotify = 0L; var lastPersist = 0L
        val progressLock = Any()
        fun onProgress() {
            val now = System.currentTimeMillis()
            synchronized(progressLock) {
                item.downloadedBytes = downloaded.get()
                val elapsed = max(1, now - startTime)
                item.speedBps = (downloaded.get() - startBytes) * 1000 / elapsed
                if (now - lastNotify > 500) {
                    lastNotify = now; notifyListeners(); DownloadService.refresh(ctx)
                }
                if (now - lastPersist > 3000) { lastPersist = now; persist(ctx) }
            }
        }
        val threads = segments.mapIndexed { i, seg ->
            Thread {
                try {
                    downloadSegment(ctx, item, seg, File(dir, "part$i"), segDone[i],
                        control, downloaded) { onProgress() }
                } catch (e: Exception) { errors[i] = e }
            }.apply { name = "vibe-dl-${item.id}-$i"; isDaemon = true }
        }
        control.threads = threads
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        item.downloadedBytes = downloaded.get()
        when {
            control.canceled.get() -> { item.state = DownloadState.CANCELED; return }
            control.paused.get() -> { item.state = DownloadState.PAUSED; return }
            errors.isNotEmpty() -> throw errors.values.first()
        }
        if (item.totalBytes > 0 && downloaded.get() < item.totalBytes)
            throw IOException("دانلود کامل نشد (${DownloadMath.formatBytes(downloaded.get())} از ${DownloadMath.formatBytes(item.totalBytes)})")
        // چسباندن بخش‌ها و انتقال به پوشهٔ دانلود
        item.state = DownloadState.RUNNING; notifyListeners()
        val outUri = mergeToOutput(ctx, item, segments, dir)
        item.outputUri = outUri.toString()
        item.state = DownloadState.DONE
        item.downloadedBytes = if (item.totalBytes > 0) item.totalBytes else downloaded.get()
        dir.deleteRecursively()
        AppLog.i("Download", "دانلود تمام شد: ${item.fileName} " +
            "(${DownloadMath.formatBytes(item.downloadedBytes)})")
    }

    private fun downloadSegment(
        ctx: Context, item: DownloadItem, seg: DownloadMath.Segment, file: File,
        already: Long, control: Control, downloaded: AtomicLong, onProgress: () -> Unit
    ) {
        if (item.totalBytes > 0 && already >= seg.length) return
        var done = already
        var attempt = 0
        while (true) {
            if (control.paused.get() || control.canceled.get()) return
            try {
                val prefs = Prefs(ctx)
                val conn = URL(item.url).openConnection() as HttpURLConnection
                conn.connectTimeout = 15_000; conn.readTimeout = 30_000
                conn.instanceFollowRedirects = true
                applyHeaders(conn, prefs)
                val ranged = item.totalBytes > 0
                if (ranged) conn.setRequestProperty("Range",
                    "bytes=${seg.start + done}-${seg.endInclusive}")
                else if (done > 0) conn.setRequestProperty("Range", "bytes=$done-")
                val code = conn.responseCode
                if (ranged && code == 200 && (seg.index > 0 || done > 0)) {
                    conn.disconnect()
                    throw IOException("سرور دانلود چندبخشی (Range) را پشتیبانی نمی‌کند")
                }
                if (code !in 200..299) {
                    conn.disconnect(); throw IOException("خطای سرور: HTTP $code")
                }
                if (!ranged && item.totalBytes <= 0 && conn.contentLengthLong > 0)
                    item.totalBytes = conn.contentLengthLong
                val append = done > 0 && code == 206
                if (!append && done > 0) { downloaded.addAndGet(-done); done = 0 }
                RandomAccessFile(file, "rw").use { raf ->
                    raf.seek(done)
                    conn.inputStream.use { input ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            if (control.paused.get() || control.canceled.get()) return
                            val read = input.read(buf)
                            if (read < 0) break
                            raf.write(buf, 0, read)
                            done += read; downloaded.addAndGet(read.toLong())
                            onProgress()
                            if (ranged && done >= seg.length) break
                        }
                    }
                }
                conn.disconnect()
                if (!ranged || done >= seg.length) return
                throw IOException("اتصال وسط دانلود قطع شد")
            } catch (e: IOException) {
                if (control.paused.get() || control.canceled.get()) return
                attempt++
                if (attempt >= 5) throw e
                AppLog.w("Download", "تلاش دوبارهٔ بخش ${seg.index} ($attempt): ${e.message}")
                Thread.sleep(min(8000L, 1000L * attempt))
                // ادامه از روی حجم واقعی فایل تکه‌ای
                val onDisk = min(file.length(), if (item.totalBytes > 0) seg.length else file.length())
                if (onDisk != done) { downloaded.addAndGet(onDisk - done); done = onDisk }
            }
        }
    }

    /** انتقال فایل نهایی: پوشهٔ انتخابی کاربر (SAF) یا Downloads/VibePlayer */
    private fun mergeToOutput(ctx: Context, item: DownloadItem,
                              segments: List<DownloadMath.Segment>, dir: File): Uri {
        val prefs = Prefs(ctx)
        val mime = DownloadMath.mimeOf(item.fileName)
        fun copyParts(out: java.io.OutputStream) {
            out.use { o ->
                for (seg in segments) {
                    val part = File(dir, "part${seg.index}")
                    if (!part.exists()) continue
                    FileInputStream(part).use { it.copyTo(o, 128 * 1024) }
                }
            }
        }
        val folderUri = prefs.downloadFolderUri
        if (folderUri.isNotBlank()) {
            try {
                val tree = Uri.parse(folderUri)
                val parent = DocumentsContract.buildDocumentUriUsingTree(
                    tree, DocumentsContract.getTreeDocumentId(tree))
                val doc = DocumentsContract.createDocument(
                    ctx.contentResolver, parent, mime, item.fileName)
                    ?: throw IOException("ساختن فایل در پوشهٔ انتخابی ممکن نشد")
                val stream = ctx.contentResolver.openOutputStream(doc, "w")
                    ?: throw IOException("بازکردن فایل خروجی ممکن نشد")
                copyParts(stream)
                return doc
            } catch (e: Exception) {
                AppLog.w("Download", "پوشهٔ انتخابی در دسترس نیست، پیش‌فرض استفاده شد: ${e.message}")
            }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, item.fileName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/VibePlayer")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = ctx.contentResolver.insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("ساختن فایل در Downloads ممکن نشد")
            try {
                copyParts(ctx.contentResolver.openOutputStream(uri, "w")
                    ?: throw IOException("بازکردن فایل خروجی ممکن نشد"))
                values.clear(); values.put(MediaStore.Downloads.IS_PENDING, 0)
                ctx.contentResolver.update(uri, values, null, null)
            } catch (e: Exception) {
                try { ctx.contentResolver.delete(uri, null, null) } catch (_: Exception) {}
                throw e
            }
            return uri
        }
        val outDir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "VibePlayer")
            .apply { mkdirs() }
        var outFile = File(outDir, item.fileName)
        var n = 1
        while (outFile.exists()) {
            val base = item.fileName.substringBeforeLast('.')
            val ext = item.fileName.substringAfterLast('.', "")
            outFile = File(outDir, "$base ($n)${if (ext.isNotBlank()) ".$ext" else ""}"); n++
        }
        copyParts(FileOutputStream(outFile))
        return FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", outFile)
    }

    fun notification(ctx: Context): Notification {
        val active = items(ctx).filter { it.state == DownloadState.RUNNING }
        val item = active.firstOrNull()
        val openIntent = PendingIntent.getActivity(ctx, 0,
            Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(ctx, DownloadService.CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentIntent(openIntent)
            .setOngoing(true).setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (item == null) {
            builder.setContentTitle("Vibe Player")
                .setContentText(L10n.t("دانلود در حال انجام است"))
        } else {
            val pct = item.percent
            val eta = DownloadMath.etaSeconds(
                max(0, item.totalBytes - item.downloadedBytes), item.speedBps)
            builder.setContentTitle(item.fileName)
                .setContentText(
                    (if (pct >= 0) "$pct٪ • " else "") +
                    "${DownloadMath.formatBytes(item.downloadedBytes)}" +
                    (if (item.totalBytes > 0) " از ${DownloadMath.formatBytes(item.totalBytes)}" else "") +
                    " • ${DownloadMath.formatSpeed(item.speedBps)}" +
                    (if (eta > 0) " • ${DownloadMath.formatEta(eta)}" else ""))
                .setProgress(100, max(0, pct), pct < 0)
            fun action(act: String, labelFa: String, code: Int) =
                NotificationCompat.Action(0, L10n.t(labelFa),
                    PendingIntent.getService(ctx, code,
                        Intent(ctx, DownloadService::class.java)
                            .setAction(act).putExtra("id", item.id),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            builder.addAction(action(DownloadService.ACTION_PAUSE, "مکث", 1))
            builder.addAction(action(DownloadService.ACTION_CANCEL, "لغو", 2))
        }
        return builder.build()
    }
}

/** سرویس پیش‌زمینهٔ دانلود: اعلان پیشرفت با مکث/لغو (۱٫۱۳٫۰) */
class DownloadService : Service() {
    companion object {
        const val CHANNEL = "downloads"
        const val NOTIF_ID = 4711
        const val ACTION_PAUSE = "com.morteza.player.DL_PAUSE"
        const val ACTION_CANCEL = "com.morteza.player.DL_CANCEL"
        fun start(ctx: Context) {
            val intent = Intent(ctx, DownloadService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(intent)
                else ctx.startService(intent)
            } catch (e: Exception) {
                AppLog.w("Download", "شروع سرویس دانلود ناموفق: ${e.message}")
            }
        }
        fun refresh(ctx: Context) {
            if (DownloadManager.anyActive()) start(ctx)
            else {
                val nm = ctx.getSystemService(NotificationManager::class.java)
                nm?.cancel(NOTIF_ID)
                ctx.stopService(Intent(ctx, DownloadService::class.java))
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(
                CHANNEL, "دانلودها", NotificationManager.IMPORTANCE_LOW))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra("id")
        when (intent?.action) {
            ACTION_PAUSE -> id?.let { DownloadManager.pause(this, it) }
            ACTION_CANCEL -> id?.let { DownloadManager.cancel(this, it) }
        }
        if (!DownloadManager.anyActive()) {
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
            return START_NOT_STICKY
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, DownloadManager.notification(this),
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID, DownloadManager.notification(this))
            }
        } catch (e: Exception) {
            AppLog.w("Download", "اعلان پیش‌زمینهٔ دانلود ناموفق: ${e.message}")
            try { startForeground(NOTIF_ID, DownloadManager.notification(this)) }
            catch (_: Exception) {}
        }
        return START_STICKY
    }
}
