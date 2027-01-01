package com.vivlume.media

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

/**
 * شیت‌های پایینی شیشه‌ای پلیر و ردیف‌هایشان (نسخهٔ ۱٫۸٫۹ از
 * PlayerActivity جدا شدند تا فایل فعالیت پلیر کوچک‌تر و نگهداری‌اش
 * آسان‌تر شود؛ رفتار و ظاهر دقیقاً همان قبلی است).
 */
// ---------- شیت‌های پایینی شیشه‌ای ----------
/**
 * منوی پایینی با افکت شیشه‌ای (پنل نیمه‌شفاف + مات‌کردن ویدیوی پشت آن
 * در اندروید ۱۲ به بالا). اگر [onBack] داده شود دکمهٔ بازگشت به منوی
 * قبلی نشان داده می‌شود و دکمهٔ بازگشت سیستم هم همان کار را می‌کند.
 */
fun Context.playerBottomSheet(title: String, content: LinearLayout,
                        onBack: (() -> Unit)? = null,
                        onShow: (() -> Unit)? = null,
                        onDismiss: (() -> Unit)? = null,
                        anchor: View? = null,
                        headerExtra: View? = null,
                        fixedFooter: View? = null,
                        contentMaxFraction: Float = 0.72f,
                        compact: Boolean = false,
                        fitToScreen: Boolean = false,
                        staggerContent: Boolean = true): Dialog {
    val dialog = Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar)
    val container = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = L10n.dir
        background = glassPanelBg(this@playerBottomSheet, WinUi.SHEET_RADIUS)
        if (compact) setPadding(dp(16f), dp(4f), dp(16f), dp(8f))
        else setPadding(dp(20f), dp(10f), dp(20f), dp(26f))
        // محتوای شیت زیر دکمه‌های ناوبری سیستم نرود (۱٫۹٫۱)؛ در شیت
        // فشردهٔ افقی فقط inset واقعی پایین حساب می‌شود چون نوار
        // ناوبری کنار صفحه است (0.0.32)
        applyNavBarBottomPadding(if (compact) dp(8f) else dp(26f),
            useResourceFallback = !compact)
    }
    val dragHandle = View(this).apply {
        background = roundedBg(withAlpha(Palette.text, 0x59), 999f, this@playerBottomSheet)
        layoutParams = LinearLayout.LayoutParams(dp(44f), dp(5f)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = if (compact) dp(4f) else dp(10f)
        }
    }
    container.addView(dragHandle)
    // سربرگ: بازگشت (در زیرمنوها) + عنوان + بستن
    val header = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = L10n.dir
        setPadding(0, 0, 0, if (compact) dp(2f) else dp(8f))
    }
    if (onBack != null) {
        header.addView(iconButton(R.drawable.ic_arrow_back, 40f, 23f, Palette.text,
            bg = ripple(this, glassBg(this, WinUi.CARD_RADIUS), WinUi.CARD_RADIUS)) {
            dialog.dismiss(); onBack()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f)).apply { marginEnd = dp(8f) }
        })
    }
    // افقی فشرده (0.0.31): نوار تب کنار عنوان می‌نشیند تا یک ردیف
    // ارتفاع ذخیره شود و محتوا بدون اسکرول جا شود؛ عمودی زیر سربرگ است
    val extraInHeader = compact && headerExtra != null
    // افقی (0.0.32): عنوان شیت کنار تب اول تکراری و گیج‌کننده بود
    // («Picture & LUT» کنار «Color & LUT»)؛ فقط تب‌ها و بستن می‌مانند
    if (!extraInHeader) {
        header.addView(label(title, if (compact) 16f else 18f, Palette.text, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
    }
    if (extraInHeader) header.addView(headerExtra)
    header.addView(iconButton(R.drawable.ic_close, 40f, 21f, Palette.textDim,
        bg = ripple(this, glassBg(this, WinUi.CARD_RADIUS), WinUi.CARD_RADIUS)) {
        dialog.dismiss()
    }.apply {
        layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f)).apply {
            if (extraInHeader) marginStart = dp(8f)
        }
    })
    container.addView(header)
    // نوار تب (0.0.31): بالای ناحیهٔ اسکرول ثابت می‌ماند
    if (headerExtra != null && !extraInHeader) container.addView(headerExtra)
    // سقف ارتفاع محتوای شیت پیش‌فرض ۷۲٪ صفحه است تا مثل صف پخش
    // تمام‌صفحه نشود و انیمیشن لغزش از پایین معنادار بماند (۱٫۱۰٫۷)؛
    // شیت تب‌دار سهم خودش را می‌دهد چون تب و دکمه‌های ثابت بیرون‌اند
    val maxSheetH = (resources.displayMetrics.heightPixels * contentMaxFraction).toInt()
    val scroll = object : ScrollView(this) {
        override fun onMeasure(w: Int, h: Int) {
            val cap = if (fitToScreen) {
                // افقی (0.0.32): سقف اسکرول از ارتفاع واقعی صفحه منهای
                // ارتفاع اندازه‌گیری‌شدهٔ دستگیره/سربرگ/فوتر/پدینگ‌ها
                // حساب می‌شود تا مجموع شیت داخل صفحه جا شود و فوتر
                // (وضعیت + اعمال + بازنشانی) هرگز بریده نشود؛ با فونت
                // بزرگ سربرگ/فوتر بلندتر و ناحیهٔ اسکرول کوتاه‌تر می‌شود
                val widthPx = MeasureSpec.getSize(w).takeIf { it > 0 }
                    ?: resources.displayMetrics.widthPixels
                val innerW = (widthPx - container.paddingLeft - container.paddingRight)
                    .coerceAtLeast(0)
                val exactW = MeasureSpec.makeMeasureSpec(innerW, MeasureSpec.EXACTLY)
                val freeH = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                dragHandle.measure(exactW, freeH)
                header.measure(exactW, freeH)
                var chrome = container.paddingTop + container.paddingBottom +
                    dragHandle.measuredHeight +
                    ((dragHandle.layoutParams as? ViewGroup.MarginLayoutParams)
                        ?.bottomMargin ?: 0) +
                    header.measuredHeight
                if (headerExtra != null && !extraInHeader) {
                    headerExtra.measure(exactW, freeH)
                    chrome += headerExtra.measuredHeight +
                        ((headerExtra.layoutParams as? ViewGroup.MarginLayoutParams)
                            ?.bottomMargin ?: 0)
                }
                if (fixedFooter != null) {
                    fixedFooter.measure(exactW, freeH)
                    chrome += fixedFooter.measuredHeight +
                        ((fixedFooter.layoutParams as? ViewGroup.MarginLayoutParams)
                            ?.topMargin ?: 0)
                }
                PictureTabs.sheetScrollMaxPx(
                    resources.displayMetrics.heightPixels, chrome,
                    topGapPx = dp(10f), minPx = dp(72f))
            } else maxSheetH
            super.onMeasure(w, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
        }
    }.apply {
        // نشانهٔ اسکرول (0.0.26): اسکرول‌بار و لبهٔ محو عمودی تا معلوم
        // باشد زیر سقف ۷۲٪ شیت ردیف دیگری هم هست.
        isVerticalScrollBarEnabled = true
        isVerticalFadingEdgeEnabled = true
        setFadingEdgeLength(dp(24f))
    }
    scroll.addView(content)
    container.addView(scroll, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
    // دکمه‌های ثابت پایین شیت (0.0.31): با اسکرول و تعویض تب نمی‌روند
    if (fixedFooter != null) container.addView(fixedFooter)
    dialog.setContentView(container)
    dialog.window?.apply {
        setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        setGravity(Gravity.BOTTOM)
        setDimAmount(0.28f)
        // انیمیشن یکدست لغزش از پایین + محو (۱٫۱۰٫۷؛ قبلاً انیمیشن پیش‌فرض دیالوگ بود)
        attributes = attributes.apply {
            windowAnimations = if (Motion.enabled(this@playerBottomSheet))
                R.style.VivlumeSheetAnimation else 0
        }
        // افکت شیشه‌ای واقعی: مات‌کردن محتوای پشت پنل (اندروید ۱۲+)
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            attributes = attributes.apply { blurBehindRadius = dp(UiStyles.blurRadiusDp()) }
        }
    }
    if (onBack != null) {
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                dialog.dismiss(); onBack(); true
            } else false
        }
    }
    if (onDismiss != null) dialog.setOnDismissListener { onDismiss() }
    dialog.show()
    // ردیف‌های منو پلکانی می‌آیند (۱٫۱۰٫۱۰)؛ شیت تب‌دار خودش انیمیشن دارد
    if (staggerContent) Motion.staggerIn(content)
    // سوایپ به پایین از دستگیره/سربرگ شیت را می‌بندد (۱٫۱۰٫۱۰)؛
    // اسکرول محتوا دست نمی‌خورد چون کشیدن فقط از بالای شیت شروع می‌شود
    run {
        var downY = 0f
        var dragging = false
        val dragListener = View.OnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.rawY; dragging = true
                    container.animate().cancel(); true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragging) {
                        val dy = (event.rawY - downY).coerceAtLeast(0f)
                        container.translationY = dy
                        container.alpha = 1f - (dy / (container.height.coerceAtLeast(1) * 1.6f))
                            .coerceIn(0f, 0.45f)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    if (SwipeMath.sheetDismiss(container.translationY,
                            container.height, dp(110f).toFloat())) {
                        dialog.dismiss()
                    } else if (Motion.enabled(this@playerBottomSheet)) {
                        container.animate().translationY(0f).alpha(1f).setDuration(190)
                            .setInterpolator(android.view.animation.DecelerateInterpolator(1.8f))
                            .start()
                    } else {
                        container.translationY = 0f; container.alpha = 1f
                    }
                    true
                }
                else -> false
            }
        }
        dragHandle.setOnTouchListener(dragListener)
        header.setOnTouchListener(dragListener)
    }
    // منو از سمت دکمهٔ سه‌نقطه باز می‌شود: مقیاس از گوشهٔ نزدیک لنگر (۱٫۱۰٫۸)
    if (anchor != null && Motion.enabled(this)) {
        container.post {
            val loc = IntArray(2); anchor.getLocationOnScreen(loc)
            container.pivotX = (loc[0] + anchor.width / 2f).coerceIn(0f, container.width.toFloat())
            container.pivotY = 0f
            container.alpha = 0.6f; container.scaleX = 0.97f; container.scaleY = 0.97f
            container.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
    }
    onShow?.invoke()
    return dialog
}

fun Context.playerSheetRow(iconRes: Int, title: String, value: String = "",
                     checked: Boolean = false, onClick: () -> Unit): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = L10n.dir
        background = ripple(this@playerSheetRow, roundedBg(
            if (checked) withAlpha(Palette.tealBright, 0x2E) else Color.TRANSPARENT,
            WinUi.CARD_RADIUS, this@playerSheetRow), WinUi.CARD_RADIUS)
        setPadding(dp(10f), dp(13f), dp(10f), dp(13f))
        isClickable = true; isFocusable = true
        addView(ImageView(this@playerSheetRow).apply {
            setImageDrawable(icon(iconRes, if (checked) Palette.mustardBright else Palette.tealGlow))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            layoutParams = LinearLayout.LayoutParams(dp(25f), dp(25f)).apply { marginEnd = dp(14f) }
        })
        addView(label(title, 15.5f, Palette.text, bold = checked).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        if (value.isNotEmpty()) addView(label(value, 13.5f, Palette.textDim).apply {
            setPadding(dp(8f), 0, dp(4f), 0)
        })
        if (checked) addView(ImageView(this@playerSheetRow).apply {
            setImageDrawable(icon(R.drawable.ic_check, Palette.mustardBright))
            layoutParams = LinearLayout.LayoutParams(dp(22f), dp(22f))
        })
        Motion.pressable(this, 0.97f)
        setOnClickListener { onClick() }
    }

fun Context.playerChoiceSheet(title: String, iconRes: Int, items: List<String>, checked: Int,
                        back: (() -> Unit)? = null,
                        onShow: (() -> Unit)? = null,
                        onDismiss: (() -> Unit)? = null,
                        onPick: (Int) -> Unit) {
    val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    lateinit var dialog: Dialog
    items.forEachIndexed { i, item ->
        content.addView(playerSheetRow(iconRes, item, checked = i == checked) {
            onPick(i); dialog.dismiss()
        })
    }
    dialog = playerBottomSheet(title, content, back, onShow, onDismiss)
}

/** ردیف تنظیم مقدار عددی با دکمه‌های کم/زیاد و بازنشانی (تأخیر صدا/زیرنویس و…) */
fun Context.playerStepperRow(
    content: LinearLayout, iconRes: Int, title: String,
    valueText: () -> String, onStep: (Int) -> Unit, onReset: () -> Unit
) {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = L10n.dir
        setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
    }
    row.addView(ImageView(this).apply {
        setImageDrawable(icon(iconRes, Palette.tealGlow))
        layoutParams = LinearLayout.LayoutParams(dp(25f), dp(25f)).apply { marginEnd = dp(14f) }
    })
    row.addView(label(title, 15.5f, Palette.text).apply {
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
    })
    val valueLabel = label(valueText(), 14.5f, Palette.mustardBright, bold = true).apply {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        gravity = Gravity.CENTER
        minWidth = dp(84f)
        background = glassBg(this@playerStepperRow, 12f)
        setPadding(dp(10f), dp(7f), dp(10f), dp(7f))
        isClickable = true
        setOnClickListener { onReset(); text = valueText() }
    }
    fun stepBtn(text: String, dir: Int): TextView = label(text, 19f, Palette.text, bold = true).apply {
        gravity = Gravity.CENTER
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        background = ripple(this@playerStepperRow, glassBg(this@playerStepperRow, 999f), 999f)
        layoutParams = LinearLayout.LayoutParams(dp(42f), dp(42f))
        isClickable = true; isFocusable = true
        Motion.pressable(this, 0.9f)
        setOnClickListener { onStep(dir); valueLabel.text = valueText() }
    }
    // در چیدمان راست‌چین: اول «+» بعد مقدار بعد «−»
    row.addView(stepBtn("+", 1))
    row.addView(valueLabel.apply {
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
            marginStart = dp(8f); marginEnd = dp(8f)
        }
    })
    row.addView(stepBtn("−", -1))
    content.addView(row)
    content.addView(label("برای بازنشانی روی مقدار بزن", 11.5f, Palette.textFaint).apply {
        setPadding(dp(10f), 0, 0, dp(6f))
    })
}

fun Context.playerStyledSeekBar(maxValue: Int, progressValue: Int, onChange: (Int, Boolean) -> Unit): SeekBar =
    SeekBar(this).apply {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        max = maxValue; progress = progressValue
        // اسلایدر WinUI: مسیر باریک تأکیدی و دستگیرهٔ دایره‌ای سفید
        progressTintList = android.content.res.ColorStateList.valueOf(Palette.tealGlow)
        progressBackgroundTintList = android.content.res.ColorStateList.valueOf(withAlpha(Palette.text, 0x33))
        thumb = winUiSliderThumb(this@playerStyledSeekBar, Palette.tealGlow, 18f)
        splitTrack = false
        // مسیر باریک اسلایدر WinUI (۴dp) با دستگیرهٔ دایره‌ای
        minHeight = dp(4f); maxHeight = dp(4f)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) = onChange(p, false)
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) = onChange(s.progress, true)
        })
    }
