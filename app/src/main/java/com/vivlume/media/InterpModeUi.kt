package com.vivlume.media

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import java.lang.ref.WeakReference

/**
 * انتخاب حالت فریم‌سازی (0.0.17، درخواست مرتضی): دو کارت روشن و
 * قابل‌فهم به‌جای یک سوییچ مبهم؛ «۶۰ فریم» (پیش‌فرض، نرخ نمایشگر) و
 * «فریم دو برابر» (۲۴→۴۸، ۳۰→۶۰، آرتیفکت کمتر). در پلیر و تنظیمات مشترک است.
 */
object InterpModeUi {
    const val TITLE_DISPLAY = "۶۰ فریم (پیش‌فرض)"
    const val SUB_DISPLAY = "هم‌نرخ نمایشگر؛ روان‌ترین حرکت، آرتیفکت بیشتر و مصرف GPU بالاتر"
    const val TITLE_DOUBLE = "فریم دو برابر"
    const val SUB_DOUBLE = "۲۴→۴۸ و ۳۰→۶۰؛ فقط فریم وسط ساخته می‌شود، آرتیفکت کمتر. روی نمایشگر ۶۰ هرتز ۴۸ فریم کمی نامنظم است"
    const val HEADER = "حالت فریم‌سازی"

    fun picker(ctx: Context, initialDouble: Boolean, horizontal: Boolean = false,
               compact: Boolean = false,
               onPick: (Boolean) -> Unit): LinearLayout =
        OptionCards.picker(ctx, HEADER, listOf(
            OptionCards.Option(TITLE_DISPLAY, SUB_DISPLAY),
            OptionCards.Option(TITLE_DOUBLE, SUB_DOUBLE)
        ), if (initialDouble) 1 else 0, horizontal, compact) { onPick(it == 1) }

    fun setEnabled(picker: LinearLayout, enabled: Boolean) {
        picker.alpha = if (enabled) 1f else 0.45f
        fun walk(v: android.view.View) {
            // دکمهٔ ⓘ حتی با بخش خاموش هم کار می‌کند تا توضیح خوانده شود
            if (v.tag != InfoBubble.TAG) v.isEnabled = enabled
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        for (i in 0 until picker.childCount) walk(picker.getChildAt(i))
    }


}


/**
 * حباب توضیح ⓘ (0.0.33، درخواست مرتضی): به‌جای متن توضیحی روی کارت‌ها
 * و یادداشت‌های طولانی شیت، علامت ⓘ کنار عنوان می‌نشیند و با کلیک،
 * حباب شیشه‌ای با متن کامل توضیح باز می‌شود؛ کلیک بیرون یا دوباره
 * روی ⓘ آن را می‌بندد. جای حباب داخل صفحه قفل می‌شود تا در افقی و
 * عمودی بریده نشود و انیمیشنش با سوییچ انیمیشن برنامه گیت شده است.
 */
object InfoBubble {
    private var popup: PopupWindow? = null
    private var anchorRef: WeakReference<View>? = null

    fun dismiss() {
        popup?.dismiss()
        popup = null
        anchorRef = null
    }

    fun toggle(ctx: Context, anchor: View, textFa: String) {
        if (popup?.isShowing == true && anchorRef?.get() === anchor) {
            dismiss(); return
        }
        dismiss()
        val dm = ctx.resources.displayMetrics
        val maxW = minOf(ctx.dp(320f), dm.widthPixels - ctx.dp(24f)).coerceAtLeast(ctx.dp(160f))
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            background = glassBg(ctx, 14f)
            setPadding(ctx.dp(14f), ctx.dp(11f), ctx.dp(14f), ctx.dp(11f))
            // هر پاراگراف جدا ترجمه می‌شود تا تطابق کامل L10n حفظ شود
            textFa.split("\n").filter { it.isNotBlank() }.forEachIndexed { i, para ->
                addView(ctx.label(para, 13f, Palette.text).apply {
                    setLineSpacing(0f, 1.35f)
                    if (i > 0) setPadding(0, ctx.dp(6f), 0, 0)
                })
            }
        }
        val pop = PopupWindow(content, ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = ctx.dp(8f).toFloat()
            animationStyle = if (Motion.enabled(ctx))
                R.style.VivlumeDialogAnimation else 0
            setOnDismissListener {
                if (popup === this) { popup = null; anchorRef = null }
            }
        }
        content.measure(
            View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val w = content.measuredWidth
        val h = content.measuredHeight
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        val margin = ctx.dp(12f)
        // افقی: کنار لنگر، قفل‌شده داخل صفحه؛ عمودی: زیر لنگر و اگر جا
        // نشد بالای آن، باز هم قفل‌شده داخل صفحه
        val x = (loc[0] + anchor.width / 2 - w / 2)
            .coerceIn(margin, (dm.widthPixels - w - margin).coerceAtLeast(margin))
        var y = loc[1] + anchor.height + ctx.dp(6f)
        if (y + h > dm.heightPixels - margin) y = loc[1] - h - ctx.dp(6f)
        y = y.coerceIn(margin, (dm.heightPixels - h - margin).coerceAtLeast(margin))
        popup = pop
        anchorRef = WeakReference(anchor)
        pop.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
    }

    const val TAG = "infoBubble"

    /** دکمهٔ ⓘ با هدف لمسی ۴۰dp و آیکون کوچک وسط آن */
    fun button(ctx: Context, textFa: () -> String): ImageView = ImageView(ctx).apply {
        setImageDrawable(ctx.icon(R.drawable.ic_info, Palette.tealGlow))
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = ctx.dp(11f)
        setPadding(pad, pad, pad, pad)
        layoutParams = LinearLayout.LayoutParams(ctx.dp(40f), ctx.dp(40f))
        isClickable = true; isFocusable = true
        tag = TAG
        contentDescription = L10n.t("توضیح")
        Motion.pressable(this, 0.9f)
        setOnClickListener { toggle(ctx, this, textFa()) }
    }
}

/** کارت‌های انتخاب یکی از چند حالت با توضیح (0.0.18، مشترک فریم‌سازی و تیزی) */
object OptionCards {
    data class Option(val title: String, val subtitle: String, val enabled: Boolean = true)

    fun picker(ctx: Context, header: String, options: List<Option>, initial: Int,
               horizontal: Boolean = false, compact: Boolean = false,
               onPick: (Int) -> Unit): LinearLayout {
        // شیت تنظیم تصویر (0.0.33): مقیاس کوچک‌تر PictureTabs تا کارت‌ها
        // به‌هم‌چسبیده نباشند؛ تنظیمات برنامه همان اندازهٔ قبلی را دارد
        val sc = if (compact) PictureTabs.scale(horizontal) else null
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        box.addView(ctx.label(header, sc?.headerSp ?: 13f, Palette.textDim).apply {
            setPadding(ctx.dp(4f), 0, ctx.dp(4f), if (horizontal) ctx.dp(4f) else ctx.dp(6f))
        })
        // افقی (0.0.31): کارت‌ها کنار هم تا شیت بدون اسکرول جا شود
        val cardsRow = if (horizontal) LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = L10n.dir
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        } else null
        val cards = mutableListOf<LinearLayout>()
        val titleViews = mutableListOf<TextView>()
        var selected = initial
        fun paint() {
            cards.forEachIndexed { idx, card ->
                val on = idx == selected
                val opt = options[idx]
                card.background = glassBg(ctx, WinUi.CARD_RADIUS).apply {
                    setStroke(ctx.dp(if (on) 2f else 1f),
                        if (on) Palette.tealGlow else (Palette.textDim and 0x40FFFFFF))
                }
                card.alpha = if (opt.enabled) 1f else 0.5f
                titleViews.getOrNull(idx)
                    ?.setTextColor(if (on) Palette.tealGlow else Palette.text)
            }
        }
        options.forEachIndexed { idx, opt ->
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.START
                layoutDirection = L10n.dir
                if (sc != null) setPadding(ctx.dp(sc.cardPadDp), ctx.dp(sc.cardPadDp - 2f),
                    ctx.dp(sc.cardPadDp), ctx.dp(sc.cardPadDp - 2f))
                else if (horizontal) setPadding(ctx.dp(10f), ctx.dp(6f), ctx.dp(10f), ctx.dp(6f))
                else setPadding(ctx.dp(14f), ctx.dp(10f), ctx.dp(14f), ctx.dp(10f))
                isClickable = opt.enabled; isFocusable = opt.enabled
                layoutParams = if (horizontal) LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f
                ).apply { if (idx > 0) marginStart = ctx.dp(sc?.cardGapDp ?: 8f) }
                else LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = ctx.dp(sc?.cardGapDp ?: 8f) }
                val titleView = ctx.label(opt.title,
                    sc?.cardTitleSp ?: if (horizontal) 14f else 14.5f,
                    Palette.text, bold = true).apply {
                    if (horizontal) { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
                }
                titleViews += titleView
                if (sc != null) {
                    // 0.0.33: توضیح روی کارت نیست؛ ⓘ کنار عنوان حباب
                    // توضیح کامل را باز می‌کند و کارت کوتاه و خلوت می‌ماند
                    addView(LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutDirection = L10n.dir
                        addView(titleView, LinearLayout.LayoutParams(0, -2, 1f))
                        if (opt.subtitle.isNotBlank())
                            addView(InfoBubble.button(ctx) { opt.subtitle })
                    })
                } else {
                    addView(titleView)
                    addView(ctx.label(opt.subtitle, 12f, Palette.textDim).apply {
                        setPadding(0, ctx.dp(2f), 0, 0); setLineSpacing(0f, 1.3f)
                        if (horizontal) { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
                    })
                }
                if (opt.enabled) setOnClickListener {
                    if (selected != idx) { selected = idx; paint(); onPick(idx) }
                }
            }
            cards += card
            if (cardsRow != null) cardsRow.addView(card) else box.addView(card)
        }
        if (cardsRow != null) box.addView(cardsRow)
        paint()
        return box
    }
}

/** متن‌های بخش «تیزی و بزرگ‌نمایی» (0.0.18) */
object SharpenUi {
    const val HEADER = "روش تیزی"
    const val T_CAS = "AMD CAS"
    const val S_CAS = "فقط شارپنینگ؛ سبک‌ترین، برای ویدیوی هم‌اندازهٔ صفحه یا کنار نرم‌سازی حرکت"
    const val T_FSR = "AMD FSR 1 (بدون هوش مصنوعی)"
    const val S_FSR = "بزرگ‌نمایی لبه‌آگاه تا اندازهٔ صفحه + شارپنینگ RCAS؛ برای 480p و 720p بهترین. با نرم‌سازی حرکت روشن، فقط شارپنینگ"
    const val T_AI = "بزرگ‌نمایی هوش مصنوعی"
    const val S_AI = "در دسترس نیست: FSR 4 فقط روی کارت‌های گرافیک دسکتاپ AMD است و نسخهٔ اندرویدی ندارد"

    fun options(): List<OptionCards.Option> = listOf(
        OptionCards.Option(T_CAS, S_CAS),
        OptionCards.Option(T_FSR, S_FSR),
        OptionCards.Option(T_AI, S_AI, enabled = false)
    )

    fun nameFa(mode: Int): String = when (mode) {
        SharpenMode.FSR1 -> "FSR 1"
        SharpenMode.AI -> "هوش مصنوعی"
        else -> "CAS"
    }
}
