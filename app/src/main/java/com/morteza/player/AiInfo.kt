package com.morteza.player

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * اطلاعات غنی دستیار (۱٫۱۶٫۱، درخواست مرتضی): عکس و لینک واقعی از
 * ویکی‌پدیا می‌آید، نه از مدل هوش مصنوعی — مدل لینک جعلی می‌سازد.
 * مدل فقط متن (خلاصه/بیوگرافی/آثار) را می‌نویسد. شیت دو بخش جدا دارد
 * با دکمه‌های انتخابی بالای آن: «اطلاعات …» و «چت»؛ وضعیت هر دو بخش
 * هنگام جابه‌جایی حفظ می‌شود و جابه‌جایی انیمیشن دارد.
 */
object Wikipedia {
    data class Page(val title: String, val extract: String,
                    val thumbnailUrl: String?, val pageUrl: String, val lang: String,
                    val description: String = "", val type: String = "")

    fun enc(s: String): String = URLEncoder.encode(s.trim(), "UTF-8")

    fun searchUrl(lang: String, query: String): String =
        "https://$lang.wikipedia.org/w/api.php?action=query&list=search" +
            "&srsearch=${enc(query)}&srlimit=5&format=json"

    fun summaryUrl(lang: String, title: String): String =
        "https://$lang.wikipedia.org/api/rest_v1/page/summary/" +
            enc(title.replace(' ', '_')).replace("+", "%20")

    /** ترتیب زبان‌ها: عنوان فارسی اول fa، وگرنه اول en؛ دومی پشتیبان است */
    fun langOrder(query: String, langFa: Boolean): List<String> {
        val hasFa = query.any { it.code in 0x0600..0x06FF }
        return if (hasFa || langFa) listOf("fa", "en") else listOf("en", "fa")
    }

    /** عنوان اولین نتیجهٔ جستجو از پاسخ API؛ خالص و قابل تست */
    fun parseSearchTitle(json: String): String? = parseSearchTitles(json).firstOrNull()

    /** همهٔ عنوان‌های نتیجهٔ جستجو به ترتیب؛ خالص و قابل تست */
    fun parseSearchTitles(json: String): List<String> {
        val out = mutableListOf<String>(); var from = 0
        while (true) {
            val (title, next) = AiProtocol.jsonStringAfter(json, "title", from)
                ?: break
            title.trim().ifBlank { null }?.let { out.add(it) }
            from = next
        }
        return out
    }

    /** خلاصهٔ صفحه: عنوان، متن، بندانگشتی و آدرس صفحه؛ خالص و قابل تست */
    fun parseSummary(json: String, lang: String): Page? {
        val title = AiProtocol.jsonStringAfter(json, "title")?.first?.trim()
            ?.ifBlank { null } ?: return null
        val extract = AiProtocol.jsonStringAfter(json, "extract")?.first?.trim() ?: ""
        // thumbnail.source و content_urls.desktop.page
        val thumbAt = json.indexOf("\"thumbnail\"")
        val thumb = if (thumbAt >= 0)
            AiProtocol.jsonStringAfter(json, "source", thumbAt)?.first else null
        val urlsAt = json.indexOf("\"content_urls\"")
        val page = if (urlsAt >= 0)
            AiProtocol.jsonStringAfter(json, "page", urlsAt)?.first else null
        val description = AiProtocol.jsonStringAfter(json, "description")
            ?.first?.trim() ?: ""
        val type = AiProtocol.jsonStringAfter(json, "type")?.first?.trim() ?: ""
        return Page(title, extract, thumb?.ifBlank { null },
            page?.ifBlank { null } ?: "https://$lang.wikipedia.org/wiki/" +
                enc(title.replace(' ', '_')).replace("+", "%20"), lang,
            description, type)
    }

    // لینک‌های جستجو؛ همیشه معتبرند حتی اگر صفحهٔ ویکی‌پدیا پیدا نشود
    fun imdbSearchUrl(title: String, year: Int?): String =
        "https://www.imdb.com/find/?q=" + enc(title + (year?.let { " $it" } ?: ""))

    fun youtubeSearchUrl(query: String): String =
        "https://www.youtube.com/results?search_query=" + enc(query)

    fun spotifySearchUrl(query: String): String =
        "https://open.spotify.com/search/" + enc(query)

    fun wikiSearchPageUrl(lang: String, query: String): String =
        "https://$lang.wikipedia.org/w/index.php?search=" + enc(query)

    private fun get(url: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", "VibePlayer/1.16.1 (Android)")
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) null
            else conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
        } catch (e: Exception) {
            AppLog.w("AI", "ویکی‌پدیا: ${e.javaClass.simpleName} ${e.message ?: ""}")
            null
        } finally { conn?.disconnect() }
    }

    enum class Kind { ARTIST, MOVIE }

    private val musicianWords = listOf("singer", "musician", "songwriter",
        "composer", "rapper", "vocalist", "خواننده", "موسیقی‌دان", "موسیقیدان",
        "آهنگساز", "ترانه‌سرا", "ترانه سرا", "گروه موسیقی", "رپر")
    private val filmWords = listOf("film", "television series", "tv series",
        "animated series", "فیلم", "سریال", "مجموعهٔ تلویزیونی",
        "مجموعه تلویزیونی")

    /**
     * تأیید صفحه (۱٫۱۶٫۲): صفحهٔ ابهام‌زدایی هرگز قبول نیست و متن صفحه
     * باید خواننده/موسیقی‌دان (برای هنرمند) یا فیلم/سریال (برای فیلم)
     * بودنش را نشان بدهد؛ وگرنه عکس نشان داده نمی‌شود تا مثل «Habib»
     * تصویر نامربوط نیاید. خالص و قابل تست.
     */
    fun isVerified(page: Page, kind: Kind): Boolean {
        if (page.type.equals("disambiguation", true)) return false
        val text = (page.title + " " + page.description + " " + page.extract)
            .lowercase()
        if ("disambiguation" in text || "ابهام‌زدایی" in text) return false
        val words = if (kind == Kind.ARTIST) musicianWords else filmWords
        return words.any { it in text }
    }

    /** پرس‌وجوی جستجوی ویکی‌پدیا با واژهٔ ابهام‌زدا */
    fun disambiguatedQuery(query: String, kind: Kind, lang: String): String =
        if (kind == Kind.ARTIST)
            query + if (lang == "fa") " خواننده" else " singer"
        else query

    /**
     * تطابق دقیق عنوان صفحهٔ فیلم/سریال با نام فایل (۱٫۱۶٫۳): پسوند
     * پرانتزی مثل «(film)» یا «(2026 film)» کنار می‌رود، اما خود عنوان
     * باید دقیقاً همان باشد و سالِ داخل پسوند هم با سال فایل بخواند
     * (حداکثر یک سال اختلاف اکران). جستجوی «Project Hail Mary 2026
     * film» صفحهٔ The Odyssey را آورده بود؛ آن دیگر قبول نیست.
     */
    fun titleMatches(title: String, pageTitle: String, year: Int? = null): Boolean {
        val suffixYear = Regex("\\((\\d{4})[^)]*\\)").find(pageTitle)
            ?.groupValues?.get(1)?.toIntOrNull()
        if (year != null && suffixYear != null &&
            kotlin.math.abs(suffixYear - year) > 1) return false
        fun base(s: String): String {
            var t = s.trim()
            while (true) {
                val stripped = t.replace(Regex("\\s*\\([^)]*\\)\\s*$"), "").trim()
                if (stripped == t) break
                t = stripped
            }
            return Deezer.normalize(t).removePrefix("the ").trim()
        }
        val a = base(title); val b = base(pageTitle)
        return a.isNotBlank() && a == b
    }

    private val pageCache = mutableMapOf<String, Page?>()

    /**
     * جستجو + خلاصه با تأیید نوع صفحه؛ چند نتیجه بررسی می‌شود و اولین
     * صفحهٔ تأییدشده برمی‌گردد. هیچ‌کدام تأیید نشد = null (بدون عکس).
     */
    fun fetchVerified(query: String, langFa: Boolean, kind: Kind,
                      exactTitle: String? = null, year: Int? = null): Page? {
        val key = kind.name + "|" + query.lowercase() + "|" +
            (exactTitle?.lowercase() ?: "") + "|" + (year ?: "")
        synchronized(pageCache) { if (pageCache.containsKey(key)) return pageCache[key] }
        var result: Page? = null
        outer@ for (lang in langOrder(query, langFa)) {
            // فیلم/سریال: جستجوی عنوان دقیق داخل گیومه، نه «نام + سال + film»
            val q = if (exactTitle != null) "\"$exactTitle\""
                else disambiguatedQuery(query, kind, lang)
            val searchJson = get(searchUrl(lang, q)) ?: continue
            for (title in parseSearchTitles(searchJson)) {
                if (exactTitle != null && !titleMatches(exactTitle, title, year)) {
                    AppLog.w("AI", "ویکی‌پدیا رد شد (عنوان نمی‌خواند): $title")
                    continue
                }
                val summaryJson = get(summaryUrl(lang, title)) ?: continue
                val page = parseSummary(summaryJson, lang) ?: continue
                if (exactTitle != null &&
                    !titleMatches(exactTitle, page.title, year)) {
                    AppLog.w("AI", "ویکی‌پدیا رد شد (عنوان صفحه نمی‌خواند): ${page.title}")
                    continue
                }
                if (isVerified(page, kind)) { result = page; break@outer }
                AppLog.w("AI", "ویکی‌پدیا رد شد (نوع صفحه تأیید نشد): ${page.title}")
            }
        }
        synchronized(pageCache) { pageCache[key] = result }
        AppLog.i("AI", "ویکی‌پدیا تأییدشده ($kind): ${result?.title ?: "—"}")
        return result
    }

    /** جستجو + خلاصه؛ از نخ پس‌زمینه. نتیجه null یعنی پیدا نشد/شبکه نبود. */
    fun fetch(query: String, langFa: Boolean): Page? {
        for (lang in langOrder(query, langFa)) {
            val searchJson = get(searchUrl(lang, query)) ?: continue
            val title = parseSearchTitle(searchJson) ?: continue
            val summaryJson = get(summaryUrl(lang, title)) ?: continue
            val page = parseSummary(summaryJson, lang) ?: continue
            AppLog.i("AI", "ویکی‌پدیا ($lang): ${page.title} " +
                "عکس=${page.thumbnailUrl != null}")
            return page
        }
        AppLog.w("AI", "ویکی‌پدیا برای «$query» نتیجه‌ای نداد")
        return null
    }

    fun fetchAsync(query: String, langFa: Boolean, onResult: (Page?) -> Unit) {
        Thread {
            val page = fetch(query, langFa)
            android.os.Handler(android.os.Looper.getMainLooper()).post { onResult(page) }
        }.apply { isDaemon = true; name = "vibe-wiki" }.start()
    }
}


/**
 * عکس خواننده از Deezer (۱٫۱۶٫۲، اصلاح عکس اشتباه «Habib»): API عمومی
 * بدون کلید؛ فقط وقتی نام نتیجه با نام خواننده دقیق/نزدیک باشد قبول
 * است، وگرنه عکس نشان داده نمی‌شود. ویکی‌پدیا پشتیبانِ تأییدشده است.
 */
object Deezer {
    data class Artist(val name: String, val pictureUrl: String?, val link: String?)

    fun searchUrl(artist: String): String =
        "https://api.deezer.com/search/artist?q=" + Wikipedia.enc(artist)

    /** نرمال‌سازی نام برای مقایسه: حروف کوچک، بدون نشانه و فاصلهٔ اضافه */
    fun normalize(name: String): String =
        java.text.Normalizer.normalize(name.lowercase().trim(),
            java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    /** تطبیق دقیق/نزدیک نام خواننده با نتیجه؛ خالص و قابل تست */
    fun nameMatches(query: String, candidate: String): Boolean {
        val q = normalize(query); val c = normalize(candidate)
        if (q.isBlank() || c.isBlank()) return false
        if (q == c) return true
        // زیرمجموعهٔ واژه‌ای: «Habib» با «Habib Mohebian» و برعکس
        val qt = q.split(' ').toSet(); val ct = c.split(' ').toSet()
        if (qt.all { it in ct } || ct.all { it in qt }) return true
        // شباهت ویرایشی برای غلط‌های کوچک تایپی
        val dist = levenshtein(q, c)
        val maxLen = maxOf(q.length, c.length)
        return maxLen >= 7 && dist <= 2 && dist * 7 <= maxLen
    }

    private fun levenshtein(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1); cur[0] = i
            for (j in 1..b.length) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1,
                    prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            prev = cur
        }
        return prev[b.length]
    }

    /** عکس جای‌نگهدار خالی Deezer (شناسهٔ خالی در مسیر) قبول نیست */
    fun usablePicture(url: String?): String? =
        url?.trim()?.ifBlank { null }
            ?.takeIf { it.startsWith("http") && "/artist//" !in it }

    /** خواندن نتیجه‌های جستجوی هنرمند Deezer؛ خالص و قابل تست */
    fun parseArtists(json: String): List<Artist> {
        val out = mutableListOf<Artist>()
        // هر نتیجه با "id": شروع می‌شود؛ نام و عکس‌ها داخل همان برش‌اند
        val chunks = json.split("\"id\":").drop(1)
        for (chunk in chunks) {
            val name = AiProtocol.jsonStringAfter(chunk, "name")?.first
                ?.trim()?.ifBlank { null } ?: continue
            val pic = usablePicture(
                AiProtocol.jsonStringAfter(chunk, "picture_xl")?.first
                    ?: AiProtocol.jsonStringAfter(chunk, "picture_big")?.first
                    ?: AiProtocol.jsonStringAfter(chunk, "picture_medium")?.first)
            val link = AiProtocol.jsonStringAfter(chunk, "link")?.first
            out.add(Artist(name, pic, link))
        }
        return out
    }

    /** اولین نتیجهٔ هم‌نام با عکس قابل‌استفاده */
    fun pick(query: String, artists: List<Artist>): Artist? =
        artists.firstOrNull { nameMatches(query, it.name) && it.pictureUrl != null }

    private val cache = mutableMapOf<String, Artist?>()

    fun fetch(artist: String): Artist? {
        val key = normalize(artist)
        synchronized(cache) { if (cache.containsKey(key)) return cache[key] }
        var result: Artist? = null
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(searchUrl(artist)).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000; readTimeout = 20_000
                setRequestProperty("User-Agent", "VibePlayer/1.16.2 (Android)")
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode in 200..299) {
                val json = conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
                result = pick(artist, parseArtists(json))
            }
        } catch (e: Exception) {
            AppLog.w("AI", "Deezer: ${e.javaClass.simpleName} ${e.message ?: ""}")
        } finally { conn?.disconnect() }
        synchronized(cache) { cache[key] = result }
        AppLog.i("AI", "Deezer برای «$artist»: ${result?.name ?: "بدون تطبیق"}")
        return result
    }
}

/**
 * پوستر فیلم/سریال از منبع معتبر با تطابق دقیق (۱٫۱۶٫۳، اصلاح پوستر
 * The Odyssey برای Project Hail Mary): فیلم از iTunes Search API
 * (بدون کلید، artwork رسمی Apple TV) و سریال از TVMaze؛ فقط وقتی
 * عنوان دقیقاً همان نام فایل باشد و سال هم بخواند (حداکثر یک سال
 * اختلاف اکران جشنواره/عمومی). تطابق قطعی نبود = بدون پوستر؛
 * ویکی‌پدیا پشتیبانِ عنوان‌دقیق است.
 */
object MoviePoster {
    data class Poster(val title: String, val year: Int?,
                      val imageUrl: String, val link: String?, val source: String)

    fun itunesSearchUrl(title: String): String =
        "https://itunes.apple.com/search?term=" + Wikipedia.enc(title) +
            "&media=movie&entity=movie&limit=25"

    fun tvmazeSearchUrl(title: String): String =
        "https://api.tvmaze.com/search/shows?q=" + Wikipedia.enc(title)

    /** عنوان نرمال برای مقایسهٔ دقیق (بدون the اول) */
    fun normTitle(title: String): String =
        Deezer.normalize(title).removePrefix("the ").trim()

    /** بزرگ‌کردن artwork آی‌تونز از 100x100 به 600x600 */
    fun upscaleArtwork(url: String): String =
        url.replace(Regex("\\d+x\\d+bb"), "600x600bb")

    private fun yearOf(date: String?): Int? =
        date?.trim()?.take(4)?.toIntOrNull()

    /** خواندن نتیجه‌های فیلم iTunes؛ خالص و قابل تست */
    fun parseItunes(json: String): List<Poster> {
        val out = mutableListOf<Poster>()
        for (chunk in json.split("\"wrapperType\"").drop(1)) {
            val kind = AiProtocol.jsonStringAfter(chunk, "kind")?.first
            if (kind != null && kind != "feature-movie") continue
            val name = AiProtocol.jsonStringAfter(chunk, "trackName")?.first
                ?.trim()?.ifBlank { null } ?: continue
            val art = AiProtocol.jsonStringAfter(chunk, "artworkUrl100")?.first
                ?.trim()?.ifBlank { null } ?: continue
            out.add(Poster(name,
                yearOf(AiProtocol.jsonStringAfter(chunk, "releaseDate")?.first),
                upscaleArtwork(art),
                AiProtocol.jsonStringAfter(chunk, "trackViewUrl")?.first,
                "Apple TV (iTunes)"))
        }
        return out
    }

    /** خواندن نتیجه‌های سریال TVMaze؛ خالص و قابل تست */
    fun parseTvmaze(json: String): List<Poster> {
        val out = mutableListOf<Poster>()
        for (chunk in json.split("\"show\":").drop(1)) {
            val name = AiProtocol.jsonStringAfter(chunk, "name")?.first
                ?.trim()?.ifBlank { null } ?: continue
            val imgAt = chunk.indexOf("\"image\"")
            if (imgAt < 0) continue
            val img = (AiProtocol.jsonStringAfter(chunk, "original", imgAt)?.first
                ?: AiProtocol.jsonStringAfter(chunk, "medium", imgAt)?.first)
                ?.trim()?.ifBlank { null } ?: continue
            out.add(Poster(name,
                yearOf(AiProtocol.jsonStringAfter(chunk, "premiered")?.first),
                img,
                AiProtocol.jsonStringAfter(chunk, "url")?.first,
                "TVMaze"))
        }
        return out
    }

    /**
     * انتخاب پوستر فقط با عنوان دقیق + سال خوانا؛ سال نامعلوم و چند
     * هم‌نام با سال‌های متفاوت (بازسازی) هم رد می‌شود تا اشتباه نیاید.
     */
    fun pick(title: String, year: Int?, candidates: List<Poster>): Poster? {
        val exact = candidates.filter { normTitle(it.title) == normTitle(title) }
        if (exact.isEmpty()) return null
        if (year != null) return exact.firstOrNull {
            it.year != null && kotlin.math.abs(it.year - year) <= 1
        }
        val years = exact.mapNotNull { it.year }.distinct()
        return if (years.size > 1) null else exact.first()
    }

    private val cache = mutableMapOf<String, Poster?>()

    private fun get(url: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000; readTimeout = 20_000
                setRequestProperty("User-Agent", "VibePlayer/1.16.3 (Android)")
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) null
            else conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
        } catch (e: Exception) {
            AppLog.w("AI", "پوستر: ${e.javaClass.simpleName} ${e.message ?: ""}")
            null
        } finally { conn?.disconnect() }
    }

    fun fetch(title: String, year: Int?, isSeries: Boolean): Poster? {
        val key = normTitle(title) + "|" + (year ?: "") + "|" + isSeries
        synchronized(cache) { if (cache.containsKey(key)) return cache[key] }
        val result = if (isSeries) {
            get(tvmazeSearchUrl(title))?.let { pick(title, year, parseTvmaze(it)) }
        } else {
            get(itunesSearchUrl(title))?.let { pick(title, year, parseItunes(it)) }
        }
        synchronized(cache) { cache[key] = result }
        AppLog.i("AI", "پوستر «$title»${year?.let { " ($it)" } ?: ""}: " +
            (result?.let { "${it.title} (${it.year}) از ${it.source}" }
                ?: "تطابق دقیق پیدا نشد"))
        return result
    }
}

/** جهت انیمیشن تعویض آهنگ؛ خالص و قابل تست (۱٫۱۶٫۱) */
object TrackChange {
    /**
     * جهت حرکت: راهنمای صریح کاربر (دکمهٔ بعدی/قبلی/سوایپ/صف) مقدم است؛
     * وگرنه از روی شاخص صف حدس زده می‌شود. پخش خودکار و شافل هم «بعدی»
     * حساب می‌شوند چون آهنگ تازه از سمت بعدی می‌آید.
     */
    fun direction(hint: Int, indexNow: Int, lastIndex: Int, auto: Boolean,
                  queueSize: Int = 0): Int = when {
        hint != 0 -> if (hint > 0) 1 else -1
        // تکرار همه: از آخرین آهنگ به اولی هم «بعدی» است
        queueSize > 1 && lastIndex == queueSize - 1 && indexNow == 0 -> 1
        auto -> 1
        indexNow > lastIndex -> 1
        indexNow < lastIndex -> -1
        else -> 1
    }

    /** جابه‌جایی افقی ورود (dp) با توجه به جهت رابط */
    fun fromXDp(direction: Int, isEn: Boolean): Float =
        direction * if (isEn) 48f else -48f
}

/**
 * محتوای شیت AI با دو بخش جدا (۱٫۱۶٫۱): تب «اطلاعات» (عکس/واقعیت‌ها/
 * لینک‌ها) و تب «چت» (گفتگوی پرسش و پاسخ). هر دو بخش در سلسله‌مراتب
 * می‌مانند تا وضعیتشان (متن، گفتگو، ورودی) هنگام جابه‌جایی حفظ شود.
 */

private val posterCache = mutableMapOf<String, android.graphics.Bitmap>()

/** بارگذاری عکس پوستر/خواننده با کش حافظه؛ خطا = جای‌نگهدار می‌ماند */
private fun loadPoster(url: String, poster: ImageView) {
    synchronized(posterCache) { posterCache[url] }?.let { bmp ->
        poster.setPadding(0, 0, 0, 0); poster.setImageBitmap(bmp); return
    }
    Thread {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000; readTimeout = 20_000
                setRequestProperty("User-Agent", "VibePlayer/1.16.2 (Android)")
            }
            val bmp = BitmapFactory.decodeStream(conn.inputStream)
            if (bmp != null) {
                synchronized(posterCache) {
                    if (posterCache.size > 24) posterCache.clear()
                    posterCache[url] = bmp
                }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    poster.setPadding(0, 0, 0, 0)
                    poster.setImageBitmap(bmp)
                    Motion.fadeSlideIn(poster, fromYDp = 8f, dur = 300)
                }
            }
        } catch (e: Exception) {
            AppLog.w("AI", "گرفتن عکس ناموفق: ${e.javaClass.simpleName}")
        } finally { conn?.disconnect() }
    }.apply { isDaemon = true }.start()
}

fun Context.aiTabsContent(
    prefs: Prefs,
    infoTabTitle: String,
    heading: String,
    subheading: String,
    wikiQuery: String?,
    photoKind: Wikipedia.Kind = Wikipedia.Kind.MOVIE,
    mediaTitle: String? = null,
    mediaYear: Int? = null,
    mediaIsSeries: Boolean = false,
    infoPrompt: String?,
    chatHint: String,
    chatContextNote: String,
    noKeyText: String,
    links: List<Pair<String, String>>,
    extraInfo: ((LinearLayout) -> Unit)? = null,
    onSettings: () -> Unit
): LinearLayout {
    val ctx = this
    val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    val langFa = !L10n.isEn

    // ---------- بخش اطلاعات ----------
    val infoPane = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    val headRow = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = L10n.dir
    }
    val poster = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = roundedBg(Palette.teal, WinUi.CARD_RADIUS, ctx)
        clipToOutline = true
        outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        layoutParams = LinearLayout.LayoutParams(dp(104f), dp(148f))
            .apply { marginEnd = dp(14f) }
        setImageDrawable(icon(R.drawable.ic_movie, Palette.mustardBright))
        setPadding(dp(26f), dp(26f), dp(26f), dp(26f))
        visibility = if (wikiQuery == null) View.GONE else View.VISIBLE
    }
    headRow.addView(poster)
    val headTexts = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
    }
    headTexts.addView(label(heading, 19f, Palette.text, bold = true,
        translate = false).apply { maxLines = 3 })
    if (subheading.isNotBlank()) headTexts.addView(
        label(subheading, 13.5f, Palette.textDim, translate = false)
            .apply { setPadding(0, dp(4f), 0, 0) })
    val wikiStatus = label(
        if (wikiQuery == null) "" else "در حال گرفتن عکس و لینک…",
        12.5f, Palette.textDim).apply { setPadding(0, dp(8f), 0, 0) }
    headTexts.addView(wikiStatus)
    headRow.addView(headTexts)
    infoPane.addView(headRow)

    // چیپ‌های لینک قابل باز شدن در مرورگر
    val linkRow = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutDirection = L10n.dir
        setPadding(0, dp(12f), 0, dp(2f))
    }
    fun addLinkChip(title: String, url: String) {
        val chip = label(title, 13f, Palette.text, bold = true).apply {
            background = ripple(ctx, glassBg(ctx, 999f), 999f)
            setPadding(dp(14f), dp(9f), dp(14f), dp(9f))
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(-2, -2)
                .apply { marginEnd = dp(8f) }
            Motion.pressable(this, 0.95f)
            setOnClickListener {
                try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (e: Exception) {
                    Toast.makeText(ctx, L10n.t("مرورگر باز نشد"),
                        Toast.LENGTH_SHORT).show()
                }
            }
        }
        linkRow.addView(chip)
    }
    links.forEach { (t, u) -> addLinkChip(t, u) }
    val linkScroll = HorizontalScrollView(ctx).apply {
        isHorizontalScrollBarEnabled = false
        addView(linkRow)
    }
    infoPane.addView(linkScroll)

    val infoAnswer = label("", 14.5f, Palette.text, translate = false).apply {
        setLineSpacing(0f, 1.45f)
        setTextIsSelectable(true)
        background = glassBg(ctx, WinUi.CARD_RADIUS)
        setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        layoutParams = LinearLayout.LayoutParams(-1, -2)
            .apply { topMargin = dp(10f) }
    }
    infoPane.addView(infoAnswer)
    extraInfo?.invoke(infoPane)

    // ---------- بخش چت ----------
    val chatPane = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
    }
    val chatHistory = mutableListOf<AiMessage>()
    val chatText = label(
        if (AiClient.hasKey(prefs)) "درباره‌اش هر سؤالی داری بپرس."
        else noKeyText,
        14.5f, Palette.text).apply {
        setLineSpacing(0f, 1.45f)
        setTextIsSelectable(true)
        background = glassBg(ctx, WinUi.CARD_RADIUS)
        setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
    }
    chatPane.addView(chatText)
    if (AiClient.hasKey(prefs)) {
        val input = EditText(ctx).apply {
            hint = L10n.t(chatHint)
            setHintTextColor(Palette.textFaint)
            setTextColor(Palette.text)
            textSize = 14.5f
            typeface = Fonts.regular(ctx)
            layoutDirection = L10n.dir
            background = glassBg(ctx, WinUi.CARD_RADIUS)
            setPadding(dp(14f), dp(11f), dp(14f), dp(11f))
            maxLines = 3
        }
        val askRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            setPadding(0, dp(12f), 0, 0)
        }
        askRow.addView(input, LinearLayout.LayoutParams(0, -2, 1f)
            .apply { marginEnd = dp(10f) })
        askRow.addView(iconButton(R.drawable.ic_send, 48f, 24f,
            Palette.mustardBright) {
            val q = input.text.toString().trim()
            if (q.isEmpty()) return@iconButton
            input.setText("")
            val shown = chatText.text.toString()
            chatText.text = ((if (chatHistory.isEmpty()) "" else shown + "\n\n") +
                L10n.t("پرسش تو:") + " " + q + "\n\n" +
                L10n.t("در حال نوشتن…")).trim()
            chatHistory.add(AiMessage("user", q + "\n" + chatContextNote))
            val messages = listOf(AiMessage("system", AiPrompts.system(langFa))) +
                chatHistory.takeLast(16)
            AiClient.chatAsync(prefs, messages) { result ->
                val base = chatText.text.toString()
                    .removeSuffix(L10n.t("در حال نوشتن…")).trim()
                when (result) {
                    is AiClient.Result.Ok -> {
                        chatHistory.add(AiMessage("assistant", result.text))
                        chatText.text = base + "\n\n" + result.text
                    }
                    is AiClient.Result.Err -> chatText.text = base + "\n\n" +
                        AiClient.errorText(result.kind, result.detail)
                }
            }
        }.apply { contentDescription = L10n.t("ارسال") })
        chatPane.addView(askRow)
    } else {
        chatPane.addView(pillButton("تنظیمات دستیار", R.drawable.ic_settings) {
            onSettings()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
                .apply { topMargin = dp(12f) }
        })
    }

    // ---------- دکمه‌های انتخابی بالا: اطلاعات | چت ----------
    val segmented = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutDirection = L10n.dir
        background = glassBg(ctx, 999f)
        setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        layoutParams = LinearLayout.LayoutParams(-1, -2)
            .apply { bottomMargin = dp(14f) }
    }
    var selectedTab = 0
    lateinit var tabInfo: TextView
    lateinit var tabChat: TextView
    fun styleTabs() {
        for ((i, tab) in listOf(tabInfo, tabChat).withIndex()) {
            val selected = i == selectedTab
            tab.background = if (selected)
                roundedBg(Palette.mustard, 999f, ctx) else null
            tab.setTextColor(if (selected) 0xFF1A1405.toInt() else Palette.text)
        }
    }
    fun selectTab(index: Int) {
        if (index == selectedTab) return
        selectedTab = index
        styleTabs()
        val show = if (index == 0) infoPane else chatPane
        val hide = if (index == 0) chatPane else infoPane
        hide.visibility = View.GONE
        show.visibility = View.VISIBLE
        Motion.fadeSlideIn(show,
            fromXDp = TrackChange.fromXDp(if (index == 1) 1 else -1, L10n.isEn) * 0.5f,
            fromYDp = 0f, dur = 260)
        AppLog.i("AI", "تب شیت AI: " + if (index == 0) "اطلاعات" else "چت")
    }
    fun makeTab(title: String, index: Int): TextView =
        label(title, 14.5f, Palette.text, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            Motion.pressable(this, 0.97f)
            setOnClickListener { selectTab(index) }
        }
    tabInfo = makeTab(infoTabTitle, 0)
    tabChat = makeTab("چت", 1)
    segmented.addView(tabInfo)
    segmented.addView(tabChat)
    styleTabs()
    root.addView(segmented)
    root.addView(infoPane)
    root.addView(chatPane)

    // ---------- گرفتن اطلاعات: عکس/لینک واقعی + مدل (متن) ----------
    // خواننده: عکس اول از Deezer با تطبیق نام، ویکی‌پدیا فقط تأییدشده؛
    // فیلم/سریال: پوستر اول از iTunes/TVMaze با عنوان دقیق و سال خوانا،
    // ویکی‌پدیا فقط با عنوان دقیق صفحه. هیچ‌کدام تأیید نشد = بدون عکس،
    // هرگز عکس اشتباه (۱٫۱۶٫۲ و ۱٫۱۶٫۳).
    if (wikiQuery != null) {
        Thread {
            val deezer = if (photoKind == Wikipedia.Kind.ARTIST)
                Deezer.fetch(wikiQuery) else null
            val moviePoster = if (photoKind == Wikipedia.Kind.MOVIE &&
                mediaTitle != null)
                MoviePoster.fetch(mediaTitle, mediaYear, mediaIsSeries) else null
            val page = Wikipedia.fetchVerified(wikiQuery, langFa, photoKind,
                exactTitle = if (photoKind == Wikipedia.Kind.MOVIE)
                    mediaTitle else null,
                year = mediaYear)
            val photoUrl = deezer?.pictureUrl ?: moviePoster?.imageUrl
                ?: page?.thumbnailUrl
            val source = when {
                deezer?.pictureUrl != null && page != null -> "منبع عکس: Deezer، لینک: ویکی‌پدیا"
                deezer?.pictureUrl != null -> "منبع عکس: Deezer"
                moviePoster != null && page != null ->
                    "منبع عکس: ${moviePoster.source}، لینک: ویکی‌پدیا"
                moviePoster != null -> "منبع عکس: ${moviePoster.source}"
                page?.thumbnailUrl != null -> "منبع عکس و لینک: ویکی‌پدیا"
                page != null -> "منبع لینک: ویکی‌پدیا"
                else -> null
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (source == null) {
                    wikiStatus.text = L10n.t(
                        "عکس تأییدشده‌ای پیدا نشد؛ لینک‌های جستجو پایین هست.")
                    poster.visibility = View.GONE
                } else {
                    wikiStatus.text = L10n.t(source)
                    if (page != null) {
                        linkRow.removeAllViews()
                        addLinkChip("ویکی‌پدیا", page.pageUrl)
                        links.forEach { (t, u) -> addLinkChip(t, u) }
                    }
                    if (photoUrl == null) poster.visibility = View.GONE
                    else loadPoster(photoUrl, poster)
                    if (!AiClient.hasKey(prefs) && page != null &&
                        page.extract.isNotBlank() && infoAnswer.text.isBlank()) {
                        infoAnswer.text = page.extract + "\n\n" + L10n.t(noKeyText)
                    }
                }
            }
        }.apply { isDaemon = true; name = "vibe-ai-photo" }.start()
    }
    if (infoPrompt == null) {
        infoAnswer.text = L10n.t(noKeyText)
    } else if (!AiClient.hasKey(prefs)) {
        infoAnswer.text = L10n.t(noKeyText)
        infoPane.addView(pillButton("تنظیمات دستیار", R.drawable.ic_settings) {
            onSettings()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
                .apply { topMargin = dp(12f) }
        })
    } else {
        infoAnswer.text = L10n.t("در حال شناسایی…")
        val messages = listOf(AiMessage("system", AiPrompts.system(langFa)),
            AiMessage("user", infoPrompt))
        AiClient.chatAsync(prefs, messages) { result ->
            when (result) {
                is AiClient.Result.Ok -> infoAnswer.text = result.text
                is AiClient.Result.Err -> infoAnswer.text =
                    AiClient.errorText(result.kind, result.detail)
            }
        }
    }
    return root
}
