package com.morteza.vivlume

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.ColorLut
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.RgbMatrix
import kotlin.math.abs

/**
 * تنظیم زندهٔ روشنایی/کنتراست/اشباع بدون بازسازی خط لولهٔ GL.
 *
 * مشکل نسخهٔ ۱٫۱: با هر حرکت اسلایدر، setVideoEffects صدا زده می‌شد و کل
 * زنجیرهٔ افکت از نو ساخته می‌شد؛ همین ویدیو را فریز می‌کرد.
 * این‌جا یک افکت ثابت یک‌بار نصب می‌شود و Media3 برای هر فریم
 * [getMatrix] را صدا می‌زند؛ اسلایدر فقط مقادیر volatile را عوض می‌کند.
 */
@androidx.media3.common.util.UnstableApi
class MutableColorMatrix : RgbMatrix {
    @Volatile var brightness: Float = 0f   // ‎-۱۰۰..۱۰۰
    @Volatile var contrast: Float = 0f     // ‎-۱۰۰..۱۰۰
    @Volatile var saturation: Float = 0f   // ‎-۱۰۰..۱۰۰

    /**
     * نسخهٔ ۱٫۳: وقتی هر سه تنظیم خنثی‌اند افکت «بی‌اثر» گزارش می‌شود تا
     * Media3 اصلاً خط لولهٔ GL را برای آن نسازد. در نسخهٔ ۱٫۲ این افکت
     * همیشه فعال بود و روی بعضی گوشی‌ها کل پخش با
     * ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED از کار می‌افتاد.
     */
    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = isNeutral()

    fun isNeutral(): Boolean = isNeutralValues(brightness, contrast, saturation)

    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray =
        colorMatrix(brightness, contrast, saturation)

    companion object {
        fun isNeutralValues(brightness: Float, contrast: Float, saturation: Float): Boolean =
            abs(brightness) < 0.01f && abs(contrast) < 0.01f && abs(saturation) < 0.01f

        /**
         * ماتریس ۴×۴ ستون‌محور (قرارداد Media3/OpenGL) برای
         * اشباع ← کنتراست ← روشنایی. مقادیر ورودی ‎-۱۰۰..۱۰۰.
         *
         * بازبینی نسخهٔ ۱٫۴: چیدمان ستون‌محور و آفست در m[12..14] درست است
         * (قرارداد android.opengl.Matrix که RgbMatrix می‌خواهد)؛ کنتراست
         * حول خاکستری میانی (۰٫۵) شیب می‌گیرد و روشنایی مقیاس کلی است،
         * پس هر سه اسلایدر اثر قابل‌مشاهده دارند.
         */
        fun colorMatrix(brightness: Float, contrast: Float, saturation: Float): FloatArray {
            // اشباع: ۰ = خاکستری، ۱ = عادی، ۲ = دوبرابر
            val s = (1f + saturation / 100f).coerceIn(0f, 2f)
            val lr = 0.2126f; val lg = 0.7152f; val lb = 0.0722f
            val sr = (1f - s) * lr; val sg = (1f - s) * lg; val sb = (1f - s) * lb
            // سطرهای ماتریس اشباع
            val sat = arrayOf(
                floatArrayOf(sr + s, sg, sb),
                floatArrayOf(sr, sg + s, sb),
                floatArrayOf(sr, sg, sb + s)
            )
            // کنتراست: شیب حول خاکستری میانی؛ روشنایی: مقیاس کلی
            val c = (1f + contrast / 100f).coerceIn(0.05f, 2f)
            val bScale = (1f + brightness / 100f).coerceIn(0.1f, 2f)
            val gain = c * bScale
            val offset = (0.5f - 0.5f * c) * bScale
            // خروجی ستون‌محور ۴×۴
            val m = FloatArray(16)
            for (col in 0..2) {
                for (row in 0..2) {
                    m[col * 4 + row] = sat[row][col] * gain
                }
            }
            m[12] = offset; m[13] = offset; m[14] = offset
            m[15] = 1f
            return m
        }
    }
}

/**
 * ترکیب زنجیرهٔ افکت تصویر (نسخهٔ ۱٫۴ — رفع باگ لاگ مرتضی).
 *
 * در نسخه‌های ۱٫۲ و ۱٫۳ افکت LUT همیشه داخل زنجیره بود، حتی وقتی خاموش
 * بود؛ روی گوشی مرتضی (شیائومی، اندروید ۱۲) با اولین تغییر کنتراست پخش با
 * ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED می‌مرد، چون بافت LUT هیچ‌وقت
 * ساخته نشده بود. حالا زنجیره داینامیک است: LUT فقط وقتی واقعاً بارگذاری
 * و فعال است داخل زنجیره می‌آید؛ تنظیم رنگ به‌تنهایی فقط ماتریس رنگ است.
 * زنجیره فقط هنگام تغییر ترکیب (روشن/خاموش/واردکردن/بازنشانی LUT یا
 * خنثی‌شدن/غیرخنثی‌شدن تنظیمات) بازسازی می‌شود، نه با حرکت اسلایدرها.
 */
object EffectChain {
    data class Composition(
        val includeMatrix: Boolean,
        val includeLut: Boolean,
        // شارپنینگ CAS (نسخهٔ ۱٫۹)؛ پیش‌فرض خاموش تا صداهای قدیمی
        // بدون تغییر کامپایل شوند. مثل LUT فقط وقتی واقعاً فعال است
        // داخل زنجیره می‌آید و آخرین حلقهٔ زنجیره است.
        val includeCas: Boolean = false,
        // نرم‌سازی حرکت Optical Flow (۷ دی ۱۴۰۵)؛ بعد از CAS می‌نشیند
        // تا روی تصویر نهایی کار کند و فقط وقتی روشن است داخل زنجیره است
        val includeOpticalFlow: Boolean = false,
        // 0.0.18: روش تیزی (SharpenMode) و بزرگ‌نمایی EASU؛ تغییرشان زنجیره را بازسازی می‌کند
        val sharpenMode: Int = 0,
        val upscale: Boolean = false
    ) {
        val isEmpty: Boolean get() =
            !includeMatrix && !includeLut && !includeCas && !includeOpticalFlow
        fun describeFa(): String {
            if (isEmpty) return "بدون افکت"
            val parts = mutableListOf<String>()
            if (includeMatrix) parts += "ماتریس رنگ"
            if (includeLut) parts += "LUT"
            if (includeCas) parts += if (sharpenMode == SharpenMode.FSR1)
                (if (upscale) "FSR 1 (EASU+RCAS)" else "FSR 1 (RCAS)") else "شارپنینگ CAS"
            if (includeOpticalFlow) parts += "نرم‌سازی حرکت"
            return parts.joinToString(" + ")
        }
    }

    fun compose(
        adjustmentsActive: Boolean, lutActive: Boolean, casActive: Boolean = false,
        opticalFlowActive: Boolean = false, sharpenMode: Int = 0, upscale: Boolean = false
    ): Composition = Composition(
        includeMatrix = adjustmentsActive, includeLut = lutActive, includeCas = casActive,
        includeOpticalFlow = opticalFlowActive,
        sharpenMode = if (casActive) SharpenMode.effective(sharpenMode) else 0,
        upscale = casActive && SharpenMode.effective(sharpenMode) == SharpenMode.FSR1 && upscale
    )

    fun compose(
        brightness: Float, contrast: Float, saturation: Float, lutActive: Boolean,
        casActive: Boolean = false, opticalFlowActive: Boolean = false
    ): Composition = compose(
        adjustmentsActive = !MutableColorMatrix.isNeutralValues(brightness, contrast, saturation),
        lutActive = lutActive,
        casActive = casActive,
        opticalFlowActive = opticalFlowActive
    )
}

/**
 * تصمیم نصب زنجیرهٔ افکت روی پلیر (نسخهٔ ۱٫۷٫۱ — رفع بی‌اثر بودن
 * افکت روی استریم URL).
 *
 * علت ریشه‌ای از لاگ مرتضی: استریم با تنظیم خنثی شروع شد و
 * refreshEffects در شروع پخش، چون ترکیب خالی بود، اصلاً
 * setVideoEffects را صدا نزد. طبق قرارداد Media3 این متد باید دست‌کم
 * یک‌بار **قبل از prepare** صدا زده شود تا خط لولهٔ افکت ساخته شود؛
 * تغییرهای بعدی وسط پخش فقط وقتی اثر می‌گذارند که آن صدای اول انجام
 * شده باشد. روی فایل محلی تنظیمات ذخیره‌شده معمولاً غیرخنثی بود، پس
 * زنجیره قبل از prepare نصب می‌شد و افکت کار می‌کرد؛ روی استریمِ
 * خنثی‌شروع، اولین فعال‌سازی وسط پخش هیچ اثری روی تصویر نداشت، هرچند
 * لاگ نصب زنجیره را نشان می‌داد.
 *
 * رفع: قبل از prepare همیشه یک‌بار setVideoEffects صدا زده می‌شود
 * (با زنجیرهٔ واقعی یا فهرست خالی در حالت خنثی — همان روش مستند
 * Media3) تا خط لوله آماده باشد؛ بعد از آن تغییر ترکیب وسط پخش
 * (پیش‌نمایش/اعمال/بازنشانی) زنده اعمال می‌شود. اگر به هر دلیل خط
 * لوله آماده نبود و افکت وسط پخش فعال شد، پخش یک‌بار دوباره prepare
 * می‌شود تا افکت واقعاً بنشیند.
 */
object EffectPipeline {
    enum class Action { PRIME_EMPTY, INSTALL, REMOVE, NONE }

    data class Decision(val action: Action, val needsReprepare: Boolean = false)

    /**
     * [installed] ترکیب نصب‌شدهٔ فعلی (null = بدون افکت)، [desired]
     * ترکیب خواسته‌شده، [primedBeforePrepare] آیا قبل از prepare
     * setVideoEffects صدا زده شده، [beforePrepare] آیا همین صدا قبل
     * از prepare انجام می‌شود.
     */
    fun decide(
        primedBeforePrepare: Boolean,
        installed: EffectChain.Composition?,
        desired: EffectChain.Composition,
        beforePrepare: Boolean
    ): Decision {
        val installedEmpty = installed == null || installed.isEmpty
        if (beforePrepare) {
            return if (desired.isEmpty) Decision(Action.PRIME_EMPTY)
            else Decision(Action.INSTALL)
        }
        if (desired.isEmpty) {
            return if (installedEmpty) Decision(Action.NONE)
            else Decision(Action.REMOVE)
        }
        if (!installedEmpty && installed == desired) return Decision(Action.NONE)
        // فعال‌سازی/تغییر ترکیب وسط پخش: فقط وقتی خط لوله قبل از
        // prepare آماده شده باشد بدون شروع دوباره اثر می‌گذارد
        return Decision(Action.INSTALL, needsReprepare = !primedBeforePrepare)
    }
}

/**
 * LUT قابل تعویض زنده با بافت OpenGL اختصاصی خودش.
 *
 * علت ریشه‌ای باگ ۱٫۳: این کلاس به SingleColorLut واگذار می‌کرد ولی
 * toGlShaderProgram پیش‌فرض ColorLut صدا زده می‌شد، پس بافت delegate
 * هیچ‌وقت ساخته نمی‌شد و getLutTextureId خطای «The LUT has not been
 * stored as a texture in OpenGL yet» می‌داد. حالا خود کلاس بافت را در
 * toGlShaderProgram (روی نخ GL، قبل از جریان فریم‌ها) می‌سازد و هنگام
 * تعویض فایل/شدت، در اولین فریم بعدی روی همان نخ GL بافت را عوض می‌کند.
 * روشن/خاموش‌کردن مکرر هم امن است: release شناسهٔ بافت را پاک می‌کند و
 * نصب بعدی دوباره آن را می‌سازد؛ بافت کهنه‌ای باقی نمی‌ماند.
 *
 * توجه: این افکت فقط وقتی LUT فعال است باید داخل زنجیره باشد
 * (ببینید EffectChain)؛ در حالت خاموش اصلاً نصب نمی‌شود.
 */
@androidx.media3.common.util.UnstableApi
class MutableLut : ColorLut {
    @Volatile private var pendingBitmap: Bitmap? = null
    @Volatile private var dirty: Boolean = true

    // فقط روی نخ GL خوانده/نوشته می‌شود (toGlShaderProgram/drawFrame/release)
    private var textureId: Int = NO_TEXTURE

    /** آیا LUT واقعی بارگذاری و فعال است؟ */
    @Volatile var active: Boolean = false
        private set

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = !active

    /** مکعب جدید (یا null برای خاموش)؛ از هر نخی قابل صدا زدن است. */
    fun setCube(cube: Array<Array<IntArray>>?) {
        pendingBitmap = cube?.let { LutParser.cubeToBitmap(it) }
        active = cube != null
        dirty = true
    }

    /** ساخت/تعویض بافت؛ فقط روی نخ GL صدا زده می‌شود. */
    private fun ensureTexture() {
        if (!dirty && textureId != NO_TEXTURE) return
        val bitmap = pendingBitmap ?: LutParser.cubeToBitmap(identityCube(IDENTITY_SIZE))
        if (textureId != NO_TEXTURE) {
            try { GlUtil.deleteTexture(textureId) } catch (e: GlUtil.GlException) { /* بافت قبلی */ }
            textureId = NO_TEXTURE
        }
        textureId = GlUtil.createTexture(bitmap)
        dirty = false
    }

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        if (useHdr) throw VideoFrameProcessingException("ColorLut از HDR پشتیبانی نمی‌کند")
        try {
            ensureTexture()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException("ساخت بافت LUT ناموفق بود", e)
        }
        // برنامهٔ شیدر پیش‌فرض ColorLut که getLutTextureId/getLength همین
        // کلاس را برای هر فریم صدا می‌زند
        return super.toGlShaderProgram(context, useHdr)
    }

    override fun getLutTextureId(presentationTimeUs: Long): Int {
        // روی نخ GL (drawFrame): اگر فایل/شدت عوض شده باشد بافت همین‌جا
        // عوض می‌شود؛ هیچ‌وقت شناسهٔ ساخته‌نشده برنمی‌گردد
        ensureTexture()
        return textureId
    }

    override fun getLength(presentationTimeUs: Long): Int =
        pendingBitmap?.width ?: IDENTITY_SIZE

    override fun release() {
        if (textureId != NO_TEXTURE) {
            try { GlUtil.deleteTexture(textureId) } catch (e: GlUtil.GlException) { /* نادیده */ }
            textureId = NO_TEXTURE
        }
        dirty = true
    }

    companion object {
        private const val NO_TEXTURE = -1
        private const val IDENTITY_SIZE = 2
        fun identityCube(n: Int): Array<Array<IntArray>> = Array(n) { r ->
            Array(n) { g ->
                IntArray(n) { b ->
                    val ri = r * 255 / (n - 1); val gi = g * 255 / (n - 1); val bi = b * 255 / (n - 1)
                    (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
                }
            }
        }
    }
}

/** محاسبهٔ مقیاس سطح ویدیو برای حالت‌های نسبت تصویر (قابل تست واحد). */
object AspectMath {
    const val MODE_FIT = 0
    const val MODE_FILL = 1      // پر کردن صفحه (برش لبه‌ها)
    const val MODE_ZOOM = 2      // برش و زوم بیشتر
    const val MODE_STRETCH = 3   // کشیده تا لبه‌های صفحه
    const val MODE_16_9 = 4
    const val MODE_4_3 = 5
    const val MODE_ORIGINAL = 6  // اندازهٔ اصلی (پیکسل‌به‌پیکسل، وسط صفحه)

    /**
     * مقیاس (scaleX, scaleY) سطح ویدیو نسبت به اندازهٔ «برازش» آن.
     * [displayW]/[displayH] اندازهٔ نمایش ویدیو در حالت برازش داخل
     * صفحهٔ [viewW]×[viewH] است. [videoW]/[videoH] اندازهٔ بومی ویدیو
     * است و فقط برای حالت اندازهٔ اصلی لازم است.
     */
    fun scale(
        mode: Int, viewW: Int, viewH: Int, displayW: Int, displayH: Int,
        videoW: Int = 0, videoH: Int = 0
    ): Pair<Float, Float> {
        if (viewW <= 0 || viewH <= 0 || displayW <= 0 || displayH <= 0) return 1f to 1f
        val vw = viewW.toFloat(); val vh = viewH.toFloat()
        val dw = displayW.toFloat(); val dh = displayH.toFloat()
        return when (mode) {
            MODE_FILL -> {
                val k = maxOf(vw / dw, vh / dh); k to k
            }
            MODE_ZOOM -> {
                val k = maxOf(vw / dw, vh / dh) * 1.3f; k to k
            }
            MODE_STRETCH -> (vw / dw) to (vh / dh)
            MODE_16_9, MODE_4_3 -> {
                val target = if (mode == MODE_16_9) 16f / 9f else 4f / 3f
                val w = minOf(vw, vh * target)
                val h = w / target
                (w / dw) to (h / dh)
            }
            MODE_ORIGINAL -> {
                if (videoW <= 0 || videoH <= 0) 1f to 1f
                else (videoW / dw) to (videoH / dh)
            }
            else -> 1f to 1f
        }
    }

    /**
     * عرض نوارهای شناور پلیر (عنوان/کنترل) در نسخهٔ ۱٫۸٫۲: نوارها با قاب
     * واقعی نمایش ویدیو هم‌عرض و وسط‌چین می‌شوند تا در ویدیوی ستونی/۴:۳
     * روی نوارهای سیاه کناری کش نیایند (گزارش مرتضی با اسکرین‌شات).
     * [displayW] عرض برازش و [scaleX] مقیاس حالت جاری است؛ عرض مؤثر
     * ویدیو از عرض صفحه بیشتر نمی‌شود و نوار دست‌کم [minBarW] می‌ماند
     * تا دکمه‌ها جا شوند، ولی از صفحه (منهای حاشیه) پهن‌تر نمی‌شود.
     */
    fun overlayBarWidth(viewW: Int, displayW: Int, scaleX: Float,
                        marginPx: Int, minBarW: Int): Int {
        if (viewW <= 0) return 0
        val maxBar = (viewW - marginPx * 2).coerceAtLeast(1)
        if (displayW <= 0 || scaleX <= 0f) return maxBar
        val effective = minOf(viewW.toFloat(), displayW * scaleX).toInt()
        return (effective - marginPx * 2).coerceIn(minOf(minBarW, maxBar), maxBar)
    }

    /**
     * انتخاب اندازهٔ ویدیو از چند منبع (۱٫۱۶٫۴): لاگ مرتضی نشان داد
     * player.videoSize روی گوشی او ۰×۰ می‌ماند و همهٔ حالت‌ها «اعمال
     * نشد» می‌گرفتند؛ پس به ترتیب اندازهٔ ذخیره‌شده از رویداد، مقدار
     * جاری پلیر، قالب ترک ویدیوی انتخاب‌شده و در نهایت اندازهٔ خود
     * سطح (نسبت نمایش برازش) امتحان می‌شود. خروجی (عرض، ارتفاع، منبع).
     */
    fun resolveSize(candidates: List<Triple<Int, Int, String>>): Triple<Int, Int, String>? =
        candidates.firstOrNull { it.first > 0 && it.second > 0 }

    /** اندازهٔ نمایش در حالت برازش برای ویدیوی [videoW]×[videoH] داخل صفحه. */
    fun fitSize(viewW: Int, viewH: Int, videoW: Int, videoH: Int): Pair<Int, Int> {
        if (viewW <= 0 || viewH <= 0 || videoW <= 0 || videoH <= 0) return viewW to viewH
        val videoAspect = videoW.toFloat() / videoH
        val viewAspect = viewW.toFloat() / viewH
        return if (videoAspect > viewAspect) {
            viewW to (viewW / videoAspect).toInt().coerceAtLeast(1)
        } else {
            (viewH * videoAspect).toInt().coerceAtLeast(1) to viewH
        }
    }
}

/** سورت فهرست ویدیوها بر اساس اسم، حجم و تاریخ (قابل تست واحد). */
object VideoSort {
    const val NAME_ASC = 0
    const val NAME_DESC = 1
    const val SIZE_DESC = 2
    const val SIZE_ASC = 3
    const val DATE_DESC = 4
    const val DATE_ASC = 5

    val namesFa = listOf(
        "اسم (الف تا ی)", "اسم (ی تا الف)",
        "حجم (بزرگ به کوچک)", "حجم (کوچک به بزرگ)",
        "تاریخ (جدید به قدیم)", "تاریخ (قدیم به جدید)"
    )

    fun <T> sort(
        items: List<T>, mode: Int,
        title: (T) -> String, size: (T) -> Long, date: (T) -> Long
    ): List<T> = when (mode) {
        NAME_ASC -> items.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { title(it) })
        NAME_DESC -> items.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { title(it) })
        SIZE_DESC -> items.sortedByDescending { size(it) }
        SIZE_ASC -> items.sortedBy { size(it) }
        DATE_ASC -> items.sortedBy { date(it) }
        else -> items.sortedByDescending { date(it) }
    }
}

/** رنگ‌های پیش‌فرض زیرنویس برای انتخاب سریع. */
object SubtitleColors {
    val presets: List<Pair<String, Int>> = listOf(
        "سفید" to 0xFFFFFFFF.toInt(),
        "زرد" to 0xFFFFFF00.toInt(),
        "زرد شاموتی" to 0xFFE9BE5A.toInt(),
        "سبز روشن" to 0xFF7CFC9A.toInt(),
        "آبی آسمانی" to 0xFF7DD3FC.toInt(),
        "صورتی" to 0xFFF9A8D4.toInt(),
        "نارنجی" to 0xFFFFB067.toInt(),
        "مشکی" to 0xFF000000.toInt()
    )

    fun nameOf(color: Int): String =
        presets.firstOrNull { it.second == color }?.first ?: "سفارشی"

    fun isLight(color: Int): Boolean {
        val r = (color shr 16) and 0xFF; val g = (color shr 8) and 0xFF; val b = color and 0xFF
        return abs(0.299 * r + 0.587 * g + 0.114 * b) > 140
    }
}

/**
 * شارپنینگ تطبیقی با کنتراست (AMD FidelityFX CAS) — نسخهٔ ۱٫۹.
 *
 * برخلاف شارپنینگ سادهٔ «تفاضل از بلور» که دور لبه‌های پرکنتراست هاله
 * (ringing) می‌سازد و نویز نواحی تخت را هم تقویت می‌کند، CAS برای هر
 * پیکسل و هر کانال رنگی جداگانه از روی کمینه/بیشینهٔ همسایه‌های صلیبی
 * (بالا/چپ/مرکز/راست/پایین) یک وزن تطبیقی می‌سازد: هرچه کنتراست محلی
 * به سقف/کف دامنه نزدیک‌تر باشد وزن کمتر می‌شود، پس لبه‌های ازپیش
 * تیز دست‌نخورده می‌مانند و جزئیات نرم (مثلاً ویدیوی کم‌کیفیت یا
 * مقیاس‌شده) تیزتر دیده می‌شوند.
 *
 * مثل [MutableColorMatrix] یک افکت ثابت است که یک‌بار نصب می‌شود و
 * اسلایدر فقط مقادیر volatile را عوض می‌کند؛ شدت در هر فریم به‌صورت
 * یونیفرم به شیدر می‌رسد و نیازی به بازسازی زنجیره نیست. وقتی خاموش
 * است یا شدت تقریباً صفر است [isNoOp] درست برمی‌گردد و طبق قرارداد
 * [EffectChain] اصلاً داخل زنجیره نمی‌آید؛ آخرین حلقهٔ زنجیره است تا
 * روی خروجی نهایی ماتریس رنگ و LUT اعمال شود.
 */
@androidx.media3.common.util.UnstableApi
class MutableCas : GlEffect {
    /** شدت شارپنینگ ۰..۱ (۰ = خاموش، ۱ = بیشینهٔ CAS). */
    @Volatile var strength: Float = 0f
        set(value) { field = value.coerceIn(0f, 1f) }

    /** آیا شارپنینگ روشن است؟ (سوییچ تنظیمات تصویر) */
    @Volatile var active: Boolean = false

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean =
        !active || strength <= 0.001f

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        if (useHdr) throw VideoFrameProcessingException("شارپنینگ CAS از HDR پشتیبانی نمی‌کند")
        return CasShaderProgram(this)
    }

    /**
     * برنامهٔ شیدر CAS روی [BaseGlShaderProgram] مدیا۳: کلاس پایه استخر
     * بافت خروجی و صف فریم‌ها را مدیریت می‌کند؛ این‌جا فقط
     * [configure] (اندازهٔ تکسل از ابعاد ورودی) و [drawFrame] (یونیفرم
     * شدت در هر فریم + رسم چهارضلعی تمام‌قاب) پیاده می‌شود، دقیقاً مثل
     * افکت‌های داخلی خود Media3 (مثلاً AlphaScaleShaderProgram).
     */
    private class CasShaderProgram(private val cas: MutableCas) :
        BaseGlShaderProgram(/* useHighPrecisionColorComponents= */ false, /* texturePoolCapacity= */ 1) {

        private val glProgram: GlProgram = try {
            GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException("ساخت برنامهٔ شیدر CAS ناموفق بود", e)
        }

        init {
            // رسم قاب روی کل فضای نرمال‌شدهٔ دستگاه (‎-۱..۱)
            glProgram.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )
            val identity = GlUtil.create4x4IdentityMatrix()
            glProgram.setFloatsUniform("uTransformationMatrix", identity)
            glProgram.setFloatsUniform("uTexTransformationMatrix", identity)
            // مقدار اولیه تا قبل از اولین configure هم یونیفرم تعریف‌شده باشد
            glProgram.setFloatsUniform("uTexelSize", floatArrayOf(1f / 1920f, 1f / 1080f))
            glProgram.setFloatUniform("uStrength", 0f)
        }

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            // اندازهٔ یک تکسل در فضای مختصات بافت؛ شیدر با آن چهار
            // همسایهٔ صلیبی پیکسل مرکزی را نمونه‌برداری می‌کند.
            // GlProgram یونیفرم‌ها را نگه می‌دارد و در هر drawFrame
            // دوباره می‌بندد، پس تنظیم همین‌جا کافی است.
            if (inputWidth > 0 && inputHeight > 0) {
                glProgram.setFloatsUniform(
                    "uTexelSize",
                    floatArrayOf(1f / inputWidth, 1f / inputHeight)
                )
            }
            return Size(inputWidth, inputHeight)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            try {
                glProgram.use()
                glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, /* texUnitIndex= */ 0)
                // شدت زنده از اسلایدر؛ اگر وسط پخش خاموش شده باشد ولی
                // زنجیره هنوز بازسازی نشده باشد، شدت صفر یعنی عبور
                // بدون تغییر تصویر (بدون پرش ناگهانی).
                glProgram.setFloatUniform(
                    "uStrength", if (cas.active) cas.strength else 0f
                )
                glProgram.bindAttributesAndUniforms()
                // نوار مثلثی چهاررأسی = چهارضلعی تمام‌قاب
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, /* first= */ 0, /* count= */ 4)
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e, presentationTimeUs)
            }
        }

        override fun release() {
            super.release()
            try {
                glProgram.delete()
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e)
            }
        }

        companion object {
            // شیدر رأسی استاندارد Media3: موقعیت قاب و مختصات بافت از
            // روی همان رأس ساخته می‌شود (بدون ویژگی aTexCoords جدا).
            private const val VERTEX_SHADER = """
                #version 100
                attribute vec4 aFramePosition;
                uniform mat4 uTransformationMatrix;
                uniform mat4 uTexTransformationMatrix;
                varying vec2 vTexSamplingCoord;
                void main() {
                  gl_Position = uTransformationMatrix * aFramePosition;
                  vec4 texturePosition = vec4(aFramePosition.x * 0.5 + 0.5,
                                              aFramePosition.y * 0.5 + 0.5, 0.0, 1.0);
                  vTexSamplingCoord = (uTexTransformationMatrix * texturePosition).xy;
                }
            """

            // شیدر قطعه‌ای CAS (GLSL ES 2.0): نمونه‌برداری صلیبی
            // b/d/e/f/h (بالا/چپ/مرکز/راست/پایین)، وزن تطبیقی هر کانال
            // از فرمول FidelityFX و ترکیب نهایی نرمال‌شده.
            private const val FRAGMENT_SHADER = """
                #version 100
                precision mediump float;
                uniform sampler2D uTexSampler;
                uniform vec2 uTexelSize;
                uniform float uStrength;
                varying vec2 vTexSamplingCoord;
                void main() {
                  vec2 uv = vTexSamplingCoord;
                  vec3 b = texture2D(uTexSampler, uv + vec2(0.0, -uTexelSize.y)).rgb;
                  vec3 d = texture2D(uTexSampler, uv + vec2(-uTexelSize.x, 0.0)).rgb;
                  vec4 e = texture2D(uTexSampler, uv);
                  vec3 f = texture2D(uTexSampler, uv + vec2(uTexelSize.x, 0.0)).rgb;
                  vec3 h = texture2D(uTexSampler, uv + vec2(0.0, uTexelSize.y)).rgb;

                  // کمینه/بیشینهٔ هر کانال در صلیب پنج‌تایی
                  vec3 mn = min(b, min(d, min(e.rgb, min(f, h))));
                  vec3 mx = max(b, max(d, max(e.rgb, max(f, h))));

                  // دامنهٔ تطبیقی CAS: نزدیک سقف (mx نزدیک ۱) یا کف
                  // (mn نزدیک ۰) وزن کم می‌شود تا هاله ساخته نشود.
                  // max با اپسیلون جلوی تقسیم بر صفر در نواحی کاملاً
                  // سیاه را می‌گیرد.
                  vec3 amp = sqrt(clamp(min(mn, 2.0 - mx) / max(mx, vec3(0.001)),
                                        0.0, 1.0));

                  // وزن اوج FidelityFX: در شدت ۱ برابر ‎-۱/۵ (بیشینهٔ
                  // CAS) و با کم‌شدن شدت به‌صورت پیوسته به صفر می‌رسد
                  // تا ابتدای اسلایدر پرش ناگهانی نداشته باشد.
                  float sharpness = clamp(uStrength, 0.0, 1.0);
                  float peak = -sharpness / mix(8.0, 5.0, sharpness);
                  vec3 w = amp * peak;

                  // ترکیب نرمال‌شده: مرکز با وزن ۱ و هر همسایه با وزن w
                  // (منفی)؛ مخرج 1+4w روشنایی کلی را حفظ می‌کند.
                  vec3 sharpened = (e.rgb + w * (b + d + f + h)) / (1.0 + 4.0 * w);
                  gl_FragColor = vec4(clamp(sharpened, 0.0, 1.0), e.a);
                }
            """
        }
    }
}

/**
 * نرم‌سازی حرکت با برآورد Optical Flow (درخواست مرتضی، ۷ دی ۱۴۰۵).
 *
 * محدودیت صادقانهٔ معماری: زنجیرهٔ افکت Media3 هر فریم دیکدشده را
 * دقیقاً یک‌بار پردازش می‌کند و نمی‌تواند فریم میانی تازه بسازد یا
 * نرخ فریم خروجی را دوبرابر کند؛ پس این پیاده‌سازی فریم‌سازی واقعی
 * (مثل Motion Smoothing تلویزیون) نیست. نزدیک‌ترین کار ممکن در این
 * معماری انجام می‌شود: فریم قبلی نگه داشته می‌شود، برای هر پیکسل با
 * جست‌وجوی بلوکی ارزان در همسایگی فریم قبلی بردار حرکت برآورد
 * می‌شود، فریم قبلی نصف بردار جابه‌جا (warp) و با فریم جاری ترکیب
 * می‌شود. نتیجه حرکت پله‌پلهٔ ویدیوهای ۲۴/۳۰ فریمی را نرم‌تر نشان
 * می‌دهد، ولی در حرکت‌های خیلی سریع ممکن است هالهٔ خفیف (ghosting)
 * دیده شود؛ به همین دلیل پیش‌فرض خاموش است و در برش صحنه (اختلاف
 * زیاد فریم‌ها) ترکیب خودکار کم و صفر می‌شود.
 *
 * مثل [MutableCas] افکت ثابت است؛ سوییچ فقط مقدار volatile را عوض
 * می‌کند و وقتی خاموش است طبق قرارداد [EffectChain] اصلاً داخل
 * زنجیره نمی‌آید و هیچ هزینه‌ای ندارد. آخرین حلقهٔ زنجیره است.
 */
@androidx.media3.common.util.UnstableApi
class MutableOpticalFlow : GlEffect {
    /** آیا نرم‌سازی حرکت روشن است؟ (تنظیمات پخش / تنظیم تصویر پلیر) */
    @Volatile var active: Boolean = false

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = !active

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        if (useHdr) throw VideoFrameProcessingException("نرم‌سازی حرکت از HDR پشتیبانی نمی‌کند")
        return OpticalFlowShaderProgram(this)
    }

    companion object {
        /** سهم فریم قبلیِ جابه‌جاشده در ترکیب نهایی (۰..۰٫۵) */
        const val BLEND = 0.45f
        /** پرش زمانی بزرگ‌تر از این (میکروثانیه) یعنی seek/برش؛ ترکیب آن فریم صفر است */
        const val SEEK_JUMP_US = 500_000L
        /** آیا بین دو فریم پرش زمانی (seek) رخ داده است؟ (قابل تست واحد) */
        fun isSeekJump(previousPtsUs: Long, currentPtsUs: Long): Boolean =
            previousPtsUs >= 0 && abs(currentPtsUs - previousPtsUs) > SEEK_JUMP_US
    }

    private class OpticalFlowShaderProgram(private val flow: MutableOpticalFlow) :
        BaseGlShaderProgram(/* useHighPrecisionColorComponents= */ false, /* texturePoolCapacity= */ 1) {

        private val blendProgram: GlProgram = try {
            GlProgram(VERTEX_SHADER, BLEND_FRAGMENT_SHADER)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException("ساخت برنامهٔ شیدر نرم‌سازی حرکت ناموفق بود", e)
        }
        private val copyProgram: GlProgram = try {
            GlProgram(VERTEX_SHADER, COPY_FRAGMENT_SHADER)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException("ساخت برنامهٔ کپی فریم ناموفق بود", e)
        }

        // فقط روی نخ GL خوانده/نوشته می‌شوند
        private var inputWidth = 0
        private var inputHeight = 0
        private var prevTextureId = NO_TEXTURE
        private var prevFramebufferId = 0
        private var hasPrev = false
        private var lastPtsUs = -1L

        init {
            for (program in listOf(blendProgram, copyProgram)) {
                program.setBufferAttribute(
                    "aFramePosition",
                    GlUtil.getNormalizedCoordinateBounds(),
                    GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
                )
                val identity = GlUtil.create4x4IdentityMatrix()
                program.setFloatsUniform("uTransformationMatrix", identity)
                program.setFloatsUniform("uTexTransformationMatrix", identity)
            }
            blendProgram.setFloatsUniform("uTexelSize", floatArrayOf(1f / 1920f, 1f / 1080f))
            blendProgram.setFloatUniform("uBlend", 0f)
        }

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            if (inputWidth != this.inputWidth || inputHeight != this.inputHeight) {
                // ابعاد عوض شده: فریم قبلی دیگر هم‌اندازه نیست
                releasePrevTexture()
                hasPrev = false
                lastPtsUs = -1L
            }
            this.inputWidth = inputWidth
            this.inputHeight = inputHeight
            if (inputWidth > 0 && inputHeight > 0) {
                blendProgram.setFloatsUniform(
                    "uTexelSize",
                    floatArrayOf(1f / inputWidth, 1f / inputHeight)
                )
            }
            return Size(inputWidth, inputHeight)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            try {
                ensurePrevTexture()
                val seekJump = isSeekJump(lastPtsUs, presentationTimeUs)
                // ۱) خروجی: ترکیب فریم جاری با فریم قبلیِ جابه‌جاشده
                //    با بردار حرکت برآوردشده در شیدر؛ فریم اول و فریم
                //    بعد از seek بدون ترکیب عبور می‌کند
                blendProgram.use()
                blendProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
                blendProgram.setSamplerTexIdUniform("uPrevSampler", prevTextureId, 1)
                blendProgram.setFloatUniform(
                    "uBlend",
                    if (flow.active && hasPrev && !seekJump) BLEND else 0f
                )
                blendProgram.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                // ۲) فریم جاری برای فریم بعدی نگه داشته می‌شود؛ بافر
                //    خروجی چارچوب Media3 ذخیره و برگردانده می‌شود
                copyInputToPrev(inputTexId)
                hasPrev = true
                lastPtsUs = presentationTimeUs
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e, presentationTimeUs)
            }
        }

        private fun ensurePrevTexture() {
            if (prevTextureId != NO_TEXTURE || inputWidth <= 0 || inputHeight <= 0) return
            prevTextureId = GlUtil.createTexture(inputWidth, inputHeight, false)
            val fbos = IntArray(1)
            GLES20.glGenFramebuffers(1, fbos, 0)
            prevFramebufferId = fbos[0]
        }

        private fun copyInputToPrev(inputTexId: Int) {
            if (prevTextureId == NO_TEXTURE || prevFramebufferId == 0) return
            val savedFbo = IntArray(1)
            GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, savedFbo, 0)
            val savedViewport = IntArray(4)
            GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, savedViewport, 0)
            try {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, prevFramebufferId)
                GLES20.glFramebufferTexture2D(
                    GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                    GLES20.GL_TEXTURE_2D, prevTextureId, 0
                )
                GLES20.glViewport(0, 0, inputWidth, inputHeight)
                copyProgram.use()
                copyProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
                copyProgram.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            } finally {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, savedFbo[0])
                GLES20.glViewport(
                    savedViewport[0], savedViewport[1], savedViewport[2], savedViewport[3]
                )
            }
        }

        private fun releasePrevTexture() {
            if (prevTextureId != NO_TEXTURE) {
                try { GlUtil.deleteTexture(prevTextureId) } catch (e: GlUtil.GlException) { /* نادیده */ }
                prevTextureId = NO_TEXTURE
            }
            if (prevFramebufferId != 0) {
                GLES20.glDeleteFramebuffers(1, intArrayOf(prevFramebufferId), 0)
                prevFramebufferId = 0
            }
        }

        override fun release() {
            super.release()
            releasePrevTexture()
            hasPrev = false
            lastPtsUs = -1L
            try {
                blendProgram.delete()
                copyProgram.delete()
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e)
            }
        }

        companion object {
            private const val NO_TEXTURE = -1

            private const val VERTEX_SHADER = """
                #version 100
                attribute vec4 aFramePosition;
                uniform mat4 uTransformationMatrix;
                uniform mat4 uTexTransformationMatrix;
                varying vec2 vTexSamplingCoord;
                void main() {
                  gl_Position = uTransformationMatrix * aFramePosition;
                  vec4 texturePosition = vec4(aFramePosition.x * 0.5 + 0.5,
                                              aFramePosition.y * 0.5 + 0.5, 0.0, 1.0);
                  vTexSamplingCoord = (uTexTransformationMatrix * texturePosition).xy;
                }
            """

            private const val COPY_FRAGMENT_SHADER = """
                #version 100
                precision mediump float;
                uniform sampler2D uTexSampler;
                varying vec2 vTexSamplingCoord;
                void main() {
                  gl_FragColor = texture2D(uTexSampler, vTexSamplingCoord);
                }
            """

            // جست‌وجوی بلوکی ارزان: هشت همسایهٔ جهت‌دار در شعاع ۸ تکسل
            // در فریم قبلی با روشنایی پیکسل جاری مقایسه می‌شوند؛ بهترین
            // جابه‌جایی نصف می‌شود و فریم قبلی از آن‌جا نمونه‌برداری و
            // با فریم جاری ترکیب می‌شود. اختلاف زیاد (برش صحنه) ترکیب
            // را خودکار به صفر می‌رساند تا هالهٔ بین دو صحنه ساخته نشود.
            private const val BLEND_FRAGMENT_SHADER = """
                #version 100
                precision mediump float;
                uniform sampler2D uTexSampler;
                uniform sampler2D uPrevSampler;
                uniform vec2 uTexelSize;
                uniform float uBlend;
                varying vec2 vTexSamplingCoord;

                float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

                void main() {
                  vec2 uv = vTexSamplingCoord;
                  vec4 curr = texture2D(uTexSampler, uv);
                  if (uBlend <= 0.001) {
                    gl_FragColor = curr;
                    return;
                  }
                  float center = luma(curr.rgb);
                  vec2 r = uTexelSize * 8.0;
                  vec2 best = vec2(0.0);
                  float bestDiff = abs(luma(texture2D(uPrevSampler, uv).rgb) - center);
                  vec2 cand;
                  float diff;
                  cand = vec2(r.x, 0.0);
                  diff = abs(luma(texture2D(uPrevSampler, uv + cand).rgb) - center);
                  if (diff < bestDiff) { bestDiff = diff; best = cand; }
                  cand = vec2(-r.x, 0.0);
                  diff = abs(luma(texture2D(uPrevSampler, uv + cand).rgb) - center);
                  if (diff < bestDiff) { bestDiff = diff; best = cand; }
                  cand = vec2(0.0, r.y);
                  diff = abs(luma(texture2D(uPrevSampler, uv + cand).rgb) - center);
                  if (diff < bestDiff) { bestDiff = diff; best = cand; }
                  cand = vec2(0.0, -r.y);
                  diff = abs(luma(texture2D(uPrevSampler, uv + cand).rgb) - center);
                  if (diff < bestDiff) { bestDiff = diff; best = cand; }
                  cand = vec2(r.x, r.y);
                  diff = abs(luma(texture2D(uPrevSampler, uv + cand).rgb) - center);
                  if (diff < bestDiff) { bestDiff = diff; best = cand; }
                  cand = vec2(-r.x, r.y);
                  diff = abs(luma(texture2D(uPrevSampler, uv + cand).rgb) - center);
                  if (diff < bestDiff) { bestDiff = diff; best = cand; }
                  cand = vec2(r.x, -r.y);
                  diff = abs(luma(texture2D(uPrevSampler, uv + cand).rgb) - center);
                  if (diff < bestDiff) { bestDiff = diff; best = cand; }
                  cand = vec2(-r.x, -r.y);
                  diff = abs(luma(texture2D(uPrevSampler, uv + cand).rgb) - center);
                  if (diff < bestDiff) { bestDiff = diff; best = cand; }

                  vec3 warpedPrev = texture2D(uPrevSampler, uv + best * 0.5).rgb;
                  float confidence = 1.0 - smoothstep(0.12, 0.35, bestDiff);
                  float blend = uBlend * confidence;
                  gl_FragColor = vec4(mix(curr.rgb, warpedPrev, blend), curr.a);
                }
            """
        }
    }
}
