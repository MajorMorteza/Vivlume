package com.vivlume.media

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout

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
               onPick: (Boolean) -> Unit): LinearLayout =
        OptionCards.picker(ctx, HEADER, listOf(
            OptionCards.Option(TITLE_DISPLAY, SUB_DISPLAY),
            OptionCards.Option(TITLE_DOUBLE, SUB_DOUBLE)
        ), if (initialDouble) 1 else 0, horizontal) { onPick(it == 1) }

    fun setEnabled(picker: LinearLayout, enabled: Boolean) {
        picker.alpha = if (enabled) 1f else 0.45f
        fun walk(v: android.view.View) {
            v.isEnabled = enabled
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        for (i in 0 until picker.childCount) walk(picker.getChildAt(i))
    }


}

/** کارت‌های انتخاب یکی از چند حالت با توضیح (0.0.18، مشترک فریم‌سازی و تیزی) */
object OptionCards {
    data class Option(val title: String, val subtitle: String, val enabled: Boolean = true)

    fun picker(ctx: Context, header: String, options: List<Option>, initial: Int,
               horizontal: Boolean = false,
               onPick: (Int) -> Unit): LinearLayout {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        box.addView(ctx.label(header, 13f, Palette.textDim).apply {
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
                (card.getChildAt(0) as? android.widget.TextView)
                    ?.setTextColor(if (on) Palette.tealGlow else Palette.text)
            }
        }
        options.forEachIndexed { idx, opt ->
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.START
                layoutDirection = L10n.dir
                if (horizontal) setPadding(ctx.dp(10f), ctx.dp(6f), ctx.dp(10f), ctx.dp(6f))
                else setPadding(ctx.dp(14f), ctx.dp(10f), ctx.dp(14f), ctx.dp(10f))
                isClickable = opt.enabled; isFocusable = opt.enabled
                layoutParams = if (horizontal) LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f
                ).apply { if (idx > 0) marginStart = ctx.dp(8f) }
                else LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = ctx.dp(8f) }
                addView(ctx.label(opt.title, if (horizontal) 14f else 14.5f, Palette.text, bold = true).apply {
                    if (horizontal) { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
                })
                addView(ctx.label(opt.subtitle, 12f, Palette.textDim).apply {
                    setPadding(0, ctx.dp(2f), 0, 0); setLineSpacing(0f, 1.3f)
                    if (horizontal) { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
                })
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
