package com.morteza.player

import android.animation.ValueAnimator
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** منطق خالص راه‌انداز تمام‌صفحه (۱٫۱۶٫۰) برای تست واحد */
object SetupWizard {
    const val STEP_WELCOME = 0
    const val STEP_APPEARANCE = 1
    const val STEP_PERMISSION = 2
    const val STEP_MUSIC = 3
    const val STEP_FINISH = 4
    const val STEP_COUNT = 5

    fun clampStep(step: Int): Int = step.coerceIn(0, STEP_COUNT - 1)
    fun next(step: Int): Int = clampStep(step + 1)
    fun prev(step: Int): Int = clampStep(step - 1)
    fun isLast(step: Int): Boolean = clampStep(step) == STEP_COUNT - 1

    enum class PermissionState { GRANTED, NOT_ASKED, DENIED, PERMANENTLY_DENIED }

    fun permissionState(granted: Boolean, requested: Boolean,
                        showRationale: Boolean): PermissionState = when {
        granted -> PermissionState.GRANTED
        !requested -> PermissionState.NOT_ASKED
        showRationale -> PermissionState.DENIED
        else -> PermissionState.PERMANENTLY_DENIED
    }

    /** اجازه‌های حافظهٔ لازم بر اساس نسخهٔ اندروید */
    fun permissionsForSdk(sdk: Int): List<String> =
        if (sdk >= 33) listOf("android.permission.READ_MEDIA_VIDEO",
            "android.permission.READ_MEDIA_AUDIO")
        else listOf("android.permission.READ_EXTERNAL_STORAGE")

    /**
     * قطر دایرهٔ پالت (۱٫۱۶٫۲): هر ۷ دایره باید کامل داخل کارت بمانند؛
     * قبلاً هر خانه ۴۴dp + حاشیه بود (مجموع ۳۵۰dp) و اولی و آخری از
     * دو طرف بریده می‌شدند. حالا خانه‌ها هم‌وزن‌اند و قطر از عرض
     * داخلی کارت حساب می‌شود.
     */
    fun paletteCircleDp(innerWidthDp: Float, count: Int, selected: Boolean): Float {
        if (count <= 0 || innerWidthDp <= 0f) return 30f
        val cell = innerWidthDp / count
        val maxD = (cell - 8f).coerceAtLeast(24f)
        return minOf(if (selected) 36f else 31f, maxD)
    }

    /** جهت لغزش ورود اسلاید: جلو = از سمت «بعدی»، عقب = برعکس؛ RTL آینه */
    fun slideFromXDp(animateFrom: Int, isEn: Boolean): Float =
        animateFrom * if (isEn) 84f else -84f

    /** شورون «ادامه» در انگلیسی باید به راست بچرخد، در فارسی به چپ می‌ماند */
    fun continueChevronFlip(isEn: Boolean): Boolean = isEn
}

/**
 * راه‌انداز تمام‌صفحهٔ اولین اجرا (۱٫۱۶٫۰، درخواست مرتضی): الهام از
 * پروسهٔ راه‌انداز ویندوز ۱۱ — پس‌زمینهٔ بلوم هم‌رنگ پالت، کارت
 * آکریلیک مات وسط صفحه، نشانگر گام و توضیح هر مرحله. گام‌ها:
 * خوش‌آمد و زبان، ظاهر و پالت و سبک، اجازهٔ حافظه، موسیقی، پایان.
 * انتخاب‌ها همان لحظه ذخیره و زنده پیش‌نمایش داده می‌شوند؛ کاربران
 * قبلی دوباره نمی‌بینند و از «درباره» در تنظیمات قابل اجراست.
 */
class SetupActivity : Activity() {
    companion object { const val EXTRA_RERUN = "rerun_setup" }
    private lateinit var prefs: Prefs
    private var step = 0
    private var rerun = false
    private var permissionRequested = false
    private lateinit var root: FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Motion.applyActivityAnimations(this)
        AppLog.init(this)
        prefs = Prefs(this)
        rerun = intent?.getBooleanExtra(EXTRA_RERUN, false) == true
        step = SetupWizard.clampStep(savedInstanceState?.getInt("step", 0) ?: 0)
        permissionRequested = savedInstanceState?.getBoolean("perm_req", false) ?: false
        if (prefs.language.isEmpty()) prefs.language = L10n.EN
        L10n.init(this, prefs)
        AppTheme.apply(this, prefs)
        root = FrameLayout(this)
        setContentView(root)
        render(animateFrom = 0)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("step", step)
        outState.putBoolean("perm_req", permissionRequested)
    }

    override fun onBackPressed() {
        when {
            step > 0 -> { step = SetupWizard.prev(step); render(animateFrom = -1) }
            rerun -> finish()
            else -> { /* راه‌انداز اولین اجرا با بازگشت رد نمی‌شود */ }
        }
    }

    private fun bloomBg(): LayerDrawable {
        val base = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(Palette.petrol, Palette.teal, Palette.petrolDeep))
        fun glow(color: Int, cx: Float, cy: Float): GradientDrawable =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = dp(360f).toFloat()
                colors = intArrayOf(withAlpha(color, 0x66), Color.TRANSPARENT)
                setGradientCenter(cx, cy)
            }
        return LayerDrawable(arrayOf(base,
            glow(Palette.tealGlow, 0.85f, 0.05f),
            glow(Palette.mustard, 0.1f, 0.95f),
            glow(Palette.mustardBright, 0.95f, 0.8f)))
    }

    private fun cardColor(): Int =
        blend(Palette.petrol, if (Palette.isDark) Color.BLACK else Color.WHITE,
            if (Palette.isDark) 0.25f else 0.72f)

    private fun render(animateFrom: Int) {
        L10n.init(this, prefs)
        AppTheme.apply(this, prefs)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (Palette.isDark) 0
            else (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
        root.removeAllViews()
        root.background = bloomBg()
        root.layoutDirection = L10n.dir

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = L10n.dir
            setPadding(dp(18f), dp(28f), dp(18f), dp(28f))
            minimumHeight = resources.displayMetrics.heightPixels
        }
        ViewCompat.setOnApplyWindowInsetsListener(outer) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(dp(18f), dp(28f) + bars.top, dp(18f), dp(28f) + bars.bottom)
            insets
        }
        scroll.addView(outer, ViewGroup.LayoutParams(-1, -2))
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        val cardBg = cardColor()
        val ink = Contrast.ensure(Palette.text, cardBg)
        val dim = Contrast.ensure(Palette.textDim, cardBg)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            background = LayerDrawable(arrayOf(
                roundedBgExact(withAlpha(cardBg, 0xE6), 28f, this@SetupActivity,
                    withAlpha(Color.WHITE, 0x59)),
                GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(0x33FFFFFF, 0x00FFFFFF)).apply {
                    cornerRadius = dp(28f).toFloat()
                }))
            elevation = dp(18f).toFloat()
            setPadding(dp(24f), dp(22f), dp(24f), dp(24f))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        outer.addView(card)

        // نشانگر گام‌ها
        val dots = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(0, 0, 0, dp(16f))
        }
        val prevStep = step - animateFrom
        val dotViews = mutableListOf<View>()
        for (i in 0 until SetupWizard.STEP_COUNT) {
            val startW = when {
                animateFrom == 0 -> if (i == step) 28f else 9f
                i == prevStep -> 28f
                else -> 9f
            }
            val dot = View(this).apply {
                background = roundedBgExact(
                    if (i == step) Palette.mustardBright
                    else withAlpha(ink, 0x40), 999f, this@SetupActivity)
                layoutParams = LinearLayout.LayoutParams(dp(startW), dp(9f)).apply {
                    if (i < SetupWizard.STEP_COUNT - 1) marginEnd = dp(6f)
                }
            }
            dotViews.add(dot); dots.addView(dot)
        }
        if (animateFrom != 0 && Motion.enabled(this)) {
            // نشانگر گام: قرص فعال با فنر کش می‌آید و قبلی جمع می‌شود
            for ((i, dot) in dotViews.withIndex()) {
                val from = (dot.layoutParams as LinearLayout.LayoutParams).width
                val to = dp(if (i == step) 28f else 9f)
                if (from == to) continue
                ValueAnimator.ofInt(from, to).apply {
                    duration = 420; interpolator = Motion.spring
                    addUpdateListener {
                        dot.layoutParams = (dot.layoutParams as
                            LinearLayout.LayoutParams).apply {
                            width = it.animatedValue as Int
                        }
                    }
                    start()
                }
            }
        }
        card.addView(dots)

        fun title(text: String) = label(text, 24f, ink, bold = true).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.2f)
        }
        fun explain(text: String) = label(text, 14.5f, dim).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.4f)
            setPadding(dp(6f), dp(10f), dp(6f), dp(18f))
        }
        fun section(text: String) = label(text, 14f, ink, bold = true).apply {
            setPadding(dp(4f), dp(18f), dp(4f), dp(10f))
        }
        fun optionRow(iconRes: Int, text: String, checked: Boolean,
                      onClick: () -> Unit): LinearLayout =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = L10n.dir
                background = ripple(this@SetupActivity,
                    if (checked) roundedBgExact(
                        withAlpha(Palette.mustard, 0x33), 16f, this@SetupActivity,
                        Palette.mustardBright)
                    else roundedBgExact(withAlpha(ink, 0x14), 16f, this@SetupActivity,
                        withAlpha(ink, 0x33)), 16f)
                minimumHeight = dp(56f)
                setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = dp(10f)
                }
                isClickable = true; isFocusable = true
                Motion.pressable(this, 0.98f)
                addView(ImageView(this@SetupActivity).apply {
                    setImageDrawable(icon(iconRes,
                        if (checked) Palette.mustardBright else dim))
                    layoutParams = LinearLayout.LayoutParams(dp(24f), dp(24f)).apply {
                        marginEnd = dp(12f)
                    }
                })
                addView(label(text, 16f, ink, bold = checked).apply {
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                })
                if (checked) addView(ImageView(this@SetupActivity).apply {
                    setImageDrawable(icon(R.drawable.ic_check, Palette.mustardBright))
                    layoutParams = LinearLayout.LayoutParams(dp(24f), dp(24f))
                })
                setOnClickListener { onClick() }
            }

        when (step) {
            SetupWizard.STEP_WELCOME -> {
                card.addView(ImageView(this).apply {
                    setImageResource(R.drawable.ic_logo)
                    layoutParams = LinearLayout.LayoutParams(dp(84f), dp(84f)).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        bottomMargin = dp(14f)
                    }
                    contentDescription = "Vibe Player"
                })
                card.addView(title("به Vibe Player خوش آمدی"))
                card.addView(explain(
                    "پخش‌کنندهٔ شخصی تو برای فیلم و موسیقی. چند گام کوتاه با هم " +
                        "برنامه را همان‌طور که دوست داری تنظیم می‌کنیم؛ همهٔ " +
                        "انتخاب‌ها بعداً در تنظیمات قابل تغییرند."))
                card.addView(section("زبان برنامه"))
                for ((code, name) in listOf(L10n.FA to "فارسی", L10n.EN to "English")) {
                    card.addView(optionRow(R.drawable.ic_language, name,
                        checked = L10n.lang == code) {
                        if (L10n.lang != code) {
                            prefs.language = code
                            AppLog.i("Setup", "زبان انتخاب شد: $code")
                            render(animateFrom = 0)
                        }
                    })
                }
            }
            SetupWizard.STEP_APPEARANCE -> {
                card.addView(title("ظاهر برنامه را انتخاب کن"))
                card.addView(explain(
                    "حالت روشن یا تیره، پالت رنگی و سبک رابط؛ هر انتخابی همین " +
                        "لحظه روی همین صفحه پیش‌نمایش داده می‌شود."))
                card.addView(section("حالت نمایش"))
                val modes = listOf(
                    AppTheme.MODE_LIGHT to ("حالت روز" to R.drawable.ic_sun),
                    AppTheme.MODE_DARK to ("حالت شب" to R.drawable.ic_moon),
                    AppTheme.MODE_SYSTEM to ("هماهنگ با سیستم" to R.drawable.ic_settings))
                for ((mode, labelIcon) in modes) {
                    card.addView(optionRow(labelIcon.second, labelIcon.first,
                        checked = prefs.themeMode == mode) {
                        if (prefs.themeMode != mode) {
                            prefs.themeMode = mode
                            AppLog.i("Setup", "حالت نمایش انتخاب شد: $mode")
                            render(animateFrom = 0)
                        }
                    })
                }
                card.addView(section("پالت رنگی"))
                val circles = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    layoutDirection = View.LAYOUT_DIRECTION_LTR
                    setPadding(0, dp(2f), 0, dp(4f))
                    layoutParams = LinearLayout.LayoutParams(-1, -2)
                }
                // عرض داخلی کارت: صفحه منهای پدینگ بیرونی و کارت
                val innerDp = resources.displayMetrics.widthPixels /
                    resources.displayMetrics.density - 36f - 48f
                for (spec in Palettes.all) {
                    val selected = prefs.paletteId == spec.id
                    val dia = SetupWizard.paletteCircleDp(
                        innerDp, Palettes.all.size, selected)
                    circles.addView(FrameLayout(this).apply {
                        // خانه‌های هم‌وزن: هر ۷ دایره کامل داخل کارت (۱٫۱۶٫۲)
                        layoutParams = LinearLayout.LayoutParams(0, dp(48f), 1f)
                        isClickable = true; isFocusable = true
                        contentDescription = L10n.t(spec.nameFa)
                        Motion.pressable(this, 0.9f)
                        addView(View(this@SetupActivity).apply {
                            background = roundedBgExact(spec.swatch[0], 999f,
                                this@SetupActivity,
                                if (selected) Palette.mustardBright
                                else withAlpha(ink, 0x40))
                            layoutParams = FrameLayout.LayoutParams(
                                dp(dia), dp(dia), Gravity.CENTER)
                        })
                        if (selected) addView(ImageView(this@SetupActivity).apply {
                            setImageDrawable(icon(R.drawable.ic_check, Color.WHITE))
                            layoutParams = FrameLayout.LayoutParams(
                                dp(18f), dp(18f), Gravity.CENTER)
                        })
                        setOnClickListener {
                            if (prefs.paletteId != spec.id) {
                                prefs.paletteId = spec.id
                                AppLog.i("Setup", "پالت انتخاب شد: ${spec.nameFa}")
                                render(animateFrom = 0)
                            }
                        }
                    })
                }
                card.addView(circles)
                card.addView(label(Palettes.byId(prefs.paletteId).nameFa, 13f, dim).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(2f), 0, dp(4f))
                })
                card.addView(section("سبک رابط کاربری"))
                val styles = listOf(
                    "winui" to "WinUI 3", "pixel" to "Pixel UI",
                    "glass" to "Liquid Glass")
                val styleRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutDirection = L10n.dir
                }
                for ((styleIdx, pair) in styles.withIndex()) {
                    val (id, name) = pair
                    val selected = prefs.uiStyle == id
                    val chip = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                        layoutDirection = View.LAYOUT_DIRECTION_LTR
                        background = ripple(this@SetupActivity,
                            if (selected) roundedBgExact(Palette.teal, 999f,
                                this@SetupActivity)
                            else roundedBgExact(withAlpha(ink, 0x14), 999f,
                                this@SetupActivity, withAlpha(ink, 0x33)), 999f)
                        minimumHeight = dp(48f)
                        setPadding(dp(8f), dp(10f), dp(8f), dp(10f))
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                            if (styleIdx < styles.size - 1) marginEnd = dp(8f)
                        }
                        isClickable = true; isFocusable = true
                        Motion.pressable(this, 0.96f)
                        addView(label(name, 14f,
                            if (selected) Contrast.ensure(Color.WHITE, Palette.teal)
                            else ink, bold = selected, translate = false)
                            .singleLineAutoSize())
                        setOnClickListener {
                            if (prefs.uiStyle != id) {
                                prefs.uiStyle = id
                                AppLog.i("Setup", "سبک رابط انتخاب شد: $id")
                                render(animateFrom = 0)
                            }
                        }
                    }
                    styleRow.addView(chip)
                }
                card.addView(styleRow)
            }
            SetupWizard.STEP_PERMISSION -> {
                card.addView(title("دسترسی به حافظه"))
                card.addView(explain(
                    "برای اینکه ویدیوها و آهنگ‌های روی گوشی‌ات در کتابخانهٔ " +
                        "برنامه پیدا شوند، Vibe Player به اجازهٔ خواندن " +
                        "فایل‌های رسانه‌ای نیاز دارد. فایل‌ها روی خود گوشی " +
                        "می‌مانند و جایی فرستاده نمی‌شوند."))
                val state = permissionState()
                val (iconRes, statusText) = when (state) {
                    SetupWizard.PermissionState.GRANTED ->
                        R.drawable.ic_check to "دسترسی داده شده است"
                    SetupWizard.PermissionState.PERMANENTLY_DENIED ->
                        R.drawable.ic_info to
                            "دسترسی رد شده است؛ از تنظیمات گوشی می‌توانی آن را فعال کنی"
                    SetupWizard.PermissionState.DENIED ->
                        R.drawable.ic_info to "دسترسی هنوز داده نشده است"
                    SetupWizard.PermissionState.NOT_ASKED ->
                        R.drawable.ic_folder to "هنوز اجازه‌ای خواسته نشده است"
                }
                card.addView(optionRow(iconRes, statusText,
                    checked = state == SetupWizard.PermissionState.GRANTED) {})
                if (state != SetupWizard.PermissionState.GRANTED) {
                    val grant = pillButton("دادن اجازهٔ دسترسی", R.drawable.ic_folder) {
                        if (state == SetupWizard.PermissionState.PERMANENTLY_DENIED) {
                            try {
                                startActivity(Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:$packageName")))
                            } catch (e: Exception) {
                                AppLog.w("Setup", "بازکردن تنظیمات برنامه نشد: ${e.message}")
                            }
                        } else {
                            permissionRequested = true
                            requestPermissions(
                                SetupWizard.permissionsForSdk(Build.VERSION.SDK_INT)
                                    .toTypedArray(), 1601)
                        }
                    }
                    grant.layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                        topMargin = dp(6f)
                    }
                    card.addView(grant)
                    card.addView(label(
                        "بدون اجازه هم می‌توانی ادامه بدهی و بعداً هر وقت خواستی " +
                            "از تنظیمات گوشی فعالش کنی؛ فقط کتابخانه خالی می‌ماند.",
                        12.5f, dim).apply {
                        gravity = Gravity.CENTER
                        setLineSpacing(0f, 1.4f)
                        setPadding(dp(6f), dp(14f), dp(6f), 0)
                    })
                }
            }
            SetupWizard.STEP_MUSIC -> {
                card.addView(title("موزیک‌پلیر آزمایشی"))
                card.addView(explain(
                    "یک موزیک‌پلیر آزمایشی داخل برنامه هست: کتابخانهٔ آهنگ‌ها، " +
                        "آلبوم و هنرمند، پلی‌لیست و علاقه‌مندی، پخش در " +
                        "پس‌زمینه و متن ترانه. اگر خوشت نیامد، از تنظیمات " +
                        "بخش «موسیقی» کامل خاموشش کن تا همهٔ نشانه‌هایش پاک شود."))
                card.addView(optionRow(R.drawable.ic_music, "فعال‌کردن موسیقی",
                    checked = prefs.musicEnabled) {
                    prefs.musicEnabled = true
                    render(animateFrom = 0)
                })
                card.addView(optionRow(R.drawable.ic_close, "فعلاً نه",
                    checked = !prefs.musicEnabled) {
                    prefs.musicEnabled = false
                    render(animateFrom = 0)
                })
            }
            else -> {
                card.addView(ImageView(this).apply {
                    setImageResource(R.drawable.ic_logo)
                    layoutParams = LinearLayout.LayoutParams(dp(72f), dp(72f)).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        bottomMargin = dp(14f)
                    }
                    contentDescription = "Vibe Player"
                })
                card.addView(title("همه‌چیز آماده است"))
                card.addView(explain(
                    "راه‌اندازی تمام شد. خلاصهٔ انتخاب‌هایت اینجاست؛ هر کدام " +
                        "را بعداً در تنظیمات می‌توانی تغییر بدهی."))
                val modeName = when (prefs.themeMode) {
                    AppTheme.MODE_DARK -> "حالت شب"
                    AppTheme.MODE_SYSTEM -> "هماهنگ با سیستم"
                    else -> "حالت روز"
                }
                val styleName = when (prefs.uiStyle) {
                    "pixel" -> "Pixel UI"
                    "glass" -> "Liquid Glass"
                    else -> "WinUI 3"
                }
                val permName = if (permissionState() ==
                    SetupWizard.PermissionState.GRANTED) "داده شده" else "داده نشده"
                val rows = listOf(
                    R.drawable.ic_language to
                        ("زبان" to if (L10n.isEn) "English" else "فارسی"),
                    R.drawable.ic_sun to ("حالت نمایش" to L10n.t(modeName)),
                    R.drawable.ic_palette to
                        ("پالت رنگی" to L10n.t(Palettes.byId(prefs.paletteId).nameFa)),
                    R.drawable.ic_settings to ("سبک رابط" to styleName),
                    R.drawable.ic_folder to ("دسترسی به حافظه" to L10n.t(permName)),
                    R.drawable.ic_music to ("موسیقی" to L10n.t(
                        if (prefs.musicEnabled) "فعال" else "غیرفعال")))
                for ((iconRes, pair) in rows) {
                    card.addView(LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutDirection = L10n.dir
                        background = roundedBgExact(withAlpha(ink, 0x14), 14f,
                            this@SetupActivity)
                        setPadding(dp(14f), dp(11f), dp(14f), dp(11f))
                        layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                            bottomMargin = dp(8f)
                        }
                        addView(ImageView(this@SetupActivity).apply {
                            setImageDrawable(icon(iconRes, dim))
                            layoutParams = LinearLayout.LayoutParams(dp(22f), dp(22f))
                                .apply { marginEnd = dp(12f) }
                        })
                        addView(label(pair.first, 14.5f, dim).apply {
                            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                        })
                        addView(label(pair.second, 14.5f, ink, bold = true,
                            translate = false))
                    })
                }
            }
        }

        // دکمه‌های بازگشت/ادامه
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = L10n.dir
            setPadding(0, dp(20f), 0, 0)
        }
        if (step > 0 || rerun) {
            val back = pillButton("بازگشت", R.drawable.ic_arrow_back, filled = false) {
                if (step > 0) {
                    step = SetupWizard.prev(step); render(animateFrom = -1)
                } else finish()
            }
            back.layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                marginEnd = dp(10f)
            }
            buttons.addView(back)
        }
        val last = SetupWizard.isLast(step)
        val next = pillButton(if (last) "شروع کن" else "ادامه",
            if (last) R.drawable.ic_play else R.drawable.ic_chevron) {
            if (last) finishSetup() else {
                step = SetupWizard.next(step); render(animateFrom = 1)
            }
        }
        next.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        if (!last && next.childCount > 1) {
            // شورون «ادامه» آخر دکمه و رو به جهت جلو (۱٫۱۶٫۲):
            // انگلیسی → راست، فارسی ← چپ (قبلاً در انگلیسی برعکس بود)
            val chevron = next.getChildAt(0)
            next.removeView(chevron)
            if (SetupWizard.continueChevronFlip(L10n.isEn)) chevron.scaleX = -1f
            (chevron.layoutParams as LinearLayout.LayoutParams).apply {
                marginEnd = 0; marginStart = dp(7f)
            }
            next.addView(chevron)
        }
        buttons.addView(next)
        card.addView(buttons)

        if (animateFrom != 0) {
            if (Motion.enabled(this)) {
                // گذار اسلاید واضح (۱٫۱۶٫۲): لغزش جهت‌دار بزرگ + محو +
                // مقیاس، و محتوای کارت پلکانی دنبالش می‌آید
                Motion.fadeSlideIn(card,
                    fromXDp = SetupWizard.slideFromXDp(animateFrom, L10n.isEn),
                    fromYDp = 14f, dur = 460, fromScale = 0.96f)
                Motion.staggerIn(card, fromYDp = 16f)
                AppLog.i("Motion", "گذار اسلاید راه‌انداز: گام $step جهت $animateFrom")
            } else {
                card.alpha = 1f; card.translationX = 0f; card.translationY = 0f
                AppLog.i("Motion", "گذار اسلاید راه‌انداز خاموش است (سوییچ انیمیشن)")
            }
        }
    }

    private fun permissionState(): SetupWizard.PermissionState {
        val perms = SetupWizard.permissionsForSdk(Build.VERSION.SDK_INT)
        val granted = perms.all {
            checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }
        val rationale = perms.any { shouldShowRequestPermissionRationale(it) }
        return SetupWizard.permissionState(granted, permissionRequested, rationale)
    }

    override fun onRequestPermissionsResult(requestCode: Int,
        permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1601) {
            AppLog.i("Setup", "نتیجهٔ اجازهٔ حافظه: " +
                grantResults.joinToString(","))
            render(animateFrom = 0)
        }
    }

    override fun onResume() {
        super.onResume()
        // برگشت از تنظیمات گوشی بعد از رد دائمی اجازه
        if (::root.isInitialized && step == SetupWizard.STEP_PERMISSION) {
            render(animateFrom = 0)
        }
    }

    private fun finishSetup() {
        if (prefs.language.isEmpty()) prefs.language = L10n.lang
        prefs.musicAsked = true
        prefs.setupDone = true
        AppLog.i("Setup", "راه‌اندازی تمام‌صفحه تمام شد: زبان=${prefs.language} " +
            "حالت=${prefs.themeMode} پالت=${prefs.paletteId} سبک=${prefs.uiStyle} " +
            "موسیقی=${prefs.musicEnabled} اجازه=${permissionState()}")
        finish()
    }
}
