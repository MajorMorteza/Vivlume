package com.morteza.vivlume

import android.app.RecoverableSecurityException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.util.Locale

/**
 * عملیات روی فایل‌های ویدیویی کتابخانه (نسخهٔ ۱٫۹): اطلاعات کامل فایل،
 * اشتراک‌گذاری، تغییر نام، سطل زباله/حذف و کپی مسیر.
 *
 * همهٔ کارها روی Uriهای MediaStore انجام می‌شوند (همان Uriهایی که
 * [VideoItem] نگه می‌دارد) تا با scoped storage اندروید ۱۰ به بعد سازگار
 * باشیم: برای فایل‌های خود برنامه تغییر نام/حذف مستقیم جواب می‌دهد و
 * برای فایل‌های بقیهٔ برنامه‌ها سیستم یک دیالوگ رضایت کاربر نشان می‌دهد
 * که IntentSender آن از همین‌جا برگردانده می‌شود و صدا زننده با
 * startIntentSenderForResult اجراش می‌کند.
 *
 * در لاگ فقط تعداد و حجم ثبت می‌شود، نه نام و مسیر فایل‌های کاربر.
 */
object FileOps {
    private const val TAG = "FileOps"

    /**
     * اطلاعات کامل یک فایل ویدیویی برای شیت «اطلاعات فایل».
     * هر مقداری که خوانده نشود پیش‌فرض خالی/صفر/null می‌ماند تا نمایش
     * اطلاعات ناقص هم ممکن باشد.
     */
    data class FileInfo(
        /** نام نمایشی فایل با پسوند؛ اگر خوانده نشود همان عنوان جایگزین */
        val name: String,
        /** مسیر نسبی + نام، مثل Movies/film.mp4؛ خالی یعنی نامشخص */
        val path: String = "",
        val sizeBytes: Long = 0L,
        val durationMs: Long = 0L,
        /** ابعاد نمایشی (چرخش ۹۰/۲۷۰ درجه اعمال شده)؛ صفر یعنی نامشخص */
        val width: Int = 0,
        val height: Int = 0,
        /** نرخ فریم؛ null یعنی در فایل ثبت نشده */
        val fps: Float? = null,
        /** نام دوستانهٔ کدک ویدیو، مثل AVC (H.264) یا HEVC (H.265) */
        val videoCodec: String? = null,
        /** بیت‌ریت ترک ویدیو یا در نبودش بیت‌ریت کلی فایل (بیت بر ثانیه) */
        val videoBitrate: Long? = null,
        /** شرح هر ترک صدا: کدک، زبان، کانال، نرخ نمونه‌برداری و بیت‌ریت */
        val audioTracks: List<String> = emptyList(),
        /** شرح هر ترک زیرنویس داخلی: قالب و زبان */
        val subtitleTracks: List<String> = emptyList(),
        /** زمان افزوده‌شدن به کتابخانه (میلی‌ثانیهٔ epoch)؛ صفر یعنی نامشخص */
        val dateAddedMs: Long = 0L,
        /** زمان آخرین تغییر فایل (میلی‌ثانیهٔ epoch)؛ صفر یعنی نامشخص */
        val dateModifiedMs: Long = 0L,
        val mimeType: String? = null
    )

    /**
     * اطلاعات کامل فایل را از سه منبع جمع می‌کند: ستون‌های MediaStore،
     * [MediaMetadataRetriever] و ترک‌های [MediaExtractor]. هر منبع جدا
     * در try/catch است تا خرابی یکی، بقیهٔ اطلاعات را از بین نبرد.
     *
     * این تابع فایل را باز می‌کند و ممکن است طول بکشد؛ حتماً خارج از
     * نخ اصلی صدا زده شود (مثلاً همان Executor صفحهٔ اصلی).
     */
    fun queryInfo(ctx: Context, uri: Uri, fallbackTitle: String): FileInfo {
        var name = fallbackTitle
        var path = ""
        var size = 0L
        var duration = 0L
        var width = 0
        var height = 0
        var dateAddedMs = 0L
        var dateModifiedMs = 0L
        var mime: String? = null

        // ۱) ستون‌های MediaStore؛ برای Uriهای غیر MediaStore (مثل انتخاب
        // از فایل‌ها) ستون‌های اضافه خطا می‌دهند، پس اول کامل و بعد پایه
        val store = queryStoreColumns(ctx, uri)
        if (store != null) {
            store[MediaStore.MediaColumns.DISPLAY_NAME]?.takeIf { it.isNotBlank() }
                ?.let { name = it }
            size = store[MediaStore.MediaColumns.SIZE]?.toLongOrNull() ?: 0L
            duration = store[MediaStore.Video.Media.DURATION]?.toLongOrNull() ?: 0L
            width = store[MediaStore.MediaColumns.WIDTH]?.toIntOrNull() ?: 0
            height = store[MediaStore.MediaColumns.HEIGHT]?.toIntOrNull() ?: 0
            // تاریخ‌های MediaStore به ثانیه‌اند
            dateAddedMs = (store[MediaStore.MediaColumns.DATE_ADDED]?.toLongOrNull() ?: 0L) * 1000
            dateModifiedMs =
                (store[MediaStore.MediaColumns.DATE_MODIFIED]?.toLongOrNull() ?: 0L) * 1000
            mime = store[MediaStore.MediaColumns.MIME_TYPE]?.takeIf { it.isNotBlank() }
            val relative = store[MediaStore.MediaColumns.RELATIVE_PATH]
                ?.takeIf { it.isNotBlank() }
            val data = store[MediaStore.MediaColumns.DATA]?.takeIf { it.isNotBlank() }
            path = when {
                relative != null -> relative.trimEnd('/') + "/" + name
                data != null -> data
                else -> ""
            }
        }
        if (mime == null) mime = try { ctx.contentResolver.getType(uri) } catch (e: Exception) { null }

        // ۲) MediaMetadataRetriever: مدت، ابعاد + چرخش، بیت‌ریت کلی، نرخ فریم ضبط
        var fps: Float? = null
        var overallBitrate: Long? = null
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(ctx, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.takeIf { it > 0 }?.let { duration = it }
            val rw = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val rh = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val rotation = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            if (rw > 0 && rh > 0) {
                // ویدیوی عمودی گوشی: ابعاد خام افقی‌اند و چرخش نمایش را عمودی می‌کند
                if (rotation == 90 || rotation == 270) { width = rh; height = rw }
                else { width = rw; height = rh }
            }
            overallBitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toLongOrNull()?.takeIf { it > 0 }
            fps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                ?.toFloatOrNull()?.takeIf { it > 0f }
        } catch (e: Exception) {
            AppLog.w(TAG, "خواندن متادیتای فایل ناموفق بود: ${e.javaClass.simpleName}")
        } finally {
            try { @Suppress("DEPRECATION") retriever.release() } catch (e: Exception) { /* نادیده */ }
        }

        // ۳) ترک‌های MediaExtractor: کدک‌ها، زبان‌ها و جزئیات صدا/زیرنویس
        var videoCodec: String? = null
        var videoBitrate: Long? = null
        val audioTracks = mutableListOf<String>()
        val subtitleTracks = mutableListOf<String>()
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(ctx, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = try { extractor.getTrackFormat(i) } catch (e: Exception) { continue }
                val trackMime = format.stringOrNull(MediaFormat.KEY_MIME)?.lowercase(Locale.US)
                    ?: continue
                when {
                    trackMime.startsWith("video/") -> {
                        if (videoCodec == null) videoCodec = friendlyCodec(trackMime)
                        format.intOrNull(MediaFormat.KEY_BIT_RATE)?.takeIf { it > 0 }
                            ?.let { if (videoBitrate == null) videoBitrate = it.toLong() }
                        // نرخ فریم واقعی ترک بر نرخ ضبط ترجیح دارد
                        format.intOrNull(MediaFormat.KEY_FRAME_RATE)?.takeIf { it > 0 }
                            ?.let { fps = it.toFloat() }
                        if (width <= 0) width = format.intOrNull(MediaFormat.KEY_WIDTH) ?: 0
                        if (height <= 0) height = format.intOrNull(MediaFormat.KEY_HEIGHT) ?: 0
                        if (duration <= 0L) {
                            format.longOrNull(MediaFormat.KEY_DURATION)?.takeIf { it > 0 }
                                ?.let { duration = it / 1000 }
                        }
                    }
                    trackMime.startsWith("audio/") -> audioTracks.add(describeAudio(format, trackMime))
                    isSubtitleMime(trackMime) ->
                        subtitleTracks.add(describeSubtitle(format, trackMime))
                    // ترک‌های دیگر (مثل دادهٔ زمان‌بندی) در اطلاعات فایل جایی ندارند
                }
            }
        } catch (e: Exception) {
            AppLog.w(TAG, "خواندن ترک‌های فایل ناموفق بود: ${e.javaClass.simpleName}")
        } finally {
            try { extractor.release() } catch (e: Exception) { /* نادیده */ }
        }

        val info = FileInfo(
            name = name,
            path = path,
            sizeBytes = size,
            durationMs = duration,
            width = width,
            height = height,
            fps = fps,
            videoCodec = videoCodec,
            videoBitrate = videoBitrate ?: overallBitrate,
            audioTracks = audioTracks,
            subtitleTracks = subtitleTracks,
            dateAddedMs = dateAddedMs,
            dateModifiedMs = dateModifiedMs,
            mimeType = mime
        )
        AppLog.i(TAG, "اطلاعات فایل خوانده شد: حجم=${info.sizeBytes} مدت=${info.durationMs}ms " +
            "ابعاد=${info.width}x${info.height} کدک=${info.videoCodec ?: "?"} " +
            "صدا=${info.audioTracks.size} زیرنویس=${info.subtitleTracks.size}")
        return info
    }

    /**
     * اشتراک‌گذاری یک یا چند ویدیو با انتخاب‌گر سیستم. هر آیتم جفت
     * (Uri، عنوان) است؛ عنوان برای موضوع اشتراک تکی استفاده می‌شود.
     * اجازهٔ خواندن به برنامهٔ مقصد داده می‌شود (ClipData برای چندتایی
     * لازم است تا همهٔ Uriها اجازه بگیرند، نه فقط اولی).
     */
    fun share(ctx: Context, items: List<Pair<Uri, String>>) {
        if (items.isEmpty()) {
            AppLog.w(TAG, "اشتراک‌گذاری بدون فایل صدا زده شد")
            return
        }
        val intent = if (items.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = "video/*"
                putExtra(Intent.EXTRA_STREAM, items[0].first)
                if (items[0].second.isNotBlank()) {
                    putExtra(Intent.EXTRA_SUBJECT, items[0].second)
                    putExtra(Intent.EXTRA_TITLE, items[0].second)
                }
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "video/*"
                putParcelableArrayListExtra(
                    Intent.EXTRA_STREAM, ArrayList(items.map { it.first }))
            }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newUri(
            ctx.contentResolver, L10n.t("اشتراک‌گذاری"), items[0].first).apply {
            for (i in 1 until items.size) addItem(ClipData.Item(items[i].first))
        }
        val chooser = Intent.createChooser(intent, L10n.t("اشتراک‌گذاری"))
        // اگر از Context غیر Activity صدا زده شود، پرچم تسک جدید لازم است
        if (ctx !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(chooser)
            AppLog.i(TAG, "اشتراک‌گذاری ${items.size} ویدیو باز شد")
        } catch (e: Exception) {
            AppLog.e(TAG, "باز کردن انتخاب‌گر اشتراک‌گذاری ناموفق بود", e)
        }
    }

    /** نتیجهٔ تغییر نام؛ [NeedsConsent] یعنی اول رضایت کاربر لازم است */
    sealed class RenameResult {
        object Success : RenameResult()
        /** IntentSender دیالوگ رضایت سیستم؛ بعد از تأیید، rename دوباره صدا زده شود */
        data class NeedsConsent(val intentSender: IntentSender) : RenameResult()
        data class Failed(val message: String) : RenameResult()
    }

    /**
     * تغییر نام نمایشی فایل در MediaStore. پسوند را صدا زننده نگه می‌دارد
     * (با [splitName] جدا و دوباره چسبانده می‌شود) تا قالب فایل عوض نشود.
     * برای فایل برنامه‌های دیگر در اندروید ۱۰ به بعد [RenameResult.NeedsConsent]
     * برمی‌گردد؛ در اندروید ۱۱ به بعد می‌شود پیشاپیش با [writeRequest]
     * اجازهٔ نوشتن گرفت و بعد بدون خطا تغییر نام داد.
     */
    fun rename(ctx: Context, uri: Uri, newDisplayName: String): RenameResult {
        if (newDisplayName.isBlank()) return RenameResult.Failed("نام جدید خالی است")
        return try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, newDisplayName)
            }
            val rows = ctx.contentResolver.update(uri, values, null, null)
            if (rows > 0) {
                AppLog.i(TAG, "تغییر نام انجام شد")
                RenameResult.Success
            } else {
                AppLog.w(TAG, "تغییر نام هیچ ردیفی را عوض نکرد")
                RenameResult.Failed("فایل پیدا نشد یا نام عوض نشد")
            }
        } catch (e: SecurityException) {
            // RecoverableSecurityException از API 29 هست؛ بررسی SDK اول انجام
            // می‌شود تا روی اندروید قدیمی‌تر کلاس اصلاً لمس نشود
            if (Build.VERSION.SDK_INT >= 29 && e is RecoverableSecurityException) {
                AppLog.i(TAG, "تغییر نام نیاز به رضایت کاربر دارد")
                RenameResult.NeedsConsent(e.userAction.actionIntent.intentSender)
            } else {
                AppLog.e(TAG, "تغییر نام اجازه نداشت", e)
                RenameResult.Failed(e.message ?: "اجازهٔ تغییر نام داده نشد")
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "تغییر نام ناموفق بود", e)
            RenameResult.Failed(e.message ?: "تغییر نام ناموفق بود")
        }
    }

    /**
     * درخواست اجازهٔ نوشتن (تغییر نام و ویرایش) برای چند فایل، اندروید ۱۱
     * به بعد؛ IntentSender دیالوگ سیستم برمی‌گردد و بعد از تأیید کاربر،
     * عملیات نوشتن روی همان Uriها بدون خطای اجازه انجام می‌شود.
     * زیر API 30 یا برای فهرست خالی null است.
     */
    fun writeRequest(ctx: Context, uris: List<Uri>): IntentSender? {
        if (Build.VERSION.SDK_INT < 30 || uris.isEmpty()) return null
        return try {
            MediaStore.createWriteRequest(ctx.contentResolver, uris).intentSender
        } catch (e: Exception) {
            AppLog.e(TAG, "ساختن درخواست اجازهٔ نوشتن ناموفق بود (${uris.size} فایل)", e)
            null
        }
    }

    /**
     * درخواست انتقال به سطل زبالهٔ سیستم (اندروید ۱۱ به بعد، نگهداری
     * ۳۰ روزهٔ خود سیستم)؛ زیر API 30 یا فهرست خالی null برمی‌گردد تا
     * صدا زننده سراغ حذف مستقیم برود.
     */
    fun trashRequest(ctx: Context, uris: List<Uri>): IntentSender? {
        if (Build.VERSION.SDK_INT < 30 || uris.isEmpty()) return null
        return try {
            // true یعنی انتقال به زباله؛ false برگرداندن از زباله بود
            MediaStore.createTrashRequest(ctx.contentResolver, uris, true).intentSender
        } catch (e: Exception) {
            AppLog.e(TAG, "ساختن درخواست سطل زباله ناموفق بود (${uris.size} فایل)", e)
            null
        }
    }

    /**
     * درخواست حذف دائمی با دیالوگ رضایت سیستم (اندروید ۱۱ به بعد)؛
     * زیر API 30 یا فهرست خالی null برمی‌گردد.
     */
    fun deleteRequest(ctx: Context, uris: List<Uri>): IntentSender? {
        if (Build.VERSION.SDK_INT < 30 || uris.isEmpty()) return null
        return try {
            MediaStore.createDeleteRequest(ctx.contentResolver, uris).intentSender
        } catch (e: Exception) {
            AppLog.e(TAG, "ساختن درخواست حذف ناموفق بود (${uris.size} فایل)", e)
            null
        }
    }

    /**
     * حذف مستقیم بدون دیالوگ سیستم؛ برای اندروید زیر ۱۱ و فایل‌های خود
     * برنامه جواب می‌دهد و برای فایل بقیهٔ برنامه‌ها در اندروید ۱۰ به
     * بعد false برمی‌گرداند تا صدا زننده از [deleteRequest] استفاده کند.
     */
    fun deleteDirect(ctx: Context, uri: Uri): Boolean {
        return try {
            val rows = ctx.contentResolver.delete(uri, null, null)
            AppLog.i(TAG, if (rows > 0) "حذف مستقیم انجام شد" else "حذف مستقیم ردیفی پیدا نکرد")
            rows > 0
        } catch (e: Exception) {
            AppLog.w(TAG, "حذف مستقیم ناموفق بود: ${e.javaClass.simpleName}")
            false
        }
    }

    /**
     * مسیر فایل را در حافظهٔ موقت کپی و همان متن را برمی‌گرداند؛ برای
     * Uriهای بدون مسیر MediaStore، خود Uri به‌صورت متن کپی می‌شود.
     * پیام «کپی شد» را صدا زننده نشان می‌دهد. روی نخ اصلی صدا زده شود
     * (کپی در کلیپ‌بورد)؛ پرس‌وجوی مسیر تک‌ردیفی و سبک است.
     */
    fun copyPath(ctx: Context, uri: Uri): String? {
        val store = queryStoreColumns(ctx, uri)
        val name = store?.get(MediaStore.MediaColumns.DISPLAY_NAME)?.takeIf { it.isNotBlank() }
        val relative = store?.get(MediaStore.MediaColumns.RELATIVE_PATH)?.takeIf { it.isNotBlank() }
        val data = store?.get(MediaStore.MediaColumns.DATA)?.takeIf { it.isNotBlank() }
        val text = when {
            relative != null && name != null -> relative.trimEnd('/') + "/" + name
            data != null -> data
            else -> uri.toString()
        }
        return try {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(L10n.t("مسیر فایل"), text))
            AppLog.i(TAG, "مسیر فایل کپی شد (${text.length} نویسه)")
            text
        } catch (e: Exception) {
            AppLog.e(TAG, "کپی مسیر فایل ناموفق بود", e)
            null
        }
    }

    /**
     * جدا کردن نام فایل به (بدنه، پسوند با نقطه): «film.2024.mp4» ←
     * («film.2024»، «.mp4»). نام بدون پسوند یا نقطهٔ اول/آخر، پسوند خالی دارد.
     */
    fun splitName(name: String): Pair<String, String> {
        val dot = name.lastIndexOf('.')
        return if (dot > 0 && dot < name.length - 1) {
            name.substring(0, dot) to name.substring(dot)
        } else {
            name to ""
        }
    }

    /**
     * نمایش حجم فایل با واحد فارسی و ارقام لاتین، هم‌سبک نمایش حجم در
     * کتابخانه ([LibraryBrowse.formatSize]: کیلوبایت بدون اعشار، مگابایت
     * یک رقم، گیگابایت دو رقم)؛ در حالت انگلیسی واحدها B/KB/MB/GB/TB
     * می‌شوند. برخلاف کتابخانه، حجم صفر هم «0 بایت» نشان داده می‌شود تا
     * در شیت اطلاعات فایل ردیف حجم خالی نماند.
     */
    fun formatSize(bytes: Long): String {
        val units = if (L10n.isEn) listOf("B", "KB", "MB", "GB", "TB")
                    else listOf("بایت", "کیلوبایت", "مگابایت", "گیگابایت", "ترابایت")
        if (bytes <= 0) return "0 ${units[0]}"
        val kb = 1024.0
        return when {
            bytes < kb -> "$bytes ${units[0]}"
            bytes < kb * kb -> String.format(Locale.US, "%.0f %s", bytes / kb, units[1])
            bytes < kb * kb * kb -> String.format(Locale.US, "%.1f %s", bytes / (kb * kb), units[2])
            bytes < kb * kb * kb * kb ->
                String.format(Locale.US, "%.2f %s", bytes / (kb * kb * kb), units[3])
            else -> String.format(Locale.US, "%.2f %s", bytes / (kb * kb * kb * kb), units[4])
        }
    }

    /** نمایش مدت‌زمان مثل نشان روی بندانگشتی‌ها: «1:05» یا «2:03:04» */
    fun formatDuration(ms: Long): String = TimeFmt.format(ms)

    // ---------- کمک‌های داخلی ----------

    /**
     * ستون‌های MediaStore یک Uri را به‌صورت نقشهٔ نام ستون ← مقدار متنی
     * می‌خواند. اول پروجکشن کامل و اگر ارائه‌دهنده آن را نپذیرفت (Uri
     * انتخاب از فایل‌ها)، پروجکشن پایهٔ OpenableColumns امتحان می‌شود.
     * RELATIVE_PATH فقط از API 29 هست و DATA فقط تا API 28 معنا دارد.
     */
    private fun queryStoreColumns(ctx: Context, uri: Uri): Map<String, String?>? {
        val full = mutableListOf(
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.Video.Media.DURATION,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.MIME_TYPE
        )
        if (Build.VERSION.SDK_INT >= 29) full.add(MediaStore.MediaColumns.RELATIVE_PATH)
        else @Suppress("DEPRECATION") full.add(MediaStore.MediaColumns.DATA)
        queryColumns(ctx, uri, full.toTypedArray())?.let { return it }
        return queryColumns(
            ctx, uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        )
    }

    private fun queryColumns(ctx: Context, uri: Uri, projection: Array<String>): Map<String, String?>? {
        return try {
            ctx.contentResolver.query(uri, projection, null, null, null)?.use { c ->
                if (!c.moveToFirst()) return null
                val out = HashMap<String, String?>()
                for (column in projection) {
                    val index = c.getColumnIndex(column)
                    out[column] = if (index >= 0 && !c.isNull(index)) c.getString(index) else null
                }
                out
            }
        } catch (e: Exception) {
            null
        }
    }

    // عنوان ترک در MediaFormat ثابت ندارد و با کلید متنی "title" می‌آید
    /** شرح ترک صدا: «AAC • fa • 2 کانال • 48 kHz • 192 kbps» */
    private fun describeAudio(format: MediaFormat, mime: String): String {
        val parts = mutableListOf<String>()
        format.stringOrNull("title")?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
        parts.add(friendlyCodec(mime))
        languageOf(format)?.let { parts.add(it) }
        format.intOrNull(MediaFormat.KEY_CHANNEL_COUNT)?.takeIf { it > 0 }
            ?.let { parts.add("$it کانال") }
        format.intOrNull(MediaFormat.KEY_SAMPLE_RATE)?.takeIf { it > 0 }?.let { rate ->
            parts.add(
                if (rate % 1000 == 0) "${rate / 1000} kHz"
                else String.format(Locale.US, "%.1f kHz", rate / 1000.0)
            )
        }
        format.intOrNull(MediaFormat.KEY_BIT_RATE)?.takeIf { it > 0 }
            ?.let { parts.add("${it / 1000} kbps") }
        return L10n.t(parts.joinToString(" • "))
    }

    /** شرح ترک زیرنویس: «SubRip (SRT) • fa» */
    private fun describeSubtitle(format: MediaFormat, mime: String): String {
        val parts = mutableListOf<String>()
        format.stringOrNull("title")?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
        parts.add(friendlyCodec(mime))
        languageOf(format)?.let { parts.add(it) }
        return L10n.t(parts.joinToString(" • "))
    }

    /** کد زبان ترک؛ «und» (نامشخص) نشان داده نمی‌شود */
    private fun languageOf(format: MediaFormat): String? =
        format.stringOrNull(MediaFormat.KEY_LANGUAGE)
            ?.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }

    private fun isSubtitleMime(mime: String): Boolean =
        mime.startsWith("text/") || mime in SUBTITLE_MIMES ||
            mime.contains("subrip") || mime.contains("ttml") ||
            mime.contains("cea-") || mime.contains("pgs") || mime.contains("vobsub")

    private val SUBTITLE_MIMES = setOf(
        "application/x-subrip", "application/ttml+xml", "application/x-quicktime-tx3g",
        "application/cea-608", "application/cea-708", "application/dvbsubs",
        "application/pgs", "application/vobsub", "application/x-ssa"
    )

    /** نام دوستانهٔ کدک از روی MIME؛ ناشناخته‌ها زیرنوع MIME با حروف بزرگ‌اند */
    private fun friendlyCodec(mime: String): String = when (mime) {
        // ویدیو
        "video/avc" -> "AVC (H.264)"
        "video/hevc" -> "HEVC (H.265)"
        "video/x-vnd.on2.vp9" -> "VP9"
        "video/x-vnd.on2.vp8" -> "VP8"
        "video/av01" -> "AV1"
        "video/mp4v-es" -> "MPEG-4"
        "video/3gpp" -> "H.263"
        "video/mpeg2" -> "MPEG-2"
        "video/dolby-vision" -> "Dolby Vision"
        // صدا
        "audio/mp4a-latm" -> "AAC"
        "audio/ac3" -> "AC3"
        "audio/eac3", "audio/eac3-joc" -> "E-AC3"
        "audio/vnd.dts", "audio/vnd.dts.hd", "audio/vnd.dts.uhd" -> "DTS"
        "audio/mpeg" -> "MP3"
        "audio/opus" -> "Opus"
        "audio/vorbis" -> "Vorbis"
        "audio/flac" -> "FLAC"
        "audio/alac" -> "ALAC"
        "audio/amr-nb" -> "AMR-NB"
        "audio/amr-wb" -> "AMR-WB"
        "audio/3gpp" -> "AMR"
        "audio/raw" -> "PCM"
        "audio/x-ms-wma" -> "WMA"
        // زیرنویس
        "application/x-subrip" -> "SubRip (SRT)"
        "text/vtt" -> "WebVTT"
        "application/ttml+xml" -> "TTML"
        "application/x-quicktime-tx3g" -> "TX3G"
        "text/x-ssa", "application/x-ssa" -> "SSA/ASS"
        "application/cea-608" -> "CEA-608"
        "application/cea-708" -> "CEA-708"
        "application/dvbsubs" -> "DVB Subtitle"
        "application/pgs" -> "PGS"
        "application/vobsub" -> "VobSub"
        else -> mime.substringAfter('/', mime).uppercase(Locale.US)
    }

    // خواندن امن از MediaFormat؛ نبودن کلید نباید کل اطلاعات را خراب کند.
    // containsKey از API 29 هست و minSdk ما 26 است، پس مستقیم خوانده و
    // خطای نبودن کلید گرفته می‌شود.
    private fun MediaFormat.stringOrNull(key: String): String? =
        try { getString(key) } catch (e: Exception) { null }

    private fun MediaFormat.intOrNull(key: String): Int? =
        try { getInteger(key) } catch (e: Exception) { null }

    private fun MediaFormat.longOrNull(key: String): Long? =
        try { getLong(key) } catch (e: Exception) { null }
}
