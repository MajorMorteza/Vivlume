package com.vivlume.media

import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * لاگ داخلی برنامه (نسخهٔ ۱٫۳).
 *
 * مرتضی خواست داخل تنظیمات بخش لاگ داشته باشیم و هر خطا قابل‌کپی باشد تا
 * بتواند برای عیب‌یابی بفرستد. این‌جا رویدادهای مهم (شروع پخش، خطاها با
 * کد و علت کامل، اطلاعات دیکدر/فایل و تغییر تنظیمات) با زمان ثبت و در
 * حافظهٔ داخلی برنامه نگه داشته می‌شوند (آخرین [MAX_ENTRIES] ورودی).
 */
/**
 * پاک‌سازی لاگ (0.0.30): توکن و کوئری URL، هدر حساس و نشانی فایل/گاوصندوق
 * هرگز در لاگ نمی‌نشینند؛ هم هنگام ثبت و هم هنگام export اعمال می‌شود
 * تا لاگ‌های قدیمی روی گوشی هم تمیز بیرون بروند.
 */
object LogSanitizer {
    private val urlRegex = Regex("""(?i)\b(https?|content|file|vault)://[^\s"'<>()\[\]{}|]+""")
    private val bearerRegex = Regex("""(?i)\b(Bearer|Basic)\s+[A-Za-z0-9._~+/=-]{8,}""")
    private val headerRegex = Regex(
        """(?i)\b(Authorization|Proxy-Authorization|Cookie|X-Api-Key|Api-Key|X-Auth-Token)\s*[:=]\s*[^\s,;]+""")
    private val paramRegex = Regex(
        """(?i)\b(token|access_token|api[_-]?key|key|secret|password|auth|signature|sig)=([^\s&"',;]+)""")

    fun sanitize(text: String): String {
        var out = urlRegex.replace(text) { m ->
            val scheme = m.groupValues[1].lowercase()
            if (scheme == "http" || scheme == "https") {
                // فقط طرح و میزبان؛ مسیر (نام فایل) و کوئری (توکن) حذف
                val host = try { java.net.URI(m.value).host } catch (_: Exception) { null }
                if (host.isNullOrBlank()) "$scheme://…" else "$scheme://$host/…"
            } else {
                // content/file/vault: هیچ نام یا شناسه‌ای نمی‌ماند
                "$scheme://…"
            }
        }
        out = bearerRegex.replace(out) { "${it.groupValues[1]} …" }
        out = headerRegex.replace(out) { "${it.groupValues[1]}: …" }
        out = paramRegex.replace(out) { "${it.groupValues[1]}=…" }
        return out
    }
}

object AppLog {
    private const val MAX_ENTRIES = 500
    private const val FILE_NAME = "app-log.txt"
    private val lock = Any()
    private var file: File? = null
    private val entries = ArrayDeque<String>()
    private val pending = ArrayDeque<String>()
    private var fileEntryCount = 0
    private var rewriteNeeded = false
    private var flushScheduled: ScheduledFuture<*>? = null
    private val timeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    // نوشتن فقط روی این نخ؛ نخ اصلی و نخ GL هرگز منتظر دیسک نمی‌مانند
    private val writer = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "vivlume-log-writer").apply { isDaemon = true }
    }

    @Volatile private var crashHandlerInstalled = false
    @Volatile private var appCtx: Context? = null

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        installCrashCapture()
        synchronized(lock) {
            if (file != null) return
            file = File(ctx.applicationContext.filesDir, FILE_NAME)
            try {
                file?.takeIf { it.exists() }?.readLines()?.let { lines ->
                    entries.clear()
                    // لاگ قدیمی هم پاک‌سازی می‌شود و فایل بازنویسی خواهد شد
                    entries.addAll(lines.takeLast(MAX_ENTRIES).map { LogSanitizer.sanitize(it) })
                    fileEntryCount = entries.size
                    rewriteNeeded = true
                    scheduleFlushLocked()
                }
            } catch (e: Exception) { /* لاگ قبلی خوانده نشد */ }
        }
    }

    /**
     * ثبت علت کرش در لاگ داخلی (۱٫۱۰٫۱): هر استثنای گرفته‌نشده با
     * استک‌تریس کامل در فایل لاگ ذخیره می‌شود تا «ارسال لاگ به سازنده»
     * بعدی علتش را نشان دهد؛ بعد رفتار پیش‌فرض سیستم اجرا می‌شود
     * (کرش پنهان نمی‌شود).
     */
    private fun installCrashCapture() {
        if (crashHandlerInstalled) return
        crashHandlerInstalled = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                e("Crash", "برنامه کرش کرد (نخ ${thread.name}): " +
                    "${error.javaClass.simpleName}: ${error.message}", error)
                flushBlocking()
                // پرچم کرش برای ارسال خودکار لاگ در اجرای بعدی (۱٫۱۳٫۰)
                appCtx?.let { File(it.filesDir, LogUpload.CRASH_FLAG).writeText("1") }
            } catch (ignored: Exception) { }
            previous?.uncaughtException(thread, error)
        }
    }

    fun i(tag: String, message: String) = add("INFO", tag, message, null)
    fun w(tag: String, message: String) = add("WARN", tag, message, null)
    fun e(tag: String, message: String, error: Throwable? = null) = add("ERROR", tag, message, error)

    private fun add(level: String, tag: String, message: String, error: Throwable?) {
        val stamp = synchronized(timeFmt) { timeFmt.format(Date()) }
        val detail = if (error != null) "\n" + stackTrace(error).trimEnd() else ""
        val entry = LogSanitizer.sanitize("[$stamp] $level/$tag: $message$detail")
        synchronized(lock) {
            entries.addLast(entry)
            pending.addLast(entry)
            while (entries.size > MAX_ENTRIES) entries.removeFirst()
            scheduleFlushLocked()
        }
        android.util.Log.println(
            when (level) { "ERROR" -> android.util.Log.ERROR; "WARN" -> android.util.Log.WARN; else -> android.util.Log.INFO },
            "Vivlume/$tag", entry.substringAfter(": ", entry)
        )
    }

    /** debounce یک‌ثانیه‌ای: چند لاگ پشت سر هم یک نوشتن می‌شوند */
    private fun scheduleFlushLocked() {
        if (flushScheduled?.isDone == false) return
        flushScheduled = writer.schedule({ flush() }, 1, TimeUnit.SECONDS)
    }

    private fun flush() {
        val toAppend: List<String>
        val snapshot: List<String>?
        synchronized(lock) {
            flushScheduled = null
            toAppend = pending.toList(); pending.clear()
            // چرخش فایل وقتی از دو برابر سقف گذشت: بازنویسی کامل روی نخ نویسنده
            snapshot = if (rewriteNeeded || fileEntryCount + toAppend.size > MAX_ENTRIES * 2) {
                rewriteNeeded = false
                entries.toList()
            } else null
            if (snapshot != null) fileEntryCount = snapshot.size
            else fileEntryCount += toAppend.size
        }
        val f = file ?: return
        try {
            if (snapshot != null) {
                f.writeText(snapshot.joinToString("\n") + if (snapshot.isEmpty()) "" else "\n")
            } else if (toAppend.isNotEmpty()) {
                f.appendText(toAppend.joinToString("\n") + "\n")
            }
        } catch (e: Exception) { /* ذخیرهٔ لاگ نباید برنامه را خراب کند */ }
    }

    /** فقط برای کرش و export فوری؛ روی نخ نویسنده اجرا و منتظر می‌ماند */
    fun flushBlocking() {
        try { writer.submit { flush() }.get(2, TimeUnit.SECONDS) } catch (_: Exception) { }
    }

    fun allText(): String = synchronized(lock) {
        if (entries.isEmpty()) "هنوز لاگی ثبت نشده است."
        else LogSanitizer.sanitize(entries.joinToString("\n"))
    }

    fun count(): Int = synchronized(lock) { entries.size }

    fun clear() {
        synchronized(lock) {
            entries.clear(); pending.clear(); fileEntryCount = 0; rewriteNeeded = false
            flushScheduled?.cancel(false); flushScheduled = null
        }
        writer.execute { try { file?.delete() } catch (e: Exception) { /* نادیده */ } }
    }

    fun versionName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
    } catch (e: Exception) { "?" }

    /** متن کامل برای کپی/اشتراک: مشخصات برنامه و دستگاه + همهٔ لاگ‌ها */
    fun exportText(ctx: Context): String = buildString {
        append(LogShare.header(
            versionName(ctx), Build.MANUFACTURER, Build.MODEL,
            Build.VERSION.RELEASE, Build.VERSION.SDK_INT,
            synchronized(timeFmt) { timeFmt.format(Date()) }
        ))
        append(allText())
    }

    fun stackTrace(error: Throwable): String {
        val sw = StringWriter()
        error.printStackTrace(PrintWriter(sw))
        return sw.toString()
    }
}

/**
 * «ارسال لاگ به سازنده» (نسخهٔ ۱٫۶٫۱).
 *
 * لاگ خودکار/آنلاین فرستاده نمی‌شود: توکن ربات عمداً داخل برنامه نیست
 * (هرکس APK را باز کند توکن را درمی‌آورد) و سرور واسطه‌ای هم نداریم.
 * نزدیک‌ترین راه امن، اشتراک‌گذاری یک‌لمسی است: لاگ کامل به‌صورت فایل
 * ‎.txt‎ (بدون بریده‌شدن لاگ‌های طولانی) با FileProvider به تلگرام داده
 * می‌شود و مرتضی فقط چت سازنده را انتخاب و ارسال را می‌زند. اگر تلگرام
 * نصب نباشد، انتخاب‌گر عمومی اشتراک‌گذاری باز می‌شود.
 *
 * بخش‌های خالص (نام فایل، سربرگ، انتخاب تلگرام) جدا نگه داشته شده‌اند تا
 * با تست واحد بررسی شوند.
 */
object LogShare {
    const val CAPTION = "لاگ Vivlume"
    const val MIME = "text/plain"
    const val DIR = "logs"

    /** بسته‌های تلگرام به ترتیب ترجیح: اصلی، نسخهٔ وب/فورک، Telegram X */
    val TELEGRAM_PACKAGES = listOf(
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.thunderdog.challegram"
    )

    /** اولین تلگرام نصب‌شده، یا null اگر هیچ‌کدام نباشد */
    fun pickTelegram(installed: Set<String>): String? =
        TELEGRAM_PACKAGES.firstOrNull { it in installed }

    /** نام فایل امن و مرتب: vivlume-log-1.6.1-20261219-235100.txt */
    fun fileName(version: String, stamp: String): String {
        val safeVersion = version.replace(Regex("[^A-Za-z0-9._-]"), "-").ifEmpty { "x" }
        val safeStamp = stamp.replace(Regex("[^0-9]"), "")
        return "vivlume-log-$safeVersion-$safeStamp.txt"
    }

    /** سربرگ فایل لاگ: نسخهٔ برنامه، دستگاه، اندروید و زمان خروجی */
    fun header(version: String, manufacturer: String, model: String,
               androidRelease: String, api: Int, stamp: String): String = buildString {
        appendLine("Vivlume $version — لاگ برنامه")
        appendLine("دستگاه: $manufacturer $model")
        appendLine("اندروید: $androidRelease (API $api)")
        appendLine("زمان خروجی: $stamp")
        appendLine("----------------------------------------")
    }

    /** متن فایل ارسالی؛ خطای جاری (اگر باشد) بالای لاگ کامل می‌نشیند */
    fun fileText(export: String, errorDetail: String?): String =
        if (errorDetail.isNullOrBlank()) export
        else "خطای جاری:\n$errorDetail\n\n----------------------------------------\n$export"
}

/**
 * لاگ کامل را به‌صورت فایل ‎.txt‎ برای موسی می‌فرستد: مستقیم به تلگرام
 * (اگر نصب باشد) وگرنه با انتخاب‌گر عمومی. [errorDetail] متن خطای جاری
 * است که از دیالوگ خطا می‌آید تا همان خطا هم داخل فایل باشد.
 */
fun sendLogToDeveloper(ctx: Context, errorDetail: String? = null) {
    AppLog.i("LogShare", "ارسال لاگ به سازنده آغاز شد" +
        if (errorDetail.isNullOrBlank()) "" else " (همراه خطای جاری)")
    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
    val name = LogShare.fileName(AppLog.versionName(ctx), stamp)
    val file = try {
        val dir = File(ctx.cacheDir, LogShare.DIR).apply { mkdirs() }
        // فایل‌های قدیمی لاگ در کش پاک شوند تا انباشته نشوند
        dir.listFiles()?.forEach { if (it.name != name) it.delete() }
        File(dir, name).apply {
            writeText(LogSanitizer.sanitize(LogShare.fileText(AppLog.exportText(ctx), errorDetail)))
        }
    } catch (e: Exception) {
        AppLog.e("LogShare", "ساختن فایل لاگ ناموفق بود", e)
        copyText(ctx, LogShare.CAPTION, LogSanitizer.sanitize(LogShare.fileText(AppLog.exportText(ctx), errorDetail)))
        return
    }
    val uri = try {
        androidx.core.content.FileProvider.getUriForFile(
            ctx, "${ctx.packageName}.fileprovider", file)
    } catch (e: Exception) {
        AppLog.e("LogShare", "FileProvider ناموفق بود", e)
        copyText(ctx, LogShare.CAPTION, LogSanitizer.sanitize(LogShare.fileText(AppLog.exportText(ctx), errorDetail)))
        return
    }
    val installed = LogShare.TELEGRAM_PACKAGES.filter { pkg ->
        try { ctx.packageManager.getPackageInfo(pkg, 0); true }
        catch (e: Exception) { false }
    }.toSet()
    val telegram = LogShare.pickTelegram(installed)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = LogShare.MIME
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, LogShare.CAPTION)
        putExtra(Intent.EXTRA_TEXT, LogShare.CAPTION)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        clipData = ClipData.newUri(ctx.contentResolver, LogShare.CAPTION, uri)
        if (telegram != null) setPackage(telegram)
    }
    try {
        if (telegram != null) {
            AppLog.i("LogShare", "لاگ به تلگرام ($telegram) داده شد: $name")
            Toast.makeText(ctx,
                L10n.t("چت سازنده رو انتخاب کن و ارسال رو بزن"),
                Toast.LENGTH_LONG).show()
            ctx.startActivity(intent)
        } else {
            AppLog.i("LogShare", "تلگرام پیدا نشد؛ انتخاب‌گر اشتراک‌گذاری باز شد: $name")
            ctx.startActivity(Intent.createChooser(intent, L10n.t("ارسال لاگ به سازنده")))
        }
    } catch (e: Exception) {
        // تلگرام هست ولی اینتنت را نگرفت؛ انتخاب‌گر عمومی
        AppLog.w("LogShare", "ارسال مستقیم به تلگرام ناموفق بود؛ انتخاب‌گر باز می‌شود")
        try {
            val fallback = Intent(intent).apply { setPackage(null) }
            ctx.startActivity(Intent.createChooser(fallback, L10n.t("ارسال لاگ به سازنده")))
        } catch (e2: Exception) {
            AppLog.e("LogShare", "اشتراک‌گذاری لاگ ناموفق بود", e2)
            copyText(ctx, LogShare.CAPTION, LogSanitizer.sanitize(LogShare.fileText(AppLog.exportText(ctx), errorDetail)))
        }
    }
}

/** کپی متن در حافظهٔ موقت با پیام فارسی */
fun copyText(ctx: Context, label: String, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(ctx, L10n.t("کپی شد؛ می‌تونی برای سازنده بفرستی"), Toast.LENGTH_SHORT).show()
}

/** اشتراک‌گذاری متن (لاگ یا خطا) با برنامه‌های دیگر */
fun shareText(ctx: Context, title: String, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    try {
        ctx.startActivity(Intent.createChooser(intent, title))
    } catch (e: Exception) {
        copyText(ctx, title, text)
    }
}

/**
 * دیالوگ خطای قابل‌کپی (نسخهٔ ۱٫۳): به‌جای پیام گذرای Toast، متن کامل خطا
 * (کد، علت و نام فایل) با متن قابل‌انتخاب و دکمهٔ «کپی خطا» نشان داده
 * می‌شود تا مرتضی بتواند آن را برای عیب‌یابی بفرستد.
 */
fun showCopyableError(activity: Activity, title: String, detail: String) {
    AppLog.e("ErrorDialog", "$title\n$detail")
    if (activity.isFinishing || activity.isDestroyed) return
    val dialog = Dialog(activity, android.R.style.Theme_Material_Dialog_NoActionBar)
    val container = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = L10n.dir
        background = glassPanelBg(activity, 24f)
        setPadding(activity.dp(22f), activity.dp(20f), activity.dp(22f), activity.dp(20f))
    }
    container.addView(activity.label(title, 18f, Palette.text, bold = true))
    val body = TextView(activity).apply {
        text = L10n.t(detail)
        setTextColor(Palette.textDim)
        textSize = 13f
        typeface = android.graphics.Typeface.MONOSPACE
        setTextIsSelectable(true)
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        setLineSpacing(0f, 1.3f)
        setPadding(0, activity.dp(12f), 0, activity.dp(4f))
    }
    val scroll = ScrollView(activity).apply {
        addView(body)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = activity.dp(4f) }
    }
    container.addView(scroll)
    container.addView(activity.label(
        "با دکمهٔ «ارسال لاگ به سازنده» لاگ کامل و همین خطا به‌صورت فایل به تلگرام می‌رود؛ فقط چت سازنده را انتخاب کن و ارسال را بزن.",
        12f, Palette.textFaint
    ).apply { setPadding(0, activity.dp(10f), 0, activity.dp(14f)); setLineSpacing(0f, 1.35f) })

    // ردیف اصلی: ارسال یک‌لمسی لاگ برای موسی (نسخهٔ ۱٫۶٫۱)
    val sendRow = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutDirection = L10n.dir
        gravity = Gravity.CENTER_VERTICAL
    }
    sendRow.addView(activity.pillButton("ارسال لاگ به سازنده", R.drawable.ic_send) {
        sendLogToDeveloper(activity, "$title\n$detail")
    })
    sendRow.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
    sendRow.addView(activity.pillButton("بستن", R.drawable.ic_close, filled = false) { dialog.dismiss() })
    container.addView(sendRow)

    val buttons = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutDirection = L10n.dir
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, activity.dp(10f), 0, 0)
    }
    buttons.addView(activity.pillButton("کپی خطا", R.drawable.ic_check, filled = false) {
        copyText(activity, "خطای Vivlume", "$title\n$detail")
    })
    val shareBtn = activity.pillButton("اشتراک‌گذاری", R.drawable.ic_folder, filled = false) {
        shareText(activity, title, "$title\n$detail")
    }
    shareBtn.layoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { marginStart = activity.dp(10f) }
    buttons.addView(shareBtn)
    container.addView(buttons)

    dialog.setContentView(container)
    dialog.window?.apply {
        setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        val width = (activity.resources.displayMetrics.widthPixels * 0.92f).toInt()
        setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        setGravity(Gravity.CENTER)
        setDimAmount(0.45f)
    }
    Motion.applyDialogAnimations(dialog)
    dialog.show()
}


/**
 * ارسال آنلاین لاگ از رلهٔ پیش‌فرض کلودفلر (۱٫۱۳٫۱، اختیاری و
 * پیش‌فرض خاموش): برنامه فقط لاگ فنی را با POST و هدر x-vibe-key
 * می‌فرستد؛ کلید هرگز در لاگ نوشته نمی‌شود.
 */
object LogUpload {
    const val CRASH_FLAG = "crash-pending"
    const val MAX_BYTES = 256 * 1024
    const val RELAY_URL = "https://vibe-log.0czvc2equucs.workers.dev"
    /**
     * کلید رله از local.properties (vibe.log.key) یا متغیر محیطی VIBE_LOG_KEY
     * موقع بیلد خوانده می‌شود و داخل مخزن عمومی نیست؛ خالی = ارسال آنلاین خاموش.
     */
    private val RELAY_KEY: String get() = BuildConfig.VIBE_LOG_KEY
    val isRelayConfigured: Boolean get() = RELAY_KEY.isNotBlank()

    /** برش انتهای متن تا سقف بایت (لاگ تازه مهم‌تر است) */
    fun capText(text: String, maxBytes: Int = MAX_BYTES): String {
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size <= maxBytes) return text
        var start = bytes.size - maxBytes
        while (start < bytes.size && (bytes[start].toInt() and 0xC0) == 0x80) start++
        return "…(ابتدای لاگ بریده شد)\n" + String(bytes, start, bytes.size - start, Charsets.UTF_8)
    }


    /** ارسال هم‌زمان (در نخ پس‌زمینه صدا زده شود)؛ نتیجه: null=موفق، وگرنه متن خطا */
    fun upload(ctx: Context): String? {
        if (!isRelayConfigured) return "ارسال آنلاین لاگ در این بیلد پیکربندی نشده است"
        return try {
            val body = capText(AppLog.exportText(ctx)).toByteArray(Charsets.UTF_8)
            val conn = java.net.URL(RELAY_URL)
                .openConnection() as java.net.HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000; conn.readTimeout = 20_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
            conn.setRequestProperty("x-vibe-key", RELAY_KEY)
            conn.setFixedLengthStreamingMode(body.size)
            conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            conn.disconnect()
            if (code in 200..299) {
                AppLog.i("LogUpload", "لاگ آنلاین ارسال شد (${body.size} بایت، HTTP $code)")
                null
            } else {
                AppLog.w("LogUpload", "ارسال آنلاین لاگ ناموفق: HTTP $code")
                "سرور پاسخ HTTP $code داد"
            }
        } catch (e: Exception) {
            AppLog.w("LogUpload", "ارسال آنلاین لاگ ناموفق: ${e.message}")
            e.message ?: "خطای شبکه"
        }
    }

    /**
     * اگر اجرای قبلی کرش کرده و ارسال خودکار روشن باشد،
     * در پس‌زمینه لاگ را می‌فرستد و پرچم کرش را پاک می‌کند.
     */
    fun maybeAutoUpload(ctx: Context) {
        val flag = File(ctx.filesDir, CRASH_FLAG)
        if (!flag.exists()) return
        val prefs = Prefs(ctx)
        if (!prefs.logUploadEnabled) return
        Thread {
            val error = upload(ctx.applicationContext)
            if (error == null) {
                try { flag.delete() } catch (e: Exception) {}
            }
        }.apply { isDaemon = true; name = "vivlume-log-upload" }.start()
    }
}
