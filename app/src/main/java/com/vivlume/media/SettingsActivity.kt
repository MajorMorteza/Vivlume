package com.vivlume.media

import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * ساختار ناوبری تنظیمات (نسخهٔ ۱٫۷، بازآرایی ۱٫۷٫۲): دسته‌های صفحهٔ اصلی
 * تنظیمات و زیربخش‌های دستهٔ «پخش» (زیرنویس، صدا، تصویر و LUT).
 * خالص و قابل تست واحد است؛ آیکون هر دسته در [SettingsActivity] نگاشت می‌شود.
 */
object SettingsNav {
    data class Category(val id: String, val titleFa: String, val subtitleFa: String)

    const val APPEARANCE = "appearance"
    const val PLAYER = "player"
    const val PLAYBACK = "playback"
    const val SUBTITLE = "subtitle"
    const val AUDIO = "audio"
    const val PICTURE = "picture"
    const val STREAM = "stream"
    const val MUSIC = "music"
    const val AI = "ai"
    const val LOG = "log"
    const val ABOUT = "about"

    /** زیربخش‌های دستهٔ «پخش» (۱٫۷٫۲)؛ تأخیر زیرنویس/صدا فقط داخل پلیر است */
    val playbackSections: List<Category> = listOf(
        Category(SUBTITLE, "زیرنویس", "اندازه، رنگ و موقعیت"),
        Category(AUDIO, "صدا", "حرکت تنظیم صدا"),
        Category(PICTURE, "تصویر و LUT", "روشنایی، کنتراست، اشباع و پالت رنگی فیلم")
    )

    /** بخش محیط پلیر؛ از ۱٫۸٫۶ داخل دستهٔ «پخش» ادغام شده و دستهٔ جدا نیست */
    val playerSection = Category(PLAYER, "شخصی‌سازی محیط پلیر", "کنترل‌ها، حرکات لمسی، پیش‌فرض‌ها")

    val categories: List<Category> = listOf(
        Category(APPEARANCE, "ظاهر و محیط برنامه", "زبان، حالت شب و روز، پالت رنگی"),
        Category(PLAYBACK, "پخش", "محیط پلیر، زیرنویس، صدا، تصویر و LUT"),
        Category(STREAM, "استریم", "بافر، هدر، User-Agent، دانلود و تاریخچه"),
        Category(MUSIC, "موسیقی", "موزیک‌پلیر آزمایشی (Experimental)"),
        Category(AI, "دستیار هوش مصنوعی", "چت و اطلاعات فیلم با کلید خودت"),
        Category(LOG, "لاگ و عیب‌یابی", "مشاهدهٔ لاگ و ارسال به سازنده"),
        Category(ABOUT, "دربارهٔ برنامه", "نسخه و مجوزها")
    )

    fun category(id: String): Category? =
        categories.firstOrNull { it.id == id }
            ?: playbackSections.firstOrNull { it.id == id }
            ?: playerSection.takeIf { it.id == id }

    /** دستهٔ والد زیربخش‌های «پخش» و بخش محیط پلیر؛ برای بقیه null */
    fun parentOf(id: String): String? =
        if (id == PLAYER || playbackSections.any { it.id == id }) PLAYBACK else null

    /** برچسب نسخه در بخش درباره، مثل «نسخهٔ 1.7 (13)» */
    fun versionLabel(versionName: String, versionCode: Long): String =
        "نسخهٔ $versionName ($versionCode)"
}

/**
 * صفحهٔ تنظیمات (نسخهٔ ۱٫۷): صفحهٔ کامل جدا با دسته‌بندی و زیرصفحه برای
 * هر دسته؛ جایگزین شیت پایینی تنظیمات شد. همهٔ مقادیر از همان [Prefs]
 * قبلی خوانده/نوشته می‌شوند تا هیچ تنظیمی گم نشود.
 */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var root: LinearLayout

    /** پشتهٔ صفحه‌ها: هر صفحه یک شناسه و عنوان دارد؛ بازگشت سیستم آن را خالی می‌کند */
    private val stack = mutableListOf<Pair<String, String>>()

    companion object {
        /** صفحه‌ای که بعد از recreate (تغییر زبان/تم/پالت) دوباره باز شود */
        var pendingPage: Pair<String, String>? = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Motion.applyActivityAnimations(this)
        AppLog.init(this)
        prefs = Prefs(this)
        L10n.init(this, prefs)
        AppTheme.apply(this, prefs)
        window.statusBarColor = Palette.petrol
        window.navigationBarColor = Palette.petrolDeep
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (Palette.isDark) 0
            else (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
        val scroll = ScrollView(this).apply {
            background = screenBg(this@SettingsActivity)
            isVerticalScrollBarEnabled = false
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            setPadding(dp(20f), dp(18f), dp(20f), dp(36f))
            // آخرین ردیف زیر دکمه‌های ناوبری سیستم گیر نکند (۱٫۹٫۱)
            applyNavBarBottomPadding(dp(36f))
        }
        scroll.addView(root)
        setContentView(scroll)
        val pending = pendingPage
        pendingPage = null
        if (pending != null) {
            stack.add("home" to "تنظیمات برنامه")
            val parent = SettingsNav.parentOf(pending.first)
            if (parent != null) {
                stack.add(parent to SettingsNav.category(parent)!!.titleFa)
            }
            if (pending.first != "home") stack.add(pending)
        } else {
            stack.add("home" to "تنظیمات برنامه")
        }
        render()
    }

    @Deprecated("legacy")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 4712 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } catch (e: Exception) {
                AppLog.w("Download", "گرفتن اجازهٔ ماندگار پوشه ناموفق: ${e.message}")
            }
            prefs.downloadFolderUri = uri.toString()
            prefs.downloadFolderName = try {
                android.provider.DocumentsContract.getTreeDocumentId(uri)
                    .substringAfterLast(':').substringAfterLast('/').ifBlank { uri.lastPathSegment ?: "" }
            } catch (e: Exception) { uri.lastPathSegment ?: "" }
            AppLog.i("Download", "پوشهٔ دانلود انتخاب شد: ${prefs.downloadFolderName}")
            Toast.makeText(this, L10n.t("پوشهٔ دانلود ذخیره شد"), Toast.LENGTH_SHORT).show()
            render()
        }
    }

    @Deprecated("legacy")
    override fun onBackPressed() {
        if (stack.size > 1) {
            stack.removeAt(stack.lastIndex)
            render()
        } else super.onBackPressed()
    }

    private fun push(id: String, title: String) {
        stack.add(id to title)
        render()
    }

    private fun pop() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
        render()
    }

    /** بعد از تغییر زبان/تم/پالت صفحه با همان زیرصفحه دوباره ساخته می‌شود */
    private fun recreateOn(page: Pair<String, String>) {
        pendingPage = page
        recreate()
    }

    private fun render() {
        val (id, title) = stack.last()
        root.removeAllViews()
        root.addView(header(title, isHome = id == "home"))
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        when (id) {
            "home" -> homePage(content)
            SettingsNav.APPEARANCE -> appearancePage(content)
            // ۱٫۸٫۶: محیط پلیر داخل «پخش» ادغام شد؛ شناسهٔ قدیمی هم همان‌جا باز می‌شود
            SettingsNav.PLAYER -> playbackPage(content)
            SettingsNav.PLAYBACK -> playbackPage(content)
            SettingsNav.SUBTITLE -> subtitlePage(content)
            SettingsNav.AUDIO -> audioPage(content)
            SettingsNav.PICTURE -> picturePage(content)
            SettingsNav.STREAM -> streamPage(content)
            SettingsNav.MUSIC -> musicPage(content)
            SettingsNav.AI -> aiPage(content)
            SettingsNav.LOG -> logPage(content)
            SettingsNav.ABOUT -> aboutPage(content)
            "log_view" -> logViewPage(content)
            else -> homePage(content)
        }
        root.addView(content)
        Motion.fadeSlideIn(content, fromYDp = 12f, dur = 200)
    }

    private fun header(title: String, isHome: Boolean): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            setPadding(0, dp(4f), 0, dp(18f))
            if (!isHome) {
                addView(iconButton(R.drawable.ic_arrow_back, 44f, 23f) { pop() }.apply {
                    layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f))
                        .apply { marginEnd = dp(10f) }
                    contentDescription = L10n.t("بازگشت")
                })
            } else {
                addView(ImageView(this@SettingsActivity).apply {
                    setImageDrawable(icon(R.drawable.ic_settings, Palette.mustardBright))
                    layoutParams = LinearLayout.LayoutParams(dp(34f), dp(34f))
                        .apply { marginEnd = dp(12f) }
                })
            }
            addView(label(title, 21f, Palette.text, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }.singleLineAutoSize(21f))
        }

    // ---------- اجزای مشترک ----------

    private fun categoryIcon(id: String): Int = when (id) {
        SettingsNav.APPEARANCE -> R.drawable.ic_palette
        SettingsNav.PLAYER -> R.drawable.ic_movie
        SettingsNav.PLAYBACK -> R.drawable.ic_play
        SettingsNav.SUBTITLE -> R.drawable.ic_subtitles
        SettingsNav.AUDIO -> R.drawable.ic_audio
        SettingsNav.PICTURE -> R.drawable.ic_picture
        SettingsNav.STREAM -> R.drawable.ic_stream
        SettingsNav.MUSIC -> R.drawable.ic_music
        SettingsNav.AI -> R.drawable.ic_ai
        SettingsNav.LOG -> R.drawable.ic_bug
        SettingsNav.ABOUT -> R.drawable.ic_info
        else -> R.drawable.ic_settings
    }

    /** کارت دسته در صفحهٔ اصلی تنظیمات: آیکون در قاب رنگی + عنوان + توضیح + شورون */
    private fun categoryCard(cat: SettingsNav.Category): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            background = ripple(this@SettingsActivity, glassBg(this@SettingsActivity, 20f), 20f)
            setPadding(dp(16f), dp(15f), dp(16f), dp(15f))
            isClickable = true; isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10f) }
            addView(LinearLayout(this@SettingsActivity).apply {
                gravity = Gravity.CENTER
                background = roundedBg(withAlpha(Palette.tealGlow, 0x2E), WinUi.CARD_RADIUS, this@SettingsActivity)
                layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f))
                    .apply { marginEnd = dp(14f) }
                addView(ImageView(this@SettingsActivity).apply {
                    setImageDrawable(icon(categoryIcon(cat.id), Palette.tealGlow))
                    layoutParams = LinearLayout.LayoutParams(dp(26f), dp(26f))
                })
            })
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(label(cat.titleFa, 16f, Palette.text, bold = true))
                addView(label(cat.subtitleFa, 12.5f, Palette.textDim).apply {
                    setPadding(0, dp(3f), 0, 0)
                })
            })
            addView(ImageView(this@SettingsActivity).apply {
                setImageDrawable(icon(R.drawable.ic_chevron, Palette.textFaint))
                if (!L10n.isEn) scaleX = -1f
                layoutParams = LinearLayout.LayoutParams(dp(22f), dp(22f))
            })
            setOnClickListener { push(cat.id, cat.titleFa) }
        }

    private fun row(iconRes: Int, title: String, value: String = "",
                    checked: Boolean = false, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            background = ripple(this@SettingsActivity,
                glassBg(this@SettingsActivity, WinUi.CARD_RADIUS), WinUi.CARD_RADIUS)
            minimumHeight = dp(52f)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            isClickable = true; isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8f) }
            addView(ImageView(this@SettingsActivity).apply {
                setImageDrawable(icon(iconRes,
                    if (checked) Palette.mustardBright else Palette.tealGlow))
                layoutParams = LinearLayout.LayoutParams(dp(25f), dp(25f))
                    .apply { marginEnd = dp(14f) }
            })
            addView(label(title, 15.5f, Palette.text, bold = checked).apply {
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            if (value.isNotEmpty()) addView(label(value, 13.5f, Palette.textDim).apply {
                setPadding(dp(8f), 0, dp(4f), 0)
            })
            if (checked) addView(ImageView(this@SettingsActivity).apply {
                setImageDrawable(icon(R.drawable.ic_check, Palette.mustardBright))
                layoutParams = LinearLayout.LayoutParams(dp(22f), dp(22f))
            })
            setOnClickListener { onClick() }
        }

    private fun sectionTitle(content: LinearLayout, text: String) {
        content.addView(label(text, 14f, Palette.text, bold = true).apply {
            setPadding(dp(4f), dp(20f), 0, dp(8f))
        })
    }

    private fun note(content: LinearLayout, text: String) {
        content.addView(label(text, 12.5f, Palette.textDim).apply {
            setPadding(dp(10f), dp(10f), dp(10f), dp(6f))
            setLineSpacing(0f, 1.35f)
        })
    }

    private fun toggleRow(content: LinearLayout, iconRes: Int, title: String,
                          value: () -> Boolean, onChange: (Boolean) -> Unit) {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            background = glassBg(this@SettingsActivity, WinUi.CARD_RADIUS)
            minimumHeight = dp(52f)
            setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8f) }
        }
        r.addView(ImageView(this).apply {
            setImageDrawable(icon(iconRes, Palette.tealGlow))
            layoutParams = LinearLayout.LayoutParams(dp(25f), dp(25f))
                .apply { marginEnd = dp(14f) }
        })
        r.addView(label(title, 15.5f, Palette.text).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        r.addView(Switch(this).apply {
            // سوییچ به رنگ تأکیدی WinUI
            thumbTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Color.WHITE, Palette.textDim))
            trackTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Palette.tealBright, withAlpha(Palette.text, 0x40)))
            isChecked = value()
            setOnCheckedChangeListener { _, checked -> onChange(checked) }
        })
        content.addView(r)
    }

    /** زیرصفحهٔ انتخاب از چند گزینه؛ انتخاب ذخیره و به صفحهٔ قبلی برگشته می‌شود */
    private fun choicePage(title: String, iconRes: Int, items: List<String>,
                           checked: Int, onPick: (Int) -> Unit) {
        stack.add("choice" to title)
        root.removeAllViews()
        root.addView(header(title, isHome = false))
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        items.forEachIndexed { i, item ->
            content.addView(row(iconRes, item, checked = i == checked) {
                onPick(i)
                pop()
            })
        }
        root.addView(content)
    }

    /** زیرصفحهٔ ویرایش متن (User-Agent و هدرهای استریم) */
    private fun textInputPage(title: String, hint: String, initial: String,
                              multiline: Boolean, password: Boolean = false,
                              onSave: (String) -> Unit) {
        stack.add("text" to title)
        root.removeAllViews()
        root.addView(header(title, isHome = false))
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val field = EditText(this).apply {
            setText(initial)
            this.hint = L10n.t(hint)
            setHintTextColor(Palette.textFaint)
            setTextColor(Palette.text)
            textSize = 14f
            typeface = Fonts.regular(this@SettingsActivity)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            background = glassBg(this@SettingsActivity, 14f)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            if (multiline) {
                inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                minLines = 4
                gravity = Gravity.TOP or Gravity.START
            } else if (password) {
                inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            } else {
                inputType = android.text.InputType.TYPE_CLASS_TEXT
            }
        }
        content.addView(field)
        val saveBtn = pillButton("ذخیره", R.drawable.ic_check) {
            onSave(field.text.toString())
            pop()
        }
        saveBtn.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(16f) }
        content.addView(saveBtn)
        root.addView(content)
    }

    // ---------- صفحهٔ اصلی تنظیمات ----------

    private fun homePage(content: LinearLayout) {
        for (cat in SettingsNav.categories) content.addView(categoryCard(cat))
        note(content, "همهٔ تنظیم‌ها همان لحظه ذخیره می‌شوند و در اجرای بعدی برنامه هم می‌مانند.")
    }

    // ---------- ظاهر و محیط برنامه ----------

    private fun appearancePage(content: LinearLayout) {
        sectionTitle(content, "زبان برنامه")
        for ((code, name) in listOf(L10n.FA to "فارسی", L10n.EN to "انگلیسی")) {
            content.addView(row(R.drawable.ic_language, name, checked = L10n.lang == code) {
                if (L10n.lang != code) {
                    prefs.language = code
                    L10n.lang = code
                    AppLog.i("Settings", "زبان برنامه عوض شد: $code")
                    recreateOn(SettingsNav.APPEARANCE to "ظاهر و محیط برنامه")
                }
            })
        }
        sectionTitle(content, "سبک رابط کاربری")
        for ((style, name) in listOf("winui" to "WinUI 3", "pixel" to "Pixel UI", "glass" to "Liquid Glass")) {
            content.addView(row(R.drawable.ic_palette, name, checked = prefs.uiStyle == style) {
                if (prefs.uiStyle != style) {
                    prefs.uiStyle = style
                    AppLog.i("Settings", "سبک رابط کاربری عوض شد: $name")
                    recreateOn(SettingsNav.APPEARANCE to "ظاهر و محیط برنامه")
                }
            })
        }
        note(content, "WinUI 3 پیش‌فرض است؛ Pixel UI گرد و تونال و Liquid Glass شیشه‌ای و شناور است. پالت و حالت شب/روز روی هر سه کار می‌کنند.")
        sectionTitle(content, "حرکت و انیمیشن")
        toggleRow(content, R.drawable.ic_play, "انیمیشن‌های رابط کاربری",
            { prefs.animationsEnabled }) { checked ->
            prefs.animationsEnabled = checked
            AppLog.i("Settings", "انیمیشن‌های رابط کاربری: $checked")
        }
        note(content, "گذار نرم منوها، زبانه‌ها، دکمه‌ها و تعویض آهنگ. خاموش‌کردنش همهٔ انیمیشن‌ها را فوری می‌کند.")
        sectionTitle(content, "حالت نمایش")
        val modes = listOf(
            AppTheme.MODE_DARK to ("حالت شب" to R.drawable.ic_moon),
            AppTheme.MODE_LIGHT to ("حالت روز" to R.drawable.ic_sun),
            AppTheme.MODE_SYSTEM to ("هماهنگ با سیستم" to R.drawable.ic_settings)
        )
        for ((mode, labelIcon) in modes) {
            content.addView(row(labelIcon.second, labelIcon.first,
                checked = prefs.themeMode == mode) {
                if (prefs.themeMode != mode) {
                    prefs.themeMode = mode
                    AppLog.i("Settings", "حالت نمایش عوض شد: ${labelIcon.first}")
                    recreateOn(SettingsNav.APPEARANCE to "ظاهر و محیط برنامه")
                }
            })
        }
        sectionTitle(content, "پالت رنگی رابط کاربری")
        for (spec in Palettes.all) {
            val selected = prefs.paletteId == spec.id
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = L10n.dir
                background = ripple(this@SettingsActivity,
                    if (selected) glassBg(this@SettingsActivity, 16f)
                    else roundedBg(Color.TRANSPARENT, 16f, this@SettingsActivity), 16f)
                setPadding(dp(12f), dp(11f), dp(12f), dp(11f))
                isClickable = true; isFocusable = true
                setOnClickListener {
                    if (prefs.paletteId != spec.id) {
                        prefs.paletteId = spec.id
                        AppLog.i("Settings", "پالت رنگی عوض شد: ${spec.nameFa}")
                        recreateOn(SettingsNav.APPEARANCE to "ظاهر و محیط برنامه")
                    }
                }
            }
            val swatches = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_LTR
            }
            for (color in spec.swatch) {
                swatches.addView(View(this).apply {
                    background = roundedBg(color, 999f, this@SettingsActivity, Palette.glassBorder)
                    layoutParams = LinearLayout.LayoutParams(dp(24f), dp(24f))
                        .apply { marginEnd = dp(6f) }
                })
            }
            r.addView(swatches)
            r.addView(label(spec.nameFa, 15.5f, Palette.text, bold = selected).apply {
                setPadding(dp(8f), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            if (selected) r.addView(ImageView(this).apply {
                setImageDrawable(icon(R.drawable.ic_check, Palette.mustardBright))
                layoutParams = LinearLayout.LayoutParams(dp(22f), dp(22f))
            })
            content.addView(r)
        }
    }

    // ---------- شخصی‌سازی محیط پلیر ----------

    private fun playerPage(content: LinearLayout) {
        val hideOptions = listOf(2, 3, 4, 6, 10, 0)
        content.addView(row(R.drawable.ic_timer, "پنهان‌شدن خودکار کنترل‌ها",
            if (prefs.controlsHideSec == 0) "هرگز" else "${prefs.controlsHideSec} ثانیه") {
            choicePage("پنهان‌شدن خودکار کنترل‌ها", R.drawable.ic_timer,
                hideOptions.map { if (it == 0) "هرگز" else "$it ثانیه" },
                hideOptions.indexOf(prefs.controlsHideSec)) { i ->
                prefs.controlsHideSec = hideOptions[i]
                AppLog.i("Settings", "پنهان‌شدن کنترل‌ها: ${hideOptions[i]} ثانیه")
            }
        })
        val tapOptions = listOf(5, 10, 15, 30)
        content.addView(row(R.drawable.ic_forward10, "دوبار لمس: جلو/عقب",
            "${prefs.doubleTapSeekSec} ثانیه") {
            choicePage("دوبار لمس: جلو/عقب", R.drawable.ic_forward10,
                tapOptions.map { "$it ثانیه" },
                tapOptions.indexOf(prefs.doubleTapSeekSec)) { i ->
                prefs.doubleTapSeekSec = tapOptions[i]
                AppLog.i("Settings", "دوبار لمس: ${tapOptions[i]} ثانیه")
            }
        })
        val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        content.addView(row(R.drawable.ic_speed, "سرعت پیش‌فرض پخش", "${prefs.speed}×") {
            choicePage("سرعت پیش‌فرض پخش", R.drawable.ic_speed,
                speeds.map { "${it}×" },
                speeds.indexOfFirst { kotlin.math.abs(it - prefs.speed) < 0.01f }) { i ->
                prefs.speed = speeds[i]
                AppLog.i("Settings", "سرعت پیش‌فرض: ${speeds[i]}×")
            }
        })
        val aspectNames = listOf(
            "برازش", "پر کردن صفحه", "برش و زوم", "کشیده",
            "اجباری ۱۶:۹", "اجباری ۴:۳", "اندازهٔ اصلی")
        content.addView(row(R.drawable.ic_aspect, "نسبت تصویر پیش‌فرض",
            aspectNames.getOrElse(prefs.resizeMode) { "" }) {
            choicePage("نسبت تصویر پیش‌فرض", R.drawable.ic_aspect,
                aspectNames, prefs.resizeMode) { i ->
                prefs.resizeMode = i
                AppLog.i("Settings", "نسبت تصویر پیش‌فرض: ${aspectNames[i]}")
            }
        })
        val accentNames = listOf("زرد شاموتی", "سبز سیدی", "سفید", "قرمز")
        content.addView(row(R.drawable.ic_palette, "رنگ نوار پیشرفت",
            accentNames.getOrElse(prefs.seekAccent) { "" }) {
            choicePage("رنگ نوار پیشرفت", R.drawable.ic_palette,
                accentNames, prefs.seekAccent) { i ->
                prefs.seekAccent = i
                AppLog.i("Settings", "رنگ نوار پیشرفت: ${accentNames[i]}")
            }
        })
        val sensitivityOptions = listOf(0.5f, 1f, 1.5f, 2f)
        content.addView(row(R.drawable.ic_tune, "حساسیت حرکات لمسی",
            "${prefs.gestureSensitivity}×") {
            choicePage("حساسیت حرکات لمسی", R.drawable.ic_tune,
                sensitivityOptions.map { "${it}×" },
                sensitivityOptions.indexOfFirst {
                    kotlin.math.abs(it - prefs.gestureSensitivity) < 0.01f }) { i ->
                prefs.gestureSensitivity = sensitivityOptions[i]
                AppLog.i("Settings", "حساسیت حرکات: ${sensitivityOptions[i]}×")
            }
        })
        val resumeNames = listOf("ادامه از همان‌جا", "همیشه از ابتدا")
        content.addView(row(R.drawable.ic_history, "ادامهٔ پخش",
            resumeNames.getOrElse(prefs.resumeBehavior) { "" }) {
            choicePage("ادامهٔ پخش", R.drawable.ic_history,
                resumeNames, prefs.resumeBehavior) { i ->
                prefs.resumeBehavior = i
                AppLog.i("Settings", "رفتار ادامهٔ پخش: ${resumeNames[i]}")
            }
        })
        sectionTitle(content, "حرکات لمسی پلیر")
        toggleRow(content, R.drawable.ic_brightness, "کشیدن عمودی چپ: روشنایی",
            { prefs.gestureBrightness }) {
            prefs.gestureBrightness = it
            AppLog.i("Settings", "حرکت روشنایی ${if (it) "روشن" else "خاموش"} شد")
        }
        toggleRow(content, R.drawable.ic_volume, "کشیدن عمودی راست: صدا",
            { prefs.gestureVolume }) {
            prefs.gestureVolume = it
            AppLog.i("Settings", "حرکت صدا ${if (it) "روشن" else "خاموش"} شد")
        }
        toggleRow(content, R.drawable.ic_forward10, "کشیدن افقی: جست‌وجو در ویدیو",
            { prefs.gestureSeek }) {
            prefs.gestureSeek = it
            AppLog.i("Settings", "حرکت جست‌وجو ${if (it) "روشن" else "خاموش"} شد")
        }
        toggleRow(content, R.drawable.ic_sun, "روشن‌ماندن صفحه هنگام پخش",
            { prefs.keepScreenOn }) {
            prefs.keepScreenOn = it
            AppLog.i("Settings", "روشن‌ماندن صفحه ${if (it) "روشن" else "خاموش"} شد")
        }
        note(content, "سرعت و نسبت تصویر انتخابی داخل پلیر هم ذخیره می‌شود و پخش بعدی با همان شروع می‌شود.")
    }

    // ---------- پخش (زیرنویس، صدا، تصویر) ----------

    private fun playbackPage(content: LinearLayout) {
        // ۱٫۸٫۶: «شخصی‌سازی محیط پلیر» با «پخش» ادغام شد (درخواست مرتضی)؛
        // کنترل‌ها/حرکات/پیش‌فرض‌ها همین‌جا و زیربخش‌های زیرنویس/صدا/تصویر
        // زیر عنوان جدا می‌آیند. همهٔ کلیدهای Prefs همان قبلی‌اند.
        sectionTitle(content, "شخصی‌سازی محیط پلیر")
        playerPage(content)
        // نرم‌سازی حرکت Optical Flow (۷ دی ۱۴۰۵): پیش‌فرض روشن/خاموش
        // این‌جا انتخاب می‌شود؛ داخل پلیر هم در تنظیم تصویر قابل تغییر است
        sectionTitle(content, "نرم‌سازی حرکت")
        toggleRow(content, R.drawable.ic_speed, "نرم‌سازی حرکت (Optical Flow) به‌صورت پیش‌فرض",
            { prefs.opticalFlowEnabled }) {
            prefs.opticalFlowEnabled = it
            AppLog.i("Settings", "پیش‌فرض نرم‌سازی حرکت ${if (it) "روشن" else "خاموش"} شد")
        }
        content.addView(InterpModeUi.picker(this, prefs.interpDoubleRate) {
            prefs.interpDoubleRate = it
            AppLog.i("Settings", "حالت فریم‌سازی: ${if (it) "دو برابر" else "۶۰ فریم"}")
        }.apply { setPadding(0, dp(4f), 0, 0) })
        note(content, "آزمایشی: با برآورد حرکت بین فریم‌ها فریم میانی واقعی می‌سازد. فقط تا 1080p و غیر HDR و باتری بیشتری مصرف می‌کند. " +
            "داخل پلیر هم در بخش تنظیم تصویر می‌توانی حین پخش روشن و خاموشش کنی و حالتش را عوض کنی.")
        sectionTitle(content, "زیرنویس، صدا و تصویر")
        for (section in SettingsNav.playbackSections) content.addView(categoryCard(section))
        note(content, "تأخیر زیرنویس و تأخیر صدا داخل خود پلیر هنگام پخش تنظیم می‌شود.")
    }

    // ---------- زیرنویس ----------

    private fun subtitlePage(content: LinearLayout) {
        val subSizes = listOf(14f, 16f, 18f, 20f, 24f, 28f)
        content.addView(row(R.drawable.ic_text_size, "اندازهٔ متن زیرنویس",
            "${prefs.subtitleSizeSp.toInt()}") {
            choicePage("اندازهٔ متن زیرنویس", R.drawable.ic_text_size,
                subSizes.map { "${it.toInt()}" },
                subSizes.indexOfFirst { kotlin.math.abs(it - prefs.subtitleSizeSp) < 0.1f }) { i ->
                prefs.subtitleSizeSp = subSizes[i]
                AppLog.i("Settings", "اندازهٔ زیرنویس پیش‌فرض: ${subSizes[i].toInt()}")
            }
        })
        content.addView(row(R.drawable.ic_subtitles, "رنگ زیرنویس",
            SubtitleColors.nameOf(prefs.subtitleColor)) {
            choicePage("رنگ زیرنویس", R.drawable.ic_subtitles,
                SubtitleColors.presets.map { it.first },
                SubtitleColors.presets.indexOfFirst { it.second == prefs.subtitleColor }) { i ->
                prefs.subtitleColor = SubtitleColors.presets[i].second
                AppLog.i("Settings", "رنگ زیرنویس پیش‌فرض: ${SubtitleColors.presets[i].first}")
            }
        })
        val posOptions = listOf(0.02f, 0.08f, 0.15f, 0.25f, 0.35f, 0.45f)
        val posNames = listOf("خیلی پایین", "پایین", "کمی بالاتر", "وسط پایین", "بالاتر", "نزدیک وسط")
        content.addView(row(R.drawable.ic_aspect, "موقعیت زیرنویس",
            posNames.getOrElse(posOptions.indexOfFirst {
                kotlin.math.abs(it - prefs.subtitleBottomFraction) < 0.01f }) { "" }) {
            choicePage("موقعیت زیرنویس", R.drawable.ic_aspect, posNames,
                posOptions.indexOfFirst {
                    kotlin.math.abs(it - prefs.subtitleBottomFraction) < 0.01f }) { i ->
                prefs.subtitleBottomFraction = posOptions[i]
                AppLog.i("Settings", "موقعیت زیرنویس: ${posNames[i]}")
            }
        })
        note(content, "موقعیت زیرنویس داخل پلیر هم با قدم‌های ریزتر قابل تنظیم است و همان‌جا ذخیره می‌شود؛ " +
            "تأخیر زیرنویس هم داخل خود پلیر هنگام پخش تنظیم می‌شود.")
    }

    // ---------- صدا ----------

    private fun audioPage(content: LinearLayout) {
        toggleRow(content, R.drawable.ic_volume, "کشیدن عمودی راست: صدا",
            { prefs.gestureVolume }) {
            prefs.gestureVolume = it
            AppLog.i("Settings", "حرکت صدا ${if (it) "روشن" else "خاموش"} شد")
        }
        note(content, "انتخاب ترک صوتی و تأخیر صدا داخل خود پلیر هنگام پخش انجام می‌شود.")
    }

    // ---------- تصویر و LUT ----------

    private fun picturePage(content: LinearLayout) {
        fun adjRow(iconRes: Int, title: String, value: Float) {
            content.addView(row(iconRes, title, "${value.toInt()}") {
                val options = listOf(-50f, -25f, 0f, 25f, 50f)
                choicePage(title, iconRes, options.map { "${it.toInt()}" },
                    options.indexOfFirst { kotlin.math.abs(it - value) < 0.1f }) { i ->
                    when (title) {
                        "روشنایی تصویر" -> prefs.brightnessAdj = options[i]
                        "کنتراست تصویر" -> prefs.contrastAdj = options[i]
                        else -> prefs.saturationAdj = options[i]
                    }
                    AppLog.i("Settings", "$title: ${options[i].toInt()}")
                }
            })
        }
        adjRow(R.drawable.ic_brightness, "روشنایی تصویر", prefs.brightnessAdj)
        adjRow(R.drawable.ic_picture, "کنتراست تصویر", prefs.contrastAdj)
        adjRow(R.drawable.ic_palette, "اشباع رنگ تصویر", prefs.saturationAdj)
        val lutLabel = when {
            prefs.lutSource.startsWith("preset:") ->
                LutPresets.byId(prefs.lutSource.removePrefix("preset:"))?.nameFa ?: prefs.lutName
            prefs.lutSource == "custom" -> prefs.lutName.ifEmpty { "فایل سفارشی" }
            else -> "بدون LUT"
        }
        content.addView(row(R.drawable.ic_movie, "LUT فعلی", lutLabel) {
            Toast.makeText(this,
                L10n.t("انتخاب LUT داخل پلیر و در بخش تنظیم تصویر انجام می‌شود."),
                Toast.LENGTH_LONG).show()
        })
        val intensityOptions = listOf(0.25f, 0.5f, 0.75f, 1f)
        content.addView(row(R.drawable.ic_tune, "شدت LUT",
            "${(prefs.lutIntensity * 100).toInt()}٪") {
            choicePage("شدت LUT", R.drawable.ic_tune,
                intensityOptions.map { "${(it * 100).toInt()}٪" },
                intensityOptions.indexOfFirst {
                    kotlin.math.abs(it - prefs.lutIntensity) < 0.01f }) { i ->
                prefs.lutIntensity = intensityOptions[i]
                AppLog.i("Settings", "شدت LUT: ${intensityOptions[i]}")
            }
        })
        content.addView(row(R.drawable.ic_close, "بازنشانی تنظیم تصویر", "") {
            prefs.brightnessAdj = 0f
            prefs.contrastAdj = 0f
            prefs.saturationAdj = 0f
            prefs.lutEnabled = false
            prefs.lutSource = "none"
            AppLog.i("Settings", "تنظیم تصویر بازنشانی شد")
            Toast.makeText(this, L10n.t("تنظیم تصویر بازنشانی شد"), Toast.LENGTH_SHORT).show()
            render()
        })
        note(content, "تنظیم دقیق روشنایی، کنتراست، اشباع و انتخاب از ۳۶ پریست LUT " +
            "داخل پلیر و در بخش تنظیم تصویر با پیش‌نمایش زنده انجام می‌شود.")
    }

    // ---------- استریم ----------

    private fun streamPage(content: LinearLayout) {
        val bufferOptions = listOf(5, 15, 30, 60)
        content.addView(row(R.drawable.ic_timer, "اندازهٔ بافر استریم",
            "${prefs.streamBufferSec} ثانیه") {
            choicePage("اندازهٔ بافر استریم", R.drawable.ic_timer,
                bufferOptions.map { "$it ثانیه" },
                bufferOptions.indexOf(prefs.streamBufferSec)) { i ->
                prefs.streamBufferSec = bufferOptions[i]
                AppLog.i("Settings", "بافر استریم: ${bufferOptions[i]} ثانیه")
            }
        })
        content.addView(row(R.drawable.ic_stream, "User-Agent سفارشی",
            if (prefs.streamUserAgent.isBlank()) "پیش‌فرض" else "تنظیم شده") {
            textInputPage("User-Agent سفارشی",
                "خالی بگذار تا پیش‌فرض پلیر استفاده شود",
                prefs.streamUserAgent, multiline = false) { text ->
                prefs.streamUserAgent = text.trim()
                AppLog.i("Settings",
                    "User-Agent استریم ${if (text.isBlank()) "پیش‌فرض" else "سفارشی"} شد")
                Toast.makeText(this, L10n.t("ذخیره شد"), Toast.LENGTH_SHORT).show()
            }
        })
        val headerCount = StreamHeaders.parse(prefs.streamHeaders).size
        content.addView(row(R.drawable.ic_tune, "هدرهای سفارشی",
            if (headerCount == 0) "ندارد" else "$headerCount هدر") {
            textInputPage("هدرهای سفارشی",
                "هر خط یک هدر، مثل:\nReferer: https://example.com/\nAuthorization: Bearer …",
                prefs.streamHeaders, multiline = true) { text ->
                prefs.streamHeaders = text
                val count = StreamHeaders.parse(text).size
                AppLog.i("Settings", "هدرهای استریم ذخیره شد: $count هدر معتبر")
                Toast.makeText(this, L10n.t("$count هدر معتبر ذخیره شد"),
                    Toast.LENGTH_SHORT).show()
            }
        })
        toggleRow(content, R.drawable.ic_movie, "ترجیح دیکدر نرم‌افزاری FFmpeg",
            { prefs.streamPreferSoftware }) {
            prefs.streamPreferSoftware = it
            AppLog.i("Settings", "ترجیح دیکدر نرم‌افزاری استریم ${if (it) "روشن" else "خاموش"} شد")
        }
        note(content, "دیکدر نرم‌افزاری وقتی به کار می‌آید که گوشی کدک جریان را سخت‌افزاری پخش نمی‌کند؛ " +
            "ممکن است باتری بیشتری مصرف کند.")
        // دانلود چندرشته‌ای فایل استریم (۱٫۱۳٫۰)
        sectionTitle(content, "دانلود")
        content.addView(row(R.drawable.ic_download, "تعداد اتصال دانلود",
            "${prefs.downloadConnections} اتصال") {
            choicePage("تعداد اتصال دانلود", R.drawable.ic_download,
                DownloadMath.CONNECTION_OPTIONS.map { "$it اتصال" },
                DownloadMath.CONNECTION_OPTIONS.indexOf(prefs.downloadConnections)) { i ->
                prefs.downloadConnections = DownloadMath.CONNECTION_OPTIONS[i]
                AppLog.i("Download", "تعداد اتصال دانلود: ${prefs.downloadConnections}")
            }
        })
        content.addView(row(R.drawable.ic_folder, "پوشهٔ دانلود",
            prefs.downloadFolderName.ifBlank { "Downloads/Vivlume" }) {
            try {
                startActivityForResult(
                    android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT_TREE)
                        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                            android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), 4712)
            } catch (e: Exception) {
                Toast.makeText(this, L10n.t("پوشه باز نشد"), Toast.LENGTH_SHORT).show()
            }
        })
        if (prefs.downloadFolderUri.isNotBlank()) {
            content.addView(row(R.drawable.ic_history, "بازگردانی پوشهٔ پیش‌فرض دانلود",
                "Downloads/Vivlume") {
                prefs.downloadFolderUri = ""; prefs.downloadFolderName = ""
                AppLog.i("Download", "پوشهٔ دانلود به پیش‌فرض برگشت")
                render()
            })
        }
        note(content, "دانلود فایل مستقیم استریم با چند اتصال هم‌زمان مثل IDM انجام می‌شود؛ اگر سرور دانلود چندبخشی را پشتیبانی نکند یا فایل کوچک باشد، خودکار تک‌رشته‌ای دانلود می‌شود. دانلود در پس‌زمینه با اعلان ادامه پیدا می‌کند و مکث/ادامه دارد.")
        content.addView(row(R.drawable.ic_history, "پاک‌کردن تاریخچهٔ استریم",
            "${prefs.streamHistory().size} آدرس") {
            prefs.clearStreamHistory()
            AppLog.i("Stream", "تاریخچهٔ استریم از تنظیمات پاک شد")
            Toast.makeText(this, L10n.t("تاریخچهٔ استریم پاک شد"), Toast.LENGTH_SHORT).show()
            render()
        })
    }

    // ---------- لاگ و عیب‌یابی ----------

    // ---------- موسیقی آزمایشی (۱٫۱۰٫۰) ----------

    private fun musicPage(content: LinearLayout) {
        sectionTitle(content, "موزیک‌پلیر آزمایشی")
        note(content, "این قابلیت آزمایشی (Experimental) است. با خاموش‌کردنش همهٔ نشانه‌های موسیقی از برنامه پاک می‌شود و برنامه به حالت قبل برمی‌گردد؛ پلی‌لیست‌ها و علاقه‌مندی‌ها نگه داشته می‌شوند تا اگر دوباره روشنش کردی سر جایشان باشند.")
        toggleRow(content, R.drawable.ic_music, "فعال‌کردن موزیک‌پلیر",
            { prefs.musicEnabled }) { checked ->
            prefs.musicEnabled = checked
            prefs.musicAsked = true
            AppLog.i("Music", if (checked) "موزیک‌پلیر آزمایشی از تنظیمات فعال شد"
                else "موزیک‌پلیر آزمایشی خاموش شد؛ داده‌ها نگه داشته شدند")
            if (!checked) MusicPlayer.stopAndClear()
            render()
        }
        if (prefs.musicEnabled) {
            content.addView(row(R.drawable.ic_playlist, "بازکردن کتابخانهٔ موسیقی") {
                startActivity(android.content.Intent(this, MusicActivity::class.java))
            })
        }
        sectionTitle(content, "داده‌های موسیقی")
        content.addView(row(R.drawable.ic_trash, "حذف داده‌های موسیقی") {
            Motion.showAlert(android.app.AlertDialog.Builder(this)
                .setTitle(L10n.t("حذف داده‌های موسیقی"))
                .setMessage(L10n.t("پلی‌لیست‌ها، علاقه‌مندی‌ها و سابقهٔ پخش موسیقی پاک می‌شوند. خود فایل‌های آهنگ روی گوشی دست نمی‌خورند. ادامه می‌دهی؟"))
                .setPositiveButton(L10n.t("حذف کن")) { _, _ ->
                    MusicPlayer.stopAndClear()
                    MusicStore(this).deleteAllData()
                    AppLog.i("Music", "داده‌های موسیقی به درخواست کاربر حذف شدند")
                    Toast.makeText(this, L10n.t("داده‌های موسیقی حذف شدند"),
                        Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton(L10n.t("انصراف"), null)
                )
        })
        note(content, "حذف داده‌ها فقط پلی‌لیست و علاقه‌مندی و سابقهٔ پخش را پاک می‌کند؛ فایل‌های آهنگ روی گوشی می‌مانند.")
    }

    // ---------- دستیار هوش مصنوعی (۱٫۱۴٫۰) ----------

    private fun aiPage(content: LinearLayout) {
        val provider = AiProvider.byId(prefs.aiProvider)
        sectionTitle(content, "ارائه‌دهنده")
        for (p in AiProvider.entries) {
            content.addView(row(R.drawable.ic_ai,
                if (p == AiProvider.CUSTOM) "سرویس سفارشی" else p.title,
                checked = provider == p) {
                if (prefs.aiProvider != p.id) {
                    prefs.aiProvider = p.id
                    AppLog.i("AI", "ارائه‌دهندهٔ دستیار عوض شد: ${p.id}")
                    render()
                }
            })
        }
        sectionTitle(content, "کلید و مدل")
        content.addView(row(R.drawable.ic_lock, "کلید API",
            if (AiClient.hasKey(prefs)) "ذخیره شده" else "وارد نشده") {
            textInputPage("کلید API", "کلید API را اینجا وارد کن", "",
                multiline = false, password = true) { text ->
                val key = text.trim()
                if (key.isEmpty()) {
                    Toast.makeText(this, L10n.t("کلید خالی است"), Toast.LENGTH_SHORT).show()
                } else {
                    prefs.aiKeyEnc = AiKeyStore.encrypt(key)
                    AppLog.i("AI", "کلید API دستیار ذخیره شد (رمزنگاری‌شده)")
                    Toast.makeText(this, L10n.t("کلید ذخیره شد"), Toast.LENGTH_SHORT).show()
                }
            }
        })
        if (AiClient.hasKey(prefs)) {
            content.addView(row(R.drawable.ic_trash, "حذف کلید API") {
                Motion.showAlert(android.app.AlertDialog.Builder(this)
                    .setTitle(L10n.t("حذف کلید API"))
                    .setMessage(L10n.t("کلید ذخیره‌شده از گوشی پاک می‌شود و دستیار تا ورود کلید تازه کار نمی‌کند. ادامه می‌دهی؟"))
                    .setPositiveButton(L10n.t("حذف کن")) { _, _ ->
                        prefs.aiKeyEnc = ""
                        AppLog.i("AI", "کلید API دستیار حذف شد")
                        Toast.makeText(this, L10n.t("کلید حذف شد"), Toast.LENGTH_SHORT).show()
                        render()
                    }
                    .setNegativeButton(L10n.t("انصراف"), null)
                    )
            })
        }
        content.addView(row(R.drawable.ic_tune, "مدل",
            prefs.aiModel.ifBlank { provider.defaultModel.ifBlank { "پیش‌فرض" } }) {
            aiModelPickerPage()
        })
        if (provider == AiProvider.CUSTOM) {
            content.addView(row(R.drawable.ic_stream, "آدرس پایهٔ سرویس",
                prefs.aiBaseUrl.ifBlank { "وارد نشده" }) {
                textInputPage("آدرس پایهٔ سرویس",
                    "مثل https://api.example.com/v1",
                    prefs.aiBaseUrl, multiline = false) { text ->
                    val value = text.trim()
                    if (!AiBaseUrl.isAllowed(value)) {
                        Toast.makeText(this, L10n.t(
                            "آدرس پایهٔ سرویس باید https باشد تا کلید API متن‌باز نرود؛ http فقط برای localhost و شبکهٔ محلی مجاز است."),
                            Toast.LENGTH_LONG).show()
                    } else {
                        prefs.aiBaseUrl = value
                        AppLog.i("AI", "آدرس پایهٔ سرویس سفارشی ذخیره شد")
                        Toast.makeText(this, L10n.t("ذخیره شد"), Toast.LENGTH_SHORT).show()
                    }
                }
            })
        }
        content.addView(row(R.drawable.ic_check, "تست اتصال",
            if (AiClient.hasKey(prefs)) "همین حالا" else "اول کلید را وارد کن") {
            if (!AiClient.hasKey(prefs)) {
                Toast.makeText(this, L10n.t("اول کلید API خودت را وارد کن"),
                    Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(this, L10n.t("در حال تست اتصال…"), Toast.LENGTH_SHORT).show()
                AiClient.chatAsync(prefs, listOf(
                    AiMessage("user", "Reply with exactly: OK"))) { result ->
                    Toast.makeText(this, when (result) {
                        is AiClient.Result.Ok -> L10n.t("اتصال دستیار برقرار است")
                        is AiClient.Result.Err -> AiClient.errorText(result.kind, result.detail)
                    }, Toast.LENGTH_LONG).show()
                }
            }
        })
        sectionTitle(content, "چت با دستیار")
        content.addView(row(R.drawable.ic_ai, "بازکردن چت دستیار") {
            startActivity(android.content.Intent(this, AiChatActivity::class.java))
        })
        note(content, "کلید فقط رمزنگاری‌شده روی همین گوشی می‌ماند و فقط به همان ارائه‌دهنده فرستاده می‌شود؛ هیچ کلیدی داخل برنامه نیست. هزینهٔ مصرف با کلید خودت است.")
        note(content, "کلید رایگان Gemini را از aistudio.google.com/apikey بگیر. در پلیر هم دکمهٔ AI در نوار بالا اطلاعات فیلم در حال پخش و باکس پرسش را می‌آورد.")
        content.addView(row(R.drawable.ic_ai, "گرفتن کلید رایگان Gemini",
            "aistudio.google.com/apikey") {
            try {
                startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("https://aistudio.google.com/apikey")))
            } catch (e: Exception) {
                Toast.makeText(this, L10n.t("مرورگر باز نشد"), Toast.LENGTH_SHORT).show()
            }
        })
        content.addView(row(R.drawable.ic_ai, "گرفتن کلید Meta (Muse)",
            "dev.meta.ai") {
            try {
                startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("https://dev.meta.ai")))
            } catch (e: Exception) {
                Toast.makeText(this, L10n.t("مرورگر باز نشد"), Toast.LENGTH_SHORT).show()
            }
        })
    }

    /** انتخاب مدل از فهرست زندهٔ ارائه‌دهنده (۱٫۱۴٫۱)؛ کش + جست‌وجو + ورود دستی */
    private fun aiModelPickerPage() {
        val provider = AiProvider.byId(prefs.aiProvider)
        stack.add("ai_models" to "انتخاب مدل")
        root.removeAllViews()
        root.addView(header("انتخاب مدل", isHome = false))
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(content)
        var models = prefs.aiModelsCache(provider.id)
        val status = label("", 13f, Palette.textDim).apply {
            setPadding(dp(10f), dp(6f), dp(10f), dp(10f))
        }
        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun rebuild(query: String) {
            listBox.removeAllViews()
            val current = prefs.aiModel.ifBlank { provider.defaultModel }
            val shown = models.filter { query.isBlank() || it.contains(query, true) }
            for (m in shown) {
                listBox.addView(row(R.drawable.ic_ai, m, checked = m == current) {
                    prefs.aiModel = m
                    AppLog.i("AI", "مدل دستیار انتخاب شد: $m")
                    Toast.makeText(this, L10n.t("ذخیره شد"), Toast.LENGTH_SHORT).show()
                    pop()
                })
            }
            if (shown.isEmpty()) listBox.addView(label(
                L10n.t(if (models.isEmpty()) "هنوز فهرست مدلی گرفته نشده؛ اول کلید را وارد و «به‌روزرسانی فهرست مدل‌ها» را بزن."
                       else "مدلی با این جست‌وجو پیدا نشد."),
                13.5f, Palette.textDim).apply { setPadding(dp(10f), dp(12f), dp(10f), dp(12f)) })
        }
        val search = EditText(this).apply {
            hint = L10n.t("جست‌وجوی مدل…")
            setHintTextColor(Palette.textFaint)
            setTextColor(Palette.text)
            textSize = 14f
            typeface = Fonts.regular(this@SettingsActivity)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = glassBg(this@SettingsActivity, 14f)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(c: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun onTextChanged(c: CharSequence?, a: Int, b: Int, d: Int) {
                    rebuild(c?.toString()?.trim() ?: "")
                }
                override fun afterTextChanged(e: android.text.Editable?) {}
            })
        }
        content.addView(search)
        val refresh = pillButton("به‌روزرسانی فهرست مدل‌ها", R.drawable.ic_history) {
            if (!AiClient.hasKey(prefs)) {
                Toast.makeText(this, L10n.t("اول کلید API خودت را وارد کن"),
                    Toast.LENGTH_LONG).show()
            } else {
                status.text = L10n.t("در حال گرفتن فهرست مدل‌ها…")
                AiClient.fetchModelsAsync(prefs) { result ->
                    when (result) {
                        is AiClient.ModelsResult.Ok -> {
                            models = result.models
                            prefs.setAiModelsCache(provider.id, models)
                            if (prefs.aiModel.isBlank() && provider.defaultModel in models)
                                prefs.aiModel = provider.defaultModel
                            status.text = L10n.t("فهرست مدل‌ها به‌روز شد")
                            rebuild(search.text.toString().trim())
                        }
                        is AiClient.ModelsResult.Err ->
                            status.text = AiClient.errorText(result.kind, result.detail)
                    }
                }
            }
        }
        refresh.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12f) }
        content.addView(refresh)
        content.addView(status)
        content.addView(listBox)
        content.addView(row(R.drawable.ic_tune, "ورود دستی نام مدل",
            prefs.aiModel.ifBlank { provider.defaultModel }) {
            textInputPage("ورود دستی نام مدل",
                "خالی بگذار تا مدل پیش‌فرض استفاده شود",
                prefs.aiModel, multiline = false) { text ->
                prefs.aiModel = text.trim()
                AppLog.i("AI", "مدل دستیار دستی ذخیره شد")
                Toast.makeText(this, L10n.t("ذخیره شد"), Toast.LENGTH_SHORT).show()
            }
        })
        rebuild("")
        if (models.isEmpty() && AiClient.hasKey(prefs)) refresh.performClick()
    }

    private fun logPage(content: LinearLayout) {
        content.addView(row(R.drawable.ic_history, "مشاهدهٔ لاگ",
            "${AppLog.count()} ورودی") {
            push("log_view", "لاگ برنامه")
        })
        content.addView(row(R.drawable.ic_send, "ارسال لاگ به سازنده",
            "فایل لاگ در تلگرام") {
            sendLogToDeveloper(this)
        })
        // حالت پیشرفته (0.0.25): گزینهٔ اطلاعات فنی را در پلیر ظاهر می‌کند
        sectionTitle(content, "حالت پیشرفته")
        toggleRow(content, R.drawable.ic_bug, "حالت پیشرفته",
            { prefs.advancedMode }) { checked ->
            prefs.advancedMode = checked
            AppLog.i("Settings", "حالت پیشرفته ${if (checked) "روشن" else "خاموش"} شد")
            render()
        }
        note(content, "با روشن‌کردن حالت پیشرفته، گزینهٔ «نمایش اطلاعات فنی» در منوی تنظیمات پخش پلیر ظاهر می‌شود و فریم‌ریت، بیت‌ریت، دیکدر و آمار فریم‌سازی روی ویدیو نمایش داده می‌شود. خاموش‌کردنش گزینه و پوشش را همان لحظه پنهان می‌کند.")
        // ارسال لاگ از رلهٔ پیش‌فرض کلودفلر (۱٫۱۳٫۱، پیش‌فرض خاموش)
        sectionTitle(content, "ارسال خودکار لاگ")
        toggleRow(content, R.drawable.ic_send, "ارسال خودکار لاگ",
            { prefs.logUploadEnabled }) { checked ->
            prefs.logUploadEnabled = checked
            AppLog.i("LogUpload", "ارسال خودکار لاگ ${if (checked) "روشن" else "خاموش"} شد")
            render()
        }
        content.addView(row(R.drawable.ic_send, "ارسال آنلاین لاگ", "همین حالا") {
            val send = {
                Toast.makeText(this, L10n.t("در حال ارسال لاگ…"),
                    Toast.LENGTH_SHORT).show()
                Thread {
                    val error = LogUpload.upload(applicationContext)
                    runOnUiThread {
                        Toast.makeText(this,
                            if (error == null) L10n.t("لاگ آنلاین ارسال شد")
                            else L10n.t("ارسال آنلاین لاگ ناموفق بود"),
                            Toast.LENGTH_LONG).show()
                    }
                }.apply { isDaemon = true }.start()
            }
            if (prefs.logUploadExplained) send() else {
                Motion.showAlert(android.app.AlertDialog.Builder(this)
                    .setTitle(L10n.t("ارسال آنلاین لاگ"))
                    .setMessage(L10n.t("فقط لاگ فنی برنامه (نسخه، دستگاه و رویدادهای داخلی) به سرور رلهٔ پیش‌فرض فرستاده می‌شود؛ فایل‌های تو فرستاده نمی‌شوند."))
                    .setPositiveButton(L10n.t("ارسال")) { _, _ ->
                        prefs.logUploadExplained = true
                        send()
                    }
                    .setNegativeButton(L10n.t("انصراف"), null)
                    )
            }
        })
        note(content, "با روشن‌کردن ارسال خودکار، بعد از کرش در اجرای بعدی فقط لاگ فنی برنامه به سرور رلهٔ پیش‌فرض (Cloudflare Worker) فرستاده می‌شود.")
        note(content, "اگه خطایی دیدی، با «ارسال لاگ به سازنده» لاگ کامل به‌صورت فایل به تلگرام می‌رود؛ " +
            "فقط چت سازنده رو انتخاب کن و ارسال رو بزن تا دقیق پیداش کنیم.")
    }

    private fun logViewPage(content: LinearLayout) {
        val logText = TextView(this).apply {
            text = AppLog.allText()
            setTextColor(Palette.textDim)
            textSize = 11.5f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            setLineSpacing(0f, 1.3f)
            background = glassBg(this@SettingsActivity, 16f)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        }
        content.addView(ScrollView(this).apply {
            addView(logText)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(380f))
        })
        val sendRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = L10n.dir
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16f), 0, 0)
        }
        sendRow.addView(pillButton("ارسال لاگ به سازنده", R.drawable.ic_send) {
            sendLogToDeveloper(this)
        })
        sendRow.addView(label(
            "فایل لاگ در تلگرام باز می‌شود؛ چت سازنده رو انتخاب کن و ارسال رو بزن.",
            12f, Palette.textFaint).apply {
            setPadding(dp(12f), 0, dp(4f), 0)
            setLineSpacing(0f, 1.35f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        content.addView(sendRow)
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = L10n.dir
            setPadding(0, dp(12f), 0, 0)
        }
        buttons.addView(pillButton("کپی همهٔ لاگ", R.drawable.ic_check, filled = false) {
            copyText(this, "لاگ Vivlume", AppLog.exportText(this))
        })
        val shareBtn = pillButton("اشتراک‌گذاری", R.drawable.ic_folder, filled = false) {
            shareText(this, "لاگ Vivlume", AppLog.exportText(this))
        }
        shareBtn.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(10f) }
        buttons.addView(shareBtn)
        buttons.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        buttons.addView(pillButton("پاک‌کردن", R.drawable.ic_close, filled = false) {
            AppLog.clear()
            AppLog.i("App", "لاگ پاک شد")
            logText.text = AppLog.allText()
            Toast.makeText(this, L10n.t("لاگ پاک شد"), Toast.LENGTH_SHORT).show()
        })
        content.addView(buttons)
    }

    // ---------- دربارهٔ برنامه ----------

    private fun aboutPage(content: LinearLayout) {
        // صفحهٔ درباره فقط نام، لوگو، نسخه و مجوزهای برنامه را نشان می‌دهد
        val info = try {
            packageManager.getPackageInfo(packageName, 0)
        } catch (e: Exception) { null }
        val versionName = info?.versionName ?: "0.0.1"
        val versionCode = if (Build.VERSION.SDK_INT >= 28)
            info?.longVersionCode ?: 0L else (info?.versionCode ?: 0).toLong()

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = glassBg(this@SettingsActivity, 24f)
            setPadding(dp(20f), dp(24f), dp(20f), dp(24f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14f) }
        }
        hero.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_logo)
            layoutParams = LinearLayout.LayoutParams(dp(84f), dp(84f))
            contentDescription = "Vivlume"
        })
        hero.addView(label("Vivlume", 22f, Palette.text, bold = true).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(0, dp(12f), 0, 0)
        })
        hero.addView(label(SettingsNav.versionLabel(versionName, versionCode),
            13.5f, Palette.mustardBright, bold = true).apply {
            setPadding(0, dp(4f), 0, 0)
        })
        content.addView(hero)

        content.addView(row(R.drawable.ic_info, "مخزن گیت‌هاب",
            "github.com/MajorMorteza/Vivlume") {
            try {
                startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("https://github.com/MajorMorteza/Vivlume")))
            } catch (e: Exception) {
                Toast.makeText(this, L10n.t("مرورگر باز نشد"), Toast.LENGTH_SHORT).show()
            }
        })

        sectionTitle(content, "مجوزها")
        content.addView(row(R.drawable.ic_check, "خود برنامه", "MIT") {})
        content.addView(row(R.drawable.ic_picture, "پریست‌های LUT ‏Clipabay", "CC0") {})
        content.addView(row(R.drawable.ic_movie, "AndroidX Media3 ‏(ExoPlayer)", "Apache 2.0") {})
        content.addView(row(R.drawable.ic_stream, "FFmpeg و NextLib Media3 Extensions", "LGPL") {})
    }
}
