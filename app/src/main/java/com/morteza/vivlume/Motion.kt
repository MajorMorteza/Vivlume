package com.morteza.vivlume

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.Interpolator
import android.view.animation.OvershootInterpolator

/**
 * حرکت Fluent یکدست (۱٫۱۰٫۸، بازخورد مرتضی): تغییر حالت آیکون‌ها،
 * تعویض آهنگ، منوها و ناوبری با گذار نرم ۱۵۰ تا ۳۰۰ میلی‌ثانیه.
 * با سوییچ «انیمیشن‌های رابط کاربری» در تنظیمات خاموش می‌شود و
 * مقیاس مدت انیمیشن سیستم (۰) هم خودبه‌خود آن را بی‌اثر می‌کند.
 * انیمیشن هرگز لمس را قفل نمی‌کند و حالت نهایی همیشه درست است.
 */
/**
 * هندسهٔ کپسول ناوبری (۱٫۱۰٫۹): بخش‌ها هم‌عرض‌اند؛ کپسول همیشه داخل
 * قاب نوار می‌ماند (چپ و عرض محدود به حاشیهٔ داخلی) و در RTL ترتیب
 * بخش‌ها از راست شروع می‌شود. ارتفاع کپسول ثابت است و هرگز از
 * match_parent نمی‌آید — همان چیزی که در صفحهٔ موسیقی کپسول را به
 * نوار عمودی تمام‌صفحه کش می‌داد.
 */
object NavCapsuleGeometry {
    /** (left, width) پیکسلی بخش [index] از [count] بخش هم‌عرض */
    fun segment(containerWidth: Int, inset: Int, count: Int, index: Int, rtl: Boolean): Pair<Int, Int> {
        if (containerWidth <= 0 || count <= 0) return inset to 0
        val inner = (containerWidth - inset * 2).coerceAtLeast(0)
        val seg = inner / count
        val fromLeft = if (rtl) count - 1 - index.coerceIn(0, count - 1)
            else index.coerceIn(0, count - 1)
        val left = inset + fromLeft * seg
        // بخش آخرِ سمت راست باقیماندهٔ تقسیم را می‌گیرد تا لبه‌ها بچسبند
        val width = if (fromLeft == count - 1) inner - fromLeft * seg else seg
        return left to width.coerceAtLeast(0)
    }

    /** محدودکردن هر (left,width) دلخواه به داخل قاب */
    fun clamp(containerWidth: Int, inset: Int, left: Int, width: Int): Pair<Int, Int> {
        val maxLeft = (containerWidth - inset).coerceAtLeast(inset)
        val l = left.coerceIn(inset, maxLeft)
        val w = width.coerceIn(0, (containerWidth - inset - l).coerceAtLeast(0))
        return l to w
    }
}

/** فنر میرای Open UI: جهش کوچک و نشست نرم؛ خروجی در [0,1] محدود */
object SpringMath {
    fun settle(t: Float, damping: Float = 0.72f): Float {
        val x=t.coerceIn(0f,1f); if(x>=1f) return 1f
        val w=kotlin.math.sqrt(1f-damping*damping)
        val v=1f-kotlin.math.exp(-damping*7f*x)*kotlin.math.cos(w*7f*x)
        return v.coerceIn(0f,1.04f)
    }
    fun staggerDelay(index:Int, stepMs:Long=34L, capMs:Long=238L):Long=(index.coerceAtLeast(0)*stepMs).coerceAtMost(capMs)
}
object Motion {
    val spring = Interpolator { SpringMath.settle(it) }
    val springSoft = Interpolator { SpringMath.settle(it,0.86f) }
    /** مقیاس نشست کاور: پخش شناور، مکث جمع (Apple Music 0098) */
    fun coverSettle(v:View, playing:Boolean){
        v.animate().cancel(); val target=if(playing)1f else 0.94f
        if(!enabled(v.context)){v.scaleX=target;v.scaleY=target;return}
        v.animate().scaleX(target).scaleY(target).setDuration(320).setInterpolator(spring).start()
    }
    fun enabled(ctx: Context): Boolean = Prefs(ctx).animationsEnabled

    /** پاپ کوتاه آیکون هنگام تغییر حالت (قلب، شافل، تکرار، پخش/مکث) */
    fun pop(v: View, peak: Float = 1.22f) {
        v.animate().cancel()
        if (!enabled(v.context)) { v.scaleX = 1f; v.scaleY = 1f; return }
        v.scaleX = 0.78f; v.scaleY = 0.78f
        v.animate().scaleX(peak).scaleY(peak).setDuration(110)
            .setInterpolator(spring)
            .withEndAction {
                v.animate().scaleX(1f).scaleY(1f).setDuration(130)
                    .setInterpolator(DecelerateInterpolator()).start()
            }.start()
    }

    /** ورود با محو + لغزش از جهت داده‌شده (dp) */
    fun fadeSlideIn(v: View, fromXDp: Float = 0f, fromYDp: Float = 14f, dur: Long = 240,
                    fromScale: Float = 0.985f) {
        v.animate().cancel()
        if (!enabled(v.context)) {
            v.alpha = 1f; v.translationX = 0f; v.translationY = 0f; v.scaleX=1f; v.scaleY=1f; return
        }
        v.alpha = 0f; v.scaleX=fromScale; v.scaleY=fromScale
        v.translationX = v.context.dp(fromXDp).toFloat()
        v.translationY = v.context.dp(fromYDp).toFloat()
        v.animate().alpha(1f).translationX(0f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(dur).setInterpolator(springSoft).start()
    }

    /** چرخش نیم‌دور آیکون هنگام جابه‌جایی گرید/لیست */
    fun flip(v: View) {
        v.animate().cancel()
        if (!enabled(v.context)) { v.rotationY = 0f; return }
        v.rotationY = -90f; v.alpha = 0.4f
        v.animate().rotationY(0f).alpha(1f).setDuration(220)
            .setInterpolator(spring).start()
    }

    /** انیمیشن پنجرهٔ شیت/دیالوگ؛ خاموش = فوری */
    fun applySheetAnimations(dialog: Dialog) {
        dialog.window?.attributes = dialog.window?.attributes?.apply {
            windowAnimations = if (enabled(dialog.context))
                R.style.VivlumeSheetAnimation else 0
        }
    }

    fun applyDialogAnimations(dialog: Dialog) {
        dialog.window?.attributes = dialog.window?.attributes?.apply {
            windowAnimations = if (enabled(dialog.context))
                R.style.VivlumeDialogAnimation else 0
        }
    }

    /**
     * نمایش AlertDialog زیر سوییچ انیمیشن‌ها (۱٫۱۶٫۲): قبلاً انیمیشن
     * پیش‌فرض سیستم از گیت رد می‌شد. روشن = پاپ فنری، خاموش = فوری.
     */
    fun showAlert(builder: android.app.AlertDialog.Builder): android.app.AlertDialog {
        val dialog = builder.create()
        applyDialogAnimations(dialog)
        dialog.show()
        return dialog
    }

    /** گذار بین صفحه‌ها (باز/بسته‌شدن فعالیت‌ها) */
    fun applyActivityAnimations(activity: Activity) {
        activity.window?.attributes = activity.window?.attributes?.apply {
            windowAnimations = if (enabled(activity))
                R.style.VivlumeActivityAnimation else 0
        }
    }
    /**
     * بازخورد فشردن دکمه/کارت (۱٫۱۰٫۱۰): هنگام لمس کمی کوچک و با رهاکردن
     * برمی‌گردد؛ کلیک و ریپل سر جایشان‌اند چون رویداد مصرف نمی‌شود.
     * علامت مقیاس افقی حفظ می‌شود (دکمهٔ بازگشت وارونه در انگلیسی).
     */
    fun pressable(v: View, pressedScale: Float = 0.93f) {
        v.setOnTouchListener { view, event ->
            if (!enabled(view.context)) {
                if (event.actionMasked == MotionEvent.ACTION_UP ||
                    event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    val sign = if (view.scaleX < 0) -1f else 1f
                    view.scaleX = sign; view.scaleY = 1f
                }
                return@setOnTouchListener false
            }
            val sign = if (view.scaleX < 0) -1f else 1f
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().cancel().also {
                    view.animate().scaleX(sign * pressedScale).scaleY(pressedScale)
                        .setDuration(90).setInterpolator(DecelerateInterpolator()).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(sign).scaleY(1f).setDuration(160)
                        .setInterpolator(spring).start()
            }
            false
        }
    }

    /** ورود پلکانی ردیف‌های منو/شیت: هر ردیف با تأخیر کوتاه می‌آید */
    fun staggerIn(container: ViewGroup, fromYDp: Float = 12f) {
        if (!enabled(container.context)) return
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            child.alpha = 0f
            child.translationY = container.context.dp(fromYDp).toFloat()
            child.animate().alpha(1f).translationY(0f)
                .setStartDelay(SpringMath.staggerDelay(i))
                .setDuration(260).setInterpolator(spring).start()
        }
    }

    /**
     * باز/بسته‌شدن نوار جستجو (۱٫۱۶٫۲): ارتفاع و شفافیت با فنر؛
     * خاموش = فوری. [onOpened] برای فوکوس و صفحه‌کلید، [onClosed]
     * برای پاک‌کردن متن و برگشت چیدمان.
     */
    fun expandCollapse(v: View, open: Boolean,
                       onOpened: () -> Unit = {}, onClosed: () -> Unit = {}) {
        v.animate().cancel()
        val lp = v.layoutParams
        if (!enabled(v.context)) {
            lp.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
            v.layoutParams = lp
            v.alpha = 1f; v.translationY = 0f
            v.visibility = if (open) View.VISIBLE else View.GONE
            if (open) onOpened() else onClosed()
            return
        }
        if (open) {
            v.visibility = View.VISIBLE
            v.measure(
                View.MeasureSpec.makeMeasureSpec(
                    (v.parent as? View)?.width?.takeIf { it > 0 }
                        ?: v.resources.displayMetrics.widthPixels,
                    View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            val target = v.measuredHeight.coerceAtLeast(1)
            lp.height = 0; v.layoutParams = lp
            v.alpha = 0f; v.translationY = -v.context.dp(10f).toFloat()
            ValueAnimator.ofInt(0, target).apply {
                duration = 340; interpolator = springSoft
                addUpdateListener {
                    lp.height = it.animatedValue as Int; v.layoutParams = lp
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: android.animation.Animator) {
                        lp.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                        v.layoutParams = lp; onOpened()
                    }
                })
                start()
            }
            v.animate().alpha(1f).translationY(0f).setDuration(300)
                .setInterpolator(springSoft).start()
            onOpened()
        } else {
            val from = v.height.coerceAtLeast(1)
            ValueAnimator.ofInt(from, 0).apply {
                duration = 260
                interpolator = android.view.animation.AccelerateInterpolator()
                addUpdateListener {
                    lp.height = it.animatedValue as Int; v.layoutParams = lp
                }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: android.animation.Animator) {
                        v.visibility = View.GONE
                        lp.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                        v.layoutParams = lp
                        v.alpha = 1f; v.translationY = 0f
                        onClosed()
                    }
                })
                start()
            }
            v.animate().alpha(0f).translationY(-v.context.dp(8f).toFloat())
                .setDuration(220).start()
        }
    }

    /** محو و لغزش خروجی؛ بعد از پایان [onEnd] اجرا می‌شود */
    fun fadeSlideOut(v: View, toYDp: Float = 16f, dur: Long = 180, onEnd: () -> Unit) {
        v.animate().cancel()
        if (!enabled(v.context)) { onEnd(); return }
        v.animate().alpha(0f).translationY(v.context.dp(toYDp).toFloat())
            .setDuration(dur)
            .setInterpolator(android.view.animation.AccelerateInterpolator())
            .withEndAction {
                v.alpha = 1f; v.translationY = 0f; onEnd()
            }.start()
    }
}

/** ریاضی سوایپ افقی (۱٫۱۰٫۱۰): جهت جابه‌جایی زبانه/آهنگ در RTL و LTR */
object SwipeMath {
    /**
     * +۱ یعنی بعدی، ‎-۱ قبلی، ۰ یعنی سوایپ کافی نیست.
     * در LTR کشیدن به چپ بعدی است؛ در RTL (زبانه‌ها از راست چیده شده‌اند)
     * کشیدن به راست بعدی است.
     */
    fun delta(dxPx: Float, dyPx: Float, thresholdPx: Float, rtl: Boolean): Int {
        if (kotlin.math.abs(dxPx) < thresholdPx) return 0
        if (kotlin.math.abs(dxPx) < kotlin.math.abs(dyPx) * 1.6f) return 0
        val next = if (rtl) dxPx > 0 else dxPx < 0
        return if (next) 1 else -1
    }

    /** شیت چقدر کشیده شود تا با رهاکردن بسته شود */
    fun sheetDismiss(translationYPx: Float, sheetHeightPx: Int, thresholdPx: Float): Boolean =
        translationYPx > thresholdPx ||
            (sheetHeightPx > 0 && translationYPx > sheetHeightPx * 0.28f)
}

/** ارتفاع میله‌های نشانگر آهنگ در حال پخش؛ خالص و قابل تست */
object EqBarsMath {
    /** ارتفاع نسبی (۰٫۲۵ تا ۱) میلهٔ [bar] در فاز [phase] (۰ تا ۱) */
    fun height(phase: Float, bar: Int): Float {
        val wave = kotlin.math.sin((phase * 2.0 + bar * 0.37) * Math.PI * 2.0)
        return (0.625 + 0.375 * wave).toFloat().coerceIn(0.25f, 1f)
    }

    /** حالت مکث/انیمیشن خاموش: میله‌های ثابت و کوتاه */
    fun pausedHeight(bar: Int): Float = floatArrayOf(0.45f, 0.7f, 0.55f)[bar.coerceIn(0, 2)]
}

/**
 * نشانگر متحرک «آهنگ در حال پخش» در لیست و صف (۱٫۱۰٫۱۰): سه میلهٔ
 * اکولایزر که هنگام پخش می‌رقصند و با مکث یا خاموش‌بودن انیمیشن‌ها
 * ثابت می‌شوند. انیماتور با جداشدن از پنجره متوقف می‌شود تا نشت نکند.
 */
class NowPlayingBarsView(context: Context, private val barColor: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = barColor }
    private var phase = 0f
    private var playing = false
    private var animator: ValueAnimator? = null

    fun setPlaying(nowPlaying: Boolean) {
        if (playing == nowPlaying && (animator != null || !nowPlaying)) return
        playing = nowPlaying
        if (playing && Motion.enabled(context) && isAttachedToWindow) startAnimator() else {
            animator?.cancel(); animator = null; invalidate()
        }
    }

    private fun startAnimator() {
        if (animator != null) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { phase = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (playing && Motion.enabled(context)) startAnimator()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel(); animator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bars = 3
        val gap = width * 0.16f
        val barW = (width - gap * (bars - 1)) / bars
        val radius = barW / 2f
        for (i in 0 until bars) {
            val h = (if (playing && Motion.enabled(context))
                EqBarsMath.height(phase, i) else EqBarsMath.pausedHeight(i)) * height
            val left = i * (barW + gap)
            canvas.drawRoundRect(left, height - h, left + barW, height.toFloat(),
                radius, radius, paint)
        }
    }
}


/** هندسهٔ گذار مشترک کاور (۱٫۱۶٫۰): از مستطیل کاور مبدأ به کاور پلیر */
object SharedCoverTransition {
    data class Transform(val scaleX: Float, val scaleY: Float,
                         val translationX: Float, val translationY: Float)
    fun fromTo(srcLeft: Int, srcTop: Int, srcW: Int, srcH: Int,
               dstLeft: Int, dstTop: Int, dstW: Int, dstH: Int): Transform {
        if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0)
            return Transform(1f, 1f, 0f, 0f)
        return Transform(
            (srcW.toFloat() / dstW).coerceIn(0.05f, 4f),
            (srcH.toFloat() / dstH).coerceIn(0.05f, 4f),
            (srcLeft - dstLeft).toFloat(),
            (srcTop - dstTop).toFloat())
    }
    const val DURATION_MS = 460L
}
