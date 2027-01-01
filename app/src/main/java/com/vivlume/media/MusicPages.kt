package com.vivlume.media

import kotlin.random.Random

/**
 * منطق خالص چهار صفحهٔ موسیقی Liquid Glass (0.0.28): خانهٔ موسیقی با
 * کارت‌های پلی‌لیست و ایستگاه‌های محلی، صفحهٔ هنرمند، صف پخش تمام‌صفحه
 * و چارت محلی «پرپخش‌ترین‌های شما». همهٔ داده‌ها از کتابخانهٔ خود گوشی
 * می‌آیند؛ هیچ دادهٔ ساختگی یا آنلاینی ساخته نمی‌شود. رسم در
 * MusicActivity است و این فایل با تست واحد بررسی می‌شود.
 */

/** رتبه‌بندی چارت محلی: شمارش پخش، بعد علاقه‌مندی، بعد تازه‌افزوده */
object ChartRanking {
    const val MAX_ENTRIES = 100

    fun rank(songs: List<Song>, playCounts: Map<Long, Int>,
             favoriteIds: Set<Long>, limit: Int = MAX_ENTRIES): List<Song> {
        if (limit <= 0) return emptyList()
        return songs.sortedWith(
            compareByDescending<Song> { playCounts[it.id] ?: 0 }
                .thenByDescending { if (it.id in favoriteIds) 1 else 0 }
                .thenByDescending { it.dateAddedSec }
                .thenBy { it.title.lowercase() }
                .thenBy { it.id }
        ).take(limit)
    }

    /** آیا تا حالا پخشی برای این کتابخانه ثبت شده است؟ */
    fun hasAnyPlay(songs: List<Song>, playCounts: Map<Long, Int>): Boolean =
        songs.any { (playCounts[it.id] ?: 0) > 0 }
}

/** میکس‌های هوشمند محلی («ایستگاه‌های محلی» خانهٔ موسیقی) */
object LocalMixes {
    enum class Kind { FAVORITES, RECENT, MOST_PLAYED, SHUFFLE_ALL }

    data class Mix(val kind: Kind, val songs: List<Song>)

    const val MIX_SIZE = 50

    /**
     * فقط میکس‌های غیرخالی برمی‌گردند تا روی صفحه کارت بی‌کارکرد نباشد:
     * علاقه‌مندی‌ها و پرپخش‌ترین‌ها وقتی داده‌ای ندارند حذف می‌شوند،
     * تازه‌افزوده‌ها و پخش تصادفی همه با هر کتابخانهٔ غیرخالی هستند.
     * ترتیب پخش تصادفی با [shuffleSeed] ساخته می‌شود تا تست‌پذیر باشد؛
     * در رابط کاربری هنگام لمس کارت، بذر تازه داده می‌شود.
     */
    fun build(songs: List<Song>, favoriteIds: Set<Long>,
              playCounts: Map<Long, Int>, shuffleSeed: Long = 0L): List<Mix> {
        if (songs.isEmpty()) return emptyList()
        val out = mutableListOf<Mix>()
        val favorites = songs.filter { it.id in favoriteIds }
        if (favorites.isNotEmpty()) out.add(Mix(Kind.FAVORITES,
            ChartRanking.rank(favorites, playCounts, favoriteIds, MIX_SIZE)))
        out.add(Mix(Kind.RECENT,
            songs.sortedWith(compareByDescending<Song> { it.dateAddedSec }
                .thenBy { it.title.lowercase() }).take(MIX_SIZE)))
        val played = songs.filter { (playCounts[it.id] ?: 0) > 0 }
        if (played.isNotEmpty()) out.add(Mix(Kind.MOST_PLAYED,
            ChartRanking.rank(played, playCounts, favoriteIds, MIX_SIZE)))
        out.add(Mix(Kind.SHUFFLE_ALL, shuffled(songs, shuffleSeed)))
        return out
    }

    fun shuffled(songs: List<Song>, seed: Long): List<Song> =
        songs.shuffled(Random(seed))
}

/** کارت‌های بزرگ خانهٔ موسیقی: پلی‌لیست واقعی، وگرنه آلبوم/علاقه‌مندی واقعی */
object HomeCards {
    enum class Kind { PLAYLIST, ALBUM, FAVORITES }

    data class Card(val kind: Kind, val title: String, val songs: List<Song>,
                    val playlist: Playlist? = null)

    /**
     * پلی‌لیست‌های غیرخالی کاربر جلوترند؛ اگر پلی‌لیستی ندارد (یا همه
     * خالی‌اند) کارت آلبوم‌های برگزیده و در نبود آن‌ها کارت علاقه‌مندی‌ها
     * می‌آید. کارت خالی هرگز ساخته نمی‌شود.
     */
    fun pick(playlists: List<Playlist>, songs: List<Song>,
             favoriteIds: Set<Long>, max: Int = 8): List<Card> {
        if (max <= 0 || songs.isEmpty()) return emptyList()
        val byId = songs.associateBy { it.id }
        val playlistCards = playlists.mapNotNull { p ->
            val list = p.songIds.mapNotNull { byId[it] }
            if (list.isEmpty()) null
            else Card(Kind.PLAYLIST, p.name, list, p)
        }
        if (playlistCards.isNotEmpty()) return playlistCards.take(max)
        val albumCards = FeaturedAlbums.pick(songs, favoriteIds, max)
            .map { Card(Kind.ALBUM, it.title, it.songs) }
        if (albumCards.isNotEmpty()) return albumCards
        val favorites = songs.filter { it.id in favoriteIds }
        return if (favorites.isEmpty()) emptyList()
            else listOf(Card(Kind.FAVORITES, "", favorites))
    }
}

/** صفحهٔ هنرمند: آهنگ‌های برتر و آخرین آلبوم از دادهٔ واقعی کتابخانه */
object ArtistPageLogic {
    data class Album(val title: String, val songs: List<Song>,
                     val latestDateAddedSec: Long)

    fun songsOfArtist(songs: List<Song>, artist: String): List<Song> =
        songs.filter { it.artist == artist }

    /** آهنگ‌های برتر هنرمند: همان رتبه‌بندی چارت روی آهنگ‌های خودش */
    fun topSongs(artistSongs: List<Song>, playCounts: Map<Long, Int>,
                 favoriteIds: Set<Long>, limit: Int = 5): List<Song> =
        ChartRanking.rank(artistSongs, playCounts, favoriteIds, limit)

    /** آخرین آلبوم هنرمند بر اساس تازه‌ترین آهنگ افزوده‌شدهٔ هر آلبوم */
    fun latestAlbum(artistSongs: List<Song>): Album? =
        artistSongs.filter { it.album.isNotBlank() }
            .groupBy { it.album }
            .map { (title, list) ->
                Album(title,
                    list.sortedWith(compareBy({ it.title.lowercase() }, { it.id })),
                    list.maxOf { it.dateAddedSec })
            }
            .sortedWith(compareByDescending<Album> { it.latestDateAddedSec }
                .thenBy { it.title.lowercase() })
            .firstOrNull()

    fun albumCount(artistSongs: List<Song>): Int =
        artistSongs.map { it.album }.filter { it.isNotBlank() }.distinct().size

    /** آهنگی که کاور بزرگ صفحهٔ هنرمند از آن گرفته می‌شود */
    fun heroSong(artistSongs: List<Song>, playCounts: Map<Long, Int>,
                 favoriteIds: Set<Long>): Song? =
        latestAlbum(artistSongs)?.songs?.firstOrNull()
            ?: topSongs(artistSongs, playCounts, favoriteIds, 1).firstOrNull()
}

/** صفحهٔ صف پخش: ادامهٔ پخش و حالت‌های تکرار/بی‌نهایت */
object QueuePageLogic {
    // هم‌مقدار با Player.REPEAT_MODE_OFF/ONE/ALL مدیا۳
    const val REPEAT_OFF = 0
    const val REPEAT_ONE = 1
    const val REPEAT_ALL = 2

    /**
     * شاخص‌های «ادامهٔ پخش» بعد از آهنگ جاری؛ با تکرار همه، صف از اول
     * ادامه پیدا می‌کند تا کاربر بداند بعد از آخر صف چه می‌آید.
     */
    fun upNextIndices(queueSize: Int, currentIndex: Int,
                      repeatMode: Int): List<Int> {
        if (queueSize <= 0 || currentIndex !in 0 until queueSize) return emptyList()
        val after = (currentIndex + 1 until queueSize).toList()
        return if (repeatMode == REPEAT_ALL) after + (0 until currentIndex).toList()
            else after
    }

    /** دکمهٔ تکرار: خاموش ← همه ← یک آهنگ ← خاموش */
    fun nextRepeatMode(current: Int): Int = when (current) {
        REPEAT_OFF -> REPEAT_ALL
        REPEAT_ALL -> REPEAT_ONE
        else -> REPEAT_OFF
    }

    /** دکمهٔ بی‌نهایت: تکرار همین یک آهنگ را روشن/خاموش می‌کند */
    fun infinityTarget(current: Int): Int =
        if (current == REPEAT_ONE) REPEAT_OFF else REPEAT_ONE

    /** نگاشت حالت تکرار پلیر به مقدار ذخیره‌شده در تنظیمات (۱=همه، ۲=یک) */
    fun repeatPrefValue(repeatMode: Int): Int = when (repeatMode) {
        REPEAT_ALL -> 1
        REPEAT_ONE -> 2
        else -> 0
    }
}

/**
 * شمارش پخش: هر شروع واقعی آهنگ یک بار شمرده می‌شود. مکث و ادامه،
 * بافرشدن و قطع‌ووصل صدا دوباره نمی‌شمارند؛ تعویض آهنگ، پرش در صف و
 * تکرار یک آهنگ (بی‌نهایت) هر کدام شروع تازه‌اند و شمرده می‌شوند.
 * منطق در سرویس پخش اجرا می‌شود تا پخش از اعلان/هدست هم شمرده شود.
 */
class PlayCountTracker {
    private var currentKey: String? = null
    private var countedCurrent = false

    /**
     * گذار به آیتم تازه در پلیر (خودکار/پرش/تکرار/صف تازه).
     * اگر قصد پخش هست همان لحظه شناسهٔ آهنگ برای شمارش برمی‌گردد،
     * وگرنه با اولین شروع پخش شمرده می‌شود.
     */
    fun onTransition(songId: Long?, index: Int, playIntent: Boolean): Long? {
        if (songId == null) {
            currentKey = null; countedCurrent = false; return null
        }
        currentKey = "$index:$songId"
        countedCurrent = false
        return if (playIntent) countOnce(songId) else null
    }

    /** شروع/ادامهٔ پخش؛ ادامه بعد از مکث دوباره نمی‌شمارد */
    fun onPlayStarted(songId: Long?, index: Int): Long? {
        if (songId == null) return null
        val key = "$index:$songId"
        if (key != currentKey) {
            currentKey = key; countedCurrent = false
        }
        return countOnce(songId)
    }

    /** پایان صف: پخش دوبارهٔ همان آهنگ شروع تازه حساب می‌شود */
    fun onEnded() { countedCurrent = false }

    private fun countOnce(songId: Long): Long? =
        if (countedCurrent) null else { countedCurrent = true; songId }
}

/** کدک فایل شمارش پخش (JSON سادهٔ شناسه→شمارش)؛ خالص و تست‌پذیر */
object PlayCountsCodec {
    fun encode(counts: Map<Long, Int>): String =
        counts.entries.filter { it.value > 0 }
            .sortedBy { it.key }
            .joinToString(",", "{", "}") { "\"${it.key}\":${it.value}" }

    fun decode(text: String): MutableMap<Long, Int> {
        val out = mutableMapOf<Long, Int>()
        val pair = Regex(""""(-?\d+)"\s*:\s*(\d+)""")
        for (m in pair.findAll(text)) {
            val id = m.groupValues[1].toLongOrNull() ?: continue
            val count = m.groupValues[2].toIntOrNull() ?: continue
            if (count > 0) out[id] = count
        }
        return out
    }
}

/**
 * رنگ کارت‌های گرادیانی و کارت قرمز چارت: هر ایستگاه گرادیان آن‌قدر
 * تیره می‌شود که متن سفید رویش دست‌کم کنتراست ۴٫۵:۱ داشته باشد،
 * در هر پالت و هر سه سبک رابط.
 */
object CardGradients {
    /** قرمز تیرهٔ کارت چارت (متن سفید رویش کنتراست تضمین‌شده دارد) */
    val CHART_RED_TOP: Int = 0xFF8F1020.toInt()
    val CHART_RED_BOTTOM: Int = 0xFF5E0A14.toInt()

    fun darkenForWhiteText(color: Int, minRatio: Double = 4.5): Int {
        if (Contrast.ratio(0xFFFFFFFF.toInt(), color) >= minRatio) return color
        var lo = 0f; var hi = 1f
        repeat(24) {
            val mid = (lo + hi) / 2
            val c = blend(color, 0xFF000000.toInt(), mid)
            if (Contrast.ratio(0xFFFFFFFF.toInt(), c) >= minRatio) hi = mid else lo = mid
        }
        return blend(color, 0xFF000000.toInt(), hi)
    }

    /**
     * دو ایستگاه گرادیان کارت شمارهٔ [index] از رنگ‌های پالت جاری؛
     * کارت‌ها با چرخش رنگ‌های هویت پالت از هم متمایز می‌شوند ولی
     * خانوادهٔ رنگی همان پالت انتخابی کاربر می‌ماند.
     */
    fun stops(index: Int, paletteColors: List<Int>): Pair<Int, Int> {
        val colors = paletteColors.ifEmpty { listOf(0xFF0E5A4D.toInt()) }
        val base = colors[((index % colors.size) + colors.size) % colors.size]
        val next = colors[(((index + 1) % colors.size) + colors.size) % colors.size]
        val top = darkenForWhiteText(blend(base, next, 0.35f))
        val bottom = darkenForWhiteText(blend(base, 0xFF000000.toInt(), 0.45f))
        return top to bottom
    }
}

/**
 * طرح «spotlight» پلیر آهنگ (0.0.35، تأیید مرتضی): یک سوژهٔ غالب —
 * صفحهٔ دایره‌ای کاور و عنوان بزرگ — و شیشه فقط لایهٔ کنترل شناور
 * پایین است (apple-design: شیشه روی لایهٔ عملکردی، نه محتوا).
 * رنگ از کاور و پالت انتخابی کاربر می‌آید، نه پالت ثابت تحمیلی؛
 * کنتراست متن ≥4.5:1 و آیکن ≥3:1 در هر هفت پالت و روشن/تیره با
 * تست واحد تضمین می‌شود (UI UX Pro Max).
 */
data class SpotlightColors(
    val bgTop: Int, val bgBottom: Int,
    val text: Int, val dim: Int,
    val accent: Int, val onAccent: Int,
    val capsuleBg: Int, val capsuleIcon: Int, val divider: Int
)

object SpotlightPlayer {
    /** مدت یک دور کامل صفحهٔ کاور؛ آرام و معنادار، نه تزئینی تند */
    const val DISC_TURN_MS = 14_000L
    /** هدف لمسی حداقل کنترل‌های کپسول (apple-design) */
    const val MIN_TOUCH_DP = 46f
    /** فاصلهٔ عمودی کپسول کنترل تا ردیف قرص/صف (0.0.37، عکس مرتضی:
     *  دو بخش به هم چسبیده بودند) */
    const val CAPSULE_QUIET_GAP_DP = 18f
    /** همهٔ کنترل‌های پخش داخل کپسول‌اند (0.0.37): تصادفی، قبلی،
     *  پخش، بعدی، تکرار و قلب؛ بیرون کپسول دکمه‌ای نمی‌ماند */
    const val CAPSULE_CONTROL_COUNT = 6
    /** ردیف خلوت زیر کپسول (0.0.38، عکس مرتضی): اکولایزر سمت
     *  چپ فیزیکی، قرص کاور/متن وسط و صف سمت راست فیزیکی، تا
     *  تقارن ردیف در فارسی و انگلیسی یکسان بماند */
    const val QUIET_ROW_CONTROL_COUNT = 3
    enum class QuietSide { LEFT, CENTER, RIGHT }
    fun quietRowSides(): Triple<QuietSide, QuietSide, QuietSide> =
        Triple(QuietSide.LEFT, QuietSide.CENTER, QuietSide.RIGHT)

    /** صفحه فقط هنگام پخش و با انیمیشن روشن می‌چرخد؛ مکث = ایستادن */
    fun shouldSpin(playing: Boolean, animationsEnabled: Boolean): Boolean =
        playing && animationsEnabled

    /** اندازهٔ صفحهٔ کاور بر اساس فضای واقعی؛ در افقی کوچک‌تر می‌شود */
    fun discSizeDp(widthDp: Float, heightDp: Float): Float {
        val byWidth = widthDp * 0.74f
        val byHeight = heightDp * 0.42f
        return minOf(byWidth, byHeight).coerceIn(168f, 304f)
    }

    /** برنامهٔ چیدمان صفحهٔ پخش (0.0.39، عکس مرتضی از 0.0.38):
     *  عنوان بلند دوخطی و فونت بزرگ، دیسک ثابت‌اندازه را از صفحه
     *  می‌زدند بیرون و نوار پیشرفت زیر کپسول شناور گیر می‌کرد.
     *  حالا ارتفاع همهٔ بخش‌های ثابت از ارتفاع واقعی صفحه کم
     *  می‌شود و دیسک فقط فضای باقی‌مانده را می‌گیرد؛ عنوان بلند
     *  هم فونت کوچک‌تری می‌گیرد. کنترل‌ها بیرون ناحیهٔ اسکرول‌اند
     *  و همیشه کامل دیده می‌شوند. */
    data class LayoutPlan(
        val discDp: Float,
        val titleSp: Float,
        val titleLines: Int,
        /** مجموع ارتفاع برآوردی چیدمان؛ نباید از ارتفاع صفحه بزند */
        val totalDp: Float,
        /** اگر حتی با کوچک‌ترین دیسک جا نشد، محتوا اسکرول می‌شود */
        val needsScroll: Boolean
    )

    // ارتفاع بخش‌های ثابت چیدمان (dp)؛ با مقادیر MusicActivity یکی است
    const val HEADER_DP = 62f          // پدینگ بالا 16 + سربرگ 46
    const val DISC_MARGINS_DP = 30f    // بالا 22 + پایین 8
    const val TITLES_TOP_DP = 14f
    const val SEEK_BLOCK_DP = 86f      // فاصله 12 + نوار 46 + زمان‌ها ~28
    const val CAPSULE_BLOCK_DP = 152f  // کپسول 74 + فاصله 18 + ردیف 46 + پایین 14
    const val SYSTEM_RESERVE_DP = 64f // نوار وضعیت/ناوبری از ارتفاع نمایش کم می‌شود
    const val MIN_DISC_DP = 132f
    const val MAX_DISC_DP = 304f

    /** برآورد خط‌های عنوان با عرض واقعی و مقیاس فونت کاربر */
    fun estimateTitleLines(title: String, widthDp: Float,
                           titleSp: Float, fontScale: Float): Int {
        val usable = (widthDp - 48f).coerceAtLeast(120f)
        val charDp = titleSp * fontScale.coerceAtLeast(0.85f) * 0.50f
        val perLine = (usable / charDp).toInt().coerceAtLeast(6)
        // کلمه‌های بلند و شکست خط واقعی را هم تقریب می‌زنیم
        val words = title.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return 1
        var lines = 1; var used = 0
        for (w in words) {
            val len = w.length.coerceAtLeast(1)
            when {
                used == 0 -> used = len
                used + 1 + len <= perLine -> used += 1 + len
                else -> { lines++; used = len }
            }
            while (used > perLine) { lines++; used -= perLine }
        }
        return lines
    }

    fun layoutPlan(widthDp: Float, heightDp: Float, fontScale: Float,
                   title: String, hasAlbum: Boolean,
                   hasLyricsLine: Boolean): LayoutPlan {
        val fs = fontScale.coerceIn(0.85f, 1.6f)
        // عنوان بلند: فونت تطبیقی کوچک‌تر تا در دو خط جا شود
        var titleSp = 29f
        var lines = estimateTitleLines(title, widthDp, titleSp, fs)
        if (lines > 2) { titleSp = 24f; lines = estimateTitleLines(title, widthDp, titleSp, fs) }
        if (lines > 2) { titleSp = 21f; lines = estimateTitleLines(title, widthDp, titleSp, fs) }
        val shownLines = lines.coerceIn(1, 2)
        val titlesDp = TITLES_TOP_DP +
            titleSp * fs * 1.12f * shownLines +
            5f + 16f * fs * 1.2f +
            if (hasAlbum) 3f + 13f * fs * 1.2f else 0f +
            if (hasLyricsLine) 10f + 14.5f * fs * 1.2f else 0f
        val fixedDp = SYSTEM_RESERVE_DP + HEADER_DP + DISC_MARGINS_DP + titlesDp +
            SEEK_BLOCK_DP + CAPSULE_BLOCK_DP
        val byWidth = widthDp * 0.74f
        val room = heightDp - fixedDp
        val disc = minOf(byWidth, MAX_DISC_DP, room)
            .coerceAtLeast(minOf(MIN_DISC_DP, byWidth))
        return LayoutPlan(
            discDp = disc, titleSp = titleSp, titleLines = shownLines,
            totalDp = fixedDp + disc,
            needsScroll = fixedDp + disc > heightDp + 0.5f)
    }

    /** نمای جاری صفحهٔ پخش: کاور چرخان یا متن ترانه (0.0.36) */
    enum class NowPlayingView { COVER, LYRICS }

    fun viewOf(lyricsMode: Boolean): NowPlayingView =
        if (lyricsMode) NowPlayingView.LYRICS else NowPlayingView.COVER

    /** قرص وسط ردیف پایین بین کاور و متن ترانه جابه‌جا می‌شود */
    fun viewAfterCoverPill(current: NowPlayingView): NowPlayingView =
        if (current == NowPlayingView.COVER) NowPlayingView.LYRICS
        else NowPlayingView.COVER

    /** برچسب قرص، نمای جاری را نشان می‌دهد تا وضعیت روشن باشد */
    fun coverPillLabelFa(view: NowPlayingView): String =
        if (view == NowPlayingView.COVER) "کاور" else "متن ترانه"

    /** شمارهٔ ردیف صف از ۱؛ ردیف جاری همان شاخص پلیر است */
    fun queueNumbers(queueSize: Int): List<Int> =
        if (queueSize <= 0) emptyList() else (1..queueSize).toList()

    fun colors(spec: PaletteSpec, dark: Boolean, dominant: Int?): SpotlightColors {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val cream = 0xFFF5F1E8.toInt()
        return if (dark) {
            val bgTop = blend(dominant ?: spec.surface, black, 0.58f)
            val bgBottom = blend(spec.deep, black, 0.30f)
            val text = Contrast.ensure(cream, bgBottom)
            val dim = Contrast.ensure(blend(text, bgBottom, 0.38f), bgBottom)
            val accent = Contrast.ensure(spec.accentBright, bgBottom)
            val capsuleBg = blend(bgBottom, white, 0.13f)
            SpotlightColors(
                bgTop = bgTop, bgBottom = bgBottom, text = text, dim = dim,
                accent = accent,
                onAccent = Contrast.ensure(
                    if (Contrast.ratio(black, accent) >= Contrast.ratio(white, accent))
                        black else white, accent),
                capsuleBg = capsuleBg,
                capsuleIcon = Contrast.ensure(white, capsuleBg, 3.0),
                divider = blend(bgBottom, white, 0.16f)
            )
        } else {
            val bgTop = blend(dominant ?: spec.lightSurface, white, 0.74f)
            val bgBottom = spec.lightBg
            val text = Contrast.ensure(spec.lightInk, bgBottom)
            val dim = Contrast.ensure(blend(text, bgBottom, 0.38f), bgBottom)
            val accent = Contrast.ensure(spec.accent, bgBottom)
            val capsuleBg = blend(white, spec.lightSurface, 0.45f)
            SpotlightColors(
                bgTop = bgTop, bgBottom = bgBottom, text = text, dim = dim,
                accent = accent,
                onAccent = Contrast.ensure(
                    if (Contrast.ratio(black, accent) >= Contrast.ratio(white, accent))
                        black else white, accent),
                capsuleBg = capsuleBg,
                capsuleIcon = Contrast.ensure(spec.lightInk, capsuleBg, 3.0),
                divider = blend(bgBottom, spec.lightInk, 0.14f)
            )
        }
    }
}
