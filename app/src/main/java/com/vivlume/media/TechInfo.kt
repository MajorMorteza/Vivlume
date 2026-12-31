package com.vivlume.media

/**
 * پوشش اطلاعات فنی پلیر (0.0.25، حالت پیشرفته، درخواست مرتضی):
 * منطق خالص قالب‌بندی و دروازه‌بانی، جدا از View تا با تست واحد
 * سنجیده شود. مقدار ناموجود «—» است؛ هیچ عدد ساختگی نشان داده
 * نمی‌شود.
 */
object TechInfo {

    /** پوشش فقط وقتی دیده می‌شود که حالت پیشرفته روشن باشد */
    fun overlayVisible(advancedMode: Boolean, showPref: Boolean): Boolean =
        advancedMode && showPref

    /** گزینهٔ منوی پلیر فقط با حالت پیشرفته ظاهر می‌شود */
    fun menuOptionVisible(advancedMode: Boolean): Boolean = advancedMode

    data class Snapshot(
        val sourceFps: Float = -1f,
        val inputFps: Float = -1f,
        val outputFps: Float = -1f,
        val interpFps: Float = -1f,
        val videoW: Int = 0,
        val videoH: Int = 0,
        val videoCodec: String = "",
        val videoBitrate: Int = -1,
        val audioBitrate: Int = -1,
        /** بیت‌ریت از برآورد بایت‌های بارگذاری‌شده آمده، نه از ترک */
        val videoBitrateApprox: Boolean = false,
        val audioBitrateApprox: Boolean = false,
        val decoderSoftware: Boolean? = null,
        val decoderName: String = "",
        val droppedFrames: Long = -1,
        val interpActive: Boolean = false,
        val flowMs: Double = -1.0,
        val drawMs: Double = -1.0,
        val maskMs: Double = -1.0,
        val fillMs: Double = -1.0,
        val censusTier: Int = -1,
        val internalW: Int = 0,
        val internalH: Int = 0,
        val internalCapped: Boolean = false,
        val bufferSec: Float = -1f
    )

    private fun fps(v: Float): String =
        if (v > 0f && v.isFinite()) "%.1f".format(v) else "—"

    private fun ms(v: Double): String =
        if (v >= 0.0 && v.isFinite()) "%.1f".format(v) else "—"

    /** بیت‌ریت خوانا: مگابیت/کیلوبیت بر ثانیه؛ ناموجود «—» */
    fun bitrate(bps: Int): String = when {
        bps <= 0 -> "—"
        bps >= 1_000_000 -> "%.2f Mb/s".format(bps / 1_000_000f)
        bps >= 1_000 -> "%d kb/s".format(bps / 1_000)
        else -> "$bps b/s"
    }

    /** بیت‌ریت با برچسب «تقریبی» وقتی از برآورد آمده باشد */
    fun bitrateLabel(bps: Int, approx: Boolean): String =
        if (bps > 0 && approx) "${bitrate(bps)} (${L10n.t("تقریبی")})" else bitrate(bps)

    /** بهترین بیت‌ریت واقعی ترک؛ هر سه ناموجود یعنی ‎-1‎ (استریم MKV) */
    fun trackBitrate(bitrate: Int, averageBitrate: Int, peakBitrate: Int): Int =
        maxOf(bitrate, averageBitrate, peakBitrate).takeIf { it > 0 } ?: -1

    /**
     * تقسیم بیت‌ریت کلی برآوردشده بین ویدیو و صدا: مقدار واقعی ترک
     * همیشه مقدم است؛ سهم نامعلوم از کلی کم می‌شود و «تقریبی» است.
     * اگر هر دو نامعلوم باشند کلی به ویدیو نسبت داده می‌شود تا مسیر
     * استریم عدد بدهد و صدا «—» می‌ماند (عدد ساختگی ساخته نمی‌شود).
     * خروجی: (ویدیو، تقریبی؟، صدا، تقریبی؟)
     */
    fun resolveBitrates(videoTrack: Int, audioTrack: Int,
                        overallEstimate: Int): IntArray {
        val overall = overallEstimate.takeIf { it > 0 } ?: -1
        var video = videoTrack; var videoApprox = 0
        var audio = audioTrack; var audioApprox = 0
        if (video <= 0 && overall > 0) {
            video = if (audio in 1 until overall) overall - audio else overall
            videoApprox = 1
        }
        if (audio <= 0 && overall > 0 && videoTrack > 0 && overall > videoTrack) {
            audio = overall - videoTrack
            audioApprox = 1
        }
        return intArrayOf(video, videoApprox, audio, audioApprox)
    }

    /**
     * خط‌های پوشش به زبان جاری. برچسب‌ها فارسی‌اند و در حالت انگلیسی
     * با [L10n.t] ترجمه می‌شوند؛ مقدارها همیشه لاتین و چپ‌به‌راست‌اند.
     */
    fun lines(s: Snapshot): List<String> {
        fun row(label: String, value: String) = "${L10n.t(label)}: $value"
        val out = mutableListOf<String>()
        out += row("فریم منبع", fps(s.sourceFps) + " fps")
        if (s.interpActive) {
            out += row("ورودی فریم‌ساز", fps(s.inputFps) + " fps")
            out += row("خروجی", fps(s.outputFps) + " fps")
            out += row("فریم میانی", fps(s.interpFps) + " fps")
        }
        out += row("رزولوشن",
            if (s.videoW > 0 && s.videoH > 0) "${s.videoW}×${s.videoH}" else "—")
        out += row("کدک ویدیو", s.videoCodec.ifBlank { "—" })
        out += row("بیت‌ریت ویدیو", bitrateLabel(s.videoBitrate, s.videoBitrateApprox))
        out += row("بیت‌ریت صدا", bitrateLabel(s.audioBitrate, s.audioBitrateApprox))
        val decoder = when (s.decoderSoftware) {
            true -> "SW"
            false -> "HW"
            null -> "—"
        }
        out += row("دیکدر",
            if (s.decoderName.isNotBlank()) "$decoder (${s.decoderName})" else decoder)
        out += row("فریم افتاده",
            if (s.droppedFrames >= 0) s.droppedFrames.toString() else "—")
        if (s.interpActive) {
            out += row("GPU حرکت/رسم", "${ms(s.flowMs)}/${ms(s.drawMs)} ms")
            out += row("GPU ماسک/پرکردن", "${ms(s.maskMs)}/${ms(s.fillMs)} ms")
            out += row("Census",
                if (s.censusTier >= 0) s.censusTier.toString() else "—")
            out += row("رزولوشن داخلی",
                if (s.internalW > 0 && s.internalH > 0)
                    "${s.internalW}×${s.internalH}" +
                        if (s.internalCapped) " (720p cap)" else ""
                else "—")
        }
        if (s.bufferSec >= 0f) {
            out += row("بافر", "%.1f s".format(s.bufferSec))
        }
        return out
    }
}

/**
 * برآورد زندهٔ بیت‌ریت کلی از بایت‌های بارگذاری‌شده (0.0.27): علت
 * خالی‌بودن بیت‌ریت در اطلاعات فنی این بود که برای استریم MKV
 * پیش‌رونده Format.bitrate/averageBitrate هر دو ‎-1‎ هستند. این
 * برآوردگر بایت‌های هر بارگذاری رسانه را جمع می‌کند و بر زمان رسانهٔ
 * بافرشده تقسیم می‌کند؛ سرعت دانلود نیست، نرخ خود رسانه است و برای
 * فایل محلی هم کار می‌کند. منطق خالص تا با تست واحد سنجیده شود.
 */
class OverallBitrateEstimator {
    private var anchorBytes = -1L
    private var anchorBufferedMs = -1L
    private var totalBytes = 0L
    private var estimateBps = -1.0

    /** برآورد فعلی بیت بر ثانیه؛ ‎-1‎ یعنی هنوز نمونهٔ کافی نیست */
    val estimate: Int get() = if (estimateBps > 0) estimateBps.toInt() else -1

    fun reset() {
        anchorBytes = -1L; anchorBufferedMs = -1L
        totalBytes = 0L; estimateBps = -1.0
    }

    /** جابه‌جایی موقعیت (seek): لنگر تازه، برآورد قبلی می‌ماند */
    fun onDiscontinuity() {
        anchorBytes = totalBytes; anchorBufferedMs = -1L
    }

    /**
     * یک بارگذاری رسانه تمام/لغو شد: [bytesLoaded] بایت خوانده شد و
     * پلیر تا [bufferedMs] میلی‌ثانیه از رسانه را بافر دارد.
     */
    fun onLoad(bytesLoaded: Long, bufferedMs: Long) {
        if (bytesLoaded <= 0 || bufferedMs < 0) return
        totalBytes += bytesLoaded
        if (anchorBufferedMs < 0) {
            anchorBytes = totalBytes; anchorBufferedMs = bufferedMs
            return
        }
        val deltaBytes = totalBytes - anchorBytes
        val deltaMs = bufferedMs - anchorBufferedMs
        if (deltaMs < 0) { // بافر عقب رفت (seek بدون رویداد): لنگر تازه
            anchorBytes = totalBytes; anchorBufferedMs = bufferedMs
            return
        }
        if (deltaMs < MIN_WINDOW_MS || deltaBytes <= 0) return
        val instant = deltaBytes * 8000.0 / deltaMs
        if (instant in 1_000.0..200_000_000.0) {
            estimateBps = if (estimateBps > 0)
                estimateBps * 0.5 + instant * 0.5 else instant
        }
        anchorBytes = totalBytes; anchorBufferedMs = bufferedMs
    }

    companion object {
        /** کمترین پنجرهٔ رسانه برای نمونهٔ قابل اعتماد */
        const val MIN_WINDOW_MS = 4_000L
    }
}
