package com.morteza.vivlume

import kotlin.math.abs
import kotlin.math.min

/**
 * ایده‌های Inspora برای بخش موسیقی (۱٫۱۵٫۰): اسلایدر پارالاکس آلبوم‌های
 * برگزیده (Synced parallax slider) و مینی‌پلیر کپسولی Dynamic Island.
 * منطق خالص این فایل با تست واحد بررسی می‌شود؛ رسم در MusicActivity است.
 */

/** تبدیل پارالاکس کارت نسبت به مرکز اسلایدر؛ offset نرمال‌شده برحسب عرض کارت */
object ParallaxGeometry {
    data class Transform(val scale: Float, val alpha: Float,
                         val translationYDp: Float, val coverShiftDp: Float)

    fun transform(offset: Float, animationsOn: Boolean): Transform {
        if (!animationsOn) return Transform(1f, 1f, 0f, 0f)
        val d = min(abs(offset), 1f)
        return Transform(
            scale = 1f - 0.12f * d,
            alpha = 1f - 0.45f * d,
            translationYDp = 14f * d,
            coverShiftDp = -18f * offset.coerceIn(-1f, 1f)
        )
    }

    /** شاخص کارت مرکزی از روی موقعیت اسکرول؛ همیشه داخل بازهٔ معتبر */
    fun centerIndex(scrollPx: Int, cardWidthPx: Int, count: Int): Int {
        if (count <= 0 || cardWidthPx <= 0) return 0
        val idx = Math.round(scrollPx.toFloat() / cardWidthPx)
        return idx.coerceIn(0, count - 1)
    }

    /** متن شاخص به سبک کانسپت: 02 / 06 (همیشه چپ‌به‌راست خوانده می‌شود) */
    fun indexLabel(index: Int, count: Int): String {
        if (count <= 0) return "00 / 00"
        val i = (index + 1).coerceIn(1, count)
        return "%02d / %02d".format(i, count)
    }
}

/** جای مینی‌پلیر (۱٫۱۵٫۱): در جریان چیدمان، چند میلی‌متر بالاتر از ناوبری سیستم */
object MiniPlayerLayout {
    const val BOTTOM_GAP_DP = 10f
    /** فاصلهٔ میله‌های وضعیت پخش تا دکمهٔ پخش/مکث (۱٫۱۵٫۲؛ چسبیده بودند) */
    const val EQ_GAP_DP = 12f
    /** فاصلهٔ متن عنوان/هنرمند از کاور تا زیر کاور بریده نشود (۱٫۱۵٫۲) */
    const val TEXT_GAP_DP = 12f
    /** پس‌زمینهٔ تیرهٔ کپسول در شب و روز تا متن سفید کنتراست داشته باشد */
    fun capsuleBg(primary: Int): Int = blend(primary, 0xFF000000.toInt(), 0.45f)
    /** شعاع گوشهٔ کاور هم‌خانواده با کپسول گرد: حدود یک‌سوم اندازهٔ کاور */
    fun coverRadiusDp(sizeDp: Float): Float = (sizeDp / 3f).coerceIn(10f, 20f)
    /** شفافیت ته‌رنگ شیشه‌ای کپسول روی بلور پس‌زمینه، به تفکیک سبک رابط */
    fun tintAlpha(style: UiStyle): Int = when (style) {
        UiStyle.WINUI -> 0xD9
        UiStyle.PIXEL -> 0xE6
        UiStyle.GLASS -> 0xCC
    }
    /** تورفتگی افقی نوار پیشرفت از لبهٔ کپسول، هم‌تراز محتوا (۱٫۱۵٫۳) */
    const val PROGRESS_INSET_DP = 20f
    /** فاصلهٔ نوار پیشرفت از لبهٔ پایین کپسول تا به لبه نچسبد (۱٫۱۵٫۳) */
    const val PROGRESS_BOTTOM_GAP_DP = 12f
    /** ضخامت نوار پیشرفت مینی‌پلیر */
    const val PROGRESS_THICKNESS_DP = 4f
    /** ارتفاع ناحیهٔ محو تیره بالای کپسول شناور (۱٫۱۵٫۳) */
    const val SCRIM_TOP_DP = 56f
    /** پدینگ پایین لیست تا ردیف آخر زیر کپسول شناور قابل رسیدن باشد */
    const val LIST_BOTTOM_PAD_DP = 96f
    /**
     * شفافیت گرادیان تیرهٔ پشت مینی‌پلیر شناور (۱٫۱۵٫۳، درخواست مرتضی):
     * نوار پس‌زمینهٔ جامد نیست؛ از بالا شفاف شروع می‌شود و درست پشت
     * کپسول کمی تیره‌تر است تا با لیست در حال اسکرول تداخل بصری نداشته
     * باشد و با نوار ناوبری سیستم یکی نشود. سه ایستگاه: بالا/میانه/پایین.
     */
    fun scrimAlphas(dark: Boolean): IntArray =
        if (dark) intArrayOf(0x00, 0x59, 0x8C) else intArrayOf(0x00, 0x33, 0x59)

    /** بدترین پس‌زمینهٔ مؤثر کپسول (ته‌رنگ روی سفید) برای سنجش کنتراست متن */
    fun effectiveBg(primary: Int, style: UiStyle): Int =
        blend(capsuleBg(primary), 0xFFFFFFFF.toInt(), 1f - tintAlpha(style) / 255f)
}

/** حالت کپسول مینی‌پلیر: جمع (فقط کاور/عنوان/پخش) یا باز (کنترل کامل) */
object CapsuleState {
    fun toggle(expanded: Boolean): Boolean = !expanded

    /** با عوض‌شدن آهنگ کپسول باز می‌ماند تا کاربر کنترل‌ها را از دست ندهد؛
     *  با بسته‌شدن صفحهٔ پخش یا نبودن آهنگ، به حالت جمع برمی‌گردد */
    fun resolve(expanded: Boolean, hasSong: Boolean, nowPlayingOpen: Boolean): Boolean =
        expanded && hasSong && !nowPlayingOpen
}

/** انتخاب آلبوم‌های برگزیدهٔ اسلایدر: پرآهنگ‌ترها و علاقه‌مندی‌دارها جلوتر */
object FeaturedAlbums {
    data class Album(val title: String, val artist: String, val songs: List<Song>) {
        val favoriteCount: Int get() = songs.count { it.id in favoriteIds }
        var favoriteIds: Set<Long> = emptySet()
    }

    fun pick(songs: List<Song>, favoriteIds: Set<Long>, max: Int = 8): List<Album> {
        if (max <= 0) return emptyList()
        return songs.filter { it.album.isNotBlank() }
            .groupBy { it.album }
            .map { (title, list) ->
                Album(title, list.first().artist, list)
                    .apply { this.favoriteIds = favoriteIds }
            }
            .sortedWith(compareByDescending<Album> { it.songs.size + it.favoriteCount * 2 }
                .thenBy { it.title.lowercase() })
            .take(max)
    }

    /** قلب کارت آلبوم: اگر همهٔ آهنگ‌ها علاقه‌مندند حذف، وگرنه همه اضافه */
    fun allFavorite(album: Album, favoriteIds: Set<Long>): Boolean =
        album.songs.isNotEmpty() && album.songs.all { it.id in favoriteIds }
}
