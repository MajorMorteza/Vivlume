package com.vivlume.media

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * دستیار هوش مصنوعی با کلید خود کاربر (۱٫۱۴٫۰): Gemini / OpenAI /
 * OpenRouter / سرویس سازگار با OpenAI. کلید فقط روی گوشی و رمزنگاری‌شده
 * با Android Keystore نگه داشته می‌شود و فقط به همان ارائه‌دهنده می‌رود؛
 * هیچ کلیدی در برنامه جاسازی نشده و در لاگ هم نوشته نمی‌شود.
 */
enum class AiProvider(val id: String, val title: String, val defaultModel: String,
                      val defaultBaseUrl: String) {
    GEMINI("gemini", "Google Gemini", "gemini-2.5-flash",
        "https://generativelanguage.googleapis.com/v1beta"),
    OPENAI("openai", "OpenAI", "gpt-4o-mini", "https://api.openai.com/v1"),
    OPENROUTER("openrouter", "OpenRouter", "google/gemini-2.5-flash",
        "https://openrouter.ai/api/v1"),
    META("meta", "Meta (Muse)", "muse-spark-1.3", "https://api.meta.ai/v1"),
    CUSTOM("custom", "سرویس سفارشی", "", "");

    companion object {
        fun byId(id: String): AiProvider = entries.firstOrNull { it.id == id } ?: GEMINI
    }
}

data class AiMessage(val role: String, val text: String) // system|user|assistant

/**
 * اعتبارسنجی آدرس پایهٔ AI (0.0.30): کلید API فقط روی https می‌رود؛
 * http فقط برای localhost/شبکهٔ محلیِ صریح مجاز است تا سرویس محلی
 * (مثل Ollama روی شبکهٔ خانه) نشکند، ولی کلید به اینترنت متن‌باز نرود.
 */
object AiBaseUrl {
    fun isAllowed(raw: String): Boolean {
        val url = raw.trim()
        if (url.isEmpty()) return true
        val uri = try { java.net.URI(url) } catch (_: Exception) { return false }
        val host = uri.host?.lowercase() ?: return false
        return when (uri.scheme?.lowercase()) {
            "https" -> true
            "http" -> isLocalHost(host)
            else -> false
        }
    }

    fun isLocalHost(host: String): Boolean {
        val h = host.lowercase().trim('[', ']')
        if (h == "localhost" || h == "::1" || h.endsWith(".local")) return true
        val parts = h.split('.').map { it.toIntOrNull() }
        if (parts.size != 4 || parts.any { it == null || it !in 0..255 }) return false
        val a = parts[0]!!; val b = parts[1]!!
        return a == 127 || a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168)
    }
}

object AiPrompts {
    fun system(langFa: Boolean): String =
        (if (langFa)
            "تو دستیار هوش مصنوعی داخل Vivlume هستی، یک پخش‌کنندهٔ ویدیو و موسیقی. " +
            "به فارسی و کوتاه و روشن جواب بده. قابلیت‌های برنامه: پخش محلی و استریم URL و دانلود چندرشته‌ای، " +
            "موسیقی آزمایشی، سه سبک رابط WinUI 3 و Pixel UI و Liquid Glass، هفت پالت و حالت شب/روز، " +
            "تنظیم روشنایی/کنتراست/اشباع، ۳۶ پریست LUT و فایل .cube، شارپنینگ CAS، زیرنویس و صدا و تأخیرشان، " +
            "انتخاب دیکدر HW/SW فقط در منوی پلیر، گاوصندوق رمزنگاری‌شده با PIN، و ارسال آنلاین لاگ. " +
            "اگر کاربر راهنمای تنظیمات خواست، مسیر دقیق منو را بگو. دربارهٔ فیلم‌ها بدون اسپویل جواب بده مگر کاربر صریحاً اسپویل بخواهد و اول هشدار بده."
        else
            "You are the AI assistant inside Vivlume, a video and music player. " +
            "Answer briefly and clearly in English. App features: local playback, URL streaming and multi-thread download, " +
            "experimental music, three UI styles (WinUI 3, Pixel UI, Liquid Glass), seven palettes and dark/light modes, " +
            "brightness/contrast/saturation, 36 LUT presets and .cube files, CAS sharpening, subtitles/audio with delays, " +
            "HW/SW decoder choice only in the player menu, PIN-encrypted vault, and online log sending. " +
            "For settings help give the exact menu path. Avoid movie spoilers unless explicitly asked, and warn first.")

    fun movieInfo(info: AiFilename.Info, langFa: Boolean): String {
        val what = buildString {
            append(info.title)
            if (info.year != null) append(" (${info.year})")
            if (info.season != null && info.episode != null)
                append(" season ${info.season} episode ${info.episode}")
        }
        return if (langFa)
            "نام فایل در حال پخش «${info.rawName}» است و به نظر می‌رسد «$what» باشد. " +
            "اگر شناسایی مطمئن نیست اول بپرس منظورت همین است؟ و اطلاعات اشتباه نده. " +
            "در غیر این صورت با تیترهای کوتاه بده: خلاصهٔ داستان بدون اسپویل، ژانر، کارگردان و بازیگران اصلی، " +
            "امتیازها اگر می‌دانی، و چند نکتهٔ جالب. اگر سریال است دربارهٔ همان قسمت هم بگو. " +
            "اگر چیزی را نمی‌دانی صادقانه بگو نمی‌دانم و حدس نزن. لینک یا آدرس اینترنتی ننویس؛ عکس و لینک جدا از ویکی‌پدیا می‌آید."
        else
            "The playing file is named \"${info.rawName}\" and appears to be \"$what\". " +
            "If identification is uncertain, first ask whether that is the right title and do not give wrong info. " +
            "Otherwise give short headed sections: spoiler-free summary, genre, director and main cast, " +
            "ratings if known, and a few interesting facts. For a series, cover that episode too. " +
            "If you do not know something, say so honestly instead of guessing. Do not write links or URLs; poster and links come separately from Wikipedia."
    }

    fun artistInfo(artist: String, songTitle: String, langFa: Boolean): String =
        if (langFa)
            "خوانندهٔ آهنگ در حال پخش «$artist» است (آهنگ: «$songTitle»). " +
            "اگر این خواننده را نمی‌شناسی یا نام مبهم است صادقانه بگو و اطلاعات اشتباه نده. " +
            "در غیر این صورت با تیترهای کوتاه بده: بیوگرافی کوتاه، سبک و سال‌های فعالیت، " +
            "آثار و آلبوم‌های معروف، و چند نکتهٔ جالب. لینک یا آدرس اینترنتی ننویس؛ " +
            "عکس و لینک جدا از ویکی‌پدیا می‌آید."
        else
            "The playing song's artist is \"$artist\" (song: \"$songTitle\"). " +
            "If you do not know this artist or the name is ambiguous, say so honestly " +
            "instead of giving wrong info. Otherwise give short headed sections: " +
            "short biography, style and years active, famous works and albums, and a " +
            "few interesting facts. Do not write links or URLs; photo and links come " +
            "separately from Wikipedia."
}

/** شناسایی عنوان فیلم/سریال از نام فایل؛ منطق خالص و قابل تست */
object AiFilename {
    data class Info(val rawName: String, val title: String, val year: Int?,
                    val season: Int?, val episode: Int?, val ambiguous: Boolean)

    private val noise = setOf(
        "1080p", "720p", "480p", "2160p", "4k", "bluray", "blu-ray", "webrip", "web-dl",
        "webdl", "hdrip", "dvdrip", "brrip", "x264", "x265", "h264", "h265", "hevc",
        "aac", "ac3", "dts", "hdr", "hdr10", "remux", "proper", "repack", "extended",
        "uncut", "yts", "rarbg", "galaxyrg", "10bit", "5.1", "7.1", "atmos", "nf",
        "amzn", "hmax", "dsnp", "atvp", "subbed", "dubbed", "farsi", "persian")
    private val generic = setOf("video", "movie", "film", "vid", "clip", "download",
        "file", "output", "recording", "screen", "unknown", "untitled")

    fun parse(raw: String): Info {
        val name = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        val noExt = name.replace(Regex("(?i)\\.(mkv|mp4|avi|mov|webm|m4v|ts|mpg|mpeg|wmv|flv)$"), "")
        val seasonEp = Regex("(?i)[ ._-]S(\\d{1,2})[ ._-]?E(\\d{1,3})\\b").find(noExt)
            ?: Regex("(?i)\\bS(\\d{1,2})E(\\d{1,3})\\b").find(noExt)
        val yearMatch = Regex("\\b(19\\d{2}|20\\d{2})\\b").find(noExt)
        var cut = noExt.length
        seasonEp?.let { cut = minOf(cut, it.range.first) }
        yearMatch?.let { if (it.range.first > 0) cut = minOf(cut, it.range.first) }
        val head = noExt.substring(0, cut)
        val tokens = head.replace(Regex("[._]+"), " ")
            .replace(Regex("[\\[\\]()]"), " ")
            .split(Regex("\\s+")).map { it.trim('-', ' ') }.filter { it.isNotEmpty() }
        val kept = tokens.takeWhile { it.lowercase() !in noise }
            .filter { it.lowercase() !in noise }
        val title = kept.joinToString(" ").trim()
        val ambiguous = title.length < 3 || title.lowercase() in generic ||
            kept.all { it.all { c -> c.isDigit() } }
        return Info(name, title.ifBlank { noExt }, yearMatch?.value?.toIntOrNull(),
            seasonEp?.groupValues?.get(1)?.toIntOrNull(),
            seasonEp?.groupValues?.get(2)?.toIntOrNull(), ambiguous)
    }
}

/** ساخت بدنهٔ درخواست و خواندن پاسخ هر ارائه‌دهنده؛ خالص و قابل تست */
object AiProtocol {
    fun endpoint(provider: AiProvider, baseUrl: String, model: String): String {
        val base = baseUrl.trim().trimEnd('/')
        return if (provider == AiProvider.GEMINI)
            "$base/models/$model:generateContent"
        else "$base/chat/completions"
    }

    /** گریز رشتهٔ JSON (نقل‌قول، بک‌اسلش، کنترل‌ها) */
    fun esc(s: String): String = buildString {
        for (c in s) when (c) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
        }
    }

    /** کلید ثابت کش پیشوند OpenAI؛ با عوض‌شدن سیستم‌پرامپت عوض شود */
    const val PROMPT_CACHE_KEY = "vivlume-assistant-v1"

    /**
     * بدنهٔ درخواست با کش‌کردن پرامپت (۱٫۱۵٫۳، درخواست مرتضی): بخش ثابت
     * (سیستم‌پرامپت) همیشه اول و بایت‌به‌بایت پایدار می‌آید و بخش متغیر
     * (گفتگو و سؤال کاربر) آخر، تا پیشوند ثابت از کش خوانده شود و هر بار
     * از اول پردازش نشود. هیچ تاریخ/ساعت/مقدار متغیری در پیشوند نیست.
     * - OpenRouter (سبک Claude): روی بلوک سیستم cache_control ephemeral
     * - OpenAI: کش خودکار پیشوند + prompt_cache_key ثابت
     * - Gemini: systemInstruction اول بدنه برای کش ضمنی
     * - Meta/سفارشی: فقط پیشوند پایدار، بدون فیلد ناشناخته تا سرویس رد نکند
     * useCache=false برای تلاش دوباره وقتی سرویس فیلد کش را رد کند.
     */
    fun requestBody(provider: AiProvider, model: String, messages: List<AiMessage>,
                    useCache: Boolean = true): String {
        // سیستم همیشه اول، بقیه با همان ترتیب گفتگو (سؤال متغیر آخر)
        val ordered = messages.filter { it.role == "system" } +
            messages.filter { it.role != "system" }
        return if (provider == AiProvider.GEMINI) {
            val system = ordered.filter { it.role == "system" }
                .joinToString("\n") { it.text }
            val contents = ordered.filter { it.role != "system" }.joinToString(",") { m ->
                val role = if (m.role == "assistant") "model" else "user"
                "{\"role\":\"$role\",\"parts\":[{\"text\":\"${esc(m.text)}\"}]}"
            }
            buildString {
                append("{")
                if (system.isNotBlank())
                    append("\"systemInstruction\":{\"parts\":[{\"text\":\"${esc(system)}\"}]},")
                append("\"contents\":[$contents]}")
            }
        } else {
            val arr = ordered.joinToString(",") { m ->
                if (useCache && provider == AiProvider.OPENROUTER && m.role == "system")
                    "{\"role\":\"system\",\"content\":[{\"type\":\"text\"," +
                        "\"text\":\"${esc(m.text)}\",\"cache_control\":{\"type\":\"ephemeral\"}}]}"
                else
                    "{\"role\":\"${m.role}\",\"content\":\"${esc(m.text)}\"}"
            }
            buildString {
                append("{\"model\":\"${esc(model)}\",\"messages\":[$arr]")
                if (useCache && provider == AiProvider.OPENAI)
                    append(",\"prompt_cache_key\":\"$PROMPT_CACHE_KEY\"")
                append("}")
            }
        }
    }

    /** آیا خطای ۴۰۰ به فیلد کش مربوط است تا بدون کش دوباره تلاش شود؟ */
    fun isCacheFieldError(httpCode: Int, detail: String): Boolean =
        httpCode == 400 && ("cache" in detail.lowercase())

    /**
     * توکن‌های خوانده‌شده از کش در پاسخ، اگر ارائه‌دهنده گزارش کند؛
     * فقط برای لاگ شمارشی (بدون کلید و بدون متن گفتگو).
     */
    fun parseCachedTokens(json: String): Int? {
        for (key in listOf("cached_tokens", "cache_read_input_tokens",
                           "cachedContentTokenCount")) {
            val m = Regex("\"$key\"\\s*:\\s*(\\d+)").find(json)
            if (m != null) return m.groupValues[1].toIntOrNull()
        }
        return null
    }

    /** خواندن مقدار رشته‌ای JSON بعد از کلید؛ با بازکردن گریزها */
    fun jsonStringAfter(json: String, key: String, from: Int = 0): Pair<String, Int>? {
        val keyAt = json.indexOf("\"$key\"", from)
        if (keyAt < 0) return null
        var i = json.indexOf(':', keyAt + key.length + 2)
        if (i < 0) return null
        i++
        while (i < json.length && json[i].isWhitespace()) i++
        if (i >= json.length || json[i] != '"') return null
        i++
        val sb = StringBuilder()
        while (i < json.length) {
            val c = json[i]
            when {
                c == '"' -> return sb.toString() to (i + 1)
                c == '\\' && i + 1 < json.length -> {
                    when (val e = json[i + 1]) {
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'u' -> {
                            val hex = json.substring(i + 2, minOf(i + 6, json.length))
                            val code = hex.toIntOrNull(16)
                            if (code != null) sb.append(code.toChar()) else sb.append('u')
                            i += 4
                        }
                        else -> sb.append(e)
                    }
                    i += 2
                }
                else -> { sb.append(c); i++ }
            }
        }
        return null
    }

    fun parseReply(provider: AiProvider, json: String): String? {
        return if (provider == AiProvider.GEMINI) {
            // همهٔ بخش‌های text پاسخ اول کنار هم
            val sb = StringBuilder()
            var from = 0
            while (true) {
                val (text, next) = jsonStringAfter(json, "text", from) ?: break
                sb.append(text)
                from = next
                if (sb.length > 200_000) break
            }
            sb.toString().trim().ifBlank { null }
        } else {
            jsonStringAfter(json, "content")?.first?.trim()?.ifBlank { null }
        }
    }

    fun modelsEndpoint(provider: AiProvider, baseUrl: String): String =
        baseUrl.trim().trimEnd('/') + "/models"

    /** پیام خطای خود ارائه‌دهنده از بدنهٔ پاسخ؛ برای نمایش و لاگ (بدون کلید) */
    fun providerErrorMessage(json: String): String? =
        (jsonStringAfter(json, "message")?.first ?: jsonStringAfter(json, "error")?.first)
            ?.trim()?.take(300)?.ifBlank { null }

    private fun allValues(json: String, key: String): List<Pair<String, Int>> {
        val out = mutableListOf<Pair<String, Int>>()
        var from = 0
        while (true) {
            val hit = jsonStringAfter(json, key, from) ?: break
            out.add(hit); from = hit.second
        }
        return out
    }

    /** فهرست مدل‌های چت از پاسخ /models هر ارائه‌دهنده؛ خالص و قابل تست */
    fun parseModels(provider: AiProvider, json: String): List<String> {
        val ids: List<String> = if (provider == AiProvider.GEMINI) {
            val names = allValues(json, "name")
            names.filterIndexed { i, (_, end) ->
                val segEnd = if (i + 1 < names.size) json.lastIndexOf("\"name\"", names[i + 1].second) else json.length
                json.substring(end, maxOf(end, segEnd)).contains("generateContent")
            }.map { it.first.removePrefix("models/") }
        } else {
            allValues(json, "id").map { it.first }
        }
        val filtered = when (provider) {
            AiProvider.OPENAI -> ids.filter { id ->
                val l = id.lowercase()
                (l.startsWith("gpt-") || Regex("^o\\d").containsMatchIn(l)) &&
                    listOf("audio", "image", "embedding", "tts", "whisper", "dall",
                        "realtime", "transcribe", "moderation").none { it in l }
            }
            else -> ids.filter { "embedding" !in it.lowercase() }
        }
        return filtered.map { it.trim() }.filter { it.isNotEmpty() }
            .distinct().sorted()
    }

    /** دسته‌بندی خطا برای پیام روشن به کاربر: key|quota|network|server */
    fun errorKind(httpCode: Int): String = when (httpCode) {
        400, 401, 403 -> "key"
        429 -> "quota"
        in 500..599 -> "server"
        else -> "network"
    }
}

/** رمزنگاری کلید API با Android Keystore (AES-GCM)؛ فقط روی گوشی */
object AiKeyStore {
    private const val ALIAS = "vivlume_ai_key"

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build())
        return gen.generateKey()
    }

    /** قالب ذخیره: base64(iv):base64(cipher) — جدا از رمزنگاری تا قابل تست باشد */
    fun pack(iv: ByteArray, cipher: ByteArray): String =
        java.util.Base64.getEncoder().encodeToString(iv) + ":" +
            java.util.Base64.getEncoder().encodeToString(cipher)

    fun unpack(stored: String): Pair<ByteArray, ByteArray>? = try {
        val parts = stored.split(":", limit = 2)
        if (parts.size != 2) null
        else java.util.Base64.getDecoder().decode(parts[0]) to java.util.Base64.getDecoder().decode(parts[1])
    } catch (e: Exception) { null }

    fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        return pack(cipher.iv, cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    fun decrypt(stored: String): String? {
        if (stored.isBlank()) return null
        val (iv, data) = unpack(stored) ?: return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(data), Charsets.UTF_8)
        } catch (e: Exception) {
            AppLog.w("AI", "خواندن کلید ذخیره‌شده ناموفق بود")
            null
        }
    }
}

object AiClient {
    sealed class Result {
        data class Ok(val text: String) : Result()
        data class Err(val kind: String, val detail: String = "") : Result() // key|quota|network|server|empty
    }

    fun hasKey(prefs: Prefs): Boolean = prefs.aiKeyEnc.isNotBlank()

    /** فراخوانی هم‌زمان؛ از نخ پس‌زمینه صدا زده شود. کلید در لاگ نمی‌آید. */
    fun chat(prefs: Prefs, messages: List<AiMessage>): Result {
        val provider = AiProvider.byId(prefs.aiProvider)
        val key = AiKeyStore.decrypt(prefs.aiKeyEnc) ?: return Result.Err("key")
        val model = prefs.aiModel.ifBlank { provider.defaultModel }
        if (model.isBlank()) return Result.Err("key")
        val base = prefs.aiBaseUrl.ifBlank { provider.defaultBaseUrl }
        if (base.isBlank()) return Result.Err("key")
        if (!AiBaseUrl.isAllowed(base)) return Result.Err("insecure")

        // یک ارسال؛ خروجی (کد HTTP، بدنه) — کلید هرگز در لاگ نمی‌آید
        fun post(useCache: Boolean): Pair<Int, String> {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(AiProtocol.endpoint(provider, base, model))
                    .openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 20_000
                    readTimeout = 90_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    if (provider == AiProvider.GEMINI)
                        setRequestProperty("x-goog-api-key", key)
                    else setRequestProperty("Authorization", "Bearer $key")
                    if (provider == AiProvider.OPENROUTER) {
                        setRequestProperty("HTTP-Referer", "https://vivlume.local")
                        setRequestProperty("X-Title", "Vivlume")
                    }
                }
                conn.outputStream.use {
                    it.write(AiProtocol.requestBody(provider, model, messages, useCache)
                        .toByteArray(Charsets.UTF_8))
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.let {
                    BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText()
                } ?: ""
                return code to body
            } finally {
                conn?.disconnect()
            }
        }

        return try {
            var (code, body) = post(useCache = true)
            // اگر سرویس فیلد کش را رد کرد، همان درخواست بدون کش تکرار شود
            if (AiProtocol.isCacheFieldError(code,
                    AiProtocol.providerErrorMessage(body) ?: body)) {
                AppLog.w("AI", "فیلد کش رد شد provider=${provider.id}؛ تلاش بدون کش")
                val retry = post(useCache = false)
                code = retry.first; body = retry.second
            }
            if (code !in 200..299) {
                val detail = AiProtocol.providerErrorMessage(body) ?: ""
                AppLog.w("AI", "خطای دستیار provider=${provider.id} model=$model HTTP $code: $detail")
                return Result.Err(AiProtocol.errorKind(code), detail)
            }
            // فقط شمارش توکن کش در لاگ؛ نه کلید، نه متن گفتگو
            AiProtocol.parseCachedTokens(body)?.let { cached ->
                AppLog.i("AI", "کش پرامپت provider=${provider.id} model=$model " +
                    "توکن خوانده‌شده از کش=$cached")
            }
            val reply = AiProtocol.parseReply(provider, body)
            if (reply == null) Result.Err("empty") else Result.Ok(reply)
        } catch (e: Exception) {
            AppLog.w("AI", "خطای شبکهٔ دستیار provider=${provider.id} model=$model: ${e.javaClass.simpleName} ${e.message ?: ""}")
            Result.Err("network")
        }
    }

    fun chatAsync(prefs: Prefs, messages: List<AiMessage>,
                  onResult: (Result) -> Unit) {
        Thread {
            val result = chat(prefs, messages)
            android.os.Handler(android.os.Looper.getMainLooper()).post { onResult(result) }
        }.apply { isDaemon = true; name = "vivlume-ai" }.start()
    }

    sealed class ModelsResult {
        data class Ok(val models: List<String>) : ModelsResult()
        data class Err(val kind: String, val detail: String = "") : ModelsResult()
    }

    /** گرفتن فهرست زندهٔ مدل‌ها از خود ارائه‌دهنده با کلید کاربر */
    fun fetchModels(prefs: Prefs): ModelsResult {
        val provider = AiProvider.byId(prefs.aiProvider)
        val key = AiKeyStore.decrypt(prefs.aiKeyEnc) ?: return ModelsResult.Err("key")
        val base = prefs.aiBaseUrl.ifBlank { provider.defaultBaseUrl }
        if (base.isBlank()) return ModelsResult.Err("key")
        if (!AiBaseUrl.isAllowed(base)) return ModelsResult.Err("insecure")
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(AiProtocol.modelsEndpoint(provider, base))
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 20_000
                readTimeout = 30_000
                if (provider == AiProvider.GEMINI) setRequestProperty("x-goog-api-key", key)
                else setRequestProperty("Authorization", "Bearer $key")
                if (provider == AiProvider.OPENROUTER) {
                    setRequestProperty("HTTP-Referer", "https://vivlume.local")
                    setRequestProperty("X-Title", "Vivlume")
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText()
            } ?: ""
            if (code !in 200..299) {
                val detail = AiProtocol.providerErrorMessage(body) ?: ""
                AppLog.w("AI", "خطای فهرست مدل provider=${provider.id} HTTP $code: $detail")
                return ModelsResult.Err(AiProtocol.errorKind(code), detail)
            }
            val models = AiProtocol.parseModels(provider, body)
            AppLog.i("AI", "فهرست مدل ${provider.id} گرفته شد: ${models.size} مدل")
            if (models.isEmpty()) ModelsResult.Err("empty") else ModelsResult.Ok(models)
        } catch (e: Exception) {
            AppLog.w("AI", "خطای شبکهٔ فهرست مدل provider=${provider.id}: ${e.javaClass.simpleName} ${e.message ?: ""}")
            ModelsResult.Err("network")
        } finally {
            conn?.disconnect()
        }
    }

    fun fetchModelsAsync(prefs: Prefs, onResult: (ModelsResult) -> Unit) {
        Thread {
            val result = fetchModels(prefs)
            android.os.Handler(android.os.Looper.getMainLooper()).post { onResult(result) }
        }.apply { isDaemon = true; name = "vivlume-ai-models" }.start()
    }

    /** پیام خطای خوانا به زبان رابط؛ متن خطای ارائه‌دهنده هم اگر بود می‌آید */
    fun errorText(kind: String, detail: String = ""): String {
        val base = errorText(kind)
        return if (detail.isBlank()) base else "$base\n$detail"
    }

    fun errorText(kind: String): String = L10n.t(when (kind) {
        "key" -> "کلید API معتبر نیست یا مدل/آدرس سرویس درست نیست؛ در تنظیمات دستیار بررسی کن."
        "insecure" -> "آدرس پایهٔ سرویس باید https باشد تا کلید API متن‌باز نرود؛ http فقط برای localhost و شبکهٔ محلی مجاز است."
        "quota" -> "سهمیه یا محدودیت نرخ ارائه‌دهنده تمام شده؛ کمی بعد دوباره تلاش کن."
        "server" -> "سرور ارائه‌دهنده خطا داد؛ کمی بعد دوباره تلاش کن."
        "empty" -> "پاسخ خالی از دستیار رسید؛ دوباره تلاش کن."
        else -> "ارتباط با دستیار برقرار نشد؛ اینترنت را بررسی کن."
    })
}
