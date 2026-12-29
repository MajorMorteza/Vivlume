package com.morteza.vivlume

/** تشخیص جهت نمایشی ویدیو برای باز شدن پلیر (نسخهٔ 0.0.2)؛ منطق خالص و قابل تست */
object VideoOrientation {
    /**
     * عرض و ارتفاع نمایشی با احتساب چرخش (۹۰/۲۷۰ جابه‌جا می‌کند) و نسبت
     * پیکسل؛ فقط وقتی ارتفاع از عرض بیشتر باشد ویدیو عمودی است.
     */
    fun isPortrait(width: Int, height: Int, rotationDegrees: Int, pixelRatio: Float = 1f): Boolean {
        if (width <= 0 || height <= 0) return false
        val par = if (pixelRatio > 0f) pixelRatio else 1f
        var w = width * par
        var h = height.toFloat()
        val rot = ((rotationDegrees % 360) + 360) % 360
        if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
        return h > w
    }
}
