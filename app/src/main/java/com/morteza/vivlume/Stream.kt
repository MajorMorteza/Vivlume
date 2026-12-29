package com.morteza.vivlume

import java.net.URI

/**
 * منطق بخش استریم از طریق URL (نسخهٔ ۱٫۴): اعتبارسنجی آدرس، تشخیص نوع
 * جریان (پیش‌رونده/HLS/DASH) و پارسر هدرهای سفارشی. توابع خالص و
 * قابل تست واحد؛ خود پخش با Media3 انجام می‌شود.
 */
object StreamUrl {
    enum class Kind { PROGRESSIVE, HLS, DASH }

    sealed class Result {
        data class Ok(val url: String, val kind: Kind, val title: String) : Result()
        data class Error(val messageFa: String) : Result()
    }

    /** اعتبارسنجی و نرمال‌سازی آدرسی که کاربر وارد کرده است. */
    fun validate(raw: String): Result {
        val url = raw.trim()
        if (url.isEmpty()) return Result.Error("آدرس خالی است؛ لینک استریم را وارد یا الصاق کن.")
        if (url.any { it.isWhitespace() }) {
            return Result.Error("آدرس نباید فاصله داشته باشد؛ لینک کامل را بدون فاصله وارد کن.")
        }
        val uri = try {
            URI(url)
        } catch (e: Exception) {
            return Result.Error("قالب آدرس درست نیست؛ نمونه: https://example.com/movie.mp4")
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return Result.Error("فقط آدرس‌های http و https پشتیبانی می‌شوند.")
        }
        if (uri.host.isNullOrBlank()) {
            return Result.Error("نام سرور در آدرس پیدا نشد؛ لینک کامل را وارد کن.")
        }
        return Result.Ok(url, kindOf(url), titleOf(url))
    }

    /** تشخیص نوع جریان از پسوند مسیر (پارامترهای کوئری نادیده گرفته می‌شوند). */
    fun kindOf(url: String): Kind {
        val path = try {
            URI(url).path?.lowercase() ?: ""
        } catch (e: Exception) {
            url.substringBefore('?').lowercase()
        }
        return when {
            path.endsWith(".m3u8") -> Kind.HLS
            path.endsWith(".mpd") -> Kind.DASH
            else -> Kind.PROGRESSIVE
        }
    }

    fun kindNameFa(kind: Kind): String = when (kind) {
        Kind.HLS -> "HLS"
        Kind.DASH -> "DASH"
        Kind.PROGRESSIVE -> "مستقیم"
    }

    /** عنوان نمایشی از آخرین بخش مسیر آدرس. */
    fun titleOf(url: String): String {
        val path = try {
            URI(url).path ?: ""
        } catch (e: Exception) {
            ""
        }
        val last = path.trimEnd('/').substringAfterLast('/')
        val decoded = try {
            java.net.URLDecoder.decode(last, "UTF-8")
        } catch (e: Exception) {
            last
        }
        return decoded.ifBlank { "استریم" }
    }

    fun isStreamUrl(url: String): Boolean {
        val s = url.trim().lowercase()
        return s.startsWith("http://") || s.startsWith("https://")
    }
}

/** پارسر هدرهای سفارشی استریم: هر خط «نام: مقدار». */
object StreamHeaders {
    fun parse(text: String): Map<String, String> {
        val out = linkedMapOf<String, String>()
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            val name = line.substring(0, idx).trim()
            val value = line.substring(idx + 1).trim()
            if (name.isNotEmpty() && value.isNotEmpty() &&
                name.none { it.isWhitespace() || it == ':' }
            ) {
                out[name] = value
            }
        }
        return out
    }
}
