package com.morteza.player

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * پریست‌های LUT داخلی Vibe Player (نسخهٔ ۱٫۵).
 *
 * همهٔ این پریست‌ها تبدیل‌های رنگی اصیل‌اند که با ریاضیات خودمان ساخته
 * شده‌اند و فقط از سبک‌های شناخته‌شدهٔ سینمایی الهام گرفته‌اند (بلاک‌باستر،
 * نوآر، وسترن و…)؛ هیچ فایل LUT تجاری یا کپی‌رایتی داخل برنامه گذاشته
 * نشده است. مکعب این پریست‌ها هنگام اولین استفاده در حافظه ساخته و کش
 * می‌شود.
 *
 * در کنار آن‌ها پک رایگان Clipabay (۱۶ فایل .cube) هم داخل برنامه است؛
 * مجوزش CC0 1.0 (مالکیت عمومی) است و صفحهٔ منبع و فایل LICENSE داخل پک
 * صریحاً اجازهٔ کپی، توزیع و استفادهٔ تجاری — از جمله داخل اپ — را
 * می‌دهند (منبع: https://clipabay.com/free-luts ، بررسی در ۲۸ آذر ۱۴۰۵).
 * فایل مجوز در assets/luts/LICENSE-clipabay.txt نگه داشته شده است.
 */
object LutPresets {
    const val SOURCE_NONE = "none"
    const val SOURCE_CUSTOM = "custom"
    private const val PRESET_PREFIX = "preset:"
    const val CUBE_SIZE = 33

    class Preset(
        val id: String,
        val nameFa: String,
        val nameEn: String,
        val descFa: String,
        /** مسیر فایل .cube داخل assets برای پریست‌های آماده (پک CC0) */
        val assetPath: String? = null,
        val transform: ((Float, Float, Float) -> FloatArray)? = null
    ) {
        val source: String get() = PRESET_PREFIX + id
        val dropdownLabel: String
            get() = when {
                L10n.isEn && assetPath != null -> "Clipabay • $nameEn"
                L10n.isEn -> nameEn
                assetPath != null -> "Clipabay • $nameEn — $nameFa"
                else -> "$nameFa — $nameEn"
            }
    }

    // ---------- ابزارهای تبدیل رنگ ----------
    private fun clamp(v: Float) = v.coerceIn(0f, 1f)
    private fun luma(r: Float, g: Float, b: Float) = 0.2126f * r + 0.7152f * g + 0.0722f * b

    private fun sat(r: Float, g: Float, b: Float, s: Float): FloatArray {
        val l = luma(r, g, b)
        return floatArrayOf(l + (r - l) * s, l + (g - l) * s, l + (b - l) * s)
    }

    private fun contrast(r: Float, g: Float, b: Float, c: Float, pivot: Float = 0.5f) =
        floatArrayOf((r - pivot) * c + pivot, (g - pivot) * c + pivot, (b - pivot) * c + pivot)

    /** منحنی S ملایم برای کنتراست سینمایی */
    private fun sCurve(v: Float, strength: Float): Float {
        val smooth = v * v * (3f - 2f * v)
        return v + (smooth - v) * strength
    }

    private fun applyCurve(c: FloatArray, strength: Float) =
        floatArrayOf(sCurve(c[0], strength), sCurve(c[1], strength), sCurve(c[2], strength))

    /** ته‌رنگ جداگانه برای سایه‌ها و روشنایی‌ها (split toning) */
    private fun splitTone(
        c: FloatArray,
        shadowR: Float, shadowG: Float, shadowB: Float,
        highR: Float, highG: Float, highB: Float
    ): FloatArray {
        val l = clamp(luma(c[0], c[1], c[2]))
        val sh = (1f - l) * (1f - l)
        val hi = l * l
        return floatArrayOf(
            c[0] + shadowR * sh + highR * hi,
            c[1] + shadowG * sh + highG * hi,
            c[2] + shadowB * sh + highB * hi
        )
    }

    private fun gain(c: FloatArray, r: Float, g: Float, b: Float) =
        floatArrayOf(c[0] * r, c[1] * g, c[2] * b)

    private fun lift(c: FloatArray, amount: Float) =
        floatArrayOf(c[0] * (1f - amount) + amount, c[1] * (1f - amount) + amount, c[2] * (1f - amount) + amount)

    private fun gamma(c: FloatArray, gamma: Float): FloatArray {
        fun f(v: Float) = clamp(v).toDouble().pow(gamma.toDouble()).toFloat()
        return floatArrayOf(f(c[0]), f(c[1]), f(c[2]))
    }

    /**
     * پک رایگان Clipabay با مجوز CC0 1.0 (مالکیت عمومی) — ۱۶ فایل .cube
     * داخل assets/luts. منبع و مجوز: https://clipabay.com/free-luts
     */
    private val clipabayPresets: List<Preset> = listOf(
        clipabay("warm-film", "فیلم گرم", "Warm Film"),
        clipabay("teal-and-orange", "سبز ـ نارنجی", "Teal and Orange"),
        clipabay("cool-morning", "صبح سرد", "Cool Morning"),
        clipabay("golden-hour", "ساعت طلایی", "Golden Hour"),
        clipabay("faded-matte", "مات محو", "Faded Matte"),
        clipabay("forest-moody", "جنگل گرفته", "Forest Moody"),
        clipabay("classic-bw", "سیاه‌وسفید کلاسیک", "Classic BW"),
        clipabay("noir-bw", "نوآر سیاه‌وسفید", "Noir BW"),
        clipabay("vintage-70s", "دههٔ هفتاد", "Vintage 70s"),
        clipabay("bleach-bypass", "نقره‌ای جنگی", "Bleach Bypass"),
        clipabay("clean-punch", "تمیز و پرضرب", "Clean Punch"),
        clipabay("night-blue", "آبی شب", "Night Blue"),
        clipabay("soft-pastel", "پاستل نرم", "Soft Pastel"),
        clipabay("neon-night", "شب نئونی", "Neon Night"),
        clipabay("rich-slide", "اسلاید غنی", "Rich Slide"),
        clipabay("sepia", "سپیا", "Sepia")
    )

    private fun clipabay(slug: String, nameFa: String, nameEn: String) = Preset(
        id = "clipabay-$slug",
        nameFa = nameFa,
        nameEn = nameEn,
        descFa = "از پک رایگان Clipabay با مجوز CC0 (مالکیت عمومی)",
        assetPath = "luts/clipabay-$slug.cube"
    )

    // ---------- پریست‌ها ----------
    val presets: List<Preset> = listOf(
        // هشت پریست پک اولیهٔ موسی
        Preset("teal-orange", "سبز ـ نارنجی سینمایی", "Teal & Orange", "سایه‌های سبزآبی و پوست گرم") { r, g, b ->
            var c = contrast(r, g, b, 1.12f); c = sat(c[0], c[1], c[2], 1.15f)
            splitTone(c, -0.03f, 0.03f, 0.08f, 0.06f, 0.02f, -0.05f)
        },
        Preset("warm-film", "فیلم گرم", "Warm Film", "گرمای نگاتیو کلاسیک") { r, g, b ->
            var c = contrast(r, g, b, 1.05f); c = sat(c[0], c[1], c[2], 1.08f)
            floatArrayOf(c[0] * 1.06f + 0.02f, c[1] + 0.01f, c[2] * 0.88f)
        },
        Preset("cool-night", "شب سرد", "Cool Night", "آبی سرد شبانه") { r, g, b ->
            var c = contrast(r, g, b, 1.1f); c = sat(c[0], c[1], c[2], 0.92f)
            floatArrayOf(c[0] * 0.9f, c[1] * 0.98f, c[2] * 1.12f + 0.02f)
        },
        Preset("faded-matte", "مات محو", "Faded Matte", "مشکی‌های بلند و رنگ آرام") { r, g, b ->
            val c = sat(r, g, b, 0.8f)
            floatArrayOf(c[0] * 0.85f + 0.09f, c[1] * 0.85f + 0.09f, c[2] * 0.85f + 0.10f)
        },
        Preset("vivid", "زنده", "Vivid", "اشباع و کنتراست بالا") { r, g, b ->
            val c = contrast(r, g, b, 1.08f); sat(c[0], c[1], c[2], 1.35f)
        },
        Preset("mono", "سیاه‌وسفید", "Mono", "تک‌رنگ تمیز") { r, g, b ->
            val l = (luma(r, g, b) - 0.5f) * 1.15f + 0.5f
            floatArrayOf(l, l, l)
        },
        Preset("golden-hour", "ساعت طلایی", "Golden Hour", "نور طلایی غروب") { r, g, b ->
            var c = sat(r, g, b, 1.12f); c = contrast(c[0], c[1], c[2], 1.06f)
            floatArrayOf(c[0] * 1.1f + 0.03f, c[1] * 1.02f + 0.01f, c[2] * 0.8f)
        },
        Preset("emerald", "زمردی", "Emerald", "سبز عمیق جنگلی") { r, g, b ->
            var c = contrast(r, g, b, 1.1f); c = sat(c[0], c[1], c[2], 1.1f)
            floatArrayOf(c[0] * 0.92f, c[1] * 1.06f + 0.01f, c[2] * 0.95f)
        },
        // دوازده پریست الهام‌گرفته از سبک فیلم‌های معروف (تبدیل اصیل)
        Preset("blockbuster", "بلاک‌باستر هالیوودی", "Blockbuster", "کنتراست بالا، سایهٔ سبزآبی، پوست نارنجی") { r, g, b ->
            var c = contrast(r, g, b, 1.22f); c = applyCurve(c, 0.35f); c = sat(c[0], c[1], c[2], 1.22f)
            splitTone(c, -0.05f, 0.02f, 0.09f, 0.09f, 0.03f, -0.07f)
        },
        Preset("film-noir", "نوآر کلاسیک", "Film Noir", "سیاه‌وسفید پرکنتراست با سایهٔ عمیق") { r, g, b ->
            var l = luma(r, g, b)
            l = (l - 0.5f) * 1.45f + 0.46f
            l = sCurve(clamp(l), 0.45f)
            floatArrayOf(l, l, l * 1.01f)
        },
        Preset("western", "وسترن", "Western", "سپیا و غبار صحرا") { r, g, b ->
            val l = luma(r, g, b)
            var c = floatArrayOf(
                l * 1.12f + (r - l) * 0.35f,
                l * 0.94f + (g - l) * 0.3f,
                l * 0.68f + (b - l) * 0.25f
            )
            c = contrast(c[0], c[1], c[2], 1.08f)
            lift(c, 0.03f)
        },
        Preset("neon-cyberpunk", "نئون سایبرپانک", "Neon Cyberpunk", "سرخابی و فیروزه‌ای نئونی") { r, g, b ->
            var c = contrast(r, g, b, 1.18f); c = sat(c[0], c[1], c[2], 1.3f)
            splitTone(c, 0.05f, -0.04f, 0.10f, 0.08f, -0.03f, 0.05f)
        },
        Preset("pastel-indie", "پاستل مستقل", "Pastel Indie", "رنگ‌های نرم و روشن فیلم مستقل") { r, g, b ->
            var c = sat(r, g, b, 0.82f); c = gamma(c, 0.88f); c = lift(c, 0.07f)
            splitTone(c, 0.01f, 0.02f, 0.04f, 0.03f, 0.01f, -0.01f)
        },
        Preset("bleach-bypass", "جنگی نقره‌ای", "Bleach Bypass", "کم‌اشباع و پرکنتراست، حس فیلم جنگی") { r, g, b ->
            var c = sat(r, g, b, 0.45f); c = contrast(c[0], c[1], c[2], 1.32f)
            c = applyCurve(c, 0.3f)
            splitTone(c, -0.01f, 0.01f, 0.03f, 0.01f, 0.01f, 0.0f)
        },
        Preset("vintage-70s", "دههٔ هفتاد", "Vintage 70s", "گرم، محو و نوستالژیک") { r, g, b ->
            var c = sat(r, g, b, 0.88f); c = contrast(c[0], c[1], c[2], 0.94f)
            c = gain(c, 1.08f, 1.0f, 0.82f)
            lift(c, 0.06f)
        },
        Preset("horror-green", "وحشت سبز", "Horror Green", "سبز بیمار و سایهٔ سنگین") { r, g, b ->
            var c = sat(r, g, b, 0.78f); c = contrast(c[0], c[1], c[2], 1.24f)
            splitTone(c, -0.05f, 0.05f, -0.02f, -0.02f, 0.03f, -0.04f)
        },
        Preset("romantic", "عاشقانهٔ گرم", "Romantic", "نرم، صورتی و گرم") { r, g, b ->
            var c = gamma(floatArrayOf(r, g, b), 0.92f); c = sat(c[0], c[1], c[2], 1.06f)
            c = lift(c, 0.04f)
            splitTone(c, 0.03f, 0.0f, 0.02f, 0.05f, 0.01f, -0.01f)
        },
        Preset("sci-fi-blue", "علمی‌تخیلی آبی", "Sci-Fi Blue", "آبی سرد و فلزی آینده") { r, g, b ->
            var c = sat(r, g, b, 0.9f); c = contrast(c[0], c[1], c[2], 1.16f)
            c = gain(c, 0.86f, 0.96f, 1.14f)
            splitTone(c, -0.03f, 0.0f, 0.06f, -0.01f, 0.02f, 0.04f)
        },
        Preset("desert-epic", "حماسی صحرا", "Desert Epic", "شن داغ و آسمان سوخته") { r, g, b ->
            var c = contrast(r, g, b, 1.14f); c = sat(c[0], c[1], c[2], 1.12f)
            c = gain(c, 1.12f, 0.98f, 0.76f)
            splitTone(c, 0.03f, 0.01f, -0.03f, 0.06f, 0.02f, -0.05f)
        },
        Preset("underwater", "زیر آب", "Underwater", "آبی ـ سبز عمیق با قرمز کم") { r, g, b ->
            var c = gain(floatArrayOf(r, g, b), 0.62f, 0.95f, 1.08f)
            c = contrast(c[0], c[1], c[2], 1.08f); c = sat(c[0], c[1], c[2], 1.05f)
            splitTone(c, -0.04f, 0.03f, 0.05f, -0.02f, 0.03f, 0.03f)
        }
    ) + clipabayPresets

    fun byId(id: String): Preset? = presets.firstOrNull { it.id == id }

    fun presetOfSource(source: String): Preset? =
        if (source.startsWith(PRESET_PREFIX)) byId(source.removePrefix(PRESET_PREFIX)) else null

    /** نام نمایشی منبع LUT برای لاگ و رابط کاربری */
    fun displayNameFa(source: String, customName: String): String = when {
        source == SOURCE_CUSTOM -> if (customName.isEmpty()) "فایل سفارشی" else customName
        else -> presetOfSource(source)?.let { "${it.nameFa} (${it.nameEn})" } ?: "خاموش"
    }

    /**
     * منبع مؤثر با مهاجرت از نسخه‌های قبل: اگر انتخاب جدید ذخیره نشده ولی
     * در نسخهٔ ۱٫۴ فایل LUT فعال بوده، همان فایل سفارشی ادامه پیدا می‌کند.
     */
    fun effectiveSource(savedSource: String, legacyEnabled: Boolean, hasCustom: Boolean): String = when {
        savedSource == SOURCE_CUSTOM && hasCustom -> SOURCE_CUSTOM
        presetOfSource(savedSource) != null -> savedSource
        savedSource == SOURCE_NONE -> SOURCE_NONE
        legacyEnabled && hasCustom -> SOURCE_CUSTOM
        else -> SOURCE_NONE
    }

    private val cache = HashMap<String, LutParser.Lut>()

    /** مکعب پریست (ساخته/خوانده‌شده و کش‌شده) */
    @Synchronized
    fun lutFor(preset: Preset, context: android.content.Context? = null): LutParser.Lut =
        cache.getOrPut(preset.id) {
            val asset = preset.assetPath
            if (asset != null) {
                val ctx = requireNotNull(context) { "برای پریست آماده Context لازم است" }
                val text = ctx.assets.open(asset).bufferedReader().use { it.readText() }
                LutParser.parse(text)
            } else {
                generate(preset)
            }
        }

    fun generate(preset: Preset, size: Int = CUBE_SIZE): LutParser.Lut {
        val n = size
        val cube = Array(n) { ri ->
            Array(n) { gi ->
                IntArray(n) { bi ->
                    val transform = requireNotNull(preset.transform) { "پریست بدون تبدیل" }
                    val out = transform(ri / (n - 1f), gi / (n - 1f), bi / (n - 1f))
                    pack(out[0], out[1], out[2])
                }
            }
        }
        return LutParser.Lut(n, cube, preset.nameEn)
    }

    private fun pack(r: Float, g: Float, b: Float): Int {
        val ri = (clamp(r) * 255f).roundToInt()
        val gi = (clamp(g) * 255f).roundToInt()
        val bi = (clamp(b) * 255f).roundToInt()
        return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
    }
}
