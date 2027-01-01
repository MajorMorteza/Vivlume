package com.vivlume.media

import kotlin.math.roundToInt

/**
 * Parser for .cube LUT files (Adobe/IRIDAS cube format), 1D and 3D.
 * Produces a packed-RGB cube indexed [r][g][b] suitable for
 * androidx.media3.effect.SingleColorLut.createFromCube.
 */
object LutParser {
    class Lut(val size: Int, val cube: Array<Array<IntArray>>, val title: String)

    /** سقف‌های ایمنی (0.0.30): فایل خراب/مخرب حافظه را نمی‌بلعد */
    const val MAX_3D_SIZE = 64
    const val MAX_1D_SIZE = 4096
    const val MAX_TEXT_CHARS = 16 * 1024 * 1024
    const val MAX_FILE_BYTES = 16 * 1024 * 1024
    private const val MAX_DATA_ROWS = MAX_3D_SIZE * MAX_3D_SIZE * MAX_3D_SIZE

    fun parse(text: String): Lut {
        require(text.length <= MAX_TEXT_CHARS) {
            "فایل LUT بیش از حد بزرگ است (حداکثر ${MAX_FILE_BYTES / 1024 / 1024} مگابایت)"
        }
        var size3d = 0
        var size1d = 0
        var title = ""
        var domainMin = floatArrayOf(0f, 0f, 0f)
        var domainMax = floatArrayOf(1f, 1f, 1f)
        val data = ArrayList<FloatArray>()
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            // نسخهٔ ۱٫۸٫۹: به‌جای ساختن Regex برای هر خط (کند برای فایل‌های
            // .cube بزرگ)، خط با اسکن دستی فاصله‌ها شکسته می‌شود
            val parts = splitWhitespace(line)
            when (parts[0].uppercase()) {
                "TITLE" -> title = line.substringAfter(' ').trim().trim('"')
                "LUT_3D_SIZE" -> {
                    size3d = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    require(size3d in 2..MAX_3D_SIZE) {
                        "اندازهٔ LUT سه‌بعدی پشتیبانی نمی‌شود: $size3d (حداکثر $MAX_3D_SIZE)"
                    }
                }
                "LUT_1D_SIZE" -> {
                    size1d = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    require(size1d in 2..MAX_1D_SIZE) {
                        "اندازهٔ LUT یک‌بعدی پشتیبانی نمی‌شود: $size1d (حداکثر $MAX_1D_SIZE)"
                    }
                }
                "DOMAIN_MIN" -> if (parts.size >= 4) domainMin = floatArrayOf(f(parts[1]), f(parts[2]), f(parts[3]))
                "DOMAIN_MAX" -> if (parts.size >= 4) domainMax = floatArrayOf(f(parts[1]), f(parts[2]), f(parts[3]))
                "LUT_3D_INPUT_RANGE", "LUT_1D_INPUT_RANGE" -> {
                    if (parts.size >= 3) { domainMin = floatArrayOf(f(parts[1]), f(parts[1]), f(parts[1])); domainMax = floatArrayOf(f(parts[2]), f(parts[2]), f(parts[2])) }
                }
                else -> {
                    if (parts.size >= 3) {
                        val r = parts[0].toFloatOrNull(); val g = parts[1].toFloatOrNull(); val b = parts[2].toFloatOrNull()
                        if (r != null && g != null && b != null) {
                            require(data.size < MAX_DATA_ROWS) { "ردیف‌های LUT بیش از حد مجاز است" }
                            data.add(floatArrayOf(r, g, b))
                        }
                    }
                }
            }
        }
        fun norm(v: Float, ch: Int): Float {
            val span = domainMax[ch] - domainMin[ch]
            val n = if (span == 0f) v else (v - domainMin[ch]) / span
            return n.coerceIn(0f, 1f)
        }
        fun pack(r: Float, g: Float, b: Float): Int {
            val ri = (norm(r, 0) * 255f).roundToInt().coerceIn(0, 255)
            val gi = (norm(g, 1) * 255f).roundToInt().coerceIn(0, 255)
            val bi = (norm(b, 2) * 255f).roundToInt().coerceIn(0, 255)
            return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
        }
        if (size3d >= 2) {
            require(data.size >= size3d * size3d * size3d) {
                "فایل LUT ناقص است: ${data.size} ردیف از ${size3d * size3d * size3d}"
            }
            // .cube order: red varies fastest, then green, then blue.
            val cube = Array(size3d) { Array(size3d) { IntArray(size3d) } }
            var i = 0
            for (b in 0 until size3d) for (g in 0 until size3d) for (r in 0 until size3d) {
                val d = data[i++]
                cube[r][g][b] = pack(d[0], d[1], d[2])
            }
            return Lut(size3d, cube, title)
        }
        if (size1d >= 2) {
            require(data.size >= size1d) { "فایل LUT یک‌بعدی ناقص است" }
            // Expand 1D per-channel LUT into a 3D cube.
            val n = 32
            fun channel(ch: Int, v: Float): Float {
                val x = v * (size1d - 1)
                val lo = x.toInt().coerceIn(0, size1d - 1)
                val hi = (lo + 1).coerceAtMost(size1d - 1)
                val t = x - lo
                return data[lo][ch] * (1 - t) + data[hi][ch] * t
            }
            val cube = Array(n) { r -> Array(n) { g -> IntArray(n) { b ->
                pack(channel(0, r / (n - 1f)), channel(1, g / (n - 1f)), channel(2, b / (n - 1f)))
            } } }
            return Lut(n, cube, title)
        }
        throw IllegalArgumentException("قالب LUT شناخته نشد (LUT_3D_SIZE یا LUT_1D_SIZE پیدا نشد)")
    }

    private fun f(s: String): Float = s.toFloatOrNull() ?: 0f

    /** شکستن خط روی فاصله/تب بدون Regex؛ برای خط‌های دادهٔ LUT سریع است */
    internal fun splitWhitespace(line: String): List<String> {
        val parts = ArrayList<String>(4)
        var i = 0
        val n = line.length
        while (i < n) {
            while (i < n && (line[i] == ' ' || line[i] == '\t' || line[i] == '\r')) i++
            if (i >= n) break
            var j = i
            while (j < n && line[j] != ' ' && line[j] != '\t' && line[j] != '\r') j++
            parts.add(line.substring(i, j))
            i = j
        }
        return parts
    }

    /**
     * Flatten an N×N×N cube into the N×N² HALD layout Media3 expects:
     * pixel (B, N*R + G). Pure function, unit-testable.
     */
    fun cubeToPixels(cube: Array<Array<IntArray>>): IntArray {
        val n = cube.size
        val pixels = IntArray(n * n * n)
        for (r in 0 until n) for (g in 0 until n) for (b in 0 until n) {
            pixels[b + n * (g + n * r)] = cube[r][g][b]
        }
        return pixels
    }

    /** Bitmap (N×N², ARGB_8888) of the cube, ready for GlUtil.createTexture. */
    fun cubeToBitmap(cube: Array<Array<IntArray>>): android.graphics.Bitmap {
        val n = cube.size
        return android.graphics.Bitmap.createBitmap(
            cubeToPixels(cube), n, n * n, android.graphics.Bitmap.Config.ARGB_8888)
    }

    /** Blend cube toward identity by [intensity] (0 = no effect, 1 = full LUT). */
    fun blendWithIdentity(lut: Lut, intensity: Float): Array<Array<IntArray>> {
        val n = lut.size
        val t = intensity.coerceIn(0f, 1f)
        if (t >= 0.999f) return lut.cube
        return Array(n) { r -> Array(n) { g -> IntArray(n) { b ->
            val c = lut.cube[r][g][b]
            val ir = (r * 255f / (n - 1)).roundToInt()
            val ig = (g * 255f / (n - 1)).roundToInt()
            val ib = (b * 255f / (n - 1)).roundToInt()
            val rr = (ir + (((c shr 16) and 0xFF) - ir) * t).roundToInt().coerceIn(0, 255)
            val gg = (ig + (((c shr 8) and 0xFF) - ig) * t).roundToInt().coerceIn(0, 255)
            val bb = (ib + ((c and 0xFF) - ib) * t).roundToInt().coerceIn(0, 255)
            (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
        } } }
    }
}
