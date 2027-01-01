package com.vivlume.media

/**
 * منطق خالص تب‌های شیت تنظیم تصویر (0.0.31، درخواست مرتضی): به‌جای
 * اسکرول طولانی، گزینه‌ها در سه تب «رنگ و LUT»، «تیزی و حرکت» و
 * «نسبت تصویر» هستند. نگاشت هر کنترل به تبش اینجاست تا تست واحد
 * تضمین کند هیچ گزینه‌ای جا نیفتاده یا دوبار نیامده است.
 *
 * حالت افقی دوستونه و فشرده است تا تا حد ممکن اسکرول لازم نشود؛
 * اسکرول فقط وقتی می‌آید که محتوا واقعاً جا نشود (مثلاً فونت خیلی
 * بزرگ) و آن هم با اسکرول‌بار و لبهٔ محو شیت.
 */
object PictureTabs {
    const val COLOR_LUT = 0
    const val SHARPEN_MOTION = 1
    const val ASPECT = 2
    const val TAB_COUNT = 3

    /** عنوان تب‌ها (فارسی؛ ترجمه در L10n/strings.xml) */
    val TITLES = listOf("رنگ و LUT", "تیزی و حرکت", "نسبت تصویر")

    /** همهٔ کنترل‌های شیت تنظیم تصویر؛ هرکدام دقیقاً در یک تب */
    enum class Control {
        BRIGHTNESS, CONTRAST, SATURATION,
        LUT_PICKER, LUT_INTENSITY, LUT_IMPORT,
        SHARPEN_SWITCH, SHARPEN_MODE, SHARPEN_STRENGTH,
        MOTION_SWITCH, MOTION_MODE,
        ASPECT_MODE
    }

    fun tabFor(control: Control): Int = when (control) {
        Control.BRIGHTNESS, Control.CONTRAST, Control.SATURATION,
        Control.LUT_PICKER, Control.LUT_INTENSITY, Control.LUT_IMPORT -> COLOR_LUT
        Control.SHARPEN_SWITCH, Control.SHARPEN_MODE, Control.SHARPEN_STRENGTH,
        Control.MOTION_SWITCH, Control.MOTION_MODE -> SHARPEN_MOTION
        Control.ASPECT_MODE -> ASPECT
    }

    fun controlsIn(tab: Int): List<Control> =
        Control.values().filter { tabFor(it) == tab }

    fun validTab(tab: Int): Int = tab.coerceIn(0, TAB_COUNT - 1)

    /** جهت لغزش محتوای تب تازه: در RTL تب بعدی از چپ می‌آید و برعکس */
    fun slideFromXDp(fromTab: Int, toTab: Int, rtl: Boolean): Float {
        if (fromTab == toTab) return 0f
        val forward = toTab > fromTab
        val sign = if (forward) 1f else -1f
        return (if (rtl) -sign else sign) * 18f
    }

    fun isLandscape(widthDp: Int, heightDp: Int): Boolean = widthDp > heightDp

    /** ستون‌های محتوای هر تب: عمودی تک‌ستونه، افقی دوستونه */
    fun columns(tab: Int, landscape: Boolean): Int =
        if (landscape && validTab(tab) != ASPECT) 2 else 1

    /** ستون‌های شبکهٔ حالت‌های نسبت تصویر */
    fun aspectColumns(landscape: Boolean): Int = if (landscape) 4 else 3

    /**
     * سقف ارتفاع ناحیهٔ محتوای شیت نسبت به ارتفاع صفحه؛ سربرگ، نوار
     * تب و دکمه‌های ثابت اعمال/بازنشانی بیرون این ناحیه‌اند. افقی
     * سهم بیشتری می‌گیرد تا دوستونه‌ها بدون اسکرول جا شوند.
     */
    fun contentMaxFraction(landscape: Boolean): Float =
        if (landscape) 0.57f else 0.56f

    /**
     * سقف ارتفاع ناحیهٔ اسکرول شیت افقی (0.0.32): از ارتفاع واقعی
     * صفحه، ارتفاع اندازه‌گیری‌شدهٔ سربرگ/نوار تب/فوتر/پدینگ‌ها و
     * فاصلهٔ بالای شیت کم می‌شود تا مجموع شیت هرگز از صفحه بلندتر
     * نشود و فوتر بریده نشود. در 0.0.31 سقف محتوا جدا از سربرگ و
     * فوتر حساب می‌شد و مجموع در افقی از صفحه می‌زد بیرون.
     * کف [minPx] برای فونت بسیار بزرگ است تا ناحیهٔ اسکرول صفر نشود؛
     * در آن حالت خود محتوا اسکرول می‌شود و فوتر ثابت می‌ماند.
     */
    fun sheetScrollMaxPx(screenHeightPx: Int, chromeHeightPx: Int,
                         topGapPx: Int, minPx: Int): Int =
        (screenHeightPx - chromeHeightPx - topGapPx).coerceAtLeast(minPx.coerceAtLeast(0))

    /**
     * مقیاس اجزای شیت (0.0.33، عکس مرتضی از 0.0.32): اجزا بزرگ و
     * به‌هم‌چسبیده بودند. اندازه‌ها یک پله کوچک‌تر و فاصله‌ها بیشتر
     * شدند تا فضای تنفس باشد؛ هدف لمسی دکمه‌ها دست‌کم ۴۰dp می‌ماند.
     */
    data class Scale(
        val titleSp: Float, val headerSp: Float, val bodySp: Float,
        val captionSp: Float, val tabSp: Float, val statusSp: Float,
        val iconDp: Float, val tabIconDp: Float, val sliderDp: Float,
        val cardTitleSp: Float, val cardSubSp: Float, val cardPadDp: Float,
        val cardGapDp: Float, val columnGapDp: Float,
        val aspectCardDp: Float, val aspectIconDp: Float, val aspectNameSp: Float,
        val buttonSp: Float, val buttonIconDp: Float, val buttonMinDp: Float
    )

    fun scale(landscape: Boolean): Scale = if (landscape) Scale(
        titleSp = 13f, headerSp = 12f, bodySp = 12.5f, captionSp = 11.5f,
        tabSp = 12.5f, statusSp = 11.5f, iconDp = 18f, tabIconDp = 16f,
        sliderDp = 28f, cardTitleSp = 13f, cardSubSp = 11.5f, cardPadDp = 9f,
        cardGapDp = 10f, columnGapDp = 24f, aspectCardDp = 46f,
        aspectIconDp = 18f, aspectNameSp = 12.5f, buttonSp = 13f,
        buttonIconDp = 17f, buttonMinDp = 40f
    ) else Scale(
        titleSp = 14f, headerSp = 12.5f, bodySp = 13f, captionSp = 12f,
        tabSp = 13f, statusSp = 12f, iconDp = 20f, tabIconDp = 17f,
        sliderDp = 38f, cardTitleSp = 13.5f, cardSubSp = 12f, cardPadDp = 12f,
        cardGapDp = 10f, columnGapDp = 0f, aspectCardDp = 60f,
        aspectIconDp = 20f, aspectNameSp = 13f, buttonSp = 13.5f,
        buttonIconDp = 18f, buttonMinDp = 42f
    )

    /** شمار حالت‌های واقعی نسبت تصویر در کد (AspectMath) */
    const val ASPECT_MODE_COUNT = 7
    fun validAspectMode(mode: Int): Int = mode.coerceIn(0, ASPECT_MODE_COUNT - 1)

    data class TabColors(
        val activeBg: Int, val activeText: Int, val activeIcon: Int,
        val inactiveText: Int, val inactiveIcon: Int, val panelBg: Int
    )

    /**
     * رنگ تب‌ها برای هر پالت و حالت روشن/تیره با کنتراست تضمینی:
     * متن دست‌کم ۴٫۵:۱ و آیکون دست‌کم ۳:۱ روی پس‌زمینهٔ واقعی خودشان
     * (تب فعال روی رنگ تأکیدی پالت، تب غیرفعال روی پنل شیشه‌ای شیت).
     */
    fun colors(spec: PaletteSpec, dark: Boolean): TabColors {
        val activeBg = spec.accent
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val onAccent = if (Contrast.ratio(black, activeBg) >= Contrast.ratio(white, activeBg))
            black else white
        val panelBg = if (dark) blend(spec.surface, 0xFF2C2C2C.toInt(), 0.5f)
            else white
        val baseText = if (dark) white else spec.lightInk
        val baseIcon = if (dark) spec.primaryGlow else spec.primaryBright
        return TabColors(
            activeBg = activeBg,
            activeText = Contrast.ensure(onAccent, activeBg, 4.5),
            activeIcon = Contrast.ensure(onAccent, activeBg, 3.0),
            inactiveText = Contrast.ensure(baseText, panelBg, 4.5),
            inactiveIcon = Contrast.ensure(baseIcon, panelBg, 3.0),
            panelBg = panelBg
        )
    }
}
