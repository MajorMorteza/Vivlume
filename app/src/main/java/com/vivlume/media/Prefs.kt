package com.vivlume.media

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

data class RecentItem(val uri: String, val title: String, val lastPlayed: Long,
                      val isStream: Boolean = false)

/** تشخیص منبع آیتم تاریخچه (0.0.34، منطق خالص): از scheme واقعی URI، نه از نام */
object RecentSource {
    fun isStreamUri(uri: String): Boolean {
        val scheme = uri.substringBefore(':', "").lowercase()
        return scheme == "http" || scheme == "https"
    }
    /** مقدار ثبت‌شده اگر هست؛ برای تاریخچهٔ قدیمی از خود URI خوانده می‌شود */
    fun resolve(stored: Boolean?, uri: String): Boolean = stored ?: isStreamUri(uri)
}

/** مهاجرت تنظیمات قدیمی (منطق خالص، قابل تست واحد) */
object LegacyPrefsMigration {
    /** حالت کیفیت در 0.0.27 حذف شد؛ مقدار ذخیره‌شده هرچه باشد روان است */
    fun interpQualityAfterUpgrade(stored: Boolean): Boolean = false
}

class Prefs(ctx: Context) {
    private val sp: SharedPreferences = ctx.getSharedPreferences("player_prefs", Context.MODE_PRIVATE)

    init {
        // 0.0.27: گزینهٔ Quality حذف شد (مرتضی: اضافه است)؛ اگر روی
        // کیفیت ذخیره شده بود خودکار به رفتار روان برمی‌گردد
        if (sp.contains("interp_quality") &&
            !LegacyPrefsMigration.interpQualityAfterUpgrade(
                sp.getBoolean("interp_quality", false))) {
            sp.edit().remove("interp_quality").apply()
        }
    }

    var speed: Float get() = sp.getFloat("speed", 1f); set(v) = sp.edit().putFloat("speed", v).apply()
    var resizeMode: Int get() = sp.getInt("resize", 0); set(v) = sp.edit().putInt("resize", v).apply()
    var brightnessAdj: Float get() = sp.getFloat("adj_bright", 0f); set(v) = sp.edit().putFloat("adj_bright", v).apply()
    var contrastAdj: Float get() = sp.getFloat("adj_contrast", 0f); set(v) = sp.edit().putFloat("adj_contrast", v).apply()
    var saturationAdj: Float get() = sp.getFloat("adj_sat", 0f); set(v) = sp.edit().putFloat("adj_sat", v).apply()
    var subtitleSizeSp: Float get() = sp.getFloat("sub_size", 18f); set(v) = sp.edit().putFloat("sub_size", v).apply()
    var lutEnabled: Boolean get() = sp.getBoolean("lut_on", false); set(v) = sp.edit().putBoolean("lut_on", v).apply()
    var lutIntensity: Float get() = sp.getFloat("lut_intensity", 1f); set(v) = sp.edit().putFloat("lut_intensity", v).apply()
    var lutName: String get() = sp.getString("lut_name", "") ?: ""; set(v) = sp.edit().putString("lut_name", v).apply()
    /** متن LUT قدیمی؛ فقط برای مهاجرت به فایل خوانده و بعد پاک می‌شود */
    var lutText: String get() = sp.getString("lut_text", "") ?: ""; set(v) = sp.edit().putString("lut_text", v).apply()
    /** مسیر نسبی فایل LUT سفارشی در filesDir (0.0.30) */
    var lutFilePath: String get() = sp.getString("lut_file", "") ?: ""; set(v) = sp.edit().putString("lut_file", v).apply()
    // نسخهٔ ۱٫۵ — منبع LUT: "none" | "preset:<id>" | "custom" (ببینید LutPresets)
    var lutSource: String get() = sp.getString("lut_source", "") ?: ""; set(v) = sp.edit().putString("lut_source", v).apply()
    // نسخهٔ ۱٫۹٫۰ — شارپنینگ AMD CAS (آخر زنجیرهٔ افکت، فقط وقتی روشن است)
    var casEnabled: Boolean get() = sp.getBoolean("cas_on", false); set(v) = sp.edit().putBoolean("cas_on", v).apply()
    /** قدرت CAS: ۰ تا ۱ */
    var casStrength: Float get() = sp.getFloat("cas_strength", 0.5f); set(v) = sp.edit().putFloat("cas_strength", v).apply()
    /** روش تیزی (0.0.18): ۰ = CAS، ۱ = FSR 1، ۲ = هوش مصنوعی (SharpenMode) */
    var sharpenMode: Int get() = sp.getInt("sharpen_mode", 0); set(v) = sp.edit().putInt("sharpen_mode", v).apply()
    // نرم‌سازی حرکت Optical Flow (درخواست مرتضی، ۷ دی ۱۴۰۵): پیش‌فرض
    // خاموش؛ از تنظیمات پخش پیش‌فرضش انتخاب می‌شود و داخل پلیر هم در
    // تنظیم تصویر حین پخش روشن/خاموش می‌شود (همان کلید، مثل CAS)
    var opticalFlowEnabled: Boolean get() = sp.getBoolean("optical_flow_on", false); set(v) = sp.edit().putBoolean("optical_flow_on", v).apply()
    /** فریم‌سازی دو برابر (0.0.10، آزمایشی): ۲۴→۴۸، ۳۰→۶۰ به‌جای نرخ نمایشگر */
    var interpDoubleRate: Boolean get() = sp.getBoolean("interp_double_rate", false); set(v) = sp.edit().putBoolean("interp_double_rate", v).apply()
    /** پلهٔ Census جاافتادهٔ دستگاه به تفکیک رزولوشن داخلی (0.0.34)؛ منفی یعنی هنوز نداریم */
    fun censusTier(bucket: String): Int = sp.getInt("interp_census_tier_$bucket", -1)
    fun setCensusTier(bucket: String, tier: Int) =
        sp.edit().putInt("interp_census_tier_$bucket", tier).apply()

    // نسخهٔ ۱٫۲ — زیرنویس، صدا، سورت و تم
    /** تأخیر زیرنویس به میلی‌ثانیه؛ مثبت = دیرتر نمایش داده شود */
    var subtitleDelayMs: Int get() = sp.getInt("sub_delay_ms", 0); set(v) = sp.edit().putInt("sub_delay_ms", v).apply()
    var subtitleColor: Int get() = sp.getInt("sub_color", 0xFFFFFFFF.toInt()); set(v) = sp.edit().putInt("sub_color", v).apply()
    /** فاصلهٔ زیرنویس از پایین صفحه (۰ تا ۰٫۴۵ ارتفاع) */
    var subtitleBottomFraction: Float get() = sp.getFloat("sub_bottom", 0.08f); set(v) = sp.edit().putFloat("sub_bottom", v).apply()
    /** تأخیر صدا به میلی‌ثانیه؛ مثبت = صدا دیرتر پخش شود */
    var audioDelayMs: Int get() = sp.getInt("audio_delay_ms", 0); set(v) = sp.edit().putInt("audio_delay_ms", v).apply()
    /** سورت ویدیوها: ببینید VideoSort */
    var sortMode: Int get() = sp.getInt("sort_mode", VideoSort.DATE_DESC); set(v) = sp.edit().putInt("sort_mode", v).apply()
    var paletteId: String get() = sp.getString("palette_id", "morteza") ?: "morteza"; set(v) = sp.edit().putString("palette_id", v).apply()
    /** ۰=تیره، ۱=روشن، ۲=سیستم */
    var themeMode: Int get() = sp.getInt("theme_mode", AppTheme.MODE_LIGHT); set(v) = sp.edit().putInt("theme_mode", v).apply()

    // نسخهٔ ۱٫۴ — شخصی‌سازی محیط پلیر
    /** پنهان‌شدن خودکار کنترل‌ها (ثانیه)؛ ۰ = هرگز */
    var controlsHideSec: Int get() = sp.getInt("controls_hide_sec", 4); set(v) = sp.edit().putInt("controls_hide_sec", v).apply()
    var gestureBrightness: Boolean get() = sp.getBoolean("gesture_brightness", true); set(v) = sp.edit().putBoolean("gesture_brightness", v).apply()
    var gestureVolume: Boolean get() = sp.getBoolean("gesture_volume", true); set(v) = sp.edit().putBoolean("gesture_volume", v).apply()
    var gestureSeek: Boolean get() = sp.getBoolean("gesture_seek", true); set(v) = sp.edit().putBoolean("gesture_seek", v).apply()
    /** حساسیت حرکات لمسی: ۰٫۵ تا ۲ */
    var gestureSensitivity: Float get() = sp.getFloat("gesture_sensitivity", 1f); set(v) = sp.edit().putFloat("gesture_sensitivity", v).apply()
    /** ثانیهٔ جلو/عقب با دوبار لمس */
    var doubleTapSeekSec: Int get() = sp.getInt("double_tap_seek_sec", 10); set(v) = sp.edit().putInt("double_tap_seek_sec", v).apply()
    var keepScreenOn: Boolean get() = sp.getBoolean("keep_screen_on", true); set(v) = sp.edit().putBoolean("keep_screen_on", v).apply()
    /** رفتار ادامهٔ پخش: ۰ = ادامه از همان‌جا، ۱ = همیشه از ابتدا */
    var resumeBehavior: Int get() = sp.getInt("resume_behavior", 0); set(v) = sp.edit().putInt("resume_behavior", v).apply()
    /** رنگ نوار پیشرفت پلیر: ۰=شاموتی، ۱=سبز سیدی، ۲=سفید، ۳=قرمز */
    var seekAccent: Int get() = sp.getInt("seek_accent", 0); set(v) = sp.edit().putInt("seek_accent", v).apply()

    // نسخهٔ ۱٫۴ — استریم از طریق URL
    /** اندازهٔ بافر استریم (ثانیه) */
    var streamBufferSec: Int get() = sp.getInt("stream_buffer_sec", 15); set(v) = sp.edit().putInt("stream_buffer_sec", v).apply()
    /** User-Agent سفارشی؛ خالی = پیش‌فرض پلیر */
    var streamUserAgent: String get() = sp.getString("stream_user_agent", "") ?: ""; set(v) = sp.edit().putString("stream_user_agent", v).apply()
    /** هدرهای سفارشی، هر خط «نام: مقدار» */
    var streamHeaders: String get() = sp.getString("stream_headers", "") ?: ""; set(v) = sp.edit().putString("stream_headers", v).apply()
    /** ترجیح دیکدر نرم‌افزاری FFmpeg برای استریم */
    var streamPreferSoftware: Boolean get() = sp.getBoolean("stream_prefer_software", false); set(v) = sp.edit().putBoolean("stream_prefer_software", v).apply()
    // نسخهٔ ۱٫۱۳٫۰ — دانلود استریم چندرشته‌ای
    /** تعداد اتصال هم‌زمان دانلود: ۱/۴/۸/۱۶ (پیش‌فرض ۸) */
    var downloadConnections: Int get() = sp.getInt("download_connections", 8); set(v) = sp.edit().putInt("download_connections", v).apply()
    /** پوشهٔ دانلود انتخابی کاربر (SAF tree URI)؛ خالی = Downloads/Vivlume */
    var downloadFolderUri: String get() = sp.getString("download_folder_uri", "") ?: ""; set(v) = sp.edit().putString("download_folder_uri", v).apply()
    var downloadFolderName: String get() = sp.getString("download_folder_name", "") ?: ""; set(v) = sp.edit().putString("download_folder_name", v).apply()
    // نسخهٔ ۱٫۱۳٫۰ — ارسال خودکار لاگ از رلهٔ کلودفلر خود کاربر (اختیاری، پیش‌فرض خاموش)
    var logUploadEnabled: Boolean get() = sp.getBoolean("log_upload_enabled", false); set(v) = sp.edit().putBoolean("log_upload_enabled", v).apply()
    /** توضیح اولین ارسال آنلاین لاگ دیده و تأیید شده است (۱٫۱۳٫۱) */
    var logUploadExplained: Boolean get() = sp.getBoolean("log_upload_explained", false); set(v) = sp.edit().putBoolean("log_upload_explained", v).apply()
    // حالت پیشرفته (0.0.25، درخواست مرتضی): سوییچ در «لاگ و عیب‌یابی»؛
    // روشن بودنش گزینهٔ «نمایش اطلاعات فنی» را در منوی پلیر ظاهر می‌کند.
    // پیش‌فرض خاموش و خاموش بودنش هیچ چیز تازه‌ای در پلیر نشان نمی‌دهد
    var advancedMode: Boolean get() = sp.getBoolean("advanced_mode", false); set(v) = sp.edit().putBoolean("advanced_mode", v).apply()
    /** پوشش اطلاعات فنی روی ویدیو؛ فقط وقتی حالت پیشرفته روشن است اثر دارد */
    var techInfoOverlay: Boolean get() = sp.getBoolean("tech_info_overlay", false); set(v) = sp.edit().putBoolean("tech_info_overlay", v).apply()

    // نسخهٔ ۱٫۶ — زبان، راه‌اندازی اولین ورود و نمایش کتابخانه
    /** زبان رابط: "" = هنوز انتخاب نشده، "fa" یا "en" (ببینید L10n) */
    var language: String get() = sp.getString("language", "") ?: ""; set(v) = sp.edit().putString("language", v).apply()
    /** راه‌اندازی اولین ورود (زبان/شب‌روز/پالت) انجام شده است */
    var setupDone: Boolean get() = sp.getBoolean("setup_done", false); set(v) = sp.edit().putBoolean("setup_done", v).apply()
    /** زبانهٔ صفحهٔ اصلی: ۰=پخش محلی، ۱=استریم */
    var homeTab: Int get() = sp.getInt("home_tab", LibraryBrowse.TAB_LOCAL); set(v) = sp.edit().putInt("home_tab", v).apply()
    /** نمایش ویدیوها: ۰=همهٔ ویدیوها، ۱=پوشه‌ها */
    var browseMode: Int get() = sp.getInt("browse_mode", LibraryBrowse.BROWSE_ALL); set(v) = sp.edit().putInt("browse_mode", v).apply()
    /** چینش ویدیوها: ۰=دو ستونه، ۱=لیست با حجم */
    var layoutMode: Int get() = sp.getInt("layout_mode", LibraryBrowse.LAYOUT_GRID); set(v) = sp.edit().putInt("layout_mode", v).apply()

    // نسخهٔ ۱٫۱۰٫۰ — موزیک‌پلیر آزمایشی (Experimental، قابل حذف)
    /** موزیک‌پلیر فعال است؛ خاموش = هیچ رابط موسیقی‌ای دیده نمی‌شود */
    var musicEnabled: Boolean get() = sp.getBoolean("music_enabled", false); set(v) = sp.edit().putBoolean("music_enabled", v).apply()
    /** پرسش فعال‌سازی موسیقی در اولین ورود بعد از به‌روزرسانی پرسیده شده */
    var musicAsked: Boolean get() = sp.getBoolean("music_asked", false); set(v) = sp.edit().putBoolean("music_asked", v).apply()
    /** سورت آهنگ‌ها: ببینید MusicSort */
    var musicSort: Int get() = sp.getInt("music_sort", 0); set(v) = sp.edit().putInt("music_sort", v).apply()
    /** چینش کتابخانهٔ موسیقی: ۰=دو ستونه، ۱=لیست (پیش‌فرض لیست، ۱٫۱۰٫۶) */
    var musicLayoutMode: Int get() = sp.getInt("music_layout_mode", LibraryBrowse.LAYOUT_LIST); set(v) = sp.edit().putInt("music_layout_mode", v).apply()
    var musicShuffle: Boolean get() = sp.getBoolean("music_shuffle", false); set(v) = sp.edit().putBoolean("music_shuffle", v).apply()
    /** تکرار: ۰=خاموش، ۱=همه، ۲=یک آهنگ */
    var musicRepeat: Int get() = sp.getInt("music_repeat", 0); set(v) = sp.edit().putInt("music_repeat", v).apply()
    /** انیمیشن‌های رابط کاربری (۱٫۱۰٫۸)؛ خاموش = همهٔ گذارها فوری */
    var animationsEnabled: Boolean get() = sp.getBoolean("animations_enabled", true); set(v) = sp.edit().putBoolean("animations_enabled", v).apply()
    /** سبک رابط کاربری (۱٫۱۲٫۰): winui/pixel/glass */
    var uiStyle: String get() = sp.getString("ui_style", "winui") ?: "winui"; set(v) = sp.edit().putString("ui_style", v).apply()
    var musicSpeed: Float get() = sp.getFloat("music_speed", 1f); set(v) = sp.edit().putFloat("music_speed", v).apply()

    // نسخهٔ ۱٫۱۴٫۰ — دستیار هوش مصنوعی با کلید خود کاربر
    /** ارائه‌دهنده: gemini/openai/openrouter/custom */
    var aiProvider: String get() = sp.getString("ai_provider", "gemini") ?: "gemini"; set(v) = sp.edit().putString("ai_provider", v).apply()
    /** نام مدل؛ خالی = پیش‌فرض ارائه‌دهنده */
    var aiModel: String get() = sp.getString("ai_model", "") ?: ""; set(v) = sp.edit().putString("ai_model", v).apply()
    /** آدرس پایهٔ سفارشی؛ خالی = پیش‌فرض ارائه‌دهنده */
    var aiBaseUrl: String get() = sp.getString("ai_base_url", "") ?: ""; set(v) = sp.edit().putString("ai_base_url", v).apply()
    /** کلید API رمزنگاری‌شده با Keystore (AiKeyStore)؛ متن خام هرگز ذخیره نمی‌شود */
    var aiKeyEnc: String get() = sp.getString("ai_key_enc", "") ?: ""; set(v) = sp.edit().putString("ai_key_enc", v).apply()
    /** کش آخرین فهرست مدل هر ارائه‌دهنده (۱٫۱۴٫۱)؛ هر مدل یک خط */
    fun aiModelsCache(providerId: String): List<String> =
        (sp.getString("ai_models_$providerId", "") ?: "").lines().filter { it.isNotBlank() }
    fun setAiModelsCache(providerId: String, models: List<String>) =
        sp.edit().putString("ai_models_$providerId", models.joinToString("\n")).apply()

    fun streamHistory(): List<RecentItem> {
        val raw = sp.getString("stream_history", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        val out = mutableListOf<RecentItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(RecentItem(o.optString("uri"), o.optString("title"), o.optLong("ts"), isStream = true))
        }
        return out
    }

    fun addStreamHistory(url: String, title: String) {
        val list = streamHistory().filter { it.uri != url }.toMutableList()
        list.add(0, RecentItem(url, title, System.currentTimeMillis()))
        saveStreamHistory(list)
    }

    fun removeStreamHistory(url: String) {
        saveStreamHistory(streamHistory().filter { it.uri != url })
    }

    fun clearStreamHistory() {
        sp.edit().remove("stream_history").apply()
    }

    private fun saveStreamHistory(list: List<RecentItem>) {
        val arr = JSONArray()
        list.take(20).forEach { arr.put(JSONObject().put("uri", it.uri).put("title", it.title).put("ts", it.lastPlayed)) }
        sp.edit().putString("stream_history", arr.toString()).apply()
    }

    fun savePosition(uri: String, posMs: Long, durMs: Long) {
        // Near the end: forget so it restarts next time.
        if (durMs > 0 && posMs > durMs - 10_000) sp.edit().remove("pos_$uri").apply()
        else if (posMs > 5_000) sp.edit().putLong("pos_$uri", posMs).apply()
    }
    fun position(uri: String): Long = sp.getLong("pos_$uri", 0L)

    fun recents(): List<RecentItem> {
        val raw = sp.getString("recents", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        val out = mutableListOf<RecentItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val uri = o.optString("uri")
            out.add(RecentItem(uri, o.optString("title"), o.optLong("ts"),
                isStream = RecentSource.resolve(
                    if (o.has("stream")) o.optBoolean("stream") else null, uri)))
        }
        return out
    }

    fun addRecent(uri: String, title: String) {
        val list = recents().filter { it.uri != uri }.toMutableList()
        list.add(0, RecentItem(uri, title, System.currentTimeMillis(),
            isStream = RecentSource.isStreamUri(uri)))
        val arr = JSONArray()
        list.take(30).forEach { arr.put(JSONObject().put("uri", it.uri).put("title", it.title)
            .put("ts", it.lastPlayed).put("stream", it.isStream)) }
        sp.edit().putString("recents", arr.toString()).apply()
    }
}
