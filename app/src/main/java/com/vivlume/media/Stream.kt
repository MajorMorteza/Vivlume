package com.vivlume.media

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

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


/**
 * نشانهٔ یک‌بارمصرف شروع داخلی پلیر (0.0.30): هدرهای حساس استریم فقط
 * وقتی اعمال می‌شوند که پخش از داخل خود Vivlume شروع شده باشد. اپ
 * خارجی می‌تواند EXTRA_URI بفرستد، ولی نشانهٔ تصادفی داخل حافظهٔ
 * فرایند را نمی‌داند؛ پس هدر حساس به میزبان انتخابی او نمی‌رسد.
 */
object InternalPlayerLaunch {
    const val EXTRA_TOKEN = "vivlume_internal_launch"
    private val pending = ConcurrentHashMap<String, String>()

    fun register(uri: String): String {
        val token = UUID.randomUUID().toString()
        pending[token] = uri
        return token
    }

    fun consume(token: String?, uri: String?): Boolean {
        if (token.isNullOrBlank() || uri.isNullOrBlank()) return false
        return pending.remove(token) == uri
    }
}

object StreamHeaderGuard {
    private val sensitive = setOf(
        "authorization", "proxy-authorization", "cookie", "cookie2",
        "x-api-key", "api-key", "x-auth-token", "x-authentication",
        "x-access-token", "x-session-token", "x-csrf-token"
    )

    fun isSensitive(name: String): Boolean {
        val n = name.trim().lowercase()
        return n in sensitive || n.contains("token") || n.contains("secret") ||
            n.contains("password") || n.endsWith("-key") || n == "key"
    }

    /**
     * هدرهای مجاز برای یک درخواست: حساس‌ها فقط برای شروع داخلی و فقط
     * روی همان میزبان مقصد اولیه؛ غیرحساس‌ها (مثل Referer سفارشی) هم
     * فقط داخلی‌اند تا اینتنت خارجی هیچ هدر ذخیره‌شده‌ای نگیرد.
     */
    fun allowed(
        headers: Map<String, String>,
        internalLaunch: Boolean,
        requestHost: String?,
        destinationHost: String?
    ): Map<String, String> {
        if (!internalLaunch) return emptyMap()
        val sameHost = !requestHost.isNullOrBlank() &&
            requestHost.equals(destinationHost, ignoreCase = true)
        return headers.filter { (name, _) -> !isSensitive(name) || sameHost }
    }

    /** در ریدایرکت، حساس‌ها فقط روی همان میزبان و بدون افت https می‌مانند. */
    fun forRedirect(
        headers: Map<String, String>,
        fromScheme: String?,
        fromHost: String?,
        toScheme: String?,
        toHost: String?
    ): Map<String, String> {
        val sameHost = !fromHost.isNullOrBlank() && fromHost.equals(toHost, ignoreCase = true)
        val downgrade = fromScheme.equals("https", true) && toScheme.equals("http", true)
        if (sameHost && !downgrade) return headers
        return headers.filterKeys { !isSensitive(it) }
    }

    fun redirectAllowed(fromScheme: String?, toScheme: String?): Boolean {
        val from = fromScheme?.lowercase(); val to = toScheme?.lowercase()
        if (to != "http" && to != "https") return false
        // فقط ارتقای http→https یا همان پروتکل؛ افت https→http هرگز
        return !(from == "https" && to == "http")
    }
}

/**
 * منبع دادهٔ HTTP با ریدایرکت دستی (0.0.30): DefaultHttpDataSource
 * هدرهای سفارشی حساس را در ریدایرکت به میزبان دیگر هم می‌فرستاد.
 * اینجا ریدایرکت https→http رد می‌شود و هدر حساس فقط روی میزبان
 * مقصد اولیه می‌ماند.
 */
@UnstableApi
class GuardedHttpDataSource private constructor(
    private val userAgent: String?,
    private val connectTimeoutMs: Int,
    private val readTimeoutMs: Int,
    private val customHeaders: Map<String, String>,
    private val destinationHost: String?
) : BaseDataSource(true), HttpDataSource {

    class Factory(
        private val userAgent: String?,
        private val customHeaders: Map<String, String>,
        private val destinationHost: String?
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            GuardedHttpDataSource(userAgent, 15_000, 30_000, customHeaders, destinationHost)
    }

    private var connection: HttpURLConnection? = null
    private var input: InputStream? = null
    private var dataSpec: DataSpec? = null
    private var bytesToRead = C.LENGTH_UNSET.toLong()
    private var bytesRead = 0L
    private var opened = false
    private var responseCodeValue = -1
    private val requestProperties = HashMap<String, String>()

    override fun setRequestProperty(name: String, value: String) {
        // هدر حساسِ تزریق‌شده از بیرون هم فقط روی میزبان مقصد می‌رود
        requestProperties[name] = value
    }

    override fun clearRequestProperty(name: String) { requestProperties.remove(name) }
    override fun clearAllRequestProperties() { requestProperties.clear() }

    override fun open(spec: DataSpec): Long {
        dataSpec = spec
        bytesRead = 0
        transferInitializing(spec)
        var url = URL(spec.uri.toString())
        var headers = StreamHeaderGuard.allowed(
            customHeaders + requestProperties, internalLaunch = true, url.host, destinationHost) +
            spec.httpRequestHeaders.filterKeys { !StreamHeaderGuard.isSensitive(it) }
        var redirects = 0
        try {
            while (true) {
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    requestMethod = when (spec.httpMethod) {
                        DataSpec.HTTP_METHOD_POST -> "POST"
                        DataSpec.HTTP_METHOD_HEAD -> "HEAD"
                        else -> "GET"
                    }
                    if (!userAgent.isNullOrBlank()) setRequestProperty("User-Agent", userAgent)
                    headers.forEach { (k, v) -> setRequestProperty(k, v) }
                    if (spec.position > 0 || spec.length != C.LENGTH_UNSET.toLong()) {
                        val end = if (spec.length == C.LENGTH_UNSET.toLong()) ""
                            else (spec.position + spec.length - 1).toString()
                        setRequestProperty("Range", "bytes=${spec.position}-$end")
                    }
                    if (spec.isFlagSet(DataSpec.FLAG_ALLOW_GZIP)) {
                        setRequestProperty("Accept-Encoding", "gzip")
                    }
                    if (spec.httpMethod == DataSpec.HTTP_METHOD_POST && spec.httpBody != null) {
                        doOutput = true
                        setFixedLengthStreamingMode(spec.httpBody!!.size)
                    }
                }
                if (spec.httpMethod == DataSpec.HTTP_METHOD_POST && spec.httpBody != null) {
                    conn.outputStream.use { it.write(spec.httpBody!!) }
                }
                val code = conn.responseCode
                responseCodeValue = code
                if (code in intArrayOf(301, 302, 303, 307, 308)) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank() || ++redirects > 20) {
                        throw HttpDataSource.HttpDataSourceException(
                            "ریدایرکت استریم معتبر نیست", spec,
                            androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                            HttpDataSource.HttpDataSourceException.TYPE_OPEN)
                    }
                    val next = URL(url, location)
                    if (!StreamHeaderGuard.redirectAllowed(url.protocol, next.protocol)) {
                        throw HttpDataSource.HttpDataSourceException(
                            "ریدایرکت https به http رد شد", spec,
                            androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                            HttpDataSource.HttpDataSourceException.TYPE_OPEN)
                    }
                    headers = StreamHeaderGuard.forRedirect(
                        headers, url.protocol, url.host, next.protocol, next.host)
                    url = next
                    continue
                }
                connection = conn
                if (code !in 200..299) {
                    val errorBody = try {
                        conn.errorStream?.readBytes() ?: ByteArray(0)
                    } catch (_: Exception) { ByteArray(0) }
                    val responseHeaders = conn.headerFields
                        .filterKeys { it != null }
                        .mapValues { it.value ?: emptyList() }
                    closeConnection()
                    throw HttpDataSource.InvalidResponseCodeException(
                        code, conn.responseMessage, null, responseHeaders, spec, errorBody)
                }
                var stream: InputStream = conn.inputStream
                val compressed = conn.contentEncoding.equals("gzip", true)
                if (compressed) stream = GZIPInputStream(stream)
                input = stream
                val contentLength = conn.contentLengthLong
                bytesToRead = when {
                    spec.length != C.LENGTH_UNSET.toLong() -> spec.length
                    compressed -> C.LENGTH_UNSET.toLong()
                    contentLength >= 0 -> contentLength
                    else -> C.LENGTH_UNSET.toLong()
                }
                // سرور Range را نادیده گرفته و ۲۰۰ داده: تا موقعیت رد شو
                if (code == 200 && spec.position > 0) {
                    var remaining = spec.position
                    val buf = ByteArray(8192)
                    while (remaining > 0) {
                        val n = stream.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                        if (n < 0) break
                        remaining -= n
                    }
                    if (bytesToRead != C.LENGTH_UNSET.toLong()) {
                        bytesToRead = (bytesToRead - spec.position).coerceAtLeast(0)
                    }
                }
                opened = true
                transferStarted(spec)
                return bytesToRead
            }
        } catch (e: HttpDataSource.HttpDataSourceException) {
            closeConnection(); throw e
        } catch (e: IOException) {
            closeConnection()
            throw HttpDataSource.HttpDataSourceException(
                e, spec, androidx.media3.common.PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val stream = input ?: return C.RESULT_END_OF_INPUT
        val toRead = if (bytesToRead == C.LENGTH_UNSET.toLong()) length
            else minOf(length.toLong(), bytesToRead - bytesRead).toInt()
        if (toRead <= 0) return C.RESULT_END_OF_INPUT
        val n = try {
            stream.read(buffer, offset, toRead)
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException(
                e, dataSpec!!, androidx.media3.common.PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                HttpDataSource.HttpDataSourceException.TYPE_READ)
        }
        if (n > 0) { bytesRead += n; bytesTransferred(n) }
        return n
    }

    override fun getResponseCode(): Int = responseCodeValue

    override fun getUri(): Uri? = connection?.url?.toString()?.let { Uri.parse(it) }
        ?: dataSpec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        connection?.headerFields?.filterKeys { it != null }
            ?.mapValues { it.value ?: emptyList() } ?: emptyMap()

    override fun close() {
        try { input?.close() } catch (_: Exception) { }
        input = null
        closeConnection()
        if (opened) { opened = false; transferEnded() }
        dataSpec = null
    }

    private fun closeConnection() {
        try { connection?.disconnect() } catch (_: Exception) { }
        connection = null
    }
}
