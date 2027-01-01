package com.vivlume.media

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.view.Choreographer
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * فریم‌سازی واقعی با Optical Flow — فاز ۱ آزمایشی (۸ دی ۱۴۰۵، درخواست مرتضی).
 *
 * چرا خارج از زنجیرهٔ افکت Media3: آن زنجیره هر فریم را دقیقاً یک‌بار
 * پردازش می‌کند و نمی‌تواند فریم اضافه بسازد. این‌جا خروجی دیکدر (بعد
 * از همهٔ افکت‌های رنگ/LUT/CAS) به SurfaceTexture خودمان می‌رود، دو فریم
 * پشت‌سرهم نگه داشته می‌شوند، میدان حرکت دوطرفه روی GPU برآورد می‌شود
 * و با هر vsync نمایشگر یک فریم میانی واقعی روی TextureView پلیر کشیده
 * می‌شود. چون ExoPlayer فریم‌ها را تا ~۵۰ms زودتر از زمان نمایششان با
 * مُهر زمانی تحویل می‌دهد، معمولاً فریم بعدی از قبل در دست است و تأخیر
 * اضافه‌ای به تصویر (و ناهمگامی صدا) اضافه نمی‌شود.
 */

/** منطق خالص واجد شرایط بودن ویدیو (قابل تست واحد) */
object FrameInterpolation {
    /** سقف فاز ۱: تا 1080p (کمی جا برای 1920×1088) */
    const val MAX_PIXELS = 1920L * 1088L

    /**
     * سقف رزولوشن داخلی فریم‌سازی (0.0.25): بودجهٔ پیکسلی 720p. روی
     * گوشی مرتضی استریم 1920×800 با رزولوشن کامل به ۱۰ تا ۱۲ فریم سقوط
     * می‌کرد؛ حالا داخل فریم‌ساز حداکثر همین بودجه پردازش می‌شود و
     * TextureView تصویر را تا قاب بزرگ می‌کند. ویدیوی 720p و پایین‌تر
     * دست نمی‌خورد.
     */
    const val MAX_INTERNAL_PIXELS = 1280L * 720L

    /** آیا این اندازه برای فریم‌سازی داخلی کوچک می‌شود؟ (سقف 720p، 0.0.25) */
    fun isCapped(width: Int, height: Int): Boolean =
        width > 0 && height > 0 &&
            width.toLong() * height.toLong() > MAX_INTERNAL_PIXELS

    /**
     * اندازهٔ نامعلوم واجد شرایط نیست (0.0.6): Media3 برای سطح بدون اندازه
     * خطای 7001 «width -1» می‌داد؛ مسیر با رسیدن اندازه دوباره بررسی می‌شود
     */
    fun eligible(width: Int, height: Int, hdr: Boolean): Boolean {
        if (hdr) return false
        if (width <= 0 || height <= 0) return false
        return width.toLong() * height.toLong() <= MAX_PIXELS
    }

    /** تأخیر نمایش = یک دورهٔ فریم منبع (پیش‌فرض ۲۴ فریم: ۴۲ms)، بین ۱۷ و ۵۰ms */
    fun presentationDelayMs(frameRate: Float): Int {
        val fps = if (frameRate in 10f..120f) frameRate else 24f
        return (1000f / fps).roundToInt().coerceIn(17, 50)
    }

    /**
     * اندازهٔ ذخیرهٔ فریم داخلی؛ زوج و حداکثر بودجهٔ 720p
     * ([MAX_INTERNAL_PIXELS]) با حفظ نسبت (0.0.25)
     */
    fun storageSize(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 1280 to 720
        var w = width.toDouble(); var h = height.toDouble()
        val px = w * h
        if (px > MAX_INTERNAL_PIXELS) {
            val s = sqrt(MAX_INTERNAL_PIXELS / px)
            w *= s; h *= s
        }
        val ew = (w.roundToInt() / 2 * 2).coerceAtLeast(16)
        val eh = (h.roundToInt() / 2 * 2).coerceAtLeast(16)
        return ew to eh
    }
}

/** انتخاب حالت نمایشگر برای حالت دو برابر (منطق خالص، قابل تست واحد) */
object InterpDisplayModes {
    /** کمترین نرخی که مضرب صحیح target است (±۱٪)؛ null اگر نباشد */
    fun pick(modes: List<Pair<Int, Float>>, target: Float): Pair<Int, Float>? {
        if (target <= 0f) return null
        return modes.filter { (_, hz) ->
            val k = Math.round(hz / target)
            k >= 1 && kotlin.math.abs(hz - k * target) <= target * k * 0.01f
        }.minByOrNull { it.second }
    }
}

/** فریم در صف با مُهر زمانی نمایش (نانوثانیه، ساعت System.nanoTime) */
data class PacedFrame(val id: Int, val tsNs: Long)

/** تصمیم نمایش: فقط a (b=-1) یا ترکیب a→b با alpha */
data class PaceDecision(val a: Int, val b: Int, val alpha: Float)

/** انتخاب فریم‌های دو طرف زمان هدف (منطق خالص، قابل تست واحد) */
object FramePacer {
    /**
     * حالت دو برابر (0.0.10): فقط فریم اصلی و فریم دقیقاً وسط (alpha=0.5)؛
     * میدان حرکت متقارن دقیقاً برای وسط برآورد شده، پس خطا کمتر است
     */
    fun quantizeDouble(d: PaceDecision?): PaceDecision? {
        if (d == null || d.b < 0) return d
        return when {
            d.alpha < 0.25f -> PaceDecision(d.a, -1, 0f)
            d.alpha < 0.75f -> PaceDecision(d.a, d.b, 0.5f)
            else -> PaceDecision(d.b, -1, 0f)
        }
    }

    /** نرخ منبع نزدیک نرخ نمایشگر (کمتر از ۱٫۲۵ برابر vsync) = بدون فریم‌سازی */
    const val NEAR_DISPLAY_RATE = 1.25
    /** فاصلهٔ بیش از این (کمتر از ۱۰ فریم بر ثانیه / وقفه) = بدون فریم‌سازی */
    const val MAX_PERIOD_NS = 100_000_000L
    const val SNAP = 0.02f

    fun pick(frames: List<PacedFrame>, targetNs: Long, vsyncNs: Long): PaceDecision? {
        if (frames.isEmpty()) return null
        var ai = -1
        for (i in frames.indices) if (frames[i].tsNs <= targetNs) ai = i
        if (ai == -1) return PaceDecision(frames[0].id, -1, 0f)
        if (ai == frames.lastIndex) return PaceDecision(frames[ai].id, -1, 0f)
        val a = frames[ai]; val b = frames[ai + 1]
        val period = b.tsNs - a.tsNs
        if (period <= 0) return PaceDecision(b.id, -1, 0f)
        if (period < vsyncNs * NEAR_DISPLAY_RATE || period > MAX_PERIOD_NS)
            return PaceDecision(a.id, -1, 0f)
        val alpha = ((targetNs - a.tsNs).toDouble() / period).toFloat().coerceIn(0f, 1f)
        if (alpha < SNAP) return PaceDecision(a.id, -1, 0f)
        if (alpha > 1f - SNAP) return PaceDecision(b.id, -1, 0f)
        return PaceDecision(a.id, b.id, alpha)
    }
}

/**
 * نگاشت مُهر زمانی SurfaceTexture به زمان نمایش. دیکدر سخت‌افزاری مُهر
 * ساعت System.nanoTime می‌دهد (همان زمان نمایش مدنظر ExoPlayer)؛ برای
 * مسیرهایی که مُهر معتبر نمی‌دهند (مثلاً بعضی دیکدرهای نرم‌افزاری) زمان
 * رسیدن + یک دورهٔ فریم با هموارسازی روی شبکهٔ منظم استفاده می‌شود.
 */
class FrameClock {
    private var lastEffective = 0L
    private var lastArrival = 0L
    var periodNs = 41_666_667L
        private set
    var usingArrival = false
        private set

    fun reset() { lastEffective = 0L; lastArrival = 0L }

    fun effective(rawTsNs: Long, arrivalNs: Long): Long {
        if (lastArrival > 0) {
            val d = arrivalNs - lastArrival
            if (d in 4_000_000L..100_000_000L) periodNs = (periodNs * 7 + d) / 8
        }
        lastArrival = arrivalNs
        val eff = if (rawTsNs > 0 && abs(rawTsNs - arrivalNs) < 1_000_000_000L) {
            usingArrival = false
            rawTsNs
        } else {
            usingArrival = true
            val candidate = arrivalNs + periodNs
            val predicted = lastEffective + periodNs
            if (lastEffective > 0 && abs(candidate - predicted) < periodNs / 2)
                (predicted * 0.8 + candidate * 0.2).toLong()
            else candidate
        }
        lastEffective = eff
        return eff
    }
}

/**
 * آشکارساز برش صحنه (0.0.22، مرحلهٔ اول کاهش هاله): از آمار سطح درشت
 * (میانگین خطای بهترین تطبیق، کسر بلوک‌های بد و جابه‌جایی روشنایی میانگین)
 * تصمیم می‌گیرد؛ آستانه نسبت به میانهٔ جاری است تا پن سریع و ورزشی با
 * برش اشتباه گرفته نشود. هنگام برش فریم میانی ساخته نمی‌شود و تاریخچه
 * ریست می‌شود تا جفت بعدی با خط مبنای تازه سنجیده شود.
 */
class SceneCutDetector {
    private val history = mutableListOf<Float>()

    fun reset() { history.clear() }

    fun evaluate(meanSad: Float, badFraction: Float, lumaShift: Float): Boolean {
        if (!meanSad.isFinite() || !badFraction.isFinite() || !lumaShift.isFinite()) return false
        val median = if (history.isEmpty()) null else history.sorted()[history.size / 2]
        val relative = median == null || meanSad > maxOf(0.055f, median * 2.8f + 0.015f)
        val cut = badFraction >= 0.52f && meanSad >= 0.065f && relative &&
            (lumaShift >= 0.025f || badFraction >= 0.72f)
        if (cut) history.clear()
        else {
            history.add(meanSad)
            if (history.size > 24) history.removeAt(0)
        }
        return cut
    }
}

/**
 * وزن‌های ترکیب فریم میانی (0.0.22): همان فرمول‌های شیدر رسم، این‌جا به
 * صورت منطق خالص تا با تست واحد سنجیده شوند. هاله بیشتر مشکل دیده‌شدن
 * است: دور جسم متحرک پس‌زمینهٔ درست فقط در یکی از دو فریم هست، پس ترکیب
 * متقارن با alpha ثابت رنگ سطح اشتباه را قاطی می‌کند.
 */
object InterpBlend {
    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** اعتماد از خطای تطبیق روشنایی در یک‌چهارم رزولوشن */
    fun confidenceFromResidual(residual: Float): Float =
        1f - smoothstep(0.04f, 0.16f, residual)

    /**
     * ریسک هالهٔ پس‌زمینهٔ روشن یکدست (0.0.23): آسمان و دیوار سفید بافت
     * ندارند، پس خطای تطبیق و Census هر دو فریب می‌خورند و اعتماد ماسک
     * بی‌دلیل بالا می‌ماند. ریسک فقط وقتی بالا می‌رود که هر سه با هم
     * باشند: روشنایی بالا، بافت محلی کم و گرادیان میدان حرکت (مرز حرکت).
     * آسمان ثابت یا صحنهٔ روشن بدون جسم متحرک گرادیان ندارد و ریسکش صفر
     * می‌ماند تا روانی از بین نرود. flowGradient اختلاف بردار همسایه‌ها
     * در پیکسل تمام‌رزولوشن است.
     */
    fun brightUniformRisk(luma: Float, textureRange: Float, flowGradient: Float): Float {
        if (!luma.isFinite() || !textureRange.isFinite() || !flowGradient.isFinite()) return 0f
        val bright = smoothstep(0.60f, 0.85f, luma)
        val uniform = 1f - smoothstep(0.015f, 0.09f, textureRange)
        val boundary = smoothstep(1.5f, 6.0f, flowGradient)
        return bright * uniform * boundary
    }

    /**
     * ریسک هالهٔ کنتراست دوطرفه (0.0.25، مرحلهٔ سوم): بازخورد مرتضی روی
     * 0.0.24 این بود که هاله فقط پس‌زمینهٔ روشن نیست؛ جسم تیره جلوی
     * آسمان/نور و جسم سفید جلوی پس‌زمینهٔ تیره‌تر هم هاله می‌دهد.
     * [edgeContrast] اختلاف میانگین روشنایی دو طرف لبه است (ستون چپ در
     * برابر راست یا ردیف بالا در برابر پایین در همسایگی ۳×۳ یک‌چهارم
     * رزولوشن)؛ در بافت شلوغ میانگین دو طرف نزدیک است و ریسک ساخته
     * نمی‌شود، ولی لبهٔ تمیز پرکنتراست در هر دو جهت (تیره‌به‌روشن و
     * روشن‌به‌تیره) همان حفاظتی را می‌گیرد که آسمان روشن می‌گرفت.
     * ریسک نهایی بیشینهٔ این و [brightUniformRisk] است.
     */
    fun contrastRisk(luma: Float, textureRange: Float, flowGradient: Float,
                     edgeContrast: Float): Float {
        if (!edgeContrast.isFinite() || !flowGradient.isFinite()) return 0f
        val boundary = smoothstep(1.5f, 6.0f, flowGradient)
        val contrast = smoothstep(0.08f, 0.30f, kotlin.math.abs(edgeContrast))
        return maxOf(brightUniformRisk(luma, textureRange, flowGradient),
            boundary * contrast)
    }

    /**
     * پهنای نوار انسداد جهت‌دار (0.0.25) در تکسل یک‌چهارم رزولوشن:
     * نوار تازه‌آشکار/پنهان‌شده به اندازهٔ اختلاف جابه‌جایی دو طرف مرز
     * (گرادیان میدان حرکت) پهن است و ماسک در جهت حرکت تا همین اندازه
     * گشاد می‌شود، نه یکدست در همهٔ جهت‌ها. کف یک تکسل و سقف پنج تکسل
     * (۲۰ پیکسل اصلی) تا حرکت تند ماسک را روی کل تصویر پهن نکند.
     */
    fun directionalBandWidth(flowGradient: Float, displacement: Float): Float {
        if (!flowGradient.isFinite() || !displacement.isFinite()) return 1f
        val fromBoundary = flowGradient * 0.75f
        val fromMotion = kotlin.math.abs(displacement) * 0.5f
        return maxOf(fromBoundary, minOf(fromMotion, 2.5f)).coerceIn(1f, 5f)
    }

    /** اعتماد ماسک با ریسک هاله/بافت: خطای کم دیگر اعتماد کامل نمی‌دهد */
    fun confidenceWithTexture(residual: Float, haloRisk: Float): Float =
        confidenceFromResidual(residual) * (1f - 0.78f * haloRisk.coerceIn(0f, 1f))

    /**
     * دیده‌شدن از واگرایی میدان حرکت: گسترش (واگرایی مثبت) یعنی پس‌زمینه
     * تازه آشکار می‌شود و فقط در فریم B هست؛ فشردگی یعنی پنهان‌شدن و فقط
     * فریم A معتبر است. با خطای تطبیق دروازه‌بانی می‌شود تا زوم و چرخش
     * واقعی ترکیب را منحرف نکنند. خروجی ‎-1..1‎؛ مثبت یعنی اعتماد به B.
     */
    fun visibilityFromDivergence(divergence: Float, residual: Float, haloRisk: Float = 0f): Float {
        // در ناحیهٔ روشن یکدست خطای تطبیق پایین است و دروازهٔ خطا بسته
        // می‌ماند؛ ریسک هاله خودش دروازه را باز می‌کند تا ترکیب
        // نامتقارن آن‌جا هم به فریم درست تکیه کند
        val gate = maxOf(smoothstep(0.03f, 0.12f, residual),
            haloRisk.coerceIn(0f, 1f) * 0.9f)
        return (divergence * 0.55f).coerceIn(-1f, 1f) * gate
    }

    /** قدرت حذف فریم اشتباه در ترکیب نامتقارن؛ در ریسک روشن قوی‌تر است */
    fun asymmetryStrength(haloRisk: Float): Float =
        0.92f + 0.065f * haloRisk.coerceIn(0f, 1f)

    /** وزن‌های نامتقارن دو فریم؛ جمعشان یک است */
    fun frameWeights(alpha: Float, visibility: Float, haloRisk: Float = 0f): Pair<Float, Float> {
        val strength = asymmetryStrength(haloRisk)
        val vA = 1f - maxOf(visibility, 0f) * strength
        val vB = 1f - maxOf(-visibility, 0f) * strength
        val wA = (1f - alpha) * vA
        val wB = alpha * vB
        val sum = wA + wB
        if (sum <= 0f) return (1f - alpha) to alpha
        return (wA / sum) to (wB / sum)
    }

    /** سهم نامزد دوم در ترکیب نرم؛ سقف دارد تا شبح دو لبه ساخته نشود */
    fun softSecondShare(bestErr: Float, secondErr: Float): Float {
        if (!secondErr.isFinite() || secondErr <= bestErr) return 0.30f
        return 0.30f * kotlin.math.exp(-(secondErr - bestErr) / 0.045f)
    }

    /**
     * وزن بذر پر کردن پس‌زمینه (0.0.24): تکسل مطمئن بذر است و بردارش به
     * ناحیهٔ کم‌اعتماد پخش می‌شود؛ تکسل کم‌اعتماد یا پرریسک بذر نیست تا
     * بردار جسم جلویی خودش را به پس‌زمینه تحمیل نکند
     */
    fun backgroundSeedWeight(maskConfidence: Float, haloRisk: Float): Float {
        if (!maskConfidence.isFinite() || !haloRisk.isFinite()) return 0f
        return smoothstep(0.45f, 0.85f, maskConfidence) *
            (1f - 0.85f * haloRisk.coerceIn(0f, 1f))
    }

    /**
     * قدرت نمونه‌برداری تک‌فریمی با جریان پرشدهٔ پس‌زمینه (0.0.24):
     * فقط جایی که ماسک بد یا ریسک هاله بالا است و جهت دیده‌شدن معلوم
     * است؛ جای مطمئن دست نمی‌خورد تا روانی حفظ شود
     */
    fun backgroundFillStrength(maskConfidence: Float, haloRisk: Float,
                               visibility: Float, fillTrust: Float): Float {
        if (!maskConfidence.isFinite() || !haloRisk.isFinite() ||
            !visibility.isFinite() || !fillTrust.isFinite()) return 0f
        val badness = maxOf(1f - smoothstep(0.10f, 0.70f, maskConfidence),
            haloRisk.coerceIn(0f, 1f))
        val side = smoothstep(0.15f, 0.75f, kotlin.math.abs(visibility))
        return (badness * side * fillTrust.coerceIn(0f, 1f) * 0.9f).coerceIn(0f, 0.9f)
    }

    /**
     * وزن بزرگ‌کردن دوطرفهٔ مشترک میدان حرکت (0.0.24): فاصلهٔ مکانی و
     * اختلاف روشنایی با فریم راهنما؛ تکسل آن‌طرف لبه وزن ناچیز می‌گیرد
     * تا بردار جسم جلویی در پس‌زمینه پخش نشود
     */
    fun bilateralWeight(spatialDist2: Float, lumaDiff: Float): Float {
        if (!spatialDist2.isFinite() || !lumaDiff.isFinite()) return 0f
        val d = lumaDiff * 12f
        return kotlin.math.exp(-spatialDist2 * 0.9f) *
            (kotlin.math.exp(-d * d) + 0.001f)
    }

    /**
     * اعتماد نهایی رسم: خطای تمام‌رزولوشن × ماسک گشادشدهٔ یک‌چهارم
     * رزولوشن. در نوار پرریسک اگر جهت دیده‌شدن معلوم نباشد (0.0.25)
     * اعتماد باز هم کمتر می‌شود تا رسم به فریم نزدیک‌تر برگردد؛ لبه
     * تمیز می‌ماند حتی اگر آن تکه کمی کمتر روان شود.
     */
    fun drawConfidence(errConfidence: Float, maskConfidence: Float, haloRisk: Float = 0f,
                       visibility: Float = 0f): Float {
        val risk = haloRisk.coerceIn(0f, 1f)
        val uncertain = 1f - kotlin.math.abs(visibility).coerceIn(0f, 1f)
        return errConfidence * (0.15f + 0.85f * smoothstep(0.10f, 0.70f, maskConfidence)) *
            (1f - risk * (0.45f + 0.35f * uncertain)).coerceIn(0f, 1f)
    }
}

/**
 * عکس لحظه‌ای آمار فریم‌ساز برای پوشش اطلاعات فنی (0.0.25، حالت
 * پیشرفته). نرخ‌ها روی پنجرهٔ بین دو خواندن حساب می‌شوند؛ مقدار منفی
 * یعنی هنوز اندازه‌گیری نشده است.
 */
data class InterpStats(
    val inputFps: Float, val outputFps: Float, val interpFps: Float,
    val flowMs: Double, val drawMs: Double, val maskMs: Double, val fillMs: Double,
    val censusTier: Int, val internalW: Int, val internalH: Int,
    val capped: Boolean, val doubleRate: Boolean
)

/**
 * سیاست پلهٔ Census (0.0.34، منطق خالص قابل تست): پلهٔ بالاتر یعنی
 * Census سبک‌تر (۳ = سبک‌ترین). قبلاً اندازه‌گیری GPU هر ۴۸ فریم بود و
 * سه نمونهٔ اول نادیده گرفته می‌شد، پس رسیدن از پلهٔ ۱ به ۳ روی گوشی
 * مرتضی حدود ۱۵ ثانیه طول می‌کشید و تا آن وقت فریم‌ریت پایین بود.
 * حالا ابتدای پخش اندازه‌گیری متراکم است، اضافه‌بار زیاد دو پله یکجا
 * پایین می‌آورد و پلهٔ جاافتادهٔ دستگاه برای ویدیوی بعدی به یاد می‌ماند.
 */
object CensusTierPolicy {
    const val MAX_TIER = 3
    const val DEFAULT_TIER = 1
    /** نمونه‌های گرم‌شدن که نادیده گرفته می‌شوند (کامپایل شیدر) */
    const val WARMUP_SAMPLES = 1
    /** تا این نمونه یا پایداری، اندازه‌گیری متراکم ابتدای پخش است */
    const val FAST_SAMPLES = 12

    fun clamp(tier: Int): Int = tier.coerceIn(0, MAX_TIER)

    /** پلهٔ شروع: حافظهٔ دستگاه اگر معتبر است، وگرنه پیش‌فرض */
    fun startTier(remembered: Int): Int =
        if (remembered in 0..MAX_TIER) remembered else DEFAULT_TIER

    fun decide(current: Int, totalMs: Double, budgetMs: Double): Int {
        val cur = clamp(current)
        if (!totalMs.isFinite() || !budgetMs.isFinite() || budgetMs <= 0.0) return cur
        return when {
            totalMs > budgetMs * 1.6 -> clamp(cur + 2)
            totalMs > budgetMs -> clamp(cur + 1)
            totalMs < budgetMs * 0.65 -> clamp(cur - 1)
            else -> cur
        }
    }

    /** فاصلهٔ اندازه‌گیری میدان حرکت: متراکم در ابتدا، عادی بعد از جاافتادن */
    fun flowTimingEvery(samples: Int, stableSamples: Int): Int =
        if (samples < FAST_SAMPLES && stableSamples < 3) 6 else 48

    fun drawTimingEvery(samples: Int, stableSamples: Int): Int =
        if (samples < FAST_SAMPLES && stableSamples < 3) 12 else 120

    /** سطل رزولوشن داخلی برای حافظهٔ پله: SD یا HD (داخلی حداکثر 720p) */
    fun bucket(width: Int, height: Int): String {
        val (w, h) = FrameInterpolation.storageSize(width, height)
        return if (w.toLong() * h.toLong() <= 640L * 360L) "sd" else "hd"
    }
}

/**
 * رندرکنندهٔ فریم‌ساز روی نخ GL اختصاصی. ورودی: [inputSurface] (خروجی
 * ExoPlayer)؛ خروجی: SurfaceTexture همان TextureView پلیر از [setOutput].
 * هر خطای GL به [onError] (روی نخ اصلی) می‌رسد تا پلیر به مسیر عادی برگردد.
 */
class FrameInterpolator(
    initialRefreshHz: Float,
    private val onError: (String, Throwable?) -> Unit
) {
    private val thread = HandlerThread("VivlumeFrameInterp", Process.THREAD_PRIORITY_DISPLAY)
    private lateinit var gl: Handler
    private val mainHandler = Handler(android.os.Looper.getMainLooper())

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var config: EGLConfig? = null
    private var pbuffer: EGLSurface = EGL14.EGL_NO_SURFACE
    private var window: EGLSurface = EGL14.EGL_NO_SURFACE
    private var outputTarget: SurfaceTexture? = null
    private var outputGeneration = 0

    private var oesTex = 0
    private var inputTexture: SurfaceTexture? = null
    @Volatile var inputSurface: Surface? = null
        private set
    private val stMatrix = FloatArray(16)

    private var progCopy = 0; private var progLuma4 = 0; private var progDown2 = 0
    private var progCoarse = 0; private var progRefine = 0; private var progSmooth = 0; private var progOcc = 0; private var progCensus = 0
    private var progMask = 0; private var progMaskDilate = 0; private var progStats = 0
    private var progBgFill = 0
    private var progInterp = 0
    private var fbo = 0
    // کش مکان uniform/attribute (0.0.30): جست‌وجوی رشته‌ای هر فریم حذف شد
    private val uniformCache = HashMap<Pair<Int, String>, Int>()
    private val attribCache = HashMap<Pair<Int, String>, Int>()
    private val surfSizeW = IntArray(1)
    private val surfSizeH = IntArray(1)

    private fun uniform(prog: Int, name: String): Int =
        uniformCache.getOrPut(prog to name) { GLES20.glGetUniformLocation(prog, name) }

    private fun attrib(prog: Int, name: String): Int =
        attribCache.getOrPut(prog to name) { GLES20.glGetAttribLocation(prog, name) }
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder())
        .asFloatBuffer().apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    private class Slot {
        var tex = 0; var l4 = 0; var l8 = 0; var l16 = 0; var flow = 0; var occ = 0
        var c4 = 0; var c8 = 0; var c16 = 0; var mask = 0; var bg = 0
        var id = -1; var ts = 0L; var used = false
        var prevId = -1; var hasFlow = false; var hasOcc = false; var hasCensus = false
        /** برش صحنه بین فریم قبلی و این فریم: فریم میانی ساخته نمی‌شود */
        var cutBefore = false
    }
    private val slots = Array(4) { Slot() }
    private var coarseTex = 0; private var midTex = 0; private var refineTex = 0; private var statsTex = 0
    private val cutDetector = SceneCutDetector()
    private var lastCutLogNs = 0L
    private var fwdC = 0; private var fwdM = 0; private var bwdC = 0; private var bwdM = 0
    @Volatile private var storeW = 0; @Volatile private var storeH = 0
    @Volatile private var storeCapped = false
    private var l4W = 0; private var l4H = 0; private var l8W = 0; private var l8H = 0
    private var l16W = 0; private var l16H = 0
    private var wantW = 0; private var wantH = 0
    private var nextId = 0
    private val clock = FrameClock()
    private var lastFrameId = -1

    private var choreographer: Choreographer? = null
    private var callbackPosted = false
    @Volatile private var nominalVsyncNs = (1_000_000_000.0 / initialRefreshHz.coerceIn(24f, 240f)).toLong()
    /** حالت دو برابر: ۲۴→۴۸، ۳۰→۶۰ */
    @Volatile var doubleRate = false
    /** پلهٔ Census جاافتادهٔ همین دستگاه/رزولوشن از جلسهٔ قبل (0.0.34)؛ منفی یعنی نداریم */
    @Volatile var rememberedTier = -1
    /** هر تغییر پله برای ذخیره در تنظیمات خبر داده می‌شود */
    @Volatile var onTierChanged: ((Int) -> Unit)? = null

    /** نرخ نمایشگر عوض شد (مثلاً با انتخاب حالت ۹۶/۱۲۰ هرتز) */
    fun setRefreshHz(hz: Float) {
        val ns = (1_000_000_000.0 / hz.coerceIn(24f, 240f)).toLong()
        nominalVsyncNs = ns
        if (!released) gl.post { vsyncNs = ns }
    }
    private var vsyncNs = nominalVsyncNs
    /**
     * تأخیر نمایش (0.0.7): تصویر به اندازهٔ یک دورهٔ فریم منبع عقب‌تر
     * نمایش داده می‌شود تا فریم بعدی همیشه در دست باشد؛ صدا هم در پلیر
     * به همین اندازه عقب می‌رود تا همگام بماند
     */
    @Volatile var presentationDelayNs: Long = 0L
    private var lastVsync = 0L
    private var lastDrawn: PaceDecision? = null
    private var forceDraw = true
    @Volatile private var failed = false
    @Volatile private var released = false

    // آمار برای لاگ
    private var statFrames = 0; private var statInterp = 0; private var statDraws = 0; private var statCuts = 0
    // شمارندهٔ جدا برای پوشش اطلاعات فنی (0.0.25)؛ لاگ ۱۰ ثانیه‌ای
    // شمارندهٔ خودش را ریست می‌کند و نباید پنجرهٔ پوشش را خراب کند
    @Volatile private var ovFrames = 0; @Volatile private var ovDraws = 0; @Volatile private var ovInterp = 0
    @Volatile private var ovSinceNs = 0L
    @Volatile private var ovInputFps = -1f; @Volatile private var ovOutputFps = -1f; @Volatile private var ovInterpFps = -1f
    private var statSince = 0L
    private var firstFrameLogged = false

    @Volatile private var startState = 0 // ۰ شروع‌نشده ۱ در حال شروع ۲ آماده ۳ خطا
    val isReady: Boolean get() = startState == 2

    /**
     * شروع ناهمگام نخ GL (0.0.30): نخ اصلی قفل نمی‌شود؛ سطح ورودی با
     * [onReady] روی نخ اصلی تحویل داده می‌شود. خطا یا timeout سه‌ثانیه‌ای
     * نخ GL را می‌بندد و [onError] را صدا می‌زند تا پخش عادی ادامه یابد.
     */
    fun startAsync(onReady: (Surface) -> Unit) {
        if (startState == 2) { inputSurface?.let(onReady); return }
        if (startState == 1 || released) return
        startState = 1
        thread.start()
        gl = Handler(thread.looper)
        val timeout = Runnable {
            if (startState == 1) {
                startState = 3
                fail("راه‌اندازی GL", IllegalStateException("راه‌اندازی GL فریم‌ساز طول کشید"))
                release()
            }
        }
        mainHandler.postDelayed(timeout, 3_000)
        gl.post {
            try {
                initGl()
                val surface = inputSurface
                    ?: throw IllegalStateException("سطح ورودی فریم‌ساز ساخته نشد")
                mainHandler.post {
                    mainHandler.removeCallbacks(timeout)
                    if (startState == 1 && !released) {
                        startState = 2
                        onReady(surface)
                    }
                }
            } catch (t: Throwable) {
                mainHandler.post {
                    mainHandler.removeCallbacks(timeout)
                    if (startState == 1) {
                        startState = 3
                        fail("راه‌اندازی GL", t)
                        release()
                    }
                }
            }
        }
    }

    fun setVideoSize(width: Int, height: Int) {
        if (released) return
        gl.post { wantW = width; wantH = height; if (!failed) ensureStorage() }
    }

    /**
     * آمار لحظه‌ای برای پوشش اطلاعات فنی (0.0.25)؛ از نخ اصلی صدا زده
     * می‌شود. نرخ‌ها از شمارنده‌های جدا روی پنجرهٔ بین دو خواندن
     * (حداقل ~۰٫۴ ثانیه) حساب می‌شوند تا با لاگ ۱۰ ثانیه‌ای قاطی نشوند.
     */
    fun statsSnapshot(): InterpStats {
        val now = System.nanoTime()
        val since = ovSinceNs
        if (since == 0L) {
            ovSinceNs = now; ovFrames = 0; ovDraws = 0; ovInterp = 0
        } else if (now - since >= 400_000_000L) {
            val secs = (now - since) / 1e9f
            ovInputFps = ovFrames / secs
            ovOutputFps = ovDraws / secs
            ovInterpFps = ovInterp / secs
            ovSinceNs = now; ovFrames = 0; ovDraws = 0; ovInterp = 0
        }
        return InterpStats(ovInputFps, ovOutputFps, ovInterpFps,
            flowMs, drawMs, maskMs, fillMs, censusTier,
            storeW, storeH, storeCapped, doubleRate)
    }

    /** پاک‌کردن صف فریم‌ها و شروع ارزیابی پله از پلهٔ به‌یادمانده (0.0.34) */
    fun reset() {
        if (released) return
        gl.post {
            clearFrames(); clock.reset()
            censusTier = CensusTierPolicy.startTier(rememberedTier)
            adaptSamples = 0; adaptStable = 0
            flowTimingCounter = 0; drawTimingCounter = 0
            flowMs = -1.0; drawMs = -1.0
            adaptStartNs = System.nanoTime()
            AppLog.i("Interp", "سطح Census شروع: $censusTier " +
                if (rememberedTier in 0..CensusTierPolicy.MAX_TIER) "(از حافظهٔ دستگاه)"
                else "(پیش‌فرض؛ ارزیابی سریع ابتدای پخش)")
        }
    }

    /**
     * اتصال خروجی ناهمگام است؛ قطع (null) انتظار محدود دارد تا سطح
     * TextureView واقعاً آزاد شود و ExoPlayer بتواند همان را بگیرد.
     */
    fun setOutput(target: SurfaceTexture?) {
        if (released || startState == 0) return
        val latch = if (target == null) CountDownLatch(1) else null
        gl.post {
            try {
                outputGeneration++
                destroyWindow()
                outputTarget = target
                if (target != null && !failed) tryCreateWindow(outputGeneration, 0)
            } catch (t: Throwable) { fail("اتصال خروجی", t) }
            latch?.countDown()
        }
        latch?.await(1500, TimeUnit.MILLISECONDS)
    }

    /** آزادسازی ناهمگام: پاک‌سازی GL روی نخ خودش و بعد بستن همان نخ */
    fun release() {
        if (released) return
        released = true
        if (startState == 0) return
        try {
            gl.post {
                try { releaseGl() } catch (_: Throwable) { }
                thread.quitSafely()
            }
        } catch (_: Exception) {
            thread.quitSafely()
        }
    }

    // ---------------- نخ GL ----------------

    private fun initGl() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val ver = IntArray(2)
        if (!EGL14.eglInitialize(display, ver, 0, ver, 1)) throw IllegalStateException("eglInitialize")
        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE)
        val configs = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, n, 0) || n[0] == 0)
            throw IllegalStateException("پیکربندی OpenGL ES 3 پیدا نشد")
        config = configs[0]
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        if (context == EGL14.EGL_NO_CONTEXT) throw IllegalStateException("ساخت کانتکست GLES3 ناموفق بود")
        pbuffer = EGL14.eglCreatePbufferSurface(display, config,
            intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        makeCurrent(pbuffer)

        progCopy = program(VS_100_ST, FS_COPY_OES)
        progLuma4 = program(VS_300, FS_LUMA4)
        progDown2 = program(VS_300, FS_DOWN2)
        progCoarse = program(VS_300, FS_COARSE)
        progRefine = program(VS_300, FS_REFINE)
        progSmooth = program(VS_300, FS_SMOOTH)
        progOcc = program(VS_300, FS_OCC)
        progCensus = program(VS_300, FS_CENSUS)
        progMask = program(VS_300, FS_MASK)
        progMaskDilate = program(VS_300, FS_MASK_DILATE)
        progStats = program(VS_300, FS_STATS)
        progBgFill = program(VS_300, FS_BG_FILL)
        progInterp = program(VS_300, FS_INTERP)
        val ids = IntArray(1)
        GLES20.glGenFramebuffers(1, ids, 0); fbo = ids[0]
        initStatsPbos()

        GLES20.glGenTextures(1, ids, 0); oesTex = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val st = SurfaceTexture(oesTex)
        st.setOnFrameAvailableListener({ onFrameAvailable() }, gl)
        inputTexture = st
        inputSurface = Surface(st)
        choreographer = Choreographer.getInstance()
        ensureStorage()
        statSince = System.nanoTime()
    }

    private fun makeCurrent(s: EGLSurface) {
        if (!EGL14.eglMakeCurrent(display, s, s, context)) throw IllegalStateException("eglMakeCurrent")
    }

    private fun tryCreateWindow(generation: Int, attempt: Int) {
        if (released || failed || generation != outputGeneration) return
        val target = outputTarget ?: return
        applyOutputBufferSize()
        val s = try {
            EGL14.eglCreateWindowSurface(display, config, target, intArrayOf(EGL14.EGL_NONE), 0)
        } catch (t: Throwable) { EGL14.EGL_NO_SURFACE }
        if (s == null || s == EGL14.EGL_NO_SURFACE) {
            // ExoPlayer ممکن است هنوز به این سطح وصل باشد؛ کمی بعد دوباره
            if (attempt < 30) gl.postDelayed({ tryCreateWindow(generation, attempt + 1) }, 50)
            else fail("ساخت سطح خروجی", IllegalStateException("eglCreateWindowSurface: 0x" +
                Integer.toHexString(EGL14.eglGetError())))
            return
        }
        window = s
        makeCurrent(window)
        AppLog.i("Interp", "سطح خروجی فریم‌ساز وصل شد (تلاش ${attempt + 1})")
        forceDraw = true
        schedule()
    }

    /**
     * بافر خروجی هم‌اندازهٔ ویدیو (0.0.8): قبلاً با اندازهٔ صفحه (مثلاً
     * 2262×1080) رسم می‌شد و GPU ضعیف (Adreno 610) با ۶۰ بار در ثانیه
     * فریم‌سازی در این اندازه از نفس می‌افتاد و فریم‌های ورودی هم دور
     * ریخته می‌شد. TextureView خودش تصویر را تا اندازهٔ قاب بزرگ می‌کند.
     */
    private fun applyOutputBufferSize() {
        val target = outputTarget ?: return
        if (storeW > 0 && storeH > 0) target.setDefaultBufferSize(storeW, storeH)
    }

    /** TextureView در تغییر اندازه بافر را به اندازهٔ قاب برمی‌گرداند؛ دوباره هم‌اندازهٔ ویدیو شود */
    fun refreshOutputSize() {
        if (released) return
        gl.post { if (!failed) { applyOutputBufferSize(); forceDraw = true; schedule() } }
    }

    private fun destroyWindow() {
        if (window != EGL14.EGL_NO_SURFACE) {
            makeCurrent(pbuffer)
            EGL14.eglDestroySurface(display, window)
            window = EGL14.EGL_NO_SURFACE
        }
    }

    private fun ensureStorage() {
        val (w, h) = FrameInterpolation.storageSize(wantW, wantH)
        if (w == storeW && h == storeH && slots[0].tex != 0) return
        deleteStorage()
        storeW = w; storeH = h
        // اندازهٔ بافر سطح ورودی؛ پیش‌فرض SurfaceTexture یک‌در‌یک است و
        // خط لولهٔ افکت Media3 با همین اندازه رندر می‌کند
        inputTexture?.setDefaultBufferSize(w, h)
        applyOutputBufferSize()
        l4W = (w + 3) / 4; l4H = (h + 3) / 4
        l8W = (l4W + 1) / 2; l8H = (l4H + 1) / 2
        l16W = (l8W + 1) / 2; l16H = (l8H + 1) / 2
        for (s in slots) {
            s.tex = tex(storeW, storeH, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_LINEAR)
            s.l4 = tex(l4W, l4H, GLES30.GL_R8, GLES30.GL_RED, GLES20.GL_LINEAR)
            s.l8 = tex(l8W, l8H, GLES30.GL_R8, GLES30.GL_RED, GLES20.GL_LINEAR)
            s.l16 = tex(l16W, l16H, GLES30.GL_R8, GLES30.GL_RED, GLES20.GL_LINEAR)
            s.flow = tex(l4W, l4H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_NEAREST)
            s.occ = tex(l8W, l8H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_LINEAR)
            s.c4 = tex(l4W, l4H, GLES30.GL_R8, GLES30.GL_RED, GLES20.GL_NEAREST)
            s.c8 = tex(l8W, l8H, GLES30.GL_R8, GLES30.GL_RED, GLES20.GL_NEAREST)
            s.c16 = tex(l16W, l16H, GLES30.GL_R8, GLES30.GL_RED, GLES20.GL_NEAREST)
            s.mask = tex(l4W, l4H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_LINEAR)
            s.bg = tex(l4W, l4H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_LINEAR)
        }
        coarseTex = tex(l16W, l16H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_NEAREST)
        midTex = tex(l8W, l8H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_NEAREST)
        fwdC = tex(l16W, l16H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_NEAREST)
        fwdM = tex(l8W, l8H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_NEAREST)
        bwdC = tex(l16W, l16H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_NEAREST)
        bwdM = tex(l8W, l8H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_NEAREST)
        refineTex = tex(l4W, l4H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_NEAREST)
        statsTex = tex(STATS_W, STATS_H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_NEAREST)
        clearFrames()
        storeCapped = FrameInterpolation.isCapped(wantW, wantH)
        AppLog.i("Interp", "حافظهٔ فریم‌ساز: ${storeW}×$storeH (ویدیو ${wantW}×$wantH) " +
            "میدان حرکت ${l4W}×$l4H " +
            if (storeCapped) "داخلی با سقف 720p محدود شد" else "داخلی بدون محدودیت")
    }

    private fun deleteStorage() {
        val list = mutableListOf<Int>()
        for (s in slots) { list += listOf(s.tex, s.l4, s.l8, s.l16, s.flow, s.occ, s.c4, s.c8, s.c16, s.mask, s.bg); s.tex = 0; s.l4 = 0; s.l8 = 0; s.l16 = 0; s.flow = 0; s.occ = 0; s.c4 = 0; s.c8 = 0; s.c16 = 0; s.mask = 0; s.bg = 0 }
        list += listOf(coarseTex, midTex, refineTex, fwdC, fwdM, bwdC, bwdM, statsTex); coarseTex = 0; midTex = 0; refineTex = 0; fwdC = 0; fwdM = 0; bwdC = 0; bwdM = 0; statsTex = 0
        val ids = list.filter { it != 0 }.toIntArray()
        if (ids.isNotEmpty()) GLES20.glDeleteTextures(ids.size, ids, 0)
    }

    private fun clearFrames() {
        for (s in slots) { s.used = false; s.id = -1; s.hasFlow = false; s.hasOcc = false; s.hasCensus = false; s.cutBefore = false; s.prevId = -1 }
        clearPendingStats()
        cutDetector.reset()
        lastFrameId = -1
        lastDrawn = null
        forceDraw = true
    }

    private fun tex(w: Int, h: Int, internal: Int, format: Int, filter: Int): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, internal, w, h, 0, format, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, filter)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, filter)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    private fun onFrameAvailable() {
        if (released || failed) return
        try {
            val st = inputTexture ?: return
            st.updateTexImage()
            st.getTransformMatrix(stMatrix)
            val arrival = System.nanoTime()
            val ts = clock.effective(st.timestamp, arrival)
            val prev = slots.filter { it.used && it.id == lastFrameId }.firstOrNull()
            // seek یا وقفه: پرش زمانی بزرگ یا عقب‌گرد = صف تازه
            if (prev != null && (ts < prev.ts - 1_000_000L || ts - prev.ts > 300_000_000L)) {
                clearFrames()
            }
            val prevAfter = if (lastFrameId >= 0) slots.firstOrNull { it.used && it.id == lastFrameId } else null
            val slot = slots.firstOrNull { !it.used } ?: slots.filter { it.used }.minByOrNull { it.ts }!!
            slot.used = true; slot.id = nextId++; slot.ts = ts; slot.hasFlow = false; slot.hasOcc = false; slot.hasCensus = false; slot.cutBefore = false
            slot.prevId = prevAfter?.id ?: -1
            copyInput(slot)
            buildPyramid(slot)
            if (prevAfter != null && prevAfter !== slot) {
                slot.hasFlow = computeFlow(prevAfter, slot)
            }
            lastFrameId = slot.id
            if (!firstFrameLogged) {
                firstFrameLogged = true
                AppLog.i("Interp", "اولین فریم به فریم‌ساز رسید: مُهر=${if (clock.usingArrival) "زمان‌رسیدن" else "دیکدر"} " +
                    "خروجی=${if (window == EGL14.EGL_NO_SURFACE) "هنوز وصل نیست" else "وصل"}")
            }
            statFrames++; ovFrames++
            schedule()
        } catch (t: Throwable) { fail("دریافت فریم", t) }
    }

    private fun bindTarget(texId: Int, w: Int, h: Int) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D, texId, 0)
        GLES20.glViewport(0, 0, w, h)
    }

    private fun drawQuad(prog: Int) {
        val loc = attrib(prog, "aPos")
        GLES20.glEnableVertexAttribArray(loc)
        GLES20.glVertexAttribPointer(loc, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(loc)
    }

    private fun sampler(prog: Int, name: String, unit: Int, texId: Int, target: Int = GLES20.GL_TEXTURE_2D) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(target, texId)
        GLES20.glUniform1i(uniform(prog, name), unit)
    }

    private fun copyInput(slot: Slot) {
        bindTarget(slot.tex, storeW, storeH)
        GLES20.glUseProgram(progCopy)
        sampler(progCopy, "uTex", 0, oesTex, GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        GLES20.glUniformMatrix4fv(uniform(progCopy, "uSt"), 1, false, stMatrix, 0)
        drawQuad(progCopy)
    }

    private fun buildPyramid(slot: Slot) {
        bindTarget(slot.l4, l4W, l4H)
        GLES20.glUseProgram(progLuma4)
        sampler(progLuma4, "uTex", 0, slot.tex)
        GLES20.glUniform2f(uniform(progLuma4, "uSrcTexel"), 1f / storeW, 1f / storeH)
        drawQuad(progLuma4)
        bindTarget(slot.l8, l8W, l8H)
        GLES20.glUseProgram(progDown2)
        sampler(progDown2, "uTex", 0, slot.l4)
        drawQuad(progDown2)
        bindTarget(slot.l16, l16W, l16H)
        sampler(progDown2, "uTex", 0, slot.l8)
        drawQuad(progDown2)
        if (doubleRate) {
            // 0.0.14: کد Census هر سطح (۸ بیت: همسایه روشن‌تر از مرکز؟)
            GLES20.glUseProgram(progCensus)
            bindTarget(slot.c4, l4W, l4H); sampler(progCensus, "uTex", 0, slot.l4); drawQuad(progCensus)
            bindTarget(slot.c8, l8W, l8H); sampler(progCensus, "uTex", 0, slot.l8); drawQuad(progCensus)
            bindTarget(slot.c16, l16W, l16H); sampler(progCensus, "uTex", 0, slot.l16); drawQuad(progCensus)
            slot.hasCensus = true
        }
    }

    /**
     * میدان حرکت سه‌سطحی (0.0.9، برای GPU ضعیف حدود ۴ برابر سبک‌تر):
     * جست‌وجوی درشت ±۴ در یک‌شانزدهم رزولوشن (~±۶۴ پیکسل اصلی)، پالایش
     * ±۱ و نیم‌پیکسل در یک‌هشتم و یک‌چهارم، سپس میانهٔ ۳×۳
     */
    /** برگشت false یعنی برش صحنه: این جفت فریم میانی ندارد */
    private fun computeFlow(a: Slot, b: Slot): Boolean {
        val timed = gpuTimingDue()
        val t0 = if (timed) { GLES20.glFinish(); System.nanoTime() } else 0L
        // 0.0.23: تصمیم برش جفت قبلی اگر آماده شده باشد همین‌جا اعمال
        // می‌شود؛ نامزد زمانی این جفت چون a.hasFlow پاک شده خودکار
        // بی‌اعتبار می‌شود
        pollPendingStats()
        coarsePass(a, b, coarseTex, -0.5f, 0.5f)
        // 0.0.23: آمار برش ناهمگام خوانده می‌شود و تصمیم حداکثر یک جفت
        // دیرتر (معمولاً در vsync بعدی، پیش از رسم فریم میانی) اعمال
        // می‌شود؛ خواندن همگام 0.0.22 روی Adreno 610 تا ۱۲ms و موقع
        // تعویض حالت تا ۶۲ms نخ GL را نگه می‌داشت. فقط در مسیر fallback
        // همگام برش همین‌جا معلوم می‌شود و بقیهٔ برآورد انجام نمی‌شود
        if (queueSceneStats(a, b)) {
            b.cutBefore = true
            statCuts++
            if (timed) { GLES20.glFinish(); flowMs = (System.nanoTime() - t0) / 1e6 }
            return false
        }
        // 0.0.12: میدان جفت قبلی (در a.flow) نامزد زمانی هر دو پالایش است؛
        // بعد از برش صحنه نامزد زمانی معتبر نیست
        val prevFlow = if (a.hasFlow && !a.cutBefore) a.flow else 0
        val cen = a.hasCensus && b.hasCensus
        val midCen = cen && censusTier < 3
        refinePass(a.l8, b.l8, coarseTex, midTex, l8W, l8H, 0.5f, prevFlow, -0.5f, 0.5f,
            if (midCen) a.c8 else 0, if (midCen) b.c8 else 0)
        // 0.0.15: سطح Census در یک‌چهارم رزولوشن به بودجهٔ GPU بستگی دارد
        val fineCen = cen && censusTier < 2
        refinePass(a.l4, b.l4, midTex, refineTex, l4W, l4H, 1f, prevFlow, -0.5f, 0.5f,
            if (fineCen) a.c4 else 0, if (fineCen) b.c4 else 0, if (censusTier == 0) 5 else 1)
        bindTarget(b.flow, l4W, l4H)
        GLES20.glUseProgram(progSmooth)
        sampler(progSmooth, "uFlow", 0, refineTex)
        sampler(progSmooth, "uLA", 1, a.l4)
        sampler(progSmooth, "uLB", 2, b.l4)
        drawQuad(progSmooth)
        buildMask(a, b, timed)
        if (timed) {
            GLES20.glFinish()
            flowMs = (System.nanoTime() - t0) / 1e6
            adaptTier()
        }
        return true
    }

    /**
     * ماسک آرتیفکت و دیده‌شدن در یک‌چهارم رزولوشن (0.0.22): پاس خام از
     * خطای تطبیق متقارن اعتماد و از واگرایی میدان حرکت دیده‌شدن می‌سازد و
     * در refineTex (که بعد از هموارسازی آزاد است) می‌نویسد؛ پاس دوم ماسک
     * را گشاد می‌کند چون هاله از تکسل بد پهن‌تر است. خروجی در b.mask:
     * r=اعتماد، g=دیده‌شدن کدشده (۰٫۵ خنثی، بیشتر یعنی اعتماد به B)،
     * b=ریسک هالهٔ کنتراست دوطرفه (0.0.25).
     */
    private fun buildMask(a: Slot, b: Slot, timed: Boolean) {
        val t0 = if (timed) { GLES20.glFinish(); System.nanoTime() } else 0L
        bindTarget(refineTex, l4W, l4H)
        GLES20.glUseProgram(progMask)
        sampler(progMask, "uLA", 0, a.l4)
        sampler(progMask, "uLB", 1, b.l4)
        sampler(progMask, "uFlow", 2, b.flow)
        sampler(progMask, "uOcc", 3, if (b.hasOcc) b.occ else b.l8)
        GLES20.glUniform1f(uniform(progMask, "uOccOn"),
            if (b.hasOcc) 1f else 0f)
        GLES20.glUniform2f(uniform(progMask, "uTexel"), 1f / l4W, 1f / l4H)
        drawQuad(progMask)
        bindTarget(b.mask, l4W, l4H)
        GLES20.glUseProgram(progMaskDilate)
        sampler(progMaskDilate, "uMask", 0, refineTex)
        sampler(progMaskDilate, "uFlow", 1, b.flow)
        GLES20.glUniform1f(uniform(progMaskDilate, "uBandScale"),
            1f)
        GLES20.glUniform2f(uniform(progMaskDilate, "uTexel"), 1f / l4W, 1f / l4H)
        drawQuad(progMaskDilate)
        if (timed) { GLES20.glFinish(); maskMs = (System.nanoTime() - t0) / 1e6 }
        buildBackgroundFill(a, b, timed)
    }

    /**
     * پر کردن جریان پس‌زمینه (0.0.24): سه گام پخش در یک‌چهارم رزولوشن.
     * بذر تکسل مطمئن ماسک است؛ بردارش با وزن شباهت روشنایی به ناحیهٔ
     * کم‌اعتماد/پرریسک پخش می‌شود تا در نوار تازه‌آشکارشده پس‌زمینه با
     * بردار خودش از فریم درست نمونه‌برداری شود، نه با بردار جسم جلویی.
     * خروجی در b.bg: rg=بردار پس‌زمینه، b=اعتماد پر شدن، a=دیده‌شدن.
     * ping-pong بین b.bg و refineTex (بعد از ماسک آزاد است)
     */
    private fun buildBackgroundFill(a: Slot, b: Slot, timed: Boolean) {
        val t0 = if (timed) { GLES20.glFinish(); System.nanoTime() } else 0L
        var src = 0
        var dst = b.bg
        for (step in 0 until 3) {
            bindTarget(dst, l4W, l4H)
            GLES20.glUseProgram(progBgFill)
            sampler(progBgFill, "uFlow", 0, b.flow)
            sampler(progBgFill, "uMask", 1, b.mask)
            sampler(progBgFill, "uPrev", 2, if (src == 0) b.flow else src)
            sampler(progBgFill, "uLA", 3, a.l4)
            sampler(progBgFill, "uLB", 4, b.l4)
            GLES20.glUniform1f(uniform(progBgFill, "uFirst"),
                if (step == 0) 1f else 0f)
            drawQuad(progBgFill)
            src = dst
            dst = if (dst == b.bg) refineTex else b.bg
        }
        if (timed) { GLES20.glFinish(); fillMs = (System.nanoTime() - t0) / 1e6 }
    }

    /**
     * آمار برش صحنه (0.0.22، ناهمگام 0.0.23): شیدر در شبکهٔ ۱۶×۹ میانگین
     * خطای تطبیق سطح درشت، کسر بلوک‌های بد و روشنایی میانگین دو فریم را
     * حساب می‌کند (۵۷۶ بایت). خواندن با PBO حلقه‌ای و fence انجام می‌شود
     * تا نخ GL منتظر GPU نماند؛ تصمیم در [pollPendingStats] با حداکثر یک
     * جفت تأخیر اعمال می‌شود و معمولاً در vsync بعدی، پیش از رسم فریم
     * میانی همان جفت، آماده است. اگر PBO روی درایور خطا بدهد، مسیر همگام
     * قبلی fallback است و در لاگ اعلام می‌شود. زمان CPU آمار در لاگ
     * Interp ثبت می‌شود تا رفتن توقف همگام‌سازی دیده شود.
     */
    private val statsBuffer: ByteBuffer = ByteBuffer.allocateDirect(STATS_W * STATS_H * 4)
        .order(ByteOrder.nativeOrder())
    private class PendingStats(val pbo: Int, val sync: Long, val bId: Int)
    private val statsPbos = IntArray(3)
    private val pendingStats = ArrayDeque<PendingStats>()
    private var statsAsync = true
    private var statStatsDropped = 0

    private fun initStatsPbos() {
        GLES30.glGenBuffers(statsPbos.size, statsPbos, 0)
        for (pbo in statsPbos) {
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pbo)
            GLES30.glBufferData(GLES30.GL_PIXEL_PACK_BUFFER, STATS_W * STATS_H * 4,
                null, GLES30.GL_STREAM_READ)
        }
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
        if (GLES20.glGetError() != GLES20.GL_NO_ERROR || statsPbos.any { it == 0 }) {
            statsAsync = false
            AppLog.w("Interp", "PBO آمار برش ساخته نشد؛ خواندن همگام fallback فعال است")
        }
    }

    private fun clearPendingStats() {
        for (pending in pendingStats) GLES30.glDeleteSync(pending.sync)
        pendingStats.clear()
    }

    /** برگشت true یعنی برش در مسیر همگام همین‌جا معلوم شد */
    private fun queueSceneStats(a: Slot, b: Slot): Boolean {
        bindTarget(statsTex, STATS_W, STATS_H)
        GLES20.glUseProgram(progStats)
        sampler(progStats, "uA", 0, a.l16)
        sampler(progStats, "uB", 1, b.l16)
        sampler(progStats, "uFlow", 2, coarseTex)
        GLES20.glUniform2f(uniform(progStats, "uSize"), l16W.toFloat(), l16H.toFloat())
        drawQuad(progStats)
        val t0 = System.nanoTime()
        if (!statsAsync) {
            statsBuffer.clear()
            GLES20.glReadPixels(0, 0, STATS_W, STATS_H, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, statsBuffer)
            statsMs = (System.nanoTime() - t0) / 1e6
            return evaluateStats(b.id, async = false)
        }
        val pbo = statsPbos.firstOrNull { candidate -> pendingStats.none { it.pbo == candidate } }
        if (pbo == null) {
            // هر سه PBO در انتظارند؛ آمار این جفت افتاد ولی نخ GL نگه داشته نمی‌شود
            statStatsDropped++
            statsMs = (System.nanoTime() - t0) / 1e6
            return false
        }
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pbo)
        GLES30.glReadPixels(0, 0, STATS_W, STATS_H, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, 0)
        val sync = GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
        if (sync == 0L || GLES20.glGetError() != GLES20.GL_NO_ERROR) {
            statsAsync = false
            clearPendingStats()
            AppLog.w("Interp", "خواندن ناهمگام آمار برش خطا داد؛ از این به بعد همگام خوانده می‌شود")
            statsMs = (System.nanoTime() - t0) / 1e6
            return false
        }
        pendingStats.addLast(PendingStats(pbo, sync, b.id))
        statsMs = (System.nanoTime() - t0) / 1e6
        return false
    }

    /**
     * تصمیم‌های آمادهٔ آمار برش را بدون انتظار اعمال می‌کند؛ در شروع
     * برآورد جفت بعدی و پیش از رسم هر vsync صدا زده می‌شود تا فریم
     * ترکیبی برش ساخته نشود. اگر فریمی از جفت برش پیش از آماده‌شدن
     * تصمیم رسم شده باشد، حداکثر همان یک فریم ترکیبی است و بعدش
     * فریم‌ساز به فریم اصلی برمی‌گردد.
     */
    private fun pollPendingStats() {
        while (pendingStats.isNotEmpty()) {
            val pending = pendingStats.first()
            val status = GLES30.glClientWaitSync(pending.sync, 0, 0)
            if (status == GLES30.GL_TIMEOUT_EXPIRED) return
            val t0 = System.nanoTime()
            pendingStats.removeFirst()
            GLES30.glDeleteSync(pending.sync)
            if (status == GLES30.GL_WAIT_FAILED) {
                statsAsync = false
                clearPendingStats()
                AppLog.w("Interp", "انتظار fence آمار برش خطا داد؛ از این به بعد همگام خوانده می‌شود")
                return
            }
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pending.pbo)
            val mapped = GLES30.glMapBufferRange(GLES30.GL_PIXEL_PACK_BUFFER, 0,
                STATS_W * STATS_H * 4, GLES30.GL_MAP_READ_BIT) as? ByteBuffer
            if (mapped == null) {
                GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
                statsAsync = false
                clearPendingStats()
                AppLog.w("Interp", "نگاشت PBO آمار برش خطا داد؛ از این به بعد همگام خوانده می‌شود")
                return
            }
            statsBuffer.clear()
            mapped.order(ByteOrder.nativeOrder())
            statsBuffer.put(mapped)
            GLES30.glUnmapBuffer(GLES30.GL_PIXEL_PACK_BUFFER)
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
            statsMs = (System.nanoTime() - t0) / 1e6
            evaluateStats(pending.bId, async = true)
        }
    }

    /** آمار خوانده‌شده را می‌سنجد و برش را روی اسلات همان جفت اعمال می‌کند */
    private fun evaluateStats(bId: Int, async: Boolean): Boolean {
        var sad = 0.0; var bad = 0.0; var la = 0.0; var lb = 0.0
        val n = STATS_W * STATS_H
        for (i in 0 until n) {
            sad += (statsBuffer.get(i * 4).toInt() and 0xFF) / 255.0
            bad += (statsBuffer.get(i * 4 + 1).toInt() and 0xFF) / 255.0
            la += (statsBuffer.get(i * 4 + 2).toInt() and 0xFF) / 255.0
            lb += (statsBuffer.get(i * 4 + 3).toInt() and 0xFF) / 255.0
        }
        val meanSad = (sad / n).toFloat()
        val badFraction = (bad / n).toFloat()
        val lumaShift = kotlin.math.abs(la / n - lb / n).toFloat()
        val cut = cutDetector.evaluate(meanSad, badFraction, lumaShift)
        if (cut) {
            // اعمال پس‌نگر: این جفت دیگر فریم میانی ندارد و نامزد زمانی
            // جفت بعدی هم چون hasFlow پاک شده بی‌اعتبار است
            val slot = slots.firstOrNull { it.used && it.id == bId }
            if (slot != null) {
                slot.cutBefore = true
                slot.hasFlow = false
                forceDraw = true
            }
            if (async) statCuts++
            val now = System.nanoTime()
            if (now - lastCutLogNs > 2_000_000_000L) {
                lastCutLogNs = now
                AppLog.i("Interp", "برش صحنه: فریم میانی ساخته نشد" +
                    (if (async) " (تصمیم ناهمگام)" else "") +
                    " (خطا=${"%.3f".format(meanSad)} بلوک‌بد=${"%.2f".format(badFraction)} " +
                    "روشنایی=${"%.3f".format(lumaShift)})")
            }
        }
        return cut
    }

    private fun coarsePass(a: Slot, b: Slot, out: Int, wa: Float, wb: Float) {
        bindTarget(out, l16W, l16H)
        GLES20.glUseProgram(progCoarse)
        sampler(progCoarse, "uA", 0, a.l16); sampler(progCoarse, "uB", 1, b.l16)
        GLES20.glUniform2f(uniform(progCoarse, "uTexel"), 1f / l16W, 1f / l16H)
        GLES20.glUniform1f(uniform(progCoarse, "uWa"), wa)
        GLES20.glUniform1f(uniform(progCoarse, "uWb"), wb)
        val cen = a.hasCensus && b.hasCensus
        sampler(progCoarse, "uCA", 2, if (cen) a.c16 else a.l16)
        sampler(progCoarse, "uCB", 3, if (cen) b.c16 else b.l16)
        GLES20.glUniform1f(uniform(progCoarse, "uCensus"), if (cen) CENSUS_WEIGHT else 0f)
        GLES20.glUniform1f(uniform(progCoarse, "uCensusFull"), 1f)
        drawQuad(progCoarse)
    }

    private fun refinePass(la: Int, lb: Int, prevFlow: Int, out: Int, w: Int, h: Int, scale: Float, temporal: Int,
                           wa: Float, wb: Float, ca: Int = 0, cb: Int = 0, taps: Int = 5) {
        bindTarget(out, w, h)
        GLES20.glUseProgram(progRefine)
        sampler(progRefine, "uA", 0, la); sampler(progRefine, "uB", 1, lb)
        sampler(progRefine, "uCoarse", 2, prevFlow)
        GLES20.glUniform2f(uniform(progRefine, "uTexel"), 1f / w, 1f / h)
        GLES20.glUniform1f(uniform(progRefine, "uScale"), scale)
        sampler(progRefine, "uPrevT", 3, if (temporal != 0) temporal else prevFlow)
        GLES20.glUniform1f(uniform(progRefine, "uHasPrevT"), if (temporal != 0) 1f else 0f)
        GLES20.glUniform1f(uniform(progRefine, "uWa"), wa)
        GLES20.glUniform1f(uniform(progRefine, "uWb"), wb)
        val cen = ca != 0 && cb != 0
        sampler(progRefine, "uCA", 4, if (cen) ca else la)
        sampler(progRefine, "uCB", 5, if (cen) cb else lb)
        GLES20.glUniform1f(uniform(progRefine, "uCensus"), if (cen) CENSUS_WEIGHT else 0f)
        GLES20.glUniform1f(uniform(progRefine, "uCensusFull"), if (taps >= 5) 1f else 0f)
        drawQuad(progRefine)
    }

    private var flowTimingCounter = 0
    @Volatile private var flowMs = -1.0
    @Volatile private var drawMs = -1.0
    @Volatile private var maskMs = -1.0
    @Volatile private var fillMs = -1.0
    private var statsMs = -1.0

    /**
     * سطح کیفیت تطبیقی Census (0.0.15): ۰ = کامل در همهٔ سطوح، ۱ = در
     * یک‌چهارم رزولوشن فقط نقطهٔ مرکز، ۲ = بدون Census در یک‌چهارم.
     * سطوح درشت که خطاهای اصلی را تعیین می‌کنند همیشه Census کامل دارند.
     * با زمان اندازه‌گیری‌شدهٔ GPU جابه‌جا می‌شود تا همهٔ فریم‌های میانی
     * ساخته شوند
     */
    @Volatile var censusTier = 1
        private set

    private var adaptSamples = 0
    private var adaptStable = 0
    private var adaptStartNs = 0L
    private fun adaptTier() {
        if (!doubleRate || flowMs < 0 || drawMs < 0) return
        // فقط نمونهٔ اول (کامپایل شیدر، گرم‌شدن GPU) نادیده گرفته می‌شود؛
        // قبلاً سه نمونه با فاصلهٔ ۴۸ فریم یعنی حدود ۱۵ ثانیه تا پلهٔ ۳
        if (++adaptSamples <= CensusTierPolicy.WARMUP_SAMPLES) return
        // بقیهٔ کار GPU (کپی ورودی، هرم، خط لولهٔ Media3، ترکیب صفحه) هم سهم دارد
        val budget = clock.periodNs / 1e6 * 0.7
        val total = flowMs + drawMs
        val old = censusTier
        censusTier = CensusTierPolicy.decide(old, total, budget)
        if (old != censusTier) {
            adaptStable = 0
            val secs = if (adaptStartNs > 0)
                (System.nanoTime() - adaptStartNs) / 1e9 else 0.0
            AppLog.i("Interp", "سطح Census: $old → $censusTier " +
                "در ${"%.1f".format(secs)} ثانیه از شروع (نمونهٔ $adaptSamples، " +
                "GPU ${"%.1f".format(total)}ms از بودجهٔ ${"%.1f".format(budget)}ms)")
            onTierChanged?.invoke(censusTier)
        } else adaptStable++
    }
    private fun gpuTimingDue(): Boolean =
        (flowTimingCounter++ %
            CensusTierPolicy.flowTimingEvery(adaptSamples, adaptStable)) == 0

    private fun schedule() {
        if (callbackPosted || released || failed) return
        val c = choreographer ?: return
        callbackPosted = true
        c.postFrameCallback(frameCallback)
    }

    private val frameCallback = Choreographer.FrameCallback { frameTimeNanos ->
        callbackPosted = false
        try { onVsync(frameTimeNanos) } catch (t: Throwable) { fail("رسم فریم", t) }
    }

    private fun onVsync(frameTimeNanos: Long) {
        if (released || failed) return
        if (lastVsync > 0) {
            val d = frameTimeNanos - lastVsync
            // فقط فاصله‌های نزدیک دورهٔ اسمی (vsyncهای جاافتاده تخمین را خراب
            // می‌کردند و در 0.0.6 به ۲۴ هرتز می‌رسید)
            if (d in (nominalVsyncNs * 85 / 100)..(nominalVsyncNs * 115 / 100))
                vsyncNs = (vsyncNs * 15 + d) / 16
        }
        lastVsync = frameTimeNanos
        if (window == EGL14.EGL_NO_SURFACE) return
        // 0.0.23: تصمیم برش آماده پیش از رسم اعمال شود تا فریم ترکیبی
        // برش ساخته نشود؛ انتظار صفر است و نخ GL نگه داشته نمی‌شود
        makeCurrent(window)
        pollPendingStats()
        val frames = slots.filter { it.used }.sortedBy { it.ts }.map { PacedFrame(it.id, it.ts) }
        val target = frameTimeNanos + vsyncNs - presentationDelayNs
        val picked = FramePacer.pick(frames, target, vsyncNs)
        val decision = (if (doubleRate) FramePacer.quantizeDouble(picked) else picked) ?: return
        val a = slots.first { it.used && it.id == decision.a }
        var b = if (decision.b >= 0) slots.first { it.used && it.id == decision.b } else null
        if (b != null && !(b.hasFlow && b.prevId == a.id)) b = null
        val effective = if (b == null) PaceDecision(a.id, -1, 0f) else decision
        if (forceDraw || effective != lastDrawn) {
            drawOutput(a, b, effective.alpha)
            lastDrawn = effective
            forceDraw = false
            statDraws++; ovDraws++
            if (b != null) { statInterp++; ovInterp++ }
        }
        // فریم‌های قدیمی‌تر از a دیگر لازم نیستند
        for (s in slots) if (s.used && s.ts < a.ts) s.used = false
        val newest = frames.last().id
        val settled = effective.b == -1 && effective.a == newest
        if (!settled) schedule()
        logStats(frameTimeNanos)
    }

    private var drawTimingCounter = 0
    private fun drawOutput(a: Slot, b: Slot?, alpha: Float) {
        makeCurrent(window)
        val timed = b != null && (drawTimingCounter++ %
            CensusTierPolicy.drawTimingEvery(adaptSamples, adaptStable)) == 0
        val t0 = if (timed) { GLES20.glFinish(); System.nanoTime() } else 0L
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        EGL14.eglQuerySurface(display, window, EGL14.EGL_WIDTH, surfSizeW, 0)
        EGL14.eglQuerySurface(display, window, EGL14.EGL_HEIGHT, surfSizeH, 0)
        GLES20.glViewport(0, 0, surfSizeW[0], surfSizeH[0])
        GLES20.glUseProgram(progInterp)
        sampler(progInterp, "uA", 0, a.tex)
        sampler(progInterp, "uB", 1, (b ?: a).tex)
        sampler(progInterp, "uFlow", 2, (b ?: a).flow)
        sampler(progInterp, "uLA", 3, a.l4)
        sampler(progInterp, "uLB", 4, (b ?: a).l4)
        sampler(progInterp, "uMask", 5, (b ?: a).mask)
        sampler(progInterp, "uBg", 6, (b ?: a).bg)
        GLES20.glUniform1f(uniform(progInterp, "uAlpha"), if (b == null) 0f else alpha)
        GLES20.glUniform2f(uniform(progInterp, "uFlowSize"), l4W.toFloat(), l4H.toFloat())
        drawQuad(progInterp)
        if (timed) { GLES20.glFinish(); drawMs = (System.nanoTime() - t0) / 1e6 }
        EGL14.eglSwapBuffers(display, window)
    }

    private fun logStats(now: Long) {
        if (now - statSince < 10_000_000_000L) return
        val secs = (now - statSince) / 1e9
        AppLog.i("Interp", "فریم‌ساز: ورودی=${"%.1f".format(statFrames / secs)}fps " +
            "خروجی=${"%.1f".format(statDraws / secs)}fps میانی=${"%.1f".format(statInterp / secs)}fps " +
            "GPU‌حرکت=${"%.1f".format(flowMs)}ms GPU‌رسم=${"%.1f".format(drawMs)}ms " +
            "GPU‌ماسک=${"%.1f".format(maskMs)}ms GPU‌پرکردن=${"%.1f".format(fillMs)}ms آماربرش=${"%.2f".format(statsMs)}ms" +
            "(${if (statsAsync) "ناهمگام" else "همگام"}) آمارافتاده=$statStatsDropped برش=$statCuts " +
            "Census=${if (doubleRate) censusTier.toString() else "خاموش"} " +
            "داخلی=${storeW}×$storeH${if (storeCapped) "(سقف720p)" else ""} " +
            "vsync=${"%.1f".format(1e9 / vsyncNs)}Hz مُهرزمان=${if (clock.usingArrival) "زمان‌رسیدن" else "دیکدر"}")
        statFrames = 0; statInterp = 0; statDraws = 0; statCuts = 0; statStatsDropped = 0; statSince = now
    }

    private fun fail(where: String, t: Throwable) {
        if (failed) return
        failed = true
        AppLog.e("Interp", "خطای فریم‌ساز ($where)", t)
        mainHandler.post { onError(where, t) }
    }

    private fun releaseGl() {
        choreographer?.removeFrameCallback(frameCallback)
        callbackPosted = false
        try {
            if (display != EGL14.EGL_NO_DISPLAY) {
                destroyWindow()
                makeCurrent(pbuffer)
                deleteStorage()
                for (p in listOf(progCopy, progLuma4, progDown2, progCoarse, progRefine, progSmooth, progOcc, progCensus, progMask, progMaskDilate, progStats, progBgFill, progInterp))
                    if (p != 0) GLES20.glDeleteProgram(p)
                clearPendingStats()
                val pbos = statsPbos.filter { it != 0 }.toIntArray()
                if (pbos.isNotEmpty()) GLES30.glDeleteBuffers(pbos.size, pbos, 0)
                if (fbo != 0) GLES20.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
                if (oesTex != 0) GLES20.glDeleteTextures(1, intArrayOf(oesTex), 0)
            }
        } finally {
            inputSurface?.release(); inputSurface = null
            inputTexture?.release(); inputTexture = null
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (pbuffer != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, pbuffer)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglReleaseThread()
                // eglTerminate صدا زده نمی‌شود: نمایشگر پیش‌فرض EGL بین Media3 و ما مشترک است
            }
            display = EGL14.EGL_NO_DISPLAY
        }
    }

    private fun program(vs: String, fs: String): Int {
        fun shader(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src.trimIndent())
            GLES20.glCompileShader(s)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) {
                val log = GLES20.glGetShaderInfoLog(s)
                GLES20.glDeleteShader(s)
                throw IllegalStateException("کامپایل شیدر فریم‌ساز ناموفق: $log")
            }
            return s
        }
        val v = shader(GLES20.GL_VERTEX_SHADER, vs)
        val f = shader(GLES20.GL_FRAGMENT_SHADER, fs)
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, v); GLES20.glAttachShader(p, f)
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        GLES20.glDeleteShader(v); GLES20.glDeleteShader(f)
        if (ok[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(p)
            GLES20.glDeleteProgram(p)
            throw IllegalStateException("لینک شیدر فریم‌ساز ناموفق: $log")
        }
        return p
    }

    companion object {
        private const val VS_100_ST = """
            #version 100
            attribute vec2 aPos;
            uniform mat4 uSt;
            varying vec2 vUv;
            void main() {
              vUv = (uSt * vec4(aPos * 0.5 + 0.5, 0.0, 1.0)).xy;
              gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """

        private const val FS_COPY_OES = """
            #version 100
            #extension GL_OES_EGL_image_external : require
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform samplerExternalOES uTex;
            varying vec2 vUv;
            void main() { gl_FragColor = texture2D(uTex, vUv); }
        """

        private const val VS_300 = """
            #version 300 es
            in vec2 aPos;
            out vec2 vUv;
            void main() {
              vUv = aPos * 0.5 + 0.5;
              gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """

        // کدگذاری میدان حرکت در RGBA8 (دو بایت برای هر مؤلفه، بازهٔ ±۶۴
        // پیکسل یک‌چهارم رزولوشن) تا به افزونهٔ رندر float نیاز نباشد
        /**
         * تشخیص پنهان‌شدگی (0.0.13) روی Adreno 610 از بودجه بیرون زد (رسم
         * ۲۰ تا ۲۴ms، نصف فریم‌های میانی جا افتاد)؛ در 0.0.14 خاموش است
         */
        const val OCCLUSION_ENABLED = false
        /** وزن هزینهٔ Census کنار اختلاف روشنایی (0.0.14، فقط حالت دو برابر) */
        const val CENSUS_WEIGHT = 0.25f
        /** شبکهٔ آمار برش صحنه؛ خواندن برگشتی فقط ۱۶×۹×۴ بایت است */
        const val STATS_W = 16
        const val STATS_H = 9

        private const val FLOW_CODEC = """
            const float FR = 64.0;
            vec2 encC(float v) {
              float u = clamp((v + FR) / (2.0 * FR), 0.0, 0.99998);
              float x = u * 255.0;
              return vec2(floor(x) / 255.0, fract(x));
            }
            vec4 encFlow(vec2 f) { return vec4(encC(f.x), encC(f.y)); }
            float decC(vec2 e) { return ((floor(e.x * 255.0 + 0.5) + e.y) / 255.0) * 2.0 * FR - FR; }
            vec2 decFlow(vec4 e) { return vec2(decC(e.rg), decC(e.ba)); }
        """

        private const val FS_LUMA4 = """
            #version 300 es
            precision highp float;
            uniform sampler2D uTex;
            uniform vec2 uSrcTexel;
            in vec2 vUv;
            out vec4 o;
            float l(vec2 p) { return dot(texture(uTex, p).rgb, vec3(0.2126, 0.7152, 0.0722)); }
            void main() {
              vec2 d = uSrcTexel;
              float v = 0.25 * (l(vUv + vec2(-d.x, -d.y)) + l(vUv + vec2(d.x, -d.y)) +
                                l(vUv + vec2(-d.x, d.y)) + l(vUv + vec2(d.x, d.y)));
              o = vec4(v, 0.0, 0.0, 1.0);
            }
        """

        private const val FS_DOWN2 = """
            #version 300 es
            precision highp float;
            uniform sampler2D uTex;
            in vec2 vUv;
            out vec4 o;
            void main() { o = vec4(texture(uTex, vUv).r, 0.0, 0.0, 1.0); }
        """

        // جست‌وجوی متقارن (A در p-v/2 با B در p+v/2) در بازهٔ ±۴ پیکسل
        // یک‌شانزدهم رزولوشن (~±۶۴ پیکسل اصلی) با وصلهٔ ۵ نقطه‌ای
        private const val FS_COARSE = """
            #version 300 es
            precision highp float;
            uniform sampler2D uA;
            uniform sampler2D uB;
            uniform vec2 uTexel;
            uniform float uWa;
            uniform float uWb;
            uniform sampler2D uCA;
            uniform sampler2D uCB;
            uniform float uCensus;
            uniform float uCensusFull;
            in vec2 vUv;
            out vec4 o;
            $FLOW_CODEC
            int code(sampler2D s, vec2 uv) { return int(texture(s, uv).r * 255.0 + 0.5); }
            float ham(vec2 pa, vec2 pb) {
              int x = code(uCA, pa) ^ code(uCB, pb);
              x = x - ((x >> 1) & 0x55);
              x = (x & 0x33) + ((x >> 2) & 0x33);
              x = (x + (x >> 4)) & 0x0F;
              return float(x) / 8.0;
            }
            float cost(vec2 uv, vec2 v) {
              vec2 pa = uv + uWa * v * uTexel; vec2 pb = uv + uWb * v * uTexel;
              vec2 dx = vec2(uTexel.x, uTexel.y);
              vec2 dy = vec2(-uTexel.x, uTexel.y);
              float c = abs(texture(uA, pa).r - texture(uB, pb).r) * 2.0;
              c += abs(texture(uA, pa + dx).r - texture(uB, pb + dx).r);
              c += abs(texture(uA, pa - dx).r - texture(uB, pb - dx).r);
              c += abs(texture(uA, pa + dy).r - texture(uB, pb + dy).r);
              c += abs(texture(uA, pa - dy).r - texture(uB, pb - dy).r);
              if (uCensus > 0.0) {
                float h;
                if (uCensusFull > 0.5) {
                  h = ham(pa, pb) * 2.0;
                  h += ham(pa + dx, pb + dx) + ham(pa - dx, pb - dx);
                  h += ham(pa + dy, pb + dy) + ham(pa - dy, pb - dy);
                } else {
                  h = ham(pa, pb) * 6.0;
                }
                c += uCensus * h;
              }
              return c;
            }
            void main() {
              vec2 best = vec2(0.0);
              float bc = cost(vUv, best) - 0.01;
              for (int y = -4; y <= 4; y++) {
                for (int x = -4; x <= 4; x++) {
                  vec2 v = vec2(float(x), float(y));
                  float c = cost(vUv, v) + 0.006 * length(v);
                  if (c < bc) { bc = c; best = v; }
                }
              }
              o = encFlow(best * 4.0);
            }
        """

        // pass refine generic: uCoarse holds flow in L4 units; uScale = level px per L4 unit
        private const val FS_REFINE = """
            #version 300 es
            precision highp float;
            uniform sampler2D uA;
            uniform sampler2D uB;
            uniform sampler2D uCoarse;
            uniform vec2 uTexel;
            uniform float uScale;
            uniform sampler2D uPrevT;
            uniform float uHasPrevT;
            uniform float uWa;
            uniform float uWb;
            uniform sampler2D uCA;
            uniform sampler2D uCB;
            uniform float uCensus;
            uniform float uCensusFull;
            in vec2 vUv;
            out vec4 o;
            $FLOW_CODEC
            int code(sampler2D s, vec2 uv) { return int(texture(s, uv).r * 255.0 + 0.5); }
            float ham(vec2 pa, vec2 pb) {
              int x = code(uCA, pa) ^ code(uCB, pb);
              x = x - ((x >> 1) & 0x55);
              x = (x & 0x33) + ((x >> 2) & 0x33);
              x = (x + (x >> 4)) & 0x0F;
              return float(x) / 8.0;
            }
            float cost(vec2 uv, vec2 v) {
              vec2 pa = uv + uWa * v * uTexel; vec2 pb = uv + uWb * v * uTexel;
              vec2 dx = vec2(uTexel.x, uTexel.y);
              vec2 dy = vec2(-uTexel.x, uTexel.y);
              float c = abs(texture(uA, pa).r - texture(uB, pb).r) * 2.0;
              c += abs(texture(uA, pa + dx).r - texture(uB, pb + dx).r);
              c += abs(texture(uA, pa - dx).r - texture(uB, pb - dx).r);
              c += abs(texture(uA, pa + dy).r - texture(uB, pb + dy).r);
              c += abs(texture(uA, pa - dy).r - texture(uB, pb - dy).r);
              if (uCensus > 0.0) {
                float h;
                if (uCensusFull > 0.5) {
                  h = ham(pa, pb) * 2.0;
                  h += ham(pa + dx, pb + dx) + ham(pa - dx, pb - dx);
                  h += ham(pa + dy, pb + dy) + ham(pa - dy, pb - dy);
                } else {
                  h = ham(pa, pb) * 6.0;
                }
                c += uCensus * h;
              }
              return c;
            }
            void main() {
              vec2 cands[5];
              cands[0] = decFlow(texture(uCoarse, vUv)) * uScale;
              cands[1] = decFlow(texture(uCoarse, vUv + vec2(2.0 * uTexel.x, 0.0))) * uScale;
              cands[2] = decFlow(texture(uCoarse, vUv - vec2(2.0 * uTexel.x, 0.0))) * uScale;
              cands[3] = decFlow(texture(uCoarse, vUv + vec2(0.0, 2.0 * uTexel.y))) * uScale;
              cands[4] = decFlow(texture(uCoarse, vUv - vec2(0.0, 2.0 * uTexel.y))) * uScale;
              vec2 best = vec2(0.0);
              float bc = cost(vUv, best) - 0.01;
              for (int k = 0; k < 5; k++) {
                float c = cost(vUv, cands[k]) + 0.004 * length(cands[k]);
                if (c < bc) { bc = c; best = cands[k]; }
              }
              if (uHasPrevT > 0.5) {
                vec2 t = decFlow(texture(uPrevT, vUv)) * uScale;
                float c = cost(vUv, t) + 0.004 * length(t) - 0.02;
                if (c < bc) { bc = c; best = t; }
              }
              vec2 center = best;
              for (int y = -1; y <= 1; y++) {
                for (int x = -1; x <= 1; x++) {
                  if (x == 0 && y == 0) continue;
                  vec2 v = center + vec2(float(x), float(y));
                  float c = cost(vUv, v) + 0.004 * length(v) + 0.01 * length(v - cands[0]);
                  if (c < bc) { bc = c; best = v; }
                }
              }
              center = best;
              vec2 hs[4];
              hs[0] = vec2(0.5, 0.0); hs[1] = vec2(-0.5, 0.0); hs[2] = vec2(0.0, 0.5); hs[3] = vec2(0.0, -0.5);
              for (int k = 0; k < 4; k++) {
                vec2 v = center + hs[k];
                float c = cost(vUv, v) + 0.004 * length(v) + 0.01 * length(v - cands[0]);
                if (c < bc) { bc = c; best = v; }
              }
              o = encFlow(best / uScale);
            }
        """

        // census transform: 8 bits, neighbour brighter than centre (+eps)
        private const val FS_CENSUS = """
            #version 300 es
            precision highp float;
            uniform sampler2D uTex;
            out vec4 o;
            void main() {
              ivec2 p = ivec2(gl_FragCoord.xy);
              ivec2 mx = textureSize(uTex, 0) - 1;
              float c = texelFetch(uTex, p, 0).r;
              int code = 0;
              int bit = 1;
              for (int j = -1; j <= 1; j++) {
                for (int i = -1; i <= 1; i++) {
                  if (i == 0 && j == 0) continue;
                  float n = texelFetch(uTex, clamp(p + ivec2(i, j), ivec2(0), mx), 0).r;
                  if (n > c + 0.012) code |= bit;
                  bit <<= 1;
                }
              }
              o = vec4(float(code) / 255.0, 0.0, 0.0, 1.0);
            }
        """

        // occlusion: F = A->B at A pixel, G = B->A at B pixel (L4 units).
        // r = A pixel not visible in B, g = B pixel not visible in A
        private const val FS_OCC = """
            #version 300 es
            precision highp float;
            uniform sampler2D uF;
            uniform sampler2D uG;
            uniform vec2 uTexel;
            in vec2 vUv;
            out vec4 o;
            $FLOW_CODEC
            void main() {
              vec2 f = decFlow(texture(uF, vUv));
              vec2 g2 = decFlow(texture(uG, vUv + 0.5 * f * uTexel));
              float ea = length(f + g2);
              vec2 g = decFlow(texture(uG, vUv));
              vec2 f2 = decFlow(texture(uF, vUv + 0.5 * g * uTexel));
              float eb = length(g + f2);
              o = vec4(smoothstep(1.5, 4.0, ea), smoothstep(1.5, 4.0, eb), 0.0, 1.0);
            }
        """

        // هموارسازی مرزآگاه (0.0.22): اول میانهٔ مؤلفه‌ای ۳×۳ بردار مرجع
        // را می‌دهد، بعد فقط بردارهایی میانگین گرفته می‌شوند که هم به مرجع
        // نزدیک‌اند و هم روشنایی‌شان به مرکز شبیه است؛ پس میدان داخل یک
        // سطح هموار می‌شود ولی از مرز حرکت رد نمی‌شود و بردار پیش‌زمینه
        // روی پس‌زمینه پخش نمی‌شود
        private const val FS_SMOOTH = """
            #version 300 es
            precision highp float;
            uniform sampler2D uFlow;
            uniform sampler2D uLA;
            uniform sampler2D uLB;
            in vec2 vUv;
            out vec4 o;
            $FLOW_CODEC
            float med9(float a[9]) {
              for (int i = 0; i < 5; i++) {
                for (int j = i + 1; j < 9; j++) {
                  if (a[j] < a[i]) { float t = a[i]; a[i] = a[j]; a[j] = t; }
                }
              }
              return a[4];
            }
            void main() {
              ivec2 p = ivec2(gl_FragCoord.xy);
              ivec2 mx = textureSize(uFlow, 0) - 1;
              vec2 vs[9]; float gs[9];
              float xs[9]; float ys[9];
              int k = 0;
              for (int j = -1; j <= 1; j++) {
                for (int i = -1; i <= 1; i++) {
                  ivec2 q = clamp(p + ivec2(i, j), ivec2(0), mx);
                  vec2 v = decFlow(texelFetch(uFlow, q, 0));
                  vs[k] = v; xs[k] = v.x; ys[k] = v.y;
                  gs[k] = 0.5 * (texelFetch(uLA, q, 0).r + texelFetch(uLB, q, 0).r);
                  k++;
                }
              }
              vec2 med = vec2(med9(xs), med9(ys));
              vec2 acc = vec2(0.0); float ws = 0.0;
              for (int i = 0; i < 9; i++) {
                vec2 dv = vs[i] - med;
                float dl = gs[i] - gs[4];
                float w = exp(-dot(dv, dv) / 2.88) * exp(-dl * dl / 0.0128);
                acc += vs[i] * w; ws += w;
              }
              o = encFlow(ws > 0.001 ? acc / ws : med);
            }
        """

        // ماسک خام (0.0.22، ریسک هاله 0.0.23): اعتماد از خطای تطبیق
        // متقارن و دیده‌شدن از واگرایی میدان حرکت؛ کانال b ریسک هالهٔ
        // پس‌زمینهٔ روشن یکدست است (روشنایی بالا + بافت کم + مرز حرکت).
        // آسمان ثابت گرادیان حرکت ندارد و ریسکش صفر می‌ماند. فرمول‌ها
        // همان InterpBlend است
        private const val FS_MASK = """
            #version 300 es
            precision highp float;
            uniform sampler2D uLA;
            uniform sampler2D uLB;
            uniform sampler2D uFlow;
            uniform sampler2D uOcc;
            uniform float uOccOn;
            uniform vec2 uTexel;
            in vec2 vUv;
            out vec4 o;
            $FLOW_CODEC
            void main() {
              ivec2 p = ivec2(gl_FragCoord.xy);
              ivec2 mx = textureSize(uFlow, 0) - 1;
              vec2 f = decFlow(texelFetch(uFlow, p, 0));
              vec2 fr = decFlow(texelFetch(uFlow, clamp(p + ivec2(1, 0), ivec2(0), mx), 0));
              vec2 fl = decFlow(texelFetch(uFlow, clamp(p - ivec2(1, 0), ivec2(0), mx), 0));
              vec2 fu = decFlow(texelFetch(uFlow, clamp(p + ivec2(0, 1), ivec2(0), mx), 0));
              vec2 fd = decFlow(texelFetch(uFlow, clamp(p - ivec2(0, 1), ivec2(0), mx), 0));
              float div = 0.5 * ((fr.x - fl.x) + (fu.y - fd.y));
              float flowGrad = max(length(fr - fl), length(fu - fd)) * 0.5;
              vec2 off = 0.5 * f * uTexel;
              float residual = abs(texture(uLA, vUv - off).r - texture(uLB, vUv + off).r);
              // بافت محلی و روشنایی میانگین دو فریم در همسایگی ۳×۳
              float lumaMin = 1.0; float lumaMax = 0.0; float lumaSum = 0.0;
              float gs[9];
              int k = 0;
              for (int j = -1; j <= 1; j++) {
                for (int i = -1; i <= 1; i++) {
                  ivec2 q = clamp(p + ivec2(i, j), ivec2(0), mx);
                  float g = 0.5 * (texelFetch(uLA, q, 0).r + texelFetch(uLB, q, 0).r);
                  gs[k++] = g;
                  lumaMin = min(lumaMin, g);
                  lumaMax = max(lumaMax, g);
                  lumaSum += g;
                }
              }
              float luma = lumaSum / 9.0;
              float textureRange = lumaMax - lumaMin;
              float bright = smoothstep(0.60, 0.85, luma);
              float uniform_ = 1.0 - smoothstep(0.015, 0.09, textureRange);
              float boundary = smoothstep(1.5, 6.0, flowGrad);
              // کنتراست دوطرفهٔ لبه (0.0.25): اختلاف میانگین ستون چپ/راست
              // و ردیف بالا/پایین؛ جسم تیره جلوی آسمان و جسم سفید جلوی
              // پس‌زمینهٔ تیره هر دو لبهٔ پرکنتراست‌اند. فرمول همان
              // InterpBlend.contrastRisk است
              float edgeContrast = max(
                abs((gs[2] + gs[5] + gs[8]) - (gs[0] + gs[3] + gs[6])) / 3.0,
                abs((gs[6] + gs[7] + gs[8]) - (gs[0] + gs[1] + gs[2])) / 3.0);
              float risk = max(bright * uniform_ * boundary,
                boundary * smoothstep(0.08, 0.30, edgeContrast));
              float conf = (1.0 - smoothstep(0.04, 0.16, residual)) * (1.0 - 0.78 * risk);
              float gate = max(smoothstep(0.03, 0.12, residual), risk * 0.9);
              float vis = clamp(div * 0.55, -1.0, 1.0) * gate;
              // سازگاری رفت‌وبرگشت (خاموش): r یعنی پیکسل
              // A در B دیده نمی‌شود (به A اعتماد کن)، g برعکس. جهت
              // دیده‌شدن را از حدس واگرایی دقیق‌تر می‌کند و در نوار
              // انسداد اعتماد ترکیب را کمتر می‌کند تا نمونه تک‌فریمی شود.
              // uOccOn=0 یعنی جهت دیده‌شدن از واگرایی می‌آید
              if (uOccOn > 0.5) {
                vec2 occ = texture(uOcc, vUv).rg;
                float occBad = max(occ.r, occ.g);
                vis = clamp(vis + (occ.g - occ.r) * max(gate, occBad), -1.0, 1.0);
                conf *= 1.0 - 0.55 * occBad * max(risk, gate);
                risk = max(risk, occBad * boundary);
              }
              o = vec4(conf, vis * 0.5 + 0.5, risk, 1.0);
            }
        """

        // گشادکردن ماسک (0.0.22، نوار جهت‌دار 0.0.25): هاله از تکسل بد
        // پهن‌تر است ولی فقط در جهت حرکت؛ اعتماد کمینهٔ همسایگی ۳×۳ با
        // میانگین نرم می‌شود و بعد ماسک در امتداد بردار حرکت، به پهنای
        // اختلاف جابه‌جایی دو طرف مرز (InterpBlend.directionalBandWidth)،
        // نمونه‌برداری می‌شود تا نوار انسداد در همان جهتی که ساخته
        // می‌شود پوشیده شود. حلقهٔ یکدست ۵×۵ قبلی حذف شد: هم ارزان‌تر
        // است (۹+۴ نمونه به‌جای ۲۵) هم ماسک را عمود بر حرکت پهن نمی‌کند.
        // دیده‌شدن با وزن بدی و ریسک پخش می‌شود
        private const val FS_MASK_DILATE = """
            #version 300 es
            precision highp float;
            uniform sampler2D uMask;
            uniform sampler2D uFlow;
            uniform float uBandScale;
            uniform vec2 uTexel;
            in vec2 vUv;
            out vec4 o;
            $FLOW_CODEC
            void main() {
              ivec2 p = ivec2(gl_FragCoord.xy);
              ivec2 mx = textureSize(uMask, 0) - 1;
              float minConf = 1.0; float sumConf = 0.0;
              float visAcc = 0.0; float badSum = 0.0;
              float maxRisk = 0.0;
              for (int j = -1; j <= 1; j++) {
                for (int i = -1; i <= 1; i++) {
                  vec4 m = texelFetch(uMask, clamp(p + ivec2(i, j), ivec2(0), mx), 0);
                  minConf = min(minConf, m.r);
                  sumConf += m.r;
                  float bad = (1.0 - m.r) * (1.0 + m.b);
                  visAcc += (m.g * 2.0 - 1.0) * bad;
                  badSum += bad;
                  maxRisk = max(maxRisk, m.b);
                }
              }
              float conf = mix(minConf, sumConf / 9.0, 0.30);
              // نوار جهت‌دار: گرادیان میدان از همسایه‌های چپ/راست و بالا/پایین
              vec2 f = decFlow(texelFetch(uFlow, p, 0));
              vec2 fr = decFlow(texelFetch(uFlow, clamp(p + ivec2(1, 0), ivec2(0), mx), 0));
              vec2 fl = decFlow(texelFetch(uFlow, clamp(p - ivec2(1, 0), ivec2(0), mx), 0));
              vec2 fu = decFlow(texelFetch(uFlow, clamp(p + ivec2(0, 1), ivec2(0), mx), 0));
              vec2 fd = decFlow(texelFetch(uFlow, clamp(p - ivec2(0, 1), ivec2(0), mx), 0));
              float flowGrad = max(length(fr - fl), length(fu - fd)) * 0.5;
              float disp = length(f);
              if (disp > 0.25 && flowGrad > 0.75) {
                float band = clamp(max(flowGrad * 0.75, min(disp * 0.5, 2.5)), 1.0, 5.0)
                  * uBandScale;
                vec2 dir = f / disp;
                for (int k = 0; k < 4; k++) {
                  float t = (k == 0) ? -band : (k == 1) ? -band * 0.5 :
                            (k == 2) ? band * 0.5 : band;
                  float decay = abs(t) > band * 0.75 ? 0.7 : 0.85;
                  vec4 m = texture(uMask, vUv + dir * t * uTexel);
                  float w = smoothstep(0.20, 0.65, m.b) * decay;
                  if (w > 0.0) {
                    conf = min(conf, mix(1.0, m.r, w));
                    float bad = (1.0 - m.r) * w * (1.0 + m.b);
                    visAcc += (m.g * 2.0 - 1.0) * bad;
                    badSum += bad;
                    maxRisk = max(maxRisk, m.b * decay);
                  }
                }
              }
              float vis = badSum > 0.001 ? clamp(visAcc / badSum, -1.0, 1.0) : 0.0;
              o = vec4(conf, vis * 0.5 + 0.5, maxRisk, 1.0);
            }
        """


        // پر کردن جریان پس‌زمینه (0.0.24): پخش بردار تکسل‌های مطمئن به
        // ناحیهٔ کم‌اعتماد/پرریسک در یک‌چهارم رزولوشن. بذر از اعتماد ماسک
        // می‌آید و با ریسک هاله کم می‌شود؛ همسایه با شباهت روشنایی و
        // اعتماد پر شدنش وزن می‌گیرد تا بردار از مرز لبه رد نشود.
        // خروجی: rg=بردار (مقیاس ±۶۴ پیکسل)، b=اعتماد پر شدن،
        // a=دیده‌شدن کدشده. فرمول بذر همان InterpBlend است
        private const val FS_BG_FILL = """
            #version 300 es
            precision highp float;
            uniform sampler2D uFlow;
            uniform sampler2D uMask;
            uniform sampler2D uPrev;
            uniform sampler2D uLA;
            uniform sampler2D uLB;
            uniform float uFirst;
            in vec2 vUv;
            out vec4 o;
            $FLOW_CODEC
            vec2 encBg(vec2 f) { return clamp((f + 64.0) / 128.0, 0.0, 1.0); }
            vec2 decBg(vec2 e) { return e * 128.0 - 64.0; }
            void main() {
              ivec2 p = ivec2(gl_FragCoord.xy);
              ivec2 mx = textureSize(uFlow, 0) - 1;
              vec4 mask = texture(uMask, vUv);
              float seed = smoothstep(0.45, 0.85, mask.r) * (1.0 - 0.85 * mask.b);
              vec2 own = decFlow(texelFetch(uFlow, p, 0));
              // تکسل مطمئن و کم‌ریسک (0.0.25): بردار خودش بذر است و
              // حلقهٔ همسایه‌ها لازم نیست؛ بیشتر تصویر همین است و هزینهٔ
              // پر کردن فقط دور مرز حرکت خرج می‌شود
              if (mask.r > 0.85 && mask.b < 0.10) {
                o = vec4(encBg(own), clamp(seed, 0.0, 1.0), mask.g);
                return;
              }
              float g0 = 0.5 * (texelFetch(uLA, p, 0).r + texelFetch(uLB, p, 0).r);
              vec2 acc = own * seed;
              float ws = seed;
              float trust = seed;
              for (int j = -1; j <= 1; j++) {
                for (int i = -1; i <= 1; i++) {
                  if (i == 0 && j == 0) continue;
                  ivec2 q = clamp(p + ivec2(i, j), ivec2(0), mx);
                  vec4 mq = texelFetch(uMask, q, 0);
                  float seedQ = smoothstep(0.45, 0.85, mq.r) * (1.0 - 0.85 * mq.b);
                  vec2 fq; float trustQ;
                  if (uFirst > 0.5) {
                    fq = decFlow(texelFetch(uFlow, q, 0));
                    trustQ = seedQ;
                  } else {
                    vec4 prev = texelFetch(uPrev, q, 0);
                    fq = decBg(prev.rg);
                    trustQ = prev.b;
                  }
                  float gq = 0.5 * (texelFetch(uLA, q, 0).r + texelFetch(uLB, q, 0).r);
                  float dl = (g0 - gq) * 8.0;
                  float w = trustQ * exp(-dl * dl) / (1.0 + float(abs(i) + abs(j)));
                  acc += fq * w;
                  ws += w;
                  trust = max(trust, trustQ * 0.82 * exp(-dl * dl * 0.5));
                }
              }
              vec2 filled = ws > 0.001 ? acc / ws : own;
              o = vec4(encBg(filled), clamp(trust, 0.0, 1.0), mask.g);
            }
        """

        // آمار برش صحنه (0.0.22): هر خروجی میانگین بلوک خودش از سطح درشت
        // است؛ r=خطای تطبیق، g=کسر بلوک بد، b/a=روشنایی میانگین A و B
        private const val FS_STATS = """
            #version 300 es
            precision highp float;
            uniform sampler2D uA;
            uniform sampler2D uB;
            uniform sampler2D uFlow;
            uniform vec2 uSize;
            in vec2 vUv;
            out vec4 o;
            $FLOW_CODEC
            void main() {
              ivec2 cell = ivec2(gl_FragCoord.xy);
              ivec2 grid = ivec2(16, 9);
              ivec2 sz = ivec2(uSize);
              ivec2 start = cell * sz / grid;
              ivec2 end = min((cell + 1) * sz / grid, sz);
              vec4 acc = vec4(0.0);
              float count = 0.0;
              for (int y = 0; y < 24; y++) {
                if (start.y + y >= end.y) break;
                for (int x = 0; x < 24; x++) {
                  if (start.x + x >= end.x) break;
                  ivec2 p = start + ivec2(x, y);
                  vec2 f = decFlow(texelFetch(uFlow, p, 0)) * 0.25;
                  vec2 c = (vec2(p) + 0.5) / uSize;
                  vec2 off = 0.5 * f / uSize;
                  float la = texture(uA, c - off).r;
                  float lb = texture(uB, c + off).r;
                  float residual = abs(la - lb);
                  acc += vec4(residual, step(0.18, residual),
                              texelFetch(uA, p, 0).r, texelFetch(uB, p, 0).r);
                  count += 1.0;
                }
              }
              o = count > 0.0 ? clamp(acc / count, 0.0, 1.0) : vec4(0.0);
            }
        """

        // ساخت فریم میانی (0.0.7): برای هر پیکسل چند بردار نامزد (خود پیکسل،
        // چهار همسایه و صفر) امتحان می‌شود و برداری که دو نمونهٔ A و B با آن
        // بیشترین هم‌خوانی را دارند انتخاب می‌شود؛ این هالهٔ لبه‌ها (مو، شانه)
        // را که از بردار پیش‌زمینه روی پس‌زمینه می‌آمد کم می‌کند. جایی که
        // هیچ نامزدی نمی‌خواند، فریم نزدیک‌تر با همان بردار یک‌طرفه نمایش
        // داده می‌شود
        private const val FS_INTERP = """
            #version 300 es
            precision highp float;
            uniform sampler2D uA;
            uniform sampler2D uB;
            uniform sampler2D uFlow;
            uniform sampler2D uLA;
            uniform sampler2D uLB;
            uniform sampler2D uMask;
            uniform sampler2D uBg;
            uniform vec2 uFlowSize;
            uniform float uAlpha;
            in vec2 vUv;
            out vec4 o;
            $FLOW_CODEC
            // بزرگ‌کردن دوطرفهٔ مشترک میدان حرکت (0.0.24): همسایگی ۳×۳
            // تکسل یک‌چهارم رزولوشن با وزن فاصلهٔ مکانی و شباهت روشنایی
            // به فریم راهنما (فریم نزدیک‌تر در زمان)؛ تکسل آن‌طرف لبه وزن
            // ناچیز می‌گیرد تا بردار جسم جلویی در پس‌زمینه پخش نشود.
            // فرمول وزن همان InterpBlend.bilateralWeight است
            vec2 flowAt(vec2 uv, float g) {
              vec2 p = uv * uFlowSize - 0.5;
              vec2 base = floor(p);
              ivec2 mx = ivec2(uFlowSize) - 1;
              vec2 acc = vec2(0.0); float ws = 0.0;
              for (int j = -1; j <= 1; j++) {
                for (int i = -1; i <= 1; i++) {
                  vec2 c = base + vec2(float(i), float(j));
                  ivec2 q = clamp(ivec2(c), ivec2(0), mx);
                  vec2 dxy = p - c;
                  float gc = uAlpha < 0.5 ? texelFetch(uLA, q, 0).r
                                          : texelFetch(uLB, q, 0).r;
                  float d = (g - gc) * 12.0;
                  float w = exp(-dot(dxy, dxy) * 0.9) * (exp(-d * d) + 0.001);
                  acc += decFlow(texelFetch(uFlow, q, 0)) * w;
                  ws += w;
                }
              }
              return acc / max(ws, 0.0001);
            }
            void main() {
              if (uAlpha <= 0.0) { o = vec4(texture(uA, vUv).rgb, 1.0); return; }
              vec2 cand[6];
              ivec2 q = ivec2(vUv * uFlowSize);
              ivec2 mx = ivec2(uFlowSize) - 1;
              vec3 ga = texture(uA, vUv).rgb; vec3 gb = texture(uB, vUv).rgb;
              float g = dot(uAlpha < 0.5 ? ga : gb, vec3(0.2126, 0.7152, 0.0722));
              // پیکسل مطمئن و کم‌ریسک (0.0.25) بزرگ‌کردن دوطرفهٔ ۳×۳
              // لازم ندارد؛ بردار تکسل مرکزی کافی است و بودجهٔ رسم فقط
              // دور لبه‌ها خرج می‌شود تا روانی 0.0.23 برگردد
              vec4 maskEarly = texture(uMask, vUv);
              cand[0] = (maskEarly.r > 0.75 && maskEarly.b < 0.15)
                ? decFlow(texelFetch(uFlow, clamp(q, ivec2(0), mx), 0))
                : flowAt(vUv, g);
              cand[1] = decFlow(texelFetch(uFlow, clamp(q + ivec2(2, 0), ivec2(0), mx), 0));
              cand[2] = decFlow(texelFetch(uFlow, clamp(q - ivec2(2, 0), ivec2(0), mx), 0));
              cand[3] = decFlow(texelFetch(uFlow, clamp(q + ivec2(0, 2), ivec2(0), mx), 0));
              cand[4] = decFlow(texelFetch(uFlow, clamp(q - ivec2(0, 2), ivec2(0), mx), 0));
              vec4 bg = texture(uBg, vUv);
              cand[5] = bg.rg * 128.0 - 64.0;
              // ترکیب نامتقارن آگاه از دیده‌شدن (0.0.22): جایی که پس‌زمینه
              // فقط در یک فریم هست، وزن فریم دیگر تقریباً صفر می‌شود
              vec4 mask = texture(uMask, vUv);
              float vis = mask.g * 2.0 - 1.0;
              // ریسک هاله (0.0.23): حذف فریم اشتباه قوی‌تر می‌شود تا
              // رنگ روشن آسمان روی لبهٔ جسم نیاید
              float strength = 0.92 + 0.065 * mask.b;
              float vA = 1.0 - max(vis, 0.0) * strength;
              float vB = 1.0 - max(-vis, 0.0) * strength;
              float wA = (1.0 - uAlpha) * vA;
              float wB = uAlpha * vB;
              float wSum = max(wA + wB, 0.0001);
              wA /= wSum; wB /= wSum;
              // هزینهٔ نامزدها با روشنایی یک‌چهارم رزولوشن سنجیده می‌شود
              // (0.0.24) و فقط دو نامزد برتر تمام‌رزولوشن warp می‌شوند؛
              // قبلاً هر شش نامزد دو نمونهٔ RGB تمام‌رزولوشن می‌گرفتند و
              // رسم گلوگاه بود. بودجهٔ آزادشده خرج پر کردن پس‌زمینه و
              // بزرگ‌کردن دوطرفهٔ ۳×۳ می‌شود
              vec2 bestF = cand[0];
              vec2 secondF = cand[0];
              float bestErr = 1e9;
              float secondErr = 1e9;
              for (int k = 0; k < 6; k++) {
                vec2 f = cand[k] / uFlowSize;
                float la = texture(uLA, vUv - uAlpha * f).r;
                float lb = texture(uLB, vUv + (1.0 - uAlpha) * f).r;
                float err = abs(la - lb) * 3.0 + (k == 0 ? 0.0 : 0.01);
                if (err < bestErr) {
                  secondErr = bestErr; secondF = bestF;
                  bestErr = err; bestF = cand[k];
                } else if (err < secondErr) {
                  secondErr = err; secondF = cand[k];
                }
              }
              vec2 bf = bestF / uFlowSize;
              vec3 bestC = texture(uA, vUv - uAlpha * bf).rgb * wA +
                           texture(uB, vUv + (1.0 - uAlpha) * bf).rgb * wB;
              vec2 sf = secondF / uFlowSize;
              vec3 secondC = texture(uA, vUv - uAlpha * sf).rgb * wA +
                             texture(uB, vUv + (1.0 - uAlpha) * sf).rgb * wB;
              // ترکیب نرم دو نامزد برتر (0.0.22): لبهٔ تصمیم پاره و سوسوزن
              // نمی‌شود؛ سهم نامزد دوم سقف دارد تا شبح ساخته نشود
              float share = secondErr > 1e8 ? 0.0 :
                0.30 * exp(-max(secondErr - bestErr, 0.0) / 0.045);
              vec3 warped = mix(bestC, secondC, share);
              // نمونه‌برداری تک‌فریمی با جریان پرشدهٔ پس‌زمینه (0.0.24):
              // در نوار کم‌اعتماد/پرریسک که جهت دیده‌شدن معلوم است،
              // پس‌زمینه فقط از فریمی می‌آید که در آن دیده می‌شود و با
              // بردار خودش جابه‌جا می‌شود؛ فرمول قدرت همان InterpBlend است
              float badness = max(1.0 - smoothstep(0.10, 0.70, mask.r), mask.b);
              float fillStrength = badness *
                smoothstep(0.15, 0.75, abs(vis)) * bg.b * 0.9;
              if (fillStrength > 0.001) {
                vec2 bgf = cand[5] / uFlowSize;
                vec3 bgCol = vis > 0.0
                  ? texture(uB, vUv + (1.0 - uAlpha) * bgf).rgb
                  : texture(uA, vUv - uAlpha * bgf).rgb;
                warped = mix(warped, bgCol, fillStrength);
              }
              // اعتماد رسم (0.0.25): در نوار پرریسک با جهت دیده‌شدن
              // نامعلوم، برگشت به فریم نزدیک‌تر قوی‌تر است تا لبه تمیز
              // بماند؛ فرمول همان InterpBlend.drawConfidence است
              float uncertain = 1.0 - clamp(abs(vis), 0.0, 1.0);
              float conf = (1.0 - smoothstep(0.06, 0.20, bestErr)) *
                (0.15 + 0.85 * smoothstep(0.10, 0.70, mask.r)) *
                clamp(1.0 - mask.b * (0.45 + 0.35 * uncertain), 0.0, 1.0);
              vec3 nearest = uAlpha < 0.5 ? ga : gb;
              o = vec4(mix(nearest, warped, conf), 1.0);
            }
        """
    }
}

/**
 * SurfaceHolder ساختگی برای سطح ورودی فریم‌ساز (0.0.6). ExoPlayer با
 * setVideoSurface اندازهٔ سطح را نمی‌داند و خط لولهٔ افکت Media3 خطای
 * 7001 «width -1 must be positive» می‌داد؛ با setVideoSurfaceHolder اندازه
 * از getSurfaceFrame خوانده و با surfaceChanged به‌روز می‌شود.
 */
class InterpSurfaceHolder(private val surface: Surface, width: Int, height: Int) : android.view.SurfaceHolder {
    private val callbacks = java.util.concurrent.CopyOnWriteArrayList<android.view.SurfaceHolder.Callback>()
    private val frame = android.graphics.Rect(0, 0, width, height)

    fun updateSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        if (frame.width() == width && frame.height() == height) return
        frame.set(0, 0, width, height)
        for (c in callbacks) c.surfaceChanged(this, android.graphics.PixelFormat.RGBA_8888, width, height)
    }

    override fun addCallback(callback: android.view.SurfaceHolder.Callback) { callbacks.addIfAbsent(callback) }
    override fun removeCallback(callback: android.view.SurfaceHolder.Callback) { callbacks.remove(callback) }
    override fun isCreating(): Boolean = false
    @Deprecated("Deprecated in Java")
    override fun setType(type: Int) {}
    override fun setFixedSize(width: Int, height: Int) {}
    override fun setSizeFromLayout() {}
    override fun setFormat(format: Int) {}
    override fun setKeepScreenOn(screenOn: Boolean) {}
    override fun lockCanvas(): android.graphics.Canvas? = null
    override fun lockCanvas(dirty: android.graphics.Rect?): android.graphics.Canvas? = null
    override fun unlockCanvasAndPost(canvas: android.graphics.Canvas) {}
    override fun getSurfaceFrame(): android.graphics.Rect = android.graphics.Rect(frame)
    override fun getSurface(): Surface = surface
}
