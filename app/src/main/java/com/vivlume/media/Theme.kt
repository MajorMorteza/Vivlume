package com.vivlume.media

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.TextViewCompat

/**
 * پالت‌های رنگی قابل انتخاب + حالت شب/روز.
 * [Palette] مقادیر جاری تم را نگه می‌دارد و با [AppTheme.apply] به‌روز می‌شود؛
 * همهٔ صفحه‌ها رنگ‌ها را از همین‌جا می‌خوانند.
 */
data class PaletteSpec(
    val id: String,
    val nameFa: String,
    // رنگ‌های هویت پالت (برای نمایش نمونه در تنظیمات)
    val swatch: IntArray,
    // حالت تیره
    val deep: Int, val surface: Int, val surfaceLight: Int,
    val primary: Int, val primaryBright: Int, val primaryGlow: Int,
    val accent: Int, val accentBright: Int,
    // حالت روشن: پس‌زمینه و سطح روشن با همان هویت رنگی
    val lightBg: Int, val lightSurface: Int, val lightInk: Int
)

object Palettes {
    val all: List<PaletteSpec> = listOf(
        PaletteSpec(
            id = "morteza", nameFa = "سبز سیدی و شاموتی",
            swatch = intArrayOf(0xFF0E5A4D.toInt(), 0xFF0A3A4D.toInt(), 0xFFD9A441.toInt()),
            deep = 0xFF062A38.toInt(), surface = 0xFF0A3A4D.toInt(), surfaceLight = 0xFF10506B.toInt(),
            primary = 0xFF0E5A4D.toInt(), primaryBright = 0xFF12A594.toInt(), primaryGlow = 0xFF17C3A5.toInt(),
            accent = 0xFFD9A441.toInt(), accentBright = 0xFFE9BE5A.toInt(),
            lightBg = 0xFFEFF6F3.toInt(), lightSurface = 0xFFDCEEE8.toInt(), lightInk = 0xFF07303C.toInt()
        ),
        PaletteSpec(
            id = "midnight_violet", nameFa = "بنفش نیمه‌شب",
            swatch = intArrayOf(0xFF3B1D6E.toInt(), 0xFF14102E.toInt(), 0xFFC084FC.toInt()),
            deep = 0xFF120E2A.toInt(), surface = 0xFF1D1745.toInt(), surfaceLight = 0xFF2A2160.toInt(),
            primary = 0xFF4C2A8F.toInt(), primaryBright = 0xFF7C4DDB.toInt(), primaryGlow = 0xFFA78BFA.toInt(),
            accent = 0xFFC084FC.toInt(), accentBright = 0xFFDDB3FF.toInt(),
            lightBg = 0xFFF3EFFC.toInt(), lightSurface = 0xFFE4DBF8.toInt(), lightInk = 0xFF221345.toInt()
        ),
        PaletteSpec(
            id = "sunset_coral", nameFa = "غروب مرجانی",
            swatch = intArrayOf(0xFF8F2D3F.toInt(), 0xFF2A0E18.toInt(), 0xFFFF8A5C.toInt()),
            deep = 0xFF260D16.toInt(), surface = 0xFF3D1420.toInt(), surfaceLight = 0xFF571E2D.toInt(),
            primary = 0xFF8F2D3F.toInt(), primaryBright = 0xFFD6455B.toInt(), primaryGlow = 0xFFFF7A6B.toInt(),
            accent = 0xFFFF8A5C.toInt(), accentBright = 0xFFFFB08A.toInt(),
            lightBg = 0xFFFFF2EC.toInt(), lightSurface = 0xFFFBE0D2.toInt(), lightInk = 0xFF40101C.toInt()
        ),
        PaletteSpec(
            id = "emerald_night", nameFa = "شب زمردی",
            swatch = intArrayOf(0xFF065F46.toInt(), 0xFF04150F.toInt(), 0xFF34D399.toInt()),
            deep = 0xFF04150F.toInt(), surface = 0xFF07271B.toInt(), surfaceLight = 0xFF0B3D2A.toInt(),
            primary = 0xFF065F46.toInt(), primaryBright = 0xFF059669.toInt(), primaryGlow = 0xFF34D399.toInt(),
            accent = 0xFFA3E635.toInt(), accentBright = 0xFFC6F26B.toInt(),
            lightBg = 0xFFEDF8F1.toInt(), lightSurface = 0xFFD3EFDD.toInt(), lightInk = 0xFF052E1F.toInt()
        ),
        PaletteSpec(
            id = "graphite_gold", nameFa = "گرافیت و طلایی",
            swatch = intArrayOf(0xFF2B2B30.toInt(), 0xFF0E0E10.toInt(), 0xFFD4AF37.toInt()),
            deep = 0xFF0E0E10.toInt(), surface = 0xFF1B1B1F.toInt(), surfaceLight = 0xFF2B2B30.toInt(),
            primary = 0xFF3A3A40.toInt(), primaryBright = 0xFF5A5A63.toInt(), primaryGlow = 0xFF9A9AA5.toInt(),
            accent = 0xFFD4AF37.toInt(), accentBright = 0xFFF0D06B.toInt(),
            lightBg = 0xFFF4F2EC.toInt(), lightSurface = 0xFFE7E2D4.toInt(), lightInk = 0xFF1C1B17.toInt()
        ),
        PaletteSpec(
            id = "ocean_blue", nameFa = "آبی اقیانوسی",
            swatch = intArrayOf(0xFF075985.toInt(), 0xFF041E33.toInt(), 0xFF38BDF8.toInt()),
            deep = 0xFF041E33.toInt(), surface = 0xFF07304F.toInt(), surfaceLight = 0xFF0B4470.toInt(),
            primary = 0xFF075985.toInt(), primaryBright = 0xFF0284C7.toInt(), primaryGlow = 0xFF38BDF8.toInt(),
            accent = 0xFF22D3EE.toInt(), accentBright = 0xFF7DEFFC.toInt(),
            lightBg = 0xFFEDF6FD.toInt(), lightSurface = 0xFFD6EAF9.toInt(), lightInk = 0xFF062A44.toInt()
        ),
        PaletteSpec(
            id = "rose_noir", nameFa = "رز نوآر",
            swatch = intArrayOf(0xFF831843.toInt(), 0xFF1C0A14.toInt(), 0xFFF472B6.toInt()),
            deep = 0xFF1C0A14.toInt(), surface = 0xFF2E1122.toInt(), surfaceLight = 0xFF451A33.toInt(),
            primary = 0xFF831843.toInt(), primaryBright = 0xFFBE185D.toInt(), primaryGlow = 0xFFF472B6.toInt(),
            accent = 0xFFFBBF24.toInt(), accentBright = 0xFFFCD34D.toInt(),
            lightBg = 0xFFFDF0F5.toInt(), lightSurface = 0xFFF9DCE9.toInt(), lightInk = 0xFF3B0F24.toInt()
        )
    )

    fun byId(id: String): PaletteSpec = all.firstOrNull { it.id == id } ?: all[0]
}

/** رنگ‌های جاری رابط؛ نام‌ها برای سازگاری با کد قبلی حفظ شده‌اند. */
object Palette {
    var isDark: Boolean = true
    var petrolDeep: Int = 0xFF062A38.toInt()   // پس‌زمینهٔ عمیق
    var petrol: Int = 0xFF0A3A4D.toInt()       // سطح اصلی
    var petrolLight: Int = 0xFF10506B.toInt()
    var teal: Int = 0xFF0E5A4D.toInt()         // رنگ اصلی پالت
    var tealBright: Int = 0xFF12A594.toInt()
    var tealGlow: Int = 0xFF17C3A5.toInt()
    var mustard: Int = 0xFFD9A441.toInt()      // رنگ تأکیدی
    var mustardBright: Int = 0xFFE9BE5A.toInt()
    var ink: Int = 0xFF03161F.toInt()          // تیره‌ترین لایه / متن روی رنگ تأکیدی
    var text: Int = 0xFFF7F2E7.toInt()
    var textDim: Int = 0xFFA9C2CB.toInt()
    var textFaint: Int = 0xFF7E9AA5.toInt()
    var card: Int = 0xFF0B3547.toInt()
    var glass: Int = 0x1AFFFFFF
    var glassBorder: Int = 0x33FFFFFF
    var scrim: Int = 0xCC03161F.toInt()
    /** پس‌زمینهٔ شیشه‌ای منوها (نیمه‌شفاف؛ روی ویدیو افکت مات می‌سازد) */
    var glassPanel: Int = 0xB30A3A4D.toInt()
    var glassPanelDeep: Int = 0xCC062A38.toInt()
}

/** سبک‌های رابط کاربری قابل انتخاب (۱٫۱۲٫۰؛ docs/THEMES.md) */
enum class UiStyle(val id: String) { WINUI("winui"), PIXEL("pixel"), GLASS("glass") }

object UiStyles {
    var current: UiStyle = UiStyle.WINUI
    fun fromId(id: String): UiStyle = UiStyle.values().firstOrNull { it.id == id } ?: UiStyle.WINUI
    /** توکن‌های هر سبک: شعاع کارت/کنترل/شیت و میزان شفافیت شیشه */
    fun cardRadius(style: UiStyle = current): Float = when (style) {
        UiStyle.WINUI -> 8f; UiStyle.PIXEL -> 24f; UiStyle.GLASS -> 20f }
    fun controlRadius(style: UiStyle = current): Float = when (style) {
        UiStyle.WINUI -> 6f; UiStyle.PIXEL -> 999f; UiStyle.GLASS -> 999f }
    fun sheetRadius(style: UiStyle = current): Float = when (style) {
        UiStyle.WINUI -> 12f; UiStyle.PIXEL -> 28f; UiStyle.GLASS -> 26f }
    fun glassAlpha(style: UiStyle = current): Int = when (style) {
        UiStyle.WINUI -> 0xB3; UiStyle.PIXEL -> 0xF2; UiStyle.GLASS -> 0x59 }
    /** شعاع مات‌کردن پشت شیت/دیالوگ (۱٫۱۳٫۰): شیشهٔ مایع قوی‌تر و شیشه‌ای‌تر */
    fun blurRadiusDp(style: UiStyle = current): Float = when (style) {
        UiStyle.WINUI -> 46f; UiStyle.PIXEL -> 30f; UiStyle.GLASS -> 95f }
}

/** نشانه‌های طراحی WinUI 3 (نسخهٔ آزمایشی ۱٫۸): گوشهٔ کارت ۸، کنترل ۶، شیت ۱۲ */
object WinUi {
    const val CARD_RADIUS = 8f
    const val CONTROL_RADIUS = 6f
    const val SHEET_RADIUS = 12f
    /** شعاع درخواستی را به توکن سبک جاری نگاشت می‌کند؛ ۹۹۹ یعنی قرص واقعی */
    fun radiusFor(requested: Float): Float = when (UiStyles.current) {
        UiStyle.WINUI -> when {
            requested >= 999f -> 999f
            requested > SHEET_RADIUS -> CARD_RADIUS
            else -> requested
        }
        UiStyle.PIXEL -> when {
            requested >= 999f || requested <= CONTROL_RADIUS -> 999f
            requested <= CARD_RADIUS -> UiStyles.cardRadius()
            requested <= SHEET_RADIUS -> UiStyles.sheetRadius()
            else -> UiStyles.cardRadius()
        }
        UiStyle.GLASS -> when {
            requested >= 999f || requested <= CONTROL_RADIUS -> 999f
            requested <= CARD_RADIUS -> UiStyles.cardRadius()
            requested <= SHEET_RADIUS -> UiStyles.sheetRadius()
            else -> UiStyles.cardRadius()
        }
    }
}

/**
 * مقیاس تایپوگرافی یکدست (۱٫۸٫۵، بازخورد مرتضی: مقیاس‌بندی متن فارسی
 * نامرتب بود). همهٔ اندازه‌های label روی همین پله‌ها می‌نشینند تا
 * عنوان/متن/توضیح در کل اپ نسبت ثابت داشته باشند (الهام از type ramp
 * ‏WinUI: ‏Caption 12، ‏Body 14، ‏Subtitle 16–17، ‏Title 18–20).
 */
object TypeScale {
    const val CAPTION_SMALL = 11.5f
    const val CAPTION = 12f
    const val BODY_SMALL = 13f
    const val BODY = 14f
    const val BODY_STRONG = 15f
    const val SUBTITLE = 16f
    const val SECTION = 17f
    const val TITLE = 18f
    const val APP_TITLE = 20f
    const val HERO = 24f
    val steps = listOf(CAPTION_SMALL, CAPTION, BODY_SMALL, BODY, BODY_STRONG,
        SUBTITLE, SECTION, TITLE, APP_TITLE, HERO)
    /** نزدیک‌ترین پلهٔ مقیاس؛ اندازه‌های نیم‌پله‌ای قدیمی (۱۴٫۵، ۱۵٫۵…) مرتب می‌شوند */
    fun snap(sizeSp: Float): Float = when {
        sizeSp <= 11.75f -> CAPTION_SMALL
        sizeSp <= 12.5f -> CAPTION
        sizeSp <= 13.5f -> BODY_SMALL
        sizeSp <= 14.5f -> BODY
        sizeSp <= 15.5f -> BODY_STRONG
        sizeSp <= 16.5f -> SUBTITLE
        sizeSp <= 17.5f -> SECTION
        sizeSp <= 19f -> TITLE
        sizeSp <= 22f -> APP_TITLE
        else -> HERO
    }
    /** فاصلهٔ خط مناسب فارسی (وزیرمتن بلند است؛ عنوان‌ها فشرده‌تر) */
    fun lineSpacing(sizeSp: Float): Float = when {
        sizeSp >= APP_TITLE -> 1.25f
        sizeSp >= SUBTITLE -> 1.3f
        else -> 1.35f
    }
}

/** امضای تمِ ساخته‌شدهٔ یک صفحه؛ برای تشخیص تغییر پالت/حالت/زبان هنگام بازگشت */
data class ThemeSignature(
    val paletteId: String,
    val themeMode: Int,
    val isDark: Boolean,
    val language: String,
    val uiStyle: String = "winui"
)

object AppTheme {
    const val MODE_DARK = 0
    const val MODE_LIGHT = 1
    const val MODE_SYSTEM = 2

    fun isDark(ctx: Context, mode: Int): Boolean = when (mode) {
        MODE_LIGHT -> false
        MODE_SYSTEM -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        else -> true
    }

    /** امضای فعلی تم از روی تنظیمات ذخیره‌شده (شامل شب/روزِ حل‌شدهٔ حالت سیستم) */
    fun signature(ctx: Context, prefs: Prefs): ThemeSignature = ThemeSignature(
        paletteId = prefs.paletteId,
        themeMode = prefs.themeMode,
        isDark = isDark(ctx, prefs.themeMode),
        language = prefs.language,
        uiStyle = prefs.uiStyle
    )

    /** آیا صفحه‌ای که با [built] ساخته شده بعد از بازگشت باید تازه شود؟ (نسخهٔ ۱٫۸٫۱) */
    fun needsRefresh(built: ThemeSignature?, current: ThemeSignature): Boolean =
        built != null && built != current

    /** اعمال پالت + شب/روز روی [Palette]؛ قبل از ساخت UI هر صفحه صدا زده شود. */
    fun apply(ctx: Context, prefs: Prefs) {
        val spec = Palettes.byId(prefs.paletteId)
        UiStyles.current = UiStyles.fromId(prefs.uiStyle)
        val dark = isDark(ctx, prefs.themeMode)
        Palette.isDark = dark
        Palette.teal = spec.primary
        Palette.tealBright = spec.primaryBright
        Palette.tealGlow = if (dark) spec.primaryGlow else spec.primaryBright
        Palette.mustard = spec.accent
        Palette.mustardBright = if (dark) spec.accentBright else spec.accent
        if (dark) {
            // Mica تیره: خاکستری خنثی ویندوز ۱۱ با ته‌رنگ ملایم پالت
            Palette.petrolDeep = blend(spec.deep, 0xFF202020.toInt(), 0.55f)
            Palette.petrol = blend(spec.surface, 0xFF2C2C2C.toInt(), 0.55f)
            Palette.petrolLight = blend(spec.surfaceLight, 0xFF3A3A3A.toInt(), 0.5f)
            Palette.ink = darken(spec.deep, 0.55f)
            Palette.text = 0xFFFFFFFF.toInt()
            Palette.textDim = blend(spec.primaryGlow, 0xFFFFFFFF.toInt(), 0.72f)
            Palette.textFaint = blend(spec.primaryGlow, 0xFFFFFFFF.toInt(), 0.45f)
            Palette.card = withAlpha(blend(spec.surface, 0xFF2C2C2C.toInt(), 0.5f), 0xE6)
            // Acrylic: سطح نیمه‌شفاف با حاشیهٔ روشن نازک
            Palette.glass = withAlpha(blend(spec.surfaceLight, 0xFF3A3A3A.toInt(), 0.55f), 0xB3)
            Palette.glassBorder = 0x2EFFFFFF
            Palette.scrim = withAlpha(Palette.ink, 0xCC)
            Palette.glassPanel = withAlpha(blend(spec.surface, 0xFF2C2C2C.toInt(), 0.5f), 0xD9)
            Palette.glassPanelDeep = withAlpha(blend(spec.deep, 0xFF202020.toInt(), 0.5f), 0xE6)
        } else {
            // Mica روشن
            Palette.petrolDeep = blend(spec.lightBg, 0xFFF3F3F3.toInt(), 0.6f)
            Palette.petrol = blend(spec.lightSurface, 0xFFECECEC.toInt(), 0.5f)
            Palette.petrolLight = blend(spec.lightSurface, 0xFFFFFFFF.toInt(), 0.4f)
            Palette.ink = spec.lightInk
            Palette.text = spec.lightInk
            Palette.textDim = blend(spec.lightInk, 0xFFFFFFFF.toInt(), 0.38f)
            Palette.textFaint = blend(spec.lightInk, 0xFFFFFFFF.toInt(), 0.55f)
            Palette.card = 0xF2FFFFFF.toInt()
            Palette.glass = 0x99FFFFFF.toInt()
            Palette.glassBorder = 0x1F000000
            Palette.scrim = withAlpha(spec.lightInk, 0x66)
            Palette.glassPanel = 0xE6FFFFFF.toInt()
            Palette.glassPanelDeep = withAlpha(blend(spec.lightSurface, 0xFFF3F3F3.toInt(), 0.5f), 0xF2)
        }
        // تنظیم سطح‌ها بر اساس سبک (۱٫۱۲٫۰): پیکسل تونال و مات، شیشه شفاف‌تر
        when (UiStyles.current) {
            UiStyle.PIXEL -> {
                Palette.petrol = blend(Palette.petrol, spec.primary, if (dark) 0.28f else 0.16f)
                Palette.petrolLight = blend(Palette.petrolLight, spec.primaryBright, 0.30f)
                Palette.card = withAlpha(blend(Palette.petrolLight, spec.primary, 0.22f), 0xF5)
                Palette.glass = withAlpha(blend(Palette.petrolLight, spec.primaryBright, 0.18f), 0xF2)
                Palette.glassBorder = withAlpha(spec.primaryBright, 0x40)
                Palette.glassPanel = withAlpha(Palette.petrol, 0xF5)
                Palette.glassPanelDeep = withAlpha(Palette.petrolDeep, 0xF8)
            }
            UiStyle.GLASS -> {
                // ۱٫۱۳٫۰: شیشه شفاف‌تر و لایه‌ای‌تر؛ متن با Contrast.ensure خوانا می‌ماند
                Palette.card = withAlpha(Palette.card, 0x80)
                Palette.glass = withAlpha(0xFFFFFFFF.toInt(),
                    if (dark) 0x38 else 0x66)
                Palette.glassBorder = if (dark) 0x8CFFFFFF.toInt() else 0x99FFFFFF.toInt()
                Palette.glassPanel = withAlpha(Palette.glassPanel, 0x99)
                Palette.glassPanelDeep = withAlpha(Palette.glassPanelDeep, 0xB3)
            }
            UiStyle.WINUI -> {}
        }
        // خوانایی تضمین‌شده روی پس‌زمینهٔ واقعی در هر سبک/پالت/حالت
        Palette.text = Contrast.ensure(Palette.text, Palette.petrolDeep)
        Palette.textDim = Contrast.ensure(Palette.textDim, Palette.petrolDeep)
    }
}

fun withAlpha(color: Int, alpha: Int): Int =
    (alpha.coerceIn(0, 255) shl 24) or (color and 0x00FFFFFF)

fun blend(a: Int, b: Int, t: Float): Int {
    val f = t.coerceIn(0f, 1f)
    fun ch(shift: Int): Int {
        val ca = (a shr shift) and 0xFF
        val cb = (b shr shift) and 0xFF
        return (ca + (cb - ca) * f).toInt().coerceIn(0, 255)
    }
    return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
}

fun darken(color: Int, factor: Float): Int = blend(color, 0xFF000000.toInt(), 1f - factor.coerceIn(0f, 1f))

/**
 * کنتراست رنگ (۱٫۱۰٫۰، بازخورد مرتضی تلگرام ۶۸۰): نوشته‌های نوار
 * مدیریت ناخوانا بودند چون پس‌زمینهٔ نوار همیشه تیره ساخته می‌شد ولی
 * رنگ نوشته از پالت می‌آمد و در تم روشن تیره می‌شد. حالا رنگ نوشته
 * با نسبت کنتراست WCAG روی پس‌زمینهٔ واقعی نوار سنجیده و در صورت
 * نیاز تا رسیدن به دست‌کم ۴٫۵:۱ روشن/تیره می‌شود.
 */
object Contrast {
    private fun channel(v: Int): Double {
        val c = v / 255.0
        return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }
    fun luminance(color: Int): Double =
        0.2126 * channel((color shr 16) and 0xFF) +
        0.7152 * channel((color shr 8) and 0xFF) +
        0.0722 * channel(color and 0xFF)
    fun ratio(a: Int, b: Int): Double {
        val la = luminance(a); val lb = luminance(b)
        val hi = maxOf(la, lb); val lo = minOf(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }
    /** رنگ [fg] را روی [bg] تا کنتراست [min] می‌رساند (به سمت سفید یا سیاه، هرکدام نزدیک‌تر) */
    fun ensure(fg: Int, bg: Int, min: Double = 4.5): Int {
        if (ratio(fg, bg) >= min) return fg
        val towardWhite = ratio(0xFFFFFFFF.toInt(), bg) >= ratio(0xFF000000.toInt(), bg)
        var lo = 0f; var hi = 1f
        repeat(24) {
            val mid = (lo + hi) / 2
            val c = blend(fg, if (towardWhite) 0xFFFFFFFF.toInt() else 0xFF000000.toInt(), mid)
            if (ratio(c, bg) >= min) hi = mid else lo = mid
        }
        return blend(fg, if (towardWhite) 0xFFFFFFFF.toInt() else 0xFF000000.toInt(), hi)
    }
}

/** رنگ‌های نوار مدیریت فایل برای هر پالت/حالت؛ خالص و قابل تست */
data class ManageBarColors(
    val barBg: Int, val label: Int, val icon: Int,
    val primaryCapsule: Int, val primaryLabel: Int, val danger: Int
)

object ManageBarPalette {
    fun forSpec(spec: PaletteSpec, dark: Boolean, style: UiStyle = UiStyle.WINUI): ManageBarColors {
        // نوار در شب تیرهٔ آکریلیک و در روز روشنِ آکریلیک است تا با
        // تم و پالت هماهنگ بماند؛ نوشته همیشه کنتراست تضمین‌شده دارد
        val barBg = when (style) {
            UiStyle.PIXEL -> if (dark) blend(spec.surface, spec.primary, 0.45f)
                else blend(spec.lightSurface, spec.primaryBright, 0.35f)
            UiStyle.GLASS -> if (dark) blend(spec.surface, 0xFF000000.toInt(), 0.15f)
                else blend(spec.lightSurface, 0xFFFFFFFF.toInt(), 0.75f)
            UiStyle.WINUI -> if (dark) blend(spec.surface, 0xFF000000.toInt(), 0.35f)
                else blend(spec.lightSurface, 0xFFFFFFFF.toInt(), 0.55f)
        }
        val baseText = if (dark) 0xFFFFFFFF.toInt() else spec.lightInk
        val label = Contrast.ensure(baseText, barBg)
        val capsule = spec.primary
        val primaryLabel = Contrast.ensure(
            if (dark) spec.accentBright else spec.accent, capsule)
        val danger = Contrast.ensure(
            if (dark) 0xFFFF8A7A.toInt() else 0xFFC62828.toInt(), barBg)
        return ManageBarColors(barBg, label, label, capsule, primaryLabel, danger)
    }
    fun current(prefs: Prefs, dark: Boolean): ManageBarColors =
        forSpec(Palettes.byId(prefs.paletteId), dark, UiStyles.fromId(prefs.uiStyle))
}

object Fonts {
    private var regular: Typeface? = null
    private var bold: Typeface? = null
    fun regular(ctx: Context): Typeface = regular ?: try {
        Typeface.createFromAsset(ctx.assets, "fonts/Vazirmatn-Regular.ttf")
    } catch (e: Exception) { Typeface.DEFAULT }.also { regular = it }
    fun bold(ctx: Context): Typeface = bold ?: try {
        Typeface.createFromAsset(ctx.assets, "fonts/Vazirmatn-Bold.ttf")
    } catch (e: Exception) { Typeface.DEFAULT_BOLD }.also { bold = it }
}

fun Context.dp(v: Float): Int = TypedValue.applyDimension(
    TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()

/**
 * حاشیهٔ امن نوارهای سیستم (۱٫۹٫۱، مقاوم‌سازی ۱٫۹٫۲).
 *
 * مرتضی روی شیائومی/MIUI اندروید ۱۲ گزارش کرد نوار شناور در ۱٫۹٫۱
 * هنوز روی دکمه‌های ناوبری سیستم است. علت محتمل: پنجره edge-to-edge
 * نیست، پس سیستم inset ناوبری را صفر گزارش می‌کند (قاب پنجره از قبل
 * بالای نوار ناوبری تمام می‌شود) ولی نوار مدیریت مستقیم به decorView
 * اضافه شده که تا لبهٔ فیزیکی صفحه ادامه دارد؛ یعنی inset صفر بود و
 * حاشیه همان ۲۰dp ماند. حالا کمربند و بند هر دو هست:
 * ۱) inset واقعی اگر گزارش شود؛
 * ۲) اگر inset صفر ولی نوار سیستم دیده می‌شود، ارتفاع استاندارد
 *    navigation_bar_height از منابع سیستم؛
 * ۳) اعمال فوری هم‌زمان با نمایش (نه فقط منتظر dispatch ماندن)،
 *    دوباره در attach و post و با هر dispatch تازه؛
 * ۴) لاگ عددی inset/منبع/حاشیهٔ نهایی تا در لاگ بعدی مرتضی دقیق
 *    معلوم باشد چه عددی اعمال شده است.
 */
object InsetsMath {
    /** ارتفاع مؤثر نوار سیستم: inset واقعی، وگرنه منبع سیستم اگر دیده می‌شود */
    fun effectiveBarPx(insetPx: Int, visible: Boolean, resourcePx: Int): Int = when {
        insetPx > 0 -> insetPx
        visible -> resourcePx.coerceAtLeast(0)
        else -> 0
    }
}

private fun View.systemBarResourcePx(name: String): Int {
    val id = resources.getIdentifier(name, "dimen", "android")
    return if (id > 0) resources.getDimensionPixelSize(id) else 0
}

private fun View.navBarPx(insets: WindowInsetsCompat?): Triple<Int, Boolean, Int> {
    val compat = insets ?: ViewCompat.getRootWindowInsets(this)
    val inset = compat?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
    val visible = compat?.isVisible(WindowInsetsCompat.Type.navigationBars()) ?: true
    val res = systemBarResourcePx("navigation_bar_height")
    return Triple(inset, visible, InsetsMath.effectiveBarPx(inset, visible, res))
}

private fun View.statusBarPx(insets: WindowInsetsCompat?): Triple<Int, Boolean, Int> {
    val compat = insets ?: ViewCompat.getRootWindowInsets(this)
    val inset = compat?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
    val visible = compat?.isVisible(WindowInsetsCompat.Type.statusBars()) ?: true
    val res = systemBarResourcePx("status_bar_height")
    return Triple(inset, visible, InsetsMath.effectiveBarPx(inset, visible, res))
}

fun View.applyNavBarBottomMargin(baseMarginPx: Int) {
    fun apply(insets: WindowInsetsCompat?, whenFa: String) {
        val (inset, visible, nav) = navBarPx(insets)
        (layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
            lp.bottomMargin = baseMarginPx + nav
            layoutParams = lp
        }
        AppLog.i("Insets", "حاشیهٔ پایین نوار شناور ($whenFa): inset=$inset " +
            "دیده‌شدن‌ناوبری=$visible ارتفاع‌مؤثر=$nav پایه=$baseMarginPx " +
            "حاشیهٔ‌نهایی=${baseMarginPx + nav}px")
    }
    apply(null, "نمایش فوری")
    ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
        apply(insets, "dispatch"); insets
    }
    addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { apply(null, "attach") }
        override fun onViewDetachedFromWindow(v: View) {}
    })
    post { apply(null, "post") }
    ViewCompat.requestApplyInsets(this)
}

fun View.applyStatusBarTopMargin(baseMarginPx: Int) {
    fun apply(insets: WindowInsetsCompat?, whenFa: String) {
        val (inset, visible, status) = statusBarPx(insets)
        (layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
            lp.topMargin = baseMarginPx + status
            layoutParams = lp
        }
        AppLog.i("Insets", "حاشیهٔ بالای عنصر ($whenFa): inset=$inset " +
            "دیده‌شدن‌وضعیت=$visible ارتفاع‌مؤثر=$status پایه=$baseMarginPx " +
            "حاشیهٔ‌نهایی=${baseMarginPx + status}px")
    }
    apply(null, "نمایش فوری")
    ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
        apply(insets, "dispatch"); insets
    }
    addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { apply(null, "attach") }
        override fun onViewDetachedFromWindow(v: View) {}
    })
    post { apply(null, "post") }
    ViewCompat.requestApplyInsets(this)
}

/** پدینگ پایین پایه + ارتفاع مؤثر ناوبری؛ برای محتوای شیت‌های پایینی */
fun View.applyNavBarBottomPadding(basePaddingPx: Int, useResourceFallback: Boolean = true) {
    val left = paddingLeft; val top = paddingTop; val right = paddingRight
    fun apply(insets: WindowInsetsCompat?, whenFa: String) {
        val (inset, visible, effective) = navBarPx(insets)
        // افقی: نوار ناوبری کنار صفحه است و inset پایین صفر است؛
        // افزودن ارتفاع منبع سیستم در آن حالت فضای عمودی را می‌خورد
        // و فوتر شیت را از صفحه بیرون می‌اندازد (0.0.32)
        val nav = if (useResourceFallback) effective else inset.coerceAtLeast(0)
        setPadding(left, top, right, basePaddingPx + nav)
        AppLog.i("Insets", "پدینگ پایین شیت ($whenFa): inset=$inset " +
            "دیده‌شدن‌ناوبری=$visible ارتفاع‌مؤثر=$nav پایه=$basePaddingPx " +
            "پدینگ‌نهایی=${basePaddingPx + nav}px")
    }
    apply(null, "نمایش فوری")
    ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
        apply(insets, "dispatch"); insets
    }
    addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { apply(null, "attach") }
        override fun onViewDetachedFromWindow(v: View) {}
    })
    post { apply(null, "post") }
    ViewCompat.requestApplyInsets(this)
}

fun Context.icon(resId: Int, tint: Int = Palette.text): Drawable? =
    ContextCompat.getDrawable(this, resId)?.mutate()?.apply { setTint(tint) }

fun roundedBg(color: Int, radiusDp: Float, ctx: Context, strokeColor: Int? = null): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(color)
        cornerRadius = ctx.dp(WinUi.radiusFor(radiusDp)).toFloat()
        if (strokeColor != null) setStroke(ctx.dp(1f), strokeColor)
    }

/** پس‌زمینهٔ گرد با شعاع دقیق (بدون نگاشت توکن سبک؛ برای کاور کپسول) */
fun roundedBgExact(color: Int, radiusDp: Float, ctx: Context,
                   strokeColor: Int? = null): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(color)
        cornerRadius = ctx.dp(radiusDp).toFloat()
        if (strokeColor != null) setStroke(ctx.dp(1f), strokeColor)
    }

/** برش گرد دقیق برای کپسول و لایهٔ بلور پشتش */
fun View.roundedClip(radiusDp: Float) {
    val r = context.dp(radiusDp).toFloat()
    outlineProvider = object : android.view.ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, r)
        }
    }
    clipToOutline = true
}

/**
 * برق لبهٔ بالای شیشه (۱٫۱۶٫۴): خط روشن یک‌پیکسلی که داخل قاب گرد
 * بریده می‌شود، از گوشه‌ها به اندازهٔ شعاع فاصله می‌گیرد و دو سرش محو
 * می‌شود؛ قبلاً مستطیل صاف بود و از گوشه‌های گرد بیرون می‌زد (خط سفید
 * کشیده روی نوارها و آیکون‌های پلیر در اسکرین‌شات مرتضی).
 */
object GlassHighlight {
    /** فاصلهٔ شروع/پایان خط از لبه: شعاع گوشه، ولی نه بیشتر از یک‌سوم عرض */
    fun lineInset(radiusPx: Float, widthPx: Int): Float =
        radiusPx.coerceIn(0f, widthPx / 3f)
}

class SpecularHighlightDrawable(
    private val radiusPx: Float,
    private val color: Int = 0x59FFFFFF,
    private val thicknessPx: Float = 1f
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        val r = radiusPx.coerceAtMost(minOf(b.width(), b.height()) / 2f)
        path.reset()
        path.addRoundRect(
            RectF(b.left + 0.5f, b.top + 0.5f, b.right - 0.5f, b.bottom - 0.5f),
            r, r, Path.Direction.CW)
        val inset = GlassHighlight.lineInset(r, b.width())
        val x0 = b.left + inset
        val x1 = b.right - inset
        if (x1 <= x0) return
        val fade = minOf((x1 - x0) / 4f, r * 1.5f).coerceAtLeast(1f)
        paint.shader = LinearGradient(
            x0, 0f, x1, 0f,
            intArrayOf(0x00FFFFFF, color, color, 0x00FFFFFF),
            floatArrayOf(0f, (fade / (x1 - x0)).coerceAtMost(0.5f),
                1f - (fade / (x1 - x0)).coerceAtMost(0.5f), 1f),
            Shader.TileMode.CLAMP)
        paint.style = Paint.Style.FILL
        canvas.save()
        canvas.clipPath(path)
        canvas.drawRect(x0, b.top.toFloat(), x1, b.top + thicknessPx, paint)
        canvas.restore()
        paint.shader = null
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(cf: android.graphics.ColorFilter?) { paint.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * ته‌رنگ شیشه‌ای کپسول مینی‌پلیر (۱٫۱۵٫۲): گرادیان نیمه‌شفاف روی لایهٔ
 * بلور پس‌زمینه + برق لبهٔ بالا + حاشیهٔ درخشان تأکیدی، تا کپسول جزئی
 * از محیط برنامه دیده شود نه یک نوار مات جدا. شفافیت به سبک رابط بستگی
 * دارد (Liquid Glass شفاف‌تر، Pixel تونال‌تر) و کنتراست متن روی بدترین
 * پس‌زمینهٔ مؤثر با تست واحد تضمین شده است.
 */
fun capsuleGlassBg(ctx: Context, radiusDp: Float): Drawable {
    val base = MiniPlayerLayout.capsuleBg(Palette.teal)
    val alpha = MiniPlayerLayout.tintAlpha(UiStyles.current)
    val tint = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(
            withAlpha(blend(base, 0xFFFFFFFF.toInt(), 0.14f), alpha),
            withAlpha(base, alpha),
            withAlpha(blend(base, 0xFF000000.toInt(), 0.18f), alpha)))
        .apply {
            cornerRadius = ctx.dp(radiusDp).toFloat()
            setStroke(ctx.dp(1f), withAlpha(Palette.mustardBright, 0x99))
        }
    val luminosity = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(0x2EFFFFFF, 0x00FFFFFF))
        .apply { cornerRadius = ctx.dp(radiusDp).toFloat() }
    val topHighlight = SpecularHighlightDrawable(
        ctx.dp(radiusDp).toFloat(), thicknessPx = ctx.dp(1f).toFloat())
    return LayerDrawable(arrayOf(tint, luminosity, topHighlight))
}

/**
 * بلور واقعی پشت کپسول مینی‌پلیر (۱٫۱۵٫۲): چون کپسول داخل چیدمان صفحه
 * است، FLAG_BLUR_BEHIND پنجره (که برای شیت/دیالوگ استفاده می‌شود) روی
 * آن کار نمی‌کند و RenderEffect روی خود نما فقط خودش را مات می‌کند.
 * پس از محتوای زیر کپسول یک عکس کوچک گرفته می‌شود (کپسول موقتاً پنهان)،
 * با RenderEffect مات و زیر ته‌رنگ شیشه‌ای کپسول گذاشته می‌شود؛ با
 * اسکرول لیست تازه می‌شود. روی اندروید پایین‌تر از ۱۲ یا خطای عکس،
 * همان ته‌رنگ نیمه‌شفاف لایه‌ای می‌ماند.
 */
object BackdropBlur {
    private const val SCALE = 0.12f

    fun attach(frame: FrameLayout, backdrop: ImageView, radiusDp: Float) {
        backdrop.scaleType = ImageView.ScaleType.FIT_XY
        if (Build.VERSION.SDK_INT >= 31) {
            val radius = when (UiStyles.current) {
                UiStyle.GLASS -> 30f
                UiStyle.PIXEL -> 16f
                UiStyle.WINUI -> 22f
            }
            backdrop.setRenderEffect(
                RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
        }
        frame.roundedClip(radiusDp)
        frame.post { refresh(frame, backdrop) }
        frame.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, orr, ob ->
            if ((r - l) != (orr - ol) || (b - t) != (ob - ot)) refresh(frame, backdrop)
        }
    }

    fun refresh(frame: FrameLayout, backdrop: ImageView) {
        if (Build.VERSION.SDK_INT < 31) return
        if (frame.width <= 0 || frame.height <= 0 || !frame.isAttachedToWindow) return
        val root = frame.rootView ?: return
        if (root === frame) return
        try {
            val w = (frame.width * SCALE).toInt().coerceAtLeast(1)
            val h = (frame.height * SCALE).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val frameLoc = IntArray(2); frame.getLocationOnScreen(frameLoc)
            val rootLoc = IntArray(2); root.getLocationOnScreen(rootLoc)
            val canvas = Canvas(bmp)
            canvas.scale(SCALE, SCALE)
            canvas.translate(
                -(frameLoc[0] - rootLoc[0]).toFloat(),
                -(frameLoc[1] - rootLoc[1]).toFloat())
            val wasVisible = frame.visibility
            frame.visibility = View.INVISIBLE
            try { root.draw(canvas) } finally { frame.visibility = wasVisible }
            backdrop.setImageBitmap(bmp)
        } catch (e: Exception) {
            // بلور تزئینی است؛ ته‌رنگ شیشه‌ای به‌تنهایی هم کار می‌کند
        }
    }
}

/**
 * گرادیان تیرهٔ محو پشت مینی‌پلیر شناور (۱٫۱۵٫۳): پس‌زمینهٔ جامد نیست و
 * با نوار ناوبری یکی نمی‌شود؛ از شفاف در بالا به تیرهٔ ملایم درست پشت
 * کپسول می‌رسد تا لیست زیر آن با کپسول تداخل بصری نداشته باشد.
 */
fun miniPlayerScrimBg(): GradientDrawable {
    val a = MiniPlayerLayout.scrimAlphas(Palette.isDark)
    return GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(
            Color.argb(a[0], 0, 0, 0),
            Color.argb(a[1], 0, 0, 0),
            Color.argb(a[2], 0, 0, 0)))
}

fun gradientBg(colors: IntArray, radiusDp: Float, ctx: Context,
               orientation: GradientDrawable.Orientation = GradientDrawable.Orientation.TL_BR): GradientDrawable =
    GradientDrawable(orientation, colors).apply { cornerRadius = ctx.dp(WinUi.radiusFor(radiusDp)).toFloat() }

fun heroBg(ctx: Context): GradientDrawable = gradientBg(
    intArrayOf(Palette.teal, Palette.petrol, Palette.petrolDeep), WinUi.CARD_RADIUS, ctx)
        .apply { setStroke(ctx.dp(1f), Palette.glassBorder) }

/** پس‌زمینهٔ سینمایی صفحهٔ اصلی: گرادیان پالت با هالهٔ رنگ اصلی و تأکیدی */
fun screenBg(ctx: Context): Drawable {
    val base = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(Palette.petrol, Palette.petrolDeep, if (Palette.isDark) Palette.ink else Palette.petrolDeep))
    val glow = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        gradientType = GradientDrawable.RADIAL_GRADIENT
        gradientRadius = ctx.dp(340f).toFloat()
        colors = intArrayOf(withAlpha(Palette.tealBright, if (Palette.isDark) 0x2E else 0x24), Color.TRANSPARENT)
        setGradientCenter(0.85f, 0.0f)
    }
    val glow2 = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        gradientType = GradientDrawable.RADIAL_GRADIENT
        gradientRadius = ctx.dp(280f).toFloat()
        colors = intArrayOf(withAlpha(Palette.mustard, if (Palette.isDark) 0x1A else 0x20), Color.TRANSPARENT)
        setGradientCenter(0.05f, 0.25f)
    }
    return LayerDrawable(arrayOf(base, glow, glow2))
}

/** کارت Acrylic با حاشیهٔ روشن نازک و گوشهٔ ۸ پیکسلی WinUI */
fun glassBg(ctx: Context, radiusDp: Float = WinUi.CARD_RADIUS): GradientDrawable {
    val top = when (UiStyles.current) {
        // شیشهٔ مایع: برق لبهٔ بالا (specular) روی سطح شفاف
        UiStyle.GLASS -> withAlpha(0xFFFFFFFF.toInt(), if (Palette.isDark) 0x66 else 0xA6)
        UiStyle.PIXEL -> Palette.glass
        UiStyle.WINUI -> Palette.glass
    }
    return gradientBg(intArrayOf(top, withAlpha(Palette.glass, UiStyles.glassAlpha())), radiusDp, ctx,
        GradientDrawable.Orientation.TOP_BOTTOM)
        .apply { setStroke(ctx.dp(1f), Palette.glassBorder) }
}

/**
 * پنل شیشه‌ای منوهای پخش‌کننده: گرادیان نیمه‌شفاف + حاشیهٔ روشن.
 * مات‌شدن واقعی پشت پنل با FLAG_BLUR_BEHIND پنجرهٔ دیالوگ انجام می‌شود.
 */
fun glassPanelBg(ctx: Context, radiusDp: Float = WinUi.SHEET_RADIUS): GradientDrawable =
    gradientBg(intArrayOf(Palette.glassPanel, Palette.glassPanelDeep), radiusDp, ctx,
        GradientDrawable.Orientation.TOP_BOTTOM).apply {
        cornerRadii = floatArrayOf(
            ctx.dp(WinUi.radiusFor(radiusDp)).toFloat(), ctx.dp(WinUi.radiusFor(radiusDp)).toFloat(),
            ctx.dp(WinUi.radiusFor(radiusDp)).toFloat(), ctx.dp(WinUi.radiusFor(radiusDp)).toFloat(), 0f, 0f, 0f, 0f)
        setStroke(ctx.dp(1f), Palette.glassBorder)
    }

/**
 * Acrylic تیرهٔ روی ویدیو (کانسپت WinUI 3 پلیر؛ دقیق‌تر در ۱٫۸٫۲):
 * مثل Acrylic ویندوز ۱۱ از سه لایه ساخته می‌شود — ته‌رنگ تیرهٔ خنثی با
 * ته‌رنگ ملایم پالت (شفاف‌تر از ۱٫۸٫۱ تا ویدیو از پشتش دیده شود)،
 * لایهٔ روشنایی (luminosity) سفید کم‌رنگ در نیمهٔ بالا، و خط روشن
 * یک‌پیکسلی لبهٔ بالا + حاشیهٔ نازک دور. مات‌کردن واقعی پشت پنل در
 * شیت‌ها با FLAG_BLUR_BEHIND انجام می‌شود؛ داخل پنجرهٔ پلیر، شفافیت
 * لایه‌ای همان حس شیشه‌ای را بدون هزینهٔ باتری می‌سازد.
 */
fun acrylicPlayerBg(ctx: Context, radiusDp: Float = WinUi.CARD_RADIUS): Drawable {
    val radius = WinUi.radiusFor(radiusDp)
    val tint = gradientBg(
        intArrayOf(
            withAlpha(blend(Palette.petrol, 0xFF101010.toInt(), 0.68f), 0x99),
            withAlpha(blend(Palette.petrolDeep, 0xFF0A0A0A.toInt(), 0.72f), 0x8C)),
        radius, ctx, GradientDrawable.Orientation.TOP_BOTTOM)
        .apply { setStroke(ctx.dp(1f), 0x40FFFFFF) }
    // لایهٔ روشنایی: برق ملایم نیمهٔ بالا مثل سطح شیشه‌ای Acrylic
    val luminosity = gradientBg(
        intArrayOf(0x24FFFFFF, 0x00FFFFFF), radius, ctx,
        GradientDrawable.Orientation.TOP_BOTTOM)
    // خط روشن لبهٔ بالا (highlight) که در WinUI روی کارت‌های Acrylic هست
    val topHighlight = SpecularHighlightDrawable(
        ctx.dp(radius).toFloat(), thicknessPx = ctx.dp(1f).toFloat())
    return LayerDrawable(arrayOf(tint, luminosity, topHighlight))
}

/** دستگیرهٔ اسلایدر WinUI: دایرهٔ سفید با حاشیهٔ رنگ تأکیدی */
fun winUiSliderThumb(ctx: Context, accent: Int, sizeDp: Float = 16f): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.WHITE)
        setStroke(ctx.dp(2f), accent)
        setSize(ctx.dp(sizeDp), ctx.dp(sizeDp))
    }

/** ریپل با شعاع دقیق کپسول (بدون نگاشت توکن سبک) */
fun rippleExact(ctx: Context, content: Drawable, radiusDp: Float): Drawable {
    if (!Motion.enabled(ctx)) return content
    val mask = roundedBgExact(Color.WHITE, radiusDp, ctx)
    return RippleDrawable(ColorStateList.valueOf(withAlpha(Palette.mustard, 0x40)), content, mask)
}

fun ripple(ctx: Context, content: Drawable, radiusDp: Float = WinUi.CARD_RADIUS): Drawable {
    if (!Motion.enabled(ctx)) return content
    val mask = roundedBg(Color.WHITE, radiusDp, ctx)
    return RippleDrawable(ColorStateList.valueOf(withAlpha(Palette.mustard, 0x40)), content, mask)
}

fun Context.label(text: String, sizeSp: Float, color: Int = Palette.text, bold: Boolean = false,
                  translate: Boolean = true): TextView =
    TextView(this).apply {
        this.text = if (translate) L10n.t(text) else text
        val snapped = TypeScale.snap(sizeSp)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, snapped)
        setTextColor(color)
        // پیکسل: عنوان‌های درشت پررنگ‌تر؛ شیشه: فاصلهٔ حرف ملایم لاتین
        typeface = if (bold || (UiStyles.current == UiStyle.PIXEL && snapped >= TypeScale.TITLE))
            Fonts.bold(this@label) else Fonts.regular(this@label)
        if (UiStyles.current == UiStyle.GLASS) letterSpacing = 0.01f
        layoutDirection = L10n.dir
        textDirection = L10n.textDir
        // ۱٫۸٫۵: پدینگ اضافهٔ فونت حذف و فاصلهٔ خط فارسی یکدست شد تا
        // ردیف‌ها و کارت‌ها نامرتب و ناهم‌ارتفاع نشوند
        includeFontPadding = false
        setLineSpacing(0f, TypeScale.lineSpacing(snapped))
    }

/**
 * بازهٔ امن اندازهٔ خودکار متن (۱٫۱۰٫۴): همیشه min < max است.
 * قبلاً برای maxSp کوچک‌تر از ۱۱ (مثل عنوان ۱۰٫۵ نوار ابزار موسیقی)
 * min=11 از max بزرگ‌تر می‌شد و برنامه کرش می‌کرد.
 */
object AutoSizeMath {
    /** (minSp, maxSp) صحیح با min دست‌کم ۸ و max دست‌کم min+1 */
    fun range(maxSp: Float): Pair<Int, Int> {
        val max = maxSp.toInt().coerceAtLeast(9)
        val min = minOf(11, max - 1).coerceAtLeast(8)
        return min to maxOf(max, min + 1)
    }
}

/** متن تک‌خطی دکمه/زبانه: به‌جای شکستن به دو خط، کوچک می‌شود (۱٫۸٫۵) */
fun TextView.singleLineAutoSize(maxSp: Float = TypeScale.BODY): TextView = apply {
    maxLines = 1
    ellipsize = android.text.TextUtils.TruncateAt.END
    setLineSpacing(0f, 1.15f)
    val (minSp, maxInt) = AutoSizeMath.range(maxSp)
    try {
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            this, minSp, maxInt, 1, TypedValue.COMPLEX_UNIT_SP)
    } catch (e: Exception) {
        // اندازهٔ ثابت به‌جای کرش
        setTextSize(TypedValue.COMPLEX_UNIT_SP, maxSp)
    }
}

/** دکمهٔ آیکونی گرد شیشه‌ای */
fun Context.iconButton(resId: Int, sizeDp: Float = 44f, iconDp: Float = 24f,
                       tint: Int = Palette.text, bg: Drawable? = null,
                       onClick: () -> Unit): ImageView = ImageView(this).apply {
    setImageDrawable(icon(resId, tint))
    scaleType = ImageView.ScaleType.CENTER_INSIDE
    val pad = dp((sizeDp - iconDp) / 2)
    setPadding(pad, pad, pad, pad)
    background = bg ?: ripple(this@iconButton, glassBg(this@iconButton, WinUi.CARD_RADIUS), WinUi.CARD_RADIUS)
    isClickable = true
    isFocusable = true
    // بازخورد فشردن همهٔ دکمه‌های آیکونی (۱٫۱۰٫۱۰)
    Motion.pressable(this)
    setOnClickListener { onClick() }
    layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
}

/** دکمهٔ اصلی قرصی با آیکون و متن */
fun Context.pillButton(text: String, iconRes: Int?, filled: Boolean = true,
                       textSp: Float = TypeScale.BODY, iconDp: Float = 20f,
                       minHeightDp: Float = 44f,
                       onClick: () -> Unit): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER
    layoutDirection = L10n.dir
    val bg = if (filled) roundedBg(Palette.mustard, WinUi.CONTROL_RADIUS, this@pillButton)
        else glassBg(this@pillButton, WinUi.CONTROL_RADIUS)
    background = ripple(this@pillButton, bg, WinUi.CONTROL_RADIUS)
    minimumHeight = dp(minHeightDp)
    setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
    isClickable = true; isFocusable = true
    // متن روی دکمهٔ پرشده همیشه تیره است تا روی رنگ تأکیدی خوانا بماند
    val onAccent = 0xFF1A1405.toInt()
    if (iconRes != null) {
        addView(ImageView(this@pillButton).apply {
            setImageDrawable(icon(iconRes, if (filled) onAccent else Palette.mustardBright))
            layoutParams = LinearLayout.LayoutParams(dp(iconDp), dp(iconDp)).apply { marginEnd = dp(7f) }
        })
    }
    addView(label(text, textSp, if (filled) onAccent else Palette.text, bold = true).singleLineAutoSize(textSp))
    Motion.pressable(this, 0.96f)
    setOnClickListener { onClick() }
}

/** نشان مدت‌زمان روی بندانگشتی */
fun Context.durationBadge(text: String): TextView = label(text, 11.5f, Color.WHITE, bold = true).apply {
    background = roundedBg(0xB3000000.toInt(), 4f, this@durationBadge)
    setPadding(dp(7f), dp(2f), dp(7f), dp(2f))
    layoutDirection = View.LAYOUT_DIRECTION_LTR
}

object TimeFmt {
    fun format(ms: Long): String {
        if (ms < 0) return "0:00"
        val totalSec = ms / 1000
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s)
        else String.format("%d:%02d", m, s)
    }
    fun formatSigned(ms: Long): String = (if (ms < 0) "-" else "+") + format(kotlin.math.abs(ms))

    /** نمایش تأخیر با میلی‌ثانیه، مثل ‎+۵۰۰ms‎ یا ‎-۱٫۲s‎ (ارقام لاتین برای خوانایی فنی) */
    fun formatDelayMs(ms: Int): String = when {
        ms == 0 -> "0 ms"
        kotlin.math.abs(ms) < 1000 -> "${if (ms > 0) "+" else ""}$ms ms"
        else -> String.format("%s%.1f s", if (ms > 0) "+" else "-", kotlin.math.abs(ms) / 1000f)
    }
}
