package com.vivlume.media

import android.content.Context
import android.content.res.Configuration
import android.view.View
import java.util.Locale

/**
 * زبان رابط کاربری (نسخهٔ ۱٫۶): فارسی (پیش‌فرض، راست‌چین) یا انگلیسی
 * (چپ‌چین). متن‌های رابط در کد به فارسی نوشته شده‌اند و در حالت انگلیسی
 * با [t] ترجمه می‌شوند: اول تطابق کامل، بعد جایگزینی عبارت‌های شناخته‌شده
 * برای متن‌های ترکیبی (مثل «۵ ثانیه» یا «نسبت تصویر: برازش»). لاگ برنامه
 * عمداً فارسی می‌ماند تا عیب‌یابی با مرتضی یکدست باشد.
 *
 * نسخهٔ ۱٫۸٫۹: متن‌های ثابت در منابع استاندارد اندروید هم هستند
 * (res/values/strings.xml فارسی و res/values-en/strings.xml انگلیسی)
 * و [init] با Context آن‌ها را می‌خواند و نقشهٔ تطابق کامل را از منابع
 * می‌سازد؛ نقشهٔ داخل کد فقط پشتیبان (تست واحد/بدون Context) است و تست
 * کامل‌بودن، هماهنگی XML و نقشه را بررسی می‌کند تا غلط تایپی در متن
 * فارسی بی‌صدا ترجمه را خراب نکند. متن‌های ترکیبی همچنان با جایگزینی
 * عبارت‌ها ترجمه می‌شوند.
 */
object L10n {
    const val FA = "fa"
    const val EN = "en"

    var lang: String = FA
    val isEn: Boolean get() = lang == EN
    val dir: Int get() = if (isEn) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
    val textDir: Int get() = if (isEn) View.TEXT_DIRECTION_LTR else View.TEXT_DIRECTION_RTL

    fun init(prefs: Prefs) = init(null, prefs)

    fun init(context: Context?, prefs: Prefs) {
        // پیش‌فرض نصب تازه انگلیسی است (۱٫۱۰٫۴)؛ انتخاب ذخیره‌شدهٔ کاربر دست نمی‌خورد
        lang = if (prefs.language == FA) FA else EN
        if (context != null) loadFromResources(context)
    }

    /** خواندن متن‌های ثابت از strings.xml (فارسی) و values-en (انگلیسی) */
    private fun loadFromResources(context: Context) {
        try {
            fun localized(locale: Locale): Context {
                val config = Configuration(context.resources.configuration)
                config.setLocale(locale)
                return context.createConfigurationContext(config)
            }
            val faContext = localized(Locale("fa"))
            val enContext = localized(Locale("en"))
            val loaded = LinkedHashMap<String, String>()
            for (field in R.string::class.java.fields) {
                if (!field.name.startsWith("str_")) continue
                val id = field.getInt(null)
                loaded[faContext.getString(id)] = enContext.getString(id)
            }
            // نسخهٔ 0.0.2: نقشهٔ داخل کد کنار گذاشته نمی‌شود؛ منابع روی آن
            // نوشته می‌شوند تا متنی که فقط در کد ترجمه دارد فارسی نماند
            if (loaded.isNotEmpty()) exact = codeExact + loaded
        } catch (e: Exception) {
            // پشتیبان داخل کد می‌ماند؛ ترجمه نباید برنامه را از کار بیندازد
        }
    }

    /** نقشهٔ تطابق کامل فعلی؛ برای تست کامل‌بودن strings.xml */
    fun exactEntries(): Map<String, String> = exact

    fun t(s: String): String {
        if (!isEn || s.isEmpty()) return s
        exact[s]?.let { return it }
        composite(s)?.let { return it }
        var out = s
        // «از ۱:۰۵ ادامه بده» ← «From 1:05 resume» (بدون دست‌کاری «برازش»)
        if (out.startsWith("از ")) out = "From " + out.removePrefix("از ")
        for ((fa, en) in fragments) {
            if (out.contains(fa)) out = out.replace(fa, en)
        }
        return out
    }

    /**
     * متن‌های ترکیبی «عنوان: مقدار» و «عنوان ۱۲٪» (نسخهٔ 0.0.2): اگر عنوان
     * تطابق کامل داشته باشد، کل عنوان ترجمه می‌شود و مقدار جدا؛ قبلاً
     * جایگزینی تکه‌ای «روشنایی تصویر: ۰» را «Brightness تصویر: ۰» می‌کرد.
     */
    private fun composite(s: String): String? {
        val colon = s.indexOf(':')
        if (colon > 0) {
            val head = s.substring(0, colon).trim()
            val en = exact[head] ?: exact["$head:"]?.removeSuffix(":")
            if (en != null) {
                val rest = s.substring(colon + 1)
                val lead = rest.takeWhile { it == ' ' || it == '\u200f' || it == '\u200e' }
                val tail = rest.substring(lead.length)
                return "$en: " + (if (tail.isEmpty()) "" else t(tail))
            }
        }
        val m = valueSuffix.matchEntire(s) ?: return null
        val en = exact[m.groupValues[1].trim()] ?: return null
        return en + " " + m.groupValues[2].replace("٪", "%")
    }

    private val valueSuffix =
        Regex("^(.+?)\\s+([-+\u2212]?[0-9\u06F0-\u06F9][0-9\u06F0-\u06F9.,\u066B:]*\\s*[٪%×]?)$")

    /** ترجمهٔ کامل متن‌های ثابت رابط (پشتیبان داخل کد) */
    private val codeExact: Map<String, String> = mapOf(
        // صفحهٔ اصلی
        "سینمای شخصی تو" to "Your personal cinema",
        "پخش حرفه‌ای • کدک‌های کامل • LUT" to "Pro playback • Full codecs • LUT",
        "هر فیلمی، با رنگ\nدلخواه خودت" to "Every film, in your\nown colors",
        "ویدیوهات رو با رنگ دلخواه خودت ببین." to
            "Watch your videos in your own colors.",
        "ادامهٔ تماشا" to "Continue watching",
        "ویدیوهای گوشی" to "Videos on this phone",
        "در حال جست‌وجوی ویدیوها…" to "Searching for videos…",
        "جست‌وجو در ویدیوها…" to "Search videos…",
        "دسترسی به ویدیوها داده نشد" to "Video access not granted",
        "بدون اجازه، فهرست ویدیوهای گوشی نشون داده نمی‌شه؛ با دکمهٔ زیر فایلت رو باز کن." to
            "Without permission the video list can't be shown; open a file with the button below.",
        "ویدیو" to "Video",
        "هنوز ویدیویی پیدا نشد" to "No videos found yet",
        "روی گوشی ویدیویی پیدا نکردیم؛ با دکمهٔ زیر از هر پوشه‌ای فایل باز کن." to
            "We found no videos on this phone; open a file from any folder with the button below.",
        "نتیجه‌ای نیست" to "No results",
        "انتخاب ویدیو از فایل‌ها" to "Pick a video from files",
        // حالت تلویزیون (۱٫۱۷٫۰)
        "حالت تلویزیون" to "TV mode",
        "خانه" to "Home",
        "ویدیوها" to "Videos",
        "تنظیمات" to "Settings",
        "انتخاب‌گر فایل روی این دستگاه نیست" to "No file picker on this device",
        // زبانه‌ها و نمایش کتابخانه (۱٫۶)
        "پخش محلی" to "Local",
        "استریم" to "Stream",
        "همهٔ ویدیوها" to "All videos",
        "پوشه‌ها" to "Folders",
        "دو ستونه" to "Grid",
        "لیست" to "List",
        "چینش ویدیوها" to "Video layout",
        "بازگشت به پوشه‌ها" to "Back to folders",
        "پوشهٔ دیگری" to "Other folder",
        "حافظهٔ داخلی" to "Internal storage",
        // استریم
        "استریم از طریق URL" to "Stream from URL",
        "لینک مستقیم ویدیو یا جریان زنده را وارد کن؛ MP4/WebM و HLS ‏(.m3u8) و DASH ‏(.mpd) پشتیبانی می‌شوند." to
            "Enter a direct video or live-stream link; MP4/WebM, HLS (.m3u8) and DASH (.mpd) are supported.",
        "پخش استریم" to "Play stream",
        "الصاق از کلیپ‌بورد" to "Paste from clipboard",
        "کلیپ‌بورد خالی است" to "Clipboard is empty",
        "آدرس‌های اخیر" to "Recent URLs",
        "پاک‌کردن همه" to "Clear all",
        "آدرس استریم درست نیست" to "Invalid stream URL",
        "مستقیم" to "Direct",
        "آدرس خالی است؛ لینک استریم را وارد یا الصاق کن." to
            "The URL is empty; enter or paste a stream link.",
        "آدرس نباید فاصله داشته باشد؛ لینک کامل را بدون فاصله وارد کن." to
            "The URL must not contain spaces; enter the full link without spaces.",
        "قالب آدرس درست نیست؛ نمونه: https://example.com/movie.mp4" to
            "Invalid URL format; example: https://example.com/movie.mp4",
        "فقط آدرس‌های http و https پشتیبانی می‌شوند." to
            "Only http and https URLs are supported.",
        "نام سرور در آدرس پیدا نشد؛ لینک کامل را وارد کن." to
            "No host found in the URL; enter the full link.",
        // تنظیمات برنامه
        "تنظیمات برنامه" to "App settings",
        // صفحهٔ تنظیمات دسته‌بندی‌شده و درباره (۱٫۷)
        "ظاهر و محیط برنامه" to "Appearance",
        "زبان، حالت شب و روز، پالت رنگی" to "Language, dark/light mode, color palette",
        "کنترل‌ها، حرکات لمسی، پیش‌فرض‌ها" to "Controls, gestures, defaults",
        "زیرنویس" to "Subtitles",
        "پخش" to "Playback",
        "زیرنویس، صدا، تصویر و LUT" to "Subtitles, audio, picture & LUT",
        "محیط پلیر، زیرنویس، صدا، تصویر و LUT" to "Player environment, subtitles, audio, picture & LUT",
        "زیرنویس، صدا و تصویر" to "Subtitles, audio & picture",
        "اندازه، رنگ و موقعیت" to "Size, color and position",
        "صدا" to "Audio",
        "تصویر" to "Picture",
        "حرکت تنظیم صدا" to "Volume gesture",
        "تصویر و LUT" to "Picture & LUT",
        "روشنایی، کنتراست، اشباع و پالت رنگی فیلم" to "Brightness, contrast, saturation and film LUTs",
        "بافر، هدر، User-Agent و تاریخچه" to "Buffer, headers, User-Agent and history",
        "لاگ و عیب‌یابی" to "Log & diagnostics",
        "مشاهدهٔ لاگ و ارسال به سازنده" to "View the log and send it to the developer",
        // حالت پیشرفته و اطلاعات فنی (0.0.25)
        "حالت پیشرفته" to "Advanced mode",
        "نمایش اطلاعات فنی" to "Show technical info",
        "فریم منبع" to "Source fps",
        "ورودی فریم‌ساز" to "Interp input",
        "خروجی" to "Output",
        "فریم میانی" to "Interpolated",
        "بیت‌ریت ویدیو" to "Video bitrate",
        "بیت‌ریت صدا" to "Audio bitrate",
        "دیکدر" to "Decoder",
        "فریم افتاده" to "Dropped frames",
        "GPU حرکت/رسم" to "GPU motion/draw",
        "GPU ماسک/پرکردن" to "GPU mask/fill",
        "رزولوشن داخلی" to "Internal resolution",
        "بافر" to "Buffer",
        "تقریبی" to "approx.",
        "با روشن‌کردن حالت پیشرفته، گزینهٔ «نمایش اطلاعات فنی» در منوی تنظیمات پخش پلیر ظاهر می‌شود و فریم‌ریت، بیت‌ریت، دیکدر و آمار فریم‌سازی روی ویدیو نمایش داده می‌شود. خاموش‌کردنش گزینه و پوشش را همان لحظه پنهان می‌کند." to "Turning on Advanced mode shows the “Show technical info” option in the player's playback settings menu, with frame rate, bitrate, decoder and frame-interpolation stats over the video. Turning it off hides the option and the overlay immediately.",
        "روشن" to "On",
        "دربارهٔ برنامه" to "About",
        "توضیح برنامه، نسخه و مجوزها" to "About the app, version and licenses",
        "نسخه و مجوزها" to "Version and licenses",
        // نرم‌سازی حرکت Optical Flow (۷ دی ۱۴۰۵)
        "نرم‌سازی حرکت" to "Motion smoothing",
        "نرم‌سازی حرکت (Optical Flow)" to "Motion smoothing (Optical Flow)",
        "نرم‌سازی حرکت (Optical Flow) به‌صورت پیش‌فرض" to "Motion smoothing (Optical Flow) by default",
        "فریم دو برابر (۲۴→۴۸، ۳۰→۶۰)" to "Double frame rate (24→48, 30→60)",
        "تیزی و بزرگ‌نمایی (AMD)" to "Sharpening & upscaling (AMD)",
        "روش تیزی" to "Sharpening method",
        "توضیح" to "Explanation",
        "در حال بافرینگ…" to "Buffering…",
        "آزمایشی؛ فقط تا 1080p و غیر HDR" to "Experimental; up to 1080p, non-HDR only",
        "فقط شارپنینگ؛ سبک‌ترین، برای ویدیوی هم‌اندازهٔ صفحه یا کنار نرم‌سازی حرکت" to "Sharpening only; the lightest, for video already at screen size or alongside motion smoothing",
        "AMD FSR 1 (بدون هوش مصنوعی)" to "AMD FSR 1 (no AI)",
        "بزرگ‌نمایی لبه‌آگاه تا اندازهٔ صفحه + شارپنینگ RCAS؛ برای 480p و 720p بهترین. با نرم‌سازی حرکت روشن، فقط شارپنینگ" to "Edge-aware upscaling to screen size + RCAS sharpening; best for 480p and 720p. With motion smoothing on, sharpening only",
        "بزرگ‌نمایی هوش مصنوعی" to "AI upscaling",
        "در دسترس نیست: FSR 4 فقط روی کارت‌های گرافیک دسکتاپ AMD است و نسخهٔ اندرویدی ندارد" to "Not available: FSR 4 runs only on AMD desktop graphics cards and has no Android version",
        "حالت فریم‌سازی" to "Interpolation mode",
        "۶۰ فریم (پیش‌فرض)" to "60 fps (default)",
        "هم‌نرخ نمایشگر؛ روان‌ترین حرکت، آرتیفکت بیشتر و مصرف GPU بالاتر" to "Matches the display rate; smoothest motion, more artifacts and higher GPU load",
        "فریم دو برابر" to "Double frame rate",
        "۲۴→۴۸ و ۳۰→۶۰؛ فقط فریم وسط ساخته می‌شود، آرتیفکت کمتر. روی نمایشگر ۶۰ هرتز ۴۸ فریم کمی نامنظم است" to "24→48 and 30→60; only the middle frame is built, fewer artifacts. On a 60 Hz display, 48 fps is slightly uneven",
        "آزمایشی: با برآورد حرکت فریم میانی واقعی می‌سازد. فقط تا 1080p و غیر HDR و باتری بیشتری مصرف می‌کند." to "Experimental: builds real in-between frames from estimated motion. Up to 1080p, non-HDR only, and uses more battery.",
        "آزمایشی: با برآورد حرکت بین فریم‌ها فریم میانی واقعی می‌سازد. فقط تا 1080p و غیر HDR و باتری بیشتری مصرف می‌کند. داخل پلیر هم در بخش تنظیم تصویر می‌توانی حین پخش روشن و خاموشش کنی و حالتش را عوض کنی." to "Experimental: builds real in-between frames from estimated motion. Up to 1080p, non-HDR only, and uses more battery. You can also turn it on or off and switch its mode during playback in the player's picture settings.",
        "آزمایشی: با برآورد حرکت بین فریم‌ها فریم میانی واقعی می‌سازد و ویدیوهای ۲۴ و ۳۰ فریمی را با نرخ نمایشگر پخش می‌کند. فقط تا 1080p و غیر HDR؛ در حرکت‌های خیلی سریع ممکن است لبه‌ها کمی موج بردارند و باتری بیشتری مصرف می‌شود." to "Experimental: estimates motion between frames to create real in-between frames, so 24 and 30 fps videos play at your display's refresh rate. Up to 1080p and non-HDR only; very fast motion may make edges ripple slightly, and it uses more battery.",
        "آزمایشی: با برآورد حرکت بین فریم‌ها فریم میانی واقعی می‌سازد و ویدیوهای ۲۴ و ۳۰ فریمی را با نرخ نمایشگر پخش می‌کند. فقط تا 1080p و غیر HDR؛ در حرکت‌های خیلی سریع ممکن است لبه‌ها کمی موج بردارند و باتری بیشتری مصرف می‌شود. داخل پلیر هم در بخش تنظیم تصویر می‌توانی حین پخش روشن و خاموشش کنی." to "Experimental: estimates motion between frames to create real in-between frames, so 24 and 30 fps videos play at your display's refresh rate. Up to 1080p and non-HDR only; very fast motion may make edges ripple slightly, and it uses more battery. You can also turn it on or off during playback in the player's picture settings.",
        "فریم‌سازی روی این گوشی کار نکرد و خاموش شد" to "Frame interpolation didn't work on this device and was turned off",
        "بازگشت" to "Back",
        "همهٔ تنظیم‌ها همان لحظه ذخیره می‌شوند و در اجرای بعدی برنامه هم می‌مانند." to
            "All settings are saved instantly and kept for the next launch.",
        "تأخیر زیرنویس" to "Subtitle delay",
        "موقعیت زیرنویس" to "Subtitle position",
        "خیلی پایین" to "Very low",
        "پایین" to "Low",
        "کمی بالاتر" to "A bit higher",
        "وسط پایین" to "Lower middle",
        "بالاتر" to "Higher",
        "نزدیک وسط" to "Near middle",
        "موقعیت زیرنویس داخل پلیر هم با قدم‌های ریزتر قابل تنظیم است و همان‌جا ذخیره می‌شود؛ تأخیر زیرنویس هم داخل خود پلیر هنگام پخش تنظیم می‌شود." to
            "Subtitle position can also be fine-tuned inside the player and is saved there; subtitle delay is adjusted inside the player during playback.",
        "تأخیر زیرنویس و تأخیر صدا داخل خود پلیر هنگام پخش تنظیم می‌شود." to
            "Subtitle delay and audio delay are adjusted inside the player during playback.",
        "تأخیر صدا" to "Audio delay",
        "انتخاب ترک صوتی و تأخیر صدا داخل خود پلیر هنگام پخش انجام می‌شود." to
            "Audio track selection and audio delay are inside the player during playback.",
        "روشنایی تصویر" to "Picture brightness",
        "کنتراست تصویر" to "Picture contrast",
        "اشباع رنگ تصویر" to "Picture saturation",
        "LUT فعلی" to "Current LUT",
        "بدون LUT" to "No LUT",
        "فایل سفارشی" to "Custom file",
        "انتخاب LUT داخل پلیر و در بخش تنظیم تصویر انجام می‌شود." to
            "LUT selection is inside the player, in picture settings.",
        "شدت LUT" to "LUT intensity",
        "بازنشانی تنظیم تصویر" to "Reset picture settings",
        "تنظیم تصویر بازنشانی شد" to "Picture settings reset",
        "تنظیم دقیق روشنایی، کنتراست، اشباع و انتخاب از ۳۶ پریست LUT داخل پلیر و در بخش تنظیم تصویر با پیش‌نمایش زنده انجام می‌شود." to
            "Fine brightness, contrast, saturation and choosing from 36 LUT presets are inside the player, in picture settings with live preview.",
        "دربارهٔ Vivlume" to "About Vivlume",
        "سازنده" to "Made by",
        "مخزن گیت‌هاب" to "GitHub repository",
        "مجوزها" to "Licenses",
        "خود برنامه" to "The app itself",
        "کد Vivlume با مجوز MIT منتشر شده است؛ استفاده، کپی و تغییر آن آزاد است." to
            "Vivlume code is released under the MIT license; use, copy and modify freely.",
        "پریست‌های LUT ‏Clipabay" to "Clipabay LUT presets",
        "۱۶ پریست LUT از Clipabay با مجوز CC0 (مالکیت عمومی) آمده‌اند؛ بقیهٔ پریست‌ها ساختهٔ خود برنامه‌اند." to
            "16 LUT presets come from Clipabay under CC0 (public domain); the rest are built into the app.",
        "کتابخانه‌های Media3 با مجوز Apache 2.0 و اجزای FFmpeg با مجوز LGPL استفاده شده‌اند؛ متن کامل مجوزها در مستندات پروژه آمده است." to
            "Media3 libraries are used under Apache 2.0 and FFmpeg components under LGPL; full license texts are in the project docs.",
        "تازه‌های این نسخه" to "What's new",
        "نسخهٔ ۱٫۸٫۷: دیزاین جدید نوار پایین پلیر؛ آیکون یکی‌شدهٔ زیرنویس و صدا حذف شد و در نوار فقط دکمهٔ زیرنویس با آیکون کلاسیک و واضح CC هست، کنار تنظیم تصویر و تمام‌صفحه. ترک صدا و تأخیرش حذف نشده و داخل شیت زیرنویس با بخش جدا و در منوی تنظیمات پلیر در دسترس است؛ همهٔ ویژگی‌ها حفظ شده‌اند." to
            "Version 1.8.7: new player bottom-bar design; the merged subtitles-and-audio icon is gone and the bar now has only a subtitles button with a clean classic CC icon, next to picture adjustment and fullscreen. Audio track and delay are not removed: they live in a clearly labeled section inside the subtitles sheet and in the player settings menu; all features are preserved.",
        "زبان برنامه" to "App language",
        "فارسی" to "Persian (فارسی)",
        "انگلیسی" to "English",
        "حالت نمایش" to "Appearance",
        "حالت شب" to "Dark mode",
        "حالت روز" to "Light mode",
        "هماهنگ با سیستم" to "Follow system",
        "پالت رنگی رابط کاربری" to "UI color palette",
        "سبک رابط کاربری" to "UI style",
        "WinUI 3 پیش‌فرض است؛ Pixel UI گرد و تونال و Liquid Glass شیشه‌ای و شناور است. پالت و حالت شب/روز روی هر سه کار می‌کنند." to "WinUI 3 is the default; Pixel UI is rounded and tonal, Liquid Glass is translucent and floating. Palettes and dark/light work in all three.",
        "حرکت و انیمیشن" to "Motion and animation",
        "انیمیشن‌های رابط کاربری" to "UI animations",
        "گذار نرم منوها، زبانه‌ها، دکمه‌ها و تعویض آهنگ. خاموش‌کردنش همهٔ انیمیشن‌ها را فوری می‌کند." to "Smooth transitions for menus, tabs, buttons and track changes. Turning it off makes every animation instant.",
        "سبز سیدی و شاموتی" to "Teal & Mustard",
        "بنفش نیمه‌شب" to "Midnight Violet",
        "غروب مرجانی" to "Sunset Coral",
        "شب زمردی" to "Emerald Night",
        "گرافیت و طلایی" to "Graphite & Gold",
        "آبی اقیانوسی" to "Ocean Blue",
        "رز نوآر" to "Rose Noir",
        "پلیر و استریم" to "Player & streaming",
        "شخصی‌سازی محیط پلیر" to "Player environment",
        "کنترل‌ها، حرکات، زیرنویس" to "Controls, gestures, subtitles",
        "تنظیمات استریم URL" to "URL streaming settings",
        "بافر، هدر، User-Agent" to "Buffer, headers, User-Agent",
        "لاگ برنامه" to "App log",
        "مشاهدهٔ لاگ" to "View log",
        "ارسال لاگ به سازنده" to "Send log to the developer",
        "فایل لاگ در تلگرام" to "Log file in Telegram",
        "اگه خطایی دیدی، با «ارسال لاگ به سازنده» لاگ کامل به‌صورت فایل به تلگرام می‌رود؛ فقط چت سازنده رو انتخاب کن و ارسال رو بزن تا دقیق پیداش کنیم." to
            "If you see an error, “Send log to the developer” sends the full log as a file to Telegram; just pick the developer’s chat and tap send so we can pinpoint it.",
        "فایل لاگ در تلگرام باز می‌شود؛ چت سازنده رو انتخاب کن و ارسال رو بزن." to
            "The log file opens in Telegram; pick the developer’s chat and tap send.",
        "چت سازنده رو انتخاب کن و ارسال رو بزن" to "Pick the developer’s chat and tap send",
        "کپی همهٔ لاگ" to "Copy full log",
        "اشتراک‌گذاری" to "Share",
        "پاک‌کردن" to "Clear",
        "لاگ پاک شد" to "Log cleared",
        "هنوز لاگی ثبت نشده است." to "No log entries yet.",
        "ذخیره" to "Save",
        "ذخیره شد" to "Saved",
        "بستن" to "Close",
        "کپی خطا" to "Copy error",
        "خطای Vivlume" to "Vivlume error",
        "کپی شد؛ می‌تونی برای سازنده بفرستی" to "Copied; you can send it to the developer",
        "با دکمهٔ «ارسال لاگ به سازنده» لاگ کامل و همین خطا به‌صورت فایل به تلگرام می‌رود؛ فقط چت سازنده را انتخاب کن و ارسال را بزن." to
            "“Send log to the developer” sends the full log and this error as a file to Telegram; just pick the developer’s chat and tap send.",
        // شخصی‌سازی محیط پلیر
        "پنهان‌شدن خودکار کنترل‌ها" to "Auto-hide controls",
        "هرگز" to "Never",
        "دوبار لمس: جلو/عقب" to "Double-tap seek",
        "سرعت پیش‌فرض پخش" to "Default playback speed",
        "برازش" to "Fit",
        "پر کردن صفحه" to "Fill screen",
        "برش و زوم" to "Crop & zoom",
        "کشیده" to "Stretch",
        "اجباری ۱۶:۹" to "Force 16:9",
        "اجباری ۴:۳" to "Force 4:3",
        "اندازهٔ اصلی" to "Original size",
        "نسبت تصویر پیش‌فرض" to "Default aspect ratio",
        "زرد شاموتی" to "Mustard",
        "سبز سیدی" to "Teal",
        "سفید" to "White",
        "قرمز" to "Red",
        "رنگ نوار پیشرفت" to "Progress bar color",
        "حساسیت حرکات لمسی" to "Gesture sensitivity",
        "ادامه از همان‌جا" to "Resume where left off",
        "همیشه از ابتدا" to "Always from start",
        "ادامهٔ پخش" to "Resume playback",
        "حرکات لمسی پلیر" to "Player gestures",
        "کشیدن عمودی چپ: روشنایی" to "Swipe left side: brightness",
        "کشیدن عمودی راست: صدا" to "Swipe right side: volume",
        "کشیدن افقی: جست‌وجو در ویدیو" to "Swipe horizontally: seek",
        "روشن‌ماندن صفحه هنگام پخش" to "Keep screen on while playing",
        "زیرنویس پیش‌فرض" to "Subtitle defaults",
        "اندازهٔ متن زیرنویس" to "Subtitle text size",
        "رنگ زیرنویس" to "Subtitle color",
        "سرعت و نسبت تصویر انتخابی داخل پلیر هم ذخیره می‌شود و پخش بعدی با همان شروع می‌شود." to
            "Speed and aspect ratio chosen in the player are also saved and used next time.",
        // تنظیمات استریم
        "اندازهٔ بافر استریم" to "Stream buffer size",
        "User-Agent سفارشی" to "Custom User-Agent",
        "پیش‌فرض" to "Default",
        "تنظیم شده" to "Set",
        "خالی بگذار تا پیش‌فرض پلیر استفاده شود" to "Leave empty to use the player default",
        "هدرهای سفارشی" to "Custom headers",
        "ندارد" to "None",
        "هر خط یک هدر، مثل:\nReferer: https://example.com/\nAuthorization: Bearer …" to
            "One header per line, e.g.:\nReferer: https://example.com/\nAuthorization: Bearer …",
        "ترجیح دیکدر نرم‌افزاری FFmpeg" to "Prefer FFmpeg software decoder",
        "دیکدر نرم‌افزاری وقتی به کار می‌آید که گوشی کدک جریان را سخت‌افزاری پخش نمی‌کند؛ ممکن است باتری بیشتری مصرف کند." to
            "The software decoder helps when the phone can't decode the stream in hardware; it may use more battery.",
        "پاک‌کردن تاریخچهٔ استریم" to "Clear stream history",
        "تاریخچهٔ استریم پاک شد" to "Stream history cleared",
        "تنظیمات استریم" to "Streaming settings",
        // سورت
        "سورت ویدیوها" to "Sort videos",
        "اسم (الف تا ی)" to "Name (A to Z)",
        "اسم (ی تا الف)" to "Name (Z to A)",
        "حجم (بزرگ به کوچک)" to "Size (largest first)",
        "حجم (کوچک به بزرگ)" to "Size (smallest first)",
        "تاریخ (جدید به قدیم)" to "Date (newest first)",
        "تاریخ (قدیم به جدید)" to "Date (oldest first)",
        // رنگ‌های زیرنویس
        "زرد" to "Yellow",
        "سبز روشن" to "Light green",
        "آبی آسمانی" to "Sky blue",
        "صورتی" to "Pink",
        "نارنجی" to "Orange",
        "مشکی" to "Black",
        "سفارشی" to "Custom",
        // پلیر
        "تایمر خواب: پخش متوقف شد" to "Sleep timer: playback stopped",
        "صفحه قفل شد" to "Screen locked",
        "برای بازنشانی روی مقدار بزن" to "Tap the value to reset",
        "سرعت پخش" to "Playback speed",
        "نسبت تصویر" to "Aspect ratio",
        "زیرنویس" to "Subtitles",
        "ترک صدا" to "Audio track",
        "تنظیم تصویر و LUT" to "Picture & LUT",
        "رنگ و LUT" to "Color & LUT",
        "تیزی و حرکت" to "Sharpness & motion",
        "نسبت تصویر هم پیش‌نمایش زنده دارد و با دکمهٔ «اعمال» ذخیره می‌شود." to
            "Aspect ratio previews live too and is saved with the “Apply” button.",
        "تایمر خواب" to "Sleep timer",
        "فعال" to "On",
        "خاموش" to "Off",
        "تکرار A-B" to "A-B repeat",
        "نقطهٔ A ثبت شد" to "Point A set",
        "قفل صفحه" to "Lock screen",
        "تنظیمات پخش" to "Playback settings",
        "ترک صدا و تأخیر صدا" to "Audio track & delay",
        "زیرنویس و شخصی‌سازی" to "Subtitles & customization",
        "تنظیم تصویر" to "Picture adjustment",
        "انتخاب ترک صدا" to "Choose audio track",
        "تأخیر صدا" to "Audio delay",
        "مثبت یعنی صدا دیرتر از تصویر پخش شود؛ منفی یعنی صدا جلو بیفتد. هر قدم ۱۰۰ میلی‌ثانیه است." to
            "Positive delays the audio; negative moves it earlier. Each step is 100 ms.",
        "انتخاب زیرنویس داخلی" to "Choose embedded subtitles",
        "بارگذاری زیرنویس خارجی" to "Load external subtitles",
        "تأخیر زیرنویس" to "Subtitle delay",
        "ترکی از این نوع در فایل نیست" to "No track of this type in the file",
        "نامشخص" to "Unknown",
        "تکرار A-B فعال شد" to "A-B repeat on",
        "نقطهٔ پایان باید بعد از شروع باشد" to "End point must be after the start point",
        "تکرار A-B خاموش شد" to "A-B repeat off",
        "تایمر خواب خاموش شد" to "Sleep timer off",
        "زیرنویس خارجی بارگذاری شد" to "External subtitles loaded",
        "خطا در پخش ویدیو" to "Playback error",
        "خطا در وارد کردن LUT" to "LUT import error",
        "افکت‌های تصویر روی این گوشی خطا دادن؛ برای این ویدیو خاموششون کردم تا پخش ادامه پیدا کنه" to
            "Picture effects failed on this phone; I turned them off for this video so playback continues",
        // تنظیم تصویر و LUT
        "روشنایی تصویر" to "Brightness",
        "کنتراست" to "Contrast",
        "اشباع رنگ" to "Saturation",
        "پالت رنگی LUT" to "LUT color palette",
        "بدون LUT" to "No LUT",
        "فایل سفارشی (.cube)…" to "Custom file (.cube)…",
        "هیچ پالت رنگی اعمال نمی‌شود." to "No color palette is applied.",
        "یک فایل .cube از گوشی انتخاب کن." to "Pick a .cube file from the phone.",
        "پریست‌های Clipabay با مجوز CC0 (مالکیت عمومی) از clipabay.com/free-luts آمده‌اند؛ بقیهٔ پریست‌ها ساختهٔ خود برنامه‌اند." to
            "Clipabay presets are CC0 (public domain) from clipabay.com/free-luts; the rest are built into the app.",
        "وارد کردن فایل LUT (.cube)" to "Import LUT file (.cube)",
        "اعمال تغییرات تصویر" to "Apply picture changes",
        "اعمال و ذخیره شد ✓" to "Applied and saved ✓",
        "تنظیمات تصویر اعمال شد" to "Picture settings applied",
        "بازنشانی تنظیمات تصویر" to "Reset picture settings",
        "بازنشانی در پیش‌نمایش است؛ برای نهایی‌شدن دکمهٔ «اعمال» را بزن." to
            "Reset is in preview; tap “Apply” to make it final.",
        "پیش‌نمایش زنده است؛ برای ذخیره و اعمال نهایی دکمهٔ «اعمال» را بزن. اگه بدون اعمال ببندی، تغییرات برمی‌گردد." to
            "Live preview; tap “Apply” to save. Closing without applying reverts the changes.",
        "تغییرات ذخیره نشده‌اند؛ برای اعمال نهایی دکمهٔ «اعمال» را بزن." to
            "Unsaved changes; tap “Apply” to make them final.",
        "بازنشانی شد؛ برای نهایی‌شدن «اعمال» را بزن" to "Reset done; tap “Apply” to make it final",
        "فایل سفارشی" to "Custom file",
        "از پک رایگان Clipabay با مجوز CC0 (مالکیت عمومی)" to
            "From the free Clipabay pack, CC0 (public domain)",
        "سایه‌های سبزآبی و پوست گرم" to "Teal shadows, warm skin",
        "گرمای نگاتیو کلاسیک" to "Classic negative warmth",
        "آبی سرد شبانه" to "Cold night blue",
        "مشکی‌های بلند و رنگ آرام" to "Lifted blacks, calm colors",
        "اشباع و کنتراست بالا" to "High saturation and contrast",
        "تک‌رنگ تمیز" to "Clean monochrome",
        "نور طلایی غروب" to "Golden sunset light",
        "سبز عمیق جنگلی" to "Deep forest green",
        "کنتراست بالا، سایهٔ سبزآبی، پوست نارنجی" to "High contrast, teal shadows, orange skin",
        "سیاه‌وسفید پرکنتراست با سایهٔ عمیق" to "High-contrast B&W, deep shadows",
        "سپیا و غبار صحرا" to "Sepia and desert dust",
        "سرخابی و فیروزه‌ای نئونی" to "Neon magenta and cyan",
        "رنگ‌های نرم و روشن فیلم مستقل" to "Soft, bright indie-film colors",
        "کم‌اشباع و پرکنتراست، حس فیلم جنگی" to "Desaturated, high contrast, war-film feel",
        "گرم، محو و نوستالژیک" to "Warm, faded, nostalgic",
        "سبز بیمار و سایهٔ سنگین" to "Sickly green, heavy shadows",
        "نرم، صورتی و گرم" to "Soft, pink and warm",
        "آبی سرد و فلزی آینده" to "Cold metallic future blue",
        "شن داغ و آسمان سوخته" to "Hot sand, burnt sky",
        "آبی ـ سبز عمیق با قرمز کم" to "Deep blue-green, muted reds",
        // خطاهای فایل و LUT (۱٫۶٫۲)
        "فایل خوانده نشد" to "Could not read the file",
        "فایل" to "File",
        "فایل LUT یک‌بعدی ناقص است" to "The 1D LUT file is incomplete",
        "قالب LUT شناخته نشد (LUT_3D_SIZE یا LUT_1D_SIZE پیدا نشد)" to
            "Unrecognized LUT format (LUT_3D_SIZE or LUT_1D_SIZE not found)",
        // راه‌اندازی اولین ورود (۱٫۶)
        "به Vivlume خوش آمدی" to "Welcome to Vivlume",
        "زبان برنامه را انتخاب کن" to "Choose the app language",
        "حالت شب یا روز؟" to "Dark or light?",
        "پالت رنگی مورد علاقه‌ات" to "Your favorite color palette",
        "شروع کن" to "Get started",
        "ادامه" to "Continue",
        "قبلی" to "Back",
        // نسخهٔ ۱٫۹٫۰: مدیریت ویدیو، گاوصندوق، CAS و دیکدر
        "مدیریت ویدیو" to "Manage video",
        "اطلاعات" to "Info",
        "تغییر نام" to "Rename",
        "گاوصندوق" to "Vault",
        "حذف" to "Delete",
        "کپی مسیر" to "Copy path",
        "گاوصندوق ویدیوهای مخفی" to "Hidden videos vault",
        "اطلاعات فایل" to "File info",
        "نام فایل" to "File name",
        "مسیر" to "Path",
        "حجم" to "Size",
        "مدت" to "Duration",
        "رزولوشن" to "Resolution",
        "نرخ فریم" to "Frame rate",
        "کدک ویدیو" to "Video codec",
        "بیت‌ریت" to "Bitrate",
        "قالب" to "Format",
        "تاریخ افزودن" to "Date added",
        "آخرین تغییر" to "Last modified",
        "کپی مسیر فایل" to "Copy file path",
        "مسیر فایل کپی شد" to "File path copied",
        "کپی مسیر ناموفق بود" to "Copying the path failed",
        "در حال خواندن اطلاعات فایل…" to "Reading file info…",
        "تغییر نام ویدیو" to "Rename video",
        "نام جدید" to "New name",
        "نام جدید درست نیست" to "That name isn't valid",
        "فایلی با این نام در همین پوشه هست" to "A file with this name already exists in this folder",
        "نام ویدیو عوض شد" to "Video renamed",
        "تغییر نام ناموفق بود" to "Rename failed",
        "حذف ویدیو" to "Delete video",
        "این ویدیو حذف شود؟" to "Delete this video?",
        "انتقال به سطل زباله" to "Move to trash",
        "تا ۳۰ روز قابل برگشت" to "Restorable for 30 days",
        "حذف همیشگی" to "Delete permanently",
        "قابل برگشت نیست" to "Cannot be undone",
        "حذف همیشگی قابل برگشت نیست. مطمئنی؟" to "Permanent deletion cannot be undone. Are you sure?",
        "بله، همیشگی حذف کن" to "Yes, delete permanently",
        "به سطل زباله منتقل شد؛ تا ۳۰ روز قابل برگشته" to "Moved to trash; restorable for 30 days",
        "حذف شد" to "Deleted",
        "حذف ناموفق بود" to "Delete failed",
        "لغو شد" to "Cancelled",
        "مسیر فایل" to "File path",
        "انتقال به گاوصندوق" to "Move to vault",
        "انتقال به گاوصندوق ناموفق بود" to "Moving to the vault failed",
        "در حال رمزنگاری و انتقال به گاوصندوق…" to "Encrypting and moving to the vault…",
        "اول گاوصندوق را بساز و PIN تعیین کن؛ بعد برگرد و دوباره «گاوصندوق» را بزن" to "First create the vault and set a PIN; then come back and tap “Vault” again",
        "اول گاوصندوق را با PIN باز کن؛ بعد برگرد و دوباره «گاوصندوق» را بزن" to "First unlock the vault with your PIN; then come back and tap “Vault” again",
        "ویدیوها رمزنگاری و به گاوصندوق منتقل شدند. فایل‌های اصلی از گالری حذف شوند؟" to "The videos are encrypted in the vault. Delete the originals from the gallery?",
        "بله، اصلی‌ها حذف شوند" to "Yes, delete the originals",
        "نه، نگهشان دار" to "No, keep them",
        "به گاوصندوق منتقل شد" to "Moved to the vault",
        "افزودن ویدیو" to "Add video",
        "انصراف" to "Cancel",
        "اگه پین رو فراموش کنی، ویدیوهای گاوصندوق برای همیشه از دست می‌رن و هیچ راه بازیابی‌ای نیست." to "If you forget the PIN, the vault videos are lost forever with no way to recover them.",
        "این ویدیو برای همیشه از گاوصندوق حذف می‌شود و قابل برگشت نیست." to "This video will be permanently deleted from the vault and cannot be restored.",
        "با «افزودن ویدیو» یک ویدیو انتخاب کن تا رمزنگاری‌شده اینجا نگه داشته شود." to "Tap “Add video” to pick a video to keep here encrypted.",
        "باز کردن گاوصندوق" to "Unlock vault",
        "بازکردن فایل گالری ناموفق بود" to "Couldn't open the gallery file",
        "به گاوصندوق اضافه شد" to "Added to the vault",
        "تغییر پین" to "Change PIN",
        "تلاش ناموفق" to "failed attempts",
        "تکرار پین جدید" to "Repeat the new PIN",
        "حذف از گاوصندوق" to "Delete from vault",
        "حذف شود؟" to "Delete?",
        "خروجی به گالری" to "Export to gallery",
        "خطا در افزودن ویدیو" to "Error adding video",
        "خطا در حذف" to "Delete error",
        "خطا در خروجی گرفتن" to "Export error",
        "خطا در گاوصندوق" to "Vault error",
        "خواندن فهرست گاوصندوق ناموفق بود" to "Couldn't read the vault list",
        "در حال افزودن به گاوصندوق…" to "Adding to the vault…",
        "در حال خروجی گرفتن…" to "Exporting…",
        "در گالری ذخیره شد: Movies/Vivlume" to "Saved to gallery: Movies/Vivlume",
        "ذخیرهٔ پین جدید" to "Save new PIN",
        "ساختن فایل در گالری ناموفق بود" to "Couldn't create the gallery file",
        "ساختن گاوصندوق" to "Create vault",
        "قفل کردن" to "Lock",
        "ویدیو رمزنگاری می‌شود؛ برنامه را نبند." to "The video is being encrypted; don't close the app.",
        "ویدیو رمزگشایی و در گالری ذخیره می‌شود." to "The video will be decrypted and saved to the gallery.",
        "ویدیوها با رمزنگاری AES-256 داخل خود برنامه نگه داشته می‌شن و در گالری دیده نمی‌شن." to "Videos are kept inside the app with AES-256 encryption and don't appear in the gallery.",
        "ویدیوهای پنهان و رمزنگاری‌شده" to "Hidden, encrypted videos",
        "پین اشتباه است" to "Wrong PIN",
        "پین باید حداقل ۶ رقم باشد" to "PIN must be at least 6 digits",
        "پین جدید (حداقل ۶ رقم)" to "New PIN (at least 6 digits)",
        "پین را دوباره وارد کن" to "Enter the PIN again",
        "پین عوض شد" to "PIN changed",
        "پین فعلی" to "Current PIN",
        "پین فعلی اشتباه است" to "Current PIN is wrong",
        "پین گاوصندوق را وارد کن" to "Enter the vault PIN",
        "پین‌ها یکی نیستن؛ از اول وارد کن" to "PINs don't match; start again",
        "گاوصندوق خالی است" to "The vault is empty",
        "گاوصندوق ساخته شد" to "Vault created",
        "گاوصندوق موقتاً قفل است؛ %d ثانیه صبر کن" to "Vault temporarily locked; wait %d seconds",
        "گاوصندوق ویدیوها" to "Video vault",
        "یک پین حداقل ۶ رقمی انتخاب کن" to "Choose a PIN of at least 6 digits",
        "شارپنینگ AMD CAS" to "AMD CAS sharpening",
        "جزئیات ویدیوهای کم‌کیفیت و فشرده را بدون هالهٔ دور لبه‌ها تیزتر می‌کند." to "Sharpens detail in low-quality, compressed videos without halos around edges.",
        "دیکدر ویدیو" to "Video decoder",
        "سخت‌افزاری (HW)" to "Hardware (HW)",
        "نرم‌افزاری (SW)" to "Software (SW)",
        "سخت‌افزاری (HW) — سریع و کم‌مصرف" to "Hardware (HW) — fast and battery-friendly",
        "نرم‌افزاری (SW) — FFmpeg، برای فرمت‌های خاص" to "Software (SW) — FFmpeg, for special formats",
        "دیکدر سخت‌افزاری (HW) فعال شد" to "Hardware decoder (HW) enabled",
        "دیکدر نرم‌افزاری (SW) فعال شد" to "Software decoder (SW) enabled",
        "دیکدر سخت‌افزاری از قبل فعال است" to "Hardware decoder is already active",
        "دیکدر نرم‌افزاری از قبل فعال است" to "Software decoder is already active",
        // موزیک‌پلیر آزمایشی (۱٫۱۰٫۰)
        "موسیقی" to "Music",
        "آزمایشی" to "Experimental",
        "کتابخانهٔ موسیقی گوشی تو" to "Your phone music library",
        "کتابخانهٔ محلی" to "Local library",
        "پخش آهنگ" to "Play song",
        "آهنگ قبلی" to "Previous song",
        "آهنگ بعدی" to "Next song",
        "جست‌وجو در موسیقی…" to "Search music…",
        "آهنگ‌ها" to "Songs",
        "علاقه‌مندی‌ها" to "Favorites",
        "آلبوم‌ها" to "Albums",
        "هنرمندان" to "Artists",
        "پلی‌لیست‌ها" to "Playlists",
        "بدون عنوان" to "Untitled",
        "هنرمند ناشناس" to "Unknown artist",
        "آلبوم ناشناس" to "Unknown album",
        "دسترسی به موسیقی داده نشد؛ از تنظیمات گوشی اجازهٔ فایل‌های صوتی را بده." to "Music access not granted; allow audio files permission in phone settings.",
        "هنوز آهنگی را به علاقه‌مندی‌ها اضافه نکرده‌ای؛ روی قلب کنار آهنگ بزن." to "No favorites yet; tap the heart next to a song.",
        "هنوز پلی‌لیستی نساخته‌ای؛ از منوی هر آهنگ «افزودن به پلی‌لیست» را بزن." to "No playlists yet; use “Add to playlist” from a song menu.",
        "آهنگی روی گوشی پیدا نشد." to "No songs found on this phone.",
        "این پلی‌لیست خالی است" to "This playlist is empty",
        "پخش بعدی" to "Play next",
        "افزودن به صف پخش" to "Add to queue",
        "حذف از علاقه‌مندی‌ها" to "Remove from favorites",
        "افزودن به علاقه‌مندی‌ها" to "Add to favorites",
        "افزودن به پلی‌لیست" to "Add to playlist",
        "حذف از این پلی‌لیست" to "Remove from this playlist",
        "به‌عنوان آهنگ بعدی گذاشته شد" to "Set as next song",
        "به صف پخش اضافه شد" to "Added to queue",
        "به پلی‌لیست اضافه شد" to "Added to playlist",
        "پلی‌لیست تازه…" to "New playlist…",
        "نام پلی‌لیست" to "Playlist name",
        "ساختن پلی‌لیست" to "Create playlist",
        "نام پلی‌لیست را وارد کن" to "Enter a playlist name",
        "پلی‌لیست ساخته شد" to "Playlist created",
        "پلی‌لیست تازه" to "New playlist",
        "پخش پلی‌لیست" to "Play playlist",
        "تغییر نام پلی‌لیست" to "Rename playlist",
        "حذف پلی‌لیست" to "Delete playlist",
        "پلی‌لیست حذف شد" to "Playlist deleted",
        "مرتب‌سازی آهنگ‌ها" to "Sort songs",
        "چینش موسیقی: دو ستونه" to "Music layout: grid",
        "چینش موسیقی: لیست" to "Music layout: list",
        "عنوان" to "Title",
        "هنرمند" to "Artist",
        "آلبوم" to "Album",
        "تازه‌ترین‌ها" to "Newest",
        "طولانی‌ترین‌ها" to "Longest",
        "صف پخش" to "Queue",
        "متن ترانه" to "Lyrics",
        "کاور" to "Cover",
        "گزینه‌های بیشتر" to "More options",
        "اکولایزر" to "Equalizer",
        "سرعت" to "Speed",
        "متن ترانه‌ای کنار این فایل پیدا نشد؛ فایل .lrc هم‌نام آهنگ را کنارش بگذار." to "No lyrics found next to this file; put a same-name .lrc file beside it.",
        "تکرار همهٔ صف روشن شد" to "Repeat all on",
        "تکرار همین آهنگ روشن شد" to "Repeat one on",
        "تکرار خاموش شد" to "Repeat off",
        "تایمر خواب تنظیم شد" to "Sleep timer set",
        "خاموش‌کردن تایمر خواب" to "Turn off sleep timer",
        "سرعت پخش موسیقی" to "Music playback speed",
        "اکولایزر روی این گوشی در دسترس نیست؛ اول یک آهنگ پخش کن و دوباره امتحان کن." to "Equalizer is not available on this phone; play a song first and try again.",
        "پیش‌تنظیم‌ها" to "Presets",
        // چهار صفحهٔ موسیقی Liquid Glass (0.0.28)
        "پلی‌لیست‌های شما" to "Your playlists",
        "آلبوم‌های شما" to "Your albums",
        "مشاهده همه" to "See all",
        "ایستگاه‌های محلی" to "Local stations",
        "میکس‌های هوشمند روی گوشی تو" to "Smart mixes on your phone",
        "میکس علاقه‌مندی‌ها" to "Favorites mix",
        "تازه‌افزوده‌ها" to "Recently added",
        "پرپخش‌ترین‌ها" to "Most played",
        "پخش تصادفی همه" to "Shuffle all",
        "پرپخش‌ترین‌های شما" to "Your most played",
        "چارت محلی • بر اساس پخش‌های خودت روی این گوشی" to "Local chart • Based on your plays on this phone",
        "همهٔ آهنگ‌ها" to "All songs",
        "پخش این آهنگ" to "Play this song",
        "آخرین آلبوم" to "Latest album",
        "آهنگ‌های برتر" to "Top songs",
        "پخش همه" to "Play all",
        "افزودن هنرمند به علاقه‌مندی‌ها" to "Add artist to favorites",
        "حذف هنرمند از علاقه‌مندی‌ها" to "Remove artist from favorites",
        "هنرمند به علاقه‌مندی‌ها اضافه شد" to "Artist added to favorites",
        "هنرمند از علاقه‌مندی‌ها حذف شد" to "Artist removed from favorites",
        "۱۰۰ آهنگ برتر" to "Top 100 songs",
        "پرپخش‌ترین‌های شما • چارت محلی روی این گوشی" to "Your most played • Local chart on this phone",
        "هنوز پخشی ثبت نشده؛ رتبه‌بندی فعلاً با علاقه‌مندی و تازه‌ترین آهنگ‌هاست." to "No plays recorded yet; ranking uses favorites and newest songs for now.",
        "کتابخانه" to "Library",
        "جست‌وجو" to "Search",
        "تصادفی" to "Shuffle",
        "تکرار" to "Repeat",
        "بی‌نهایت" to "Infinity",
        "پخش تصادفی روشن شد" to "Shuffle on",
        "پخش تصادفی خاموش شد" to "Shuffle off",
        "تکرار یک آهنگ (بی‌نهایت) روشن شد" to "Repeat one (infinity) on",
        "تکرار یک آهنگ (بی‌نهایت) روشن است؛ همین آهنگ تکرار می‌شود." to "Repeat one (infinity) is on; this song will repeat.",
        "آهنگ دیگری در صف نیست." to "No more songs in the queue.",
        "موزیک‌پلیر آزمایشی" to "Experimental music player",
        "موزیک‌پلیر آزمایشی (Experimental)" to "Experimental music player",
        "یک موزیک‌پلیر آزمایشی به برنامه اضافه شده: کتابخانهٔ آهنگ‌ها، آلبوم و هنرمند، پلی‌لیست و علاقه‌مندی، پخش در پس‌زمینه و متن ترانه. اگر خوشت نیامد، از تنظیمات بخش «موسیقی» کامل خاموشش کن تا همهٔ نشانه‌هایش پاک شود." to "An experimental music player was added: song/album/artist library, playlists and favorites, background playback and lyrics. If you don't like it, turn it fully off in Settings → Music and all traces disappear.",
        "فعال‌کردن موسیقی" to "Enable music",
        "فعلاً نه" to "Not now",
        "این قابلیت آزمایشی (Experimental) است. با خاموش‌کردنش همهٔ نشانه‌های موسیقی از برنامه پاک می‌شود و برنامه به حالت قبل برمی‌گردد؛ پلی‌لیست‌ها و علاقه‌مندی‌ها نگه داشته می‌شوند تا اگر دوباره روشنش کردی سر جایشان باشند." to "This feature is experimental. Turning it off removes all music UI and restores the app; playlists and favorites are kept in case you turn it back on.",
        "فعال‌کردن موزیک‌پلیر" to "Enable music player",
        "بازکردن کتابخانهٔ موسیقی" to "Open music library",
        "داده‌های موسیقی" to "Music data",
        "حذف داده‌های موسیقی" to "Delete music data",
        "پلی‌لیست‌ها، علاقه‌مندی‌ها و سابقهٔ پخش موسیقی پاک می‌شوند. خود فایل‌های آهنگ روی گوشی دست نمی‌خورند. ادامه می‌دهی؟" to "Playlists, favorites and music playback history will be deleted. Song files on the phone are untouched. Continue?",
        "حذف کن" to "Delete",
        "داده‌های موسیقی حذف شدند" to "Music data deleted",
        "حذف داده‌ها فقط پلی‌لیست و علاقه‌مندی و سابقهٔ پخش را پاک می‌کند؛ فایل‌های آهنگ روی گوشی می‌مانند." to "Deleting data only removes playlists, favorites and playback history; song files stay on the phone.",
        "دانلود" to "Download",
        "دانلود فایل" to "Download file",
        "دانلودها" to "Downloads",
        "در حال بررسی لینک…" to "Checking link…",
        "دانلود ممکن نیست" to "Download not possible",
        "دانلود جریان‌های HLS و DASH ممکن نیست؛ فقط لینک مستقیم فایل (MP4/WebM/MKV و صوتی) دانلود می‌شود." to "HLS and DASH streams can't be downloaded; only direct file links (MP4/WebM/MKV and audio) can.",
        "حجم فایل" to "File size",
        "نامعلوم" to "Unknown",
        "اتصال هم‌زمان" to "Simultaneous connections",
        "پوشهٔ دانلود" to "Download folder",
        "حافظهٔ آزاد گوشی از حجم فایل کمتر است؛ ممکن است دانلود کامل نشود." to "Free storage is less than the file size; the download may not finish.",
        "شروع دانلود" to "Start download",
        "دانلود شروع شد" to "Download started",
        "در حال دانلود" to "Downloading",
        "مکث‌شده" to "Paused",
        "تمام‌شده" to "Done",
        "ناموفق" to "Failed",
        "لغوشده" to "Canceled",
        "در صف" to "Queued",
        "مکث" to "Pause",
        "لغو" to "Cancel",
        "پخش فایل" to "Play file",
        "حذف دانلود" to "Delete download",
        "حذف از فهرست" to "Remove from list",
        "حذف فایل هم" to "Delete file too",
        "بازکردن پوشهٔ دانلود" to "Open download folder",
        "پوشه باز نشد" to "Couldn't open folder",
        "تعداد اتصال دانلود" to "Download connections",
        "پوشهٔ دانلود ذخیره شد" to "Download folder saved",
        "بازگردانی پوشهٔ پیش‌فرض دانلود" to "Reset download folder to default",
        "دانلود فایل مستقیم استریم با چند اتصال هم‌زمان مثل IDM انجام می‌شود؛ اگر سرور دانلود چندبخشی را پشتیبانی نکند یا فایل کوچک باشد، خودکار تک‌رشته‌ای دانلود می‌شود. دانلود در پس‌زمینه با اعلان ادامه پیدا می‌کند و مکث/ادامه دارد." to "Direct stream files download with multiple simultaneous connections like IDM; if the server doesn't support segmented download or the file is small, it falls back to a single connection. Downloads continue in the background with a notification and can be paused/resumed.",
        "بافر، هدر، User-Agent، دانلود و تاریخچه" to "Buffer, headers, User-Agent, downloads and history",
        "دانلود در حال انجام است" to "Download in progress",
        "ارسال خودکار لاگ" to "Automatic log upload",
        "ارسال آنلاین لاگ" to "Upload log online",
        "همین حالا" to "Right now",
        "در حال ارسال لاگ…" to "Uploading log…",
        "لاگ آنلاین ارسال شد" to "Log uploaded online",
        "ارسال آنلاین لاگ ناموفق بود" to "Online log upload failed",
        "با روشن‌کردن ارسال خودکار، بعد از کرش در اجرای بعدی فقط لاگ فنی برنامه به سرور رلهٔ پیش‌فرض (Cloudflare Worker) فرستاده می‌شود." to "With automatic upload on, after a crash only the app's technical log is sent on next launch to the default relay server (Cloudflare Worker).",
        "فقط لاگ فنی برنامه (نسخه، دستگاه و رویدادهای داخلی) به سرور رلهٔ پیش‌فرض فرستاده می‌شود؛ فایل‌های تو فرستاده نمی‌شوند." to "Only the app's technical log (version, device and internal events) is sent to the default relay server; your files are not sent.",
        "ارسال" to "Send",
        "دستیار هوش مصنوعی" to "AI assistant",
        "گردآوری منتخب" to "Featured collection",
        "آلبوم برگزیده" to "Featured album",
        "برای دیدن آلبوم‌های بیشتر بکشید" to "Swipe to see more albums",
        "باز کردن مینی‌پلیر" to "Expand mini player",
        "بستن مینی‌پلیر" to "Collapse mini player",
        "پخش آلبوم" to "Play album",
        "افزودن آلبوم به علاقه‌مندی‌ها" to "Add album to favorites",
        "حذف آلبوم از علاقه‌مندی‌ها" to "Remove album from favorites",
        "چت و اطلاعات فیلم با کلید خودت" to "Chat and movie info with your own key",
        "ارائه‌دهنده" to "Provider",
        "سرویس سفارشی" to "Custom service",
        "کلید و مدل" to "Key and model",
        "کلید API" to "API key",
        "ذخیره شده" to "Saved",
        "وارد نشده" to "Not entered",
        "کلید API را اینجا وارد کن" to "Enter your API key here",
        "کلید خالی است" to "The key is empty",
        "کلید ذخیره شد" to "Key saved",
        "حذف کلید API" to "Delete API key",
        "کلید ذخیره‌شده از گوشی پاک می‌شود و دستیار تا ورود کلید تازه کار نمی‌کند. ادامه می‌دهی؟" to "The saved key will be removed from this phone and the assistant won't work until a new key is entered. Continue?",
        "کلید حذف شد" to "Key deleted",
        "نام مدل" to "Model name",
        "خالی بگذار تا مدل پیش‌فرض استفاده شود" to "Leave empty to use the default model",
        "آدرس پایهٔ سرویس" to "Service base URL",
        "مثل https://api.example.com/v1" to "e.g. https://api.example.com/v1",
        "تست اتصال" to "Test connection",
        "اول کلید را وارد کن" to "Enter the key first",
        "در حال تست اتصال…" to "Testing connection…",
        "اتصال دستیار برقرار است" to "Assistant connection works",
        "چت با دستیار" to "Chat with the assistant",
        "بازکردن چت دستیار" to "Open assistant chat",
        "کلید فقط رمزنگاری‌شده روی همین گوشی می‌ماند و فقط به همان ارائه‌دهنده فرستاده می‌شود؛ هیچ کلیدی داخل برنامه نیست. هزینهٔ مصرف با کلید خودت است." to "The key stays encrypted on this phone only and is sent only to that provider; no key is built into the app. Usage cost is on your own key.",
        "کلید رایگان Gemini را از aistudio.google.com/apikey بگیر. در پلیر هم دکمهٔ AI در نوار بالا اطلاعات فیلم در حال پخش و باکس پرسش را می‌آورد." to "Get a free Gemini key from aistudio.google.com/apikey. In the player, the AI button in the top bar brings info about the playing movie and a question box.",
        "گرفتن کلید رایگان Gemini" to "Get a free Gemini key",
        "مدل" to "Model",
        "انتخاب مدل" to "Choose model",
        "جست‌وجوی مدل…" to "Search models…",
        "به‌روزرسانی فهرست مدل‌ها" to "Refresh model list",
        "در حال گرفتن فهرست مدل‌ها…" to "Fetching model list…",
        "فهرست مدل‌ها به‌روز شد" to "Model list updated",
        "هنوز فهرست مدلی گرفته نشده؛ اول کلید را وارد و «به‌روزرسانی فهرست مدل‌ها» را بزن." to "No model list fetched yet; enter your key and tap Refresh model list.",
        "مدلی با این جست‌وجو پیدا نشد." to "No model matches this search.",
        "ورود دستی نام مدل" to "Enter model name manually",
        "گرفتن کلید Meta (Muse)" to "Get a Meta (Muse) key",
        "مرورگر باز نشد" to "Couldn't open the browser",
        "پاک‌کردن چت" to "Clear chat",
        "اول کلید API خودت را وارد کن" to "First enter your own API key",
        "دستیار با کلید خودت کار می‌کند و کلید فقط رمزنگاری‌شده روی همین گوشی می‌ماند. کلید رایگان Gemini را از aistudio.google.com/apikey بگیر و در تنظیمات دستیار وارد کن." to "The assistant works with your own key, which stays encrypted on this phone only. Get a free Gemini key from aistudio.google.com/apikey and enter it in the assistant settings.",
        "تنظیمات دستیار" to "Assistant settings",
        "گرفتن کلید رایگان" to "Get a free key",
        "سلام! دربارهٔ فیلم‌ها، موسیقی یا خود برنامه از من بپرس." to "Hi! Ask me about movies, music, or the app itself.",
        "پیامت را بنویس…" to "Write your message…",
        "چت پاک شد" to "Chat cleared",
        "در حال نوشتن…" to "Writing…",
        "کلید API معتبر نیست یا مدل/آدرس سرویس درست نیست؛ در تنظیمات دستیار بررسی کن." to "The API key is invalid or the model/service address is wrong; check the assistant settings.",
        "آدرس پایهٔ سرویس باید https باشد تا کلید API متن‌باز نرود؛ http فقط برای localhost و شبکهٔ محلی مجاز است." to "The service base address must use https so the API key is never sent in plain text; http is only allowed for localhost and local networks.",
        "سهمیه یا محدودیت نرخ ارائه‌دهنده تمام شده؛ کمی بعد دوباره تلاش کن." to "Provider quota or rate limit reached; try again later.",
        "سرور ارائه‌دهنده خطا داد؛ کمی بعد دوباره تلاش کن." to "The provider server returned an error; try again later.",
        "پاسخ خالی از دستیار رسید؛ دوباره تلاش کن." to "The assistant returned an empty reply; try again.",
        "ارتباط با دستیار برقرار نشد؛ اینترنت را بررسی کن." to "Couldn't reach the assistant; check your connection.",
        "در حال شناسایی فیلم…" to "Identifying the movie…",
        "پرسش تو:" to "Your question:",
        "دربارهٔ این فیلم بپرس…" to "Ask about this movie…",
        "برای اطلاعات فیلم اول کلید API خودت را در تنظیمات دستیار وارد کن. کلید رایگان Gemini از aistudio.google.com/apikey گرفته می‌شود و فقط رمزنگاری‌شده روی گوشی تو می‌ماند." to "For movie info, first enter your own API key in the assistant settings. A free Gemini key is available at aistudio.google.com/apikey and stays encrypted on your phone only.",
        "پخش‌کنندهٔ شخصی تو برای فیلم و موسیقی. چند گام کوتاه با هم برنامه را همان‌طور که دوست داری تنظیم می‌کنیم؛ همهٔ انتخاب‌ها بعداً در تنظیمات قابل تغییرند." to "Your personal player for movies and music. In a few short steps we will set the app up the way you like; every choice can be changed later in Settings.",
        "ظاهر برنامه را انتخاب کن" to "Choose the app appearance",
        "حالت روشن یا تیره، پالت رنگی و سبک رابط؛ هر انتخابی همین لحظه روی همین صفحه پیش‌نمایش داده می‌شود." to "Light or dark mode, color palette and interface style; every choice is previewed live on this screen.",
        "پالت رنگی" to "Color palette",
        "دسترسی به حافظه" to "Storage access",
        "برای اینکه ویدیوها و آهنگ‌های روی گوشی‌ات در کتابخانهٔ برنامه پیدا شوند، Vivlume به اجازهٔ خواندن فایل‌های رسانه‌ای نیاز دارد. فایل‌ها روی خود گوشی می‌مانند و جایی فرستاده نمی‌شوند." to "So the videos and songs on your phone appear in the app library, Vivlume needs permission to read media files. Files stay on your phone and are not sent anywhere.",
        "دسترسی داده شده است" to "Access granted",
        "دسترسی رد شده است؛ از تنظیمات گوشی می‌توانی آن را فعال کنی" to "Access was denied; you can enable it in your phone settings",
        "دسترسی هنوز داده نشده است" to "Access not granted yet",
        "هنوز اجازه‌ای خواسته نشده است" to "Permission has not been requested yet",
        "دادن اجازهٔ دسترسی" to "Grant access",
        "بدون اجازه هم می‌توانی ادامه بدهی و بعداً هر وقت خواستی از تنظیمات گوشی فعالش کنی؛ فقط کتابخانه خالی می‌ماند." to "You can continue without permission and enable it later in your phone settings; the library will just stay empty.",
        "یک موزیک‌پلیر آزمایشی داخل برنامه هست: کتابخانهٔ آهنگ‌ها، آلبوم و هنرمند، پلی‌لیست و علاقه‌مندی، پخش در پس‌زمینه و متن ترانه. اگر خوشت نیامد، از تنظیمات بخش «موسیقی» کامل خاموشش کن تا همهٔ نشانه‌هایش پاک شود." to "There is an experimental music player inside the app: song library, albums and artists, playlists and favorites, background playback and lyrics. If you do not like it, turn it fully off in Settings under Music and all traces disappear.",
        "فعال کردن موزیک‌پلیر" to "Enable the music player",
        "همه‌چیز آماده است" to "Everything is ready",
        "راه‌اندازی تمام شد. خلاصهٔ انتخاب‌هایت اینجاست؛ هر کدام را بعداً در تنظیمات می‌توانی تغییر بدهی." to "Setup is complete. Here is a summary of your choices; you can change any of them later in Settings.",
        "زبان" to "Language",
        "اجازهٔ حافظه" to "Storage permission",
        "داده شده" to "Granted",
        "داده نشده" to "Not granted",
        "سبک رابط" to "Interface style",
        "راه‌اندازی" to "Setup",
        "اجرای دوبارهٔ راه‌انداز" to "Run setup again",
        "زبان، ظاهر، اجازهٔ حافظه و موسیقی" to "Language, appearance, storage permission and music",
        "اطلاعات فیلم" to "Movie info",
        "اطلاعات خواننده" to "Artist info",
        "چت" to "Chat",
        "در حال گرفتن عکس و لینک از ویکی‌پدیا…" to "Fetching photo and links from Wikipedia…",
        "در حال گرفتن عکس و لینک…" to "Fetching photo and links…",
        "منبع عکس: Deezer، لینک: ویکی‌پدیا" to "Photo: Deezer, link: Wikipedia",
        "منبع عکس: Deezer" to "Photo source: Deezer",
        "منبع لینک: ویکی‌پدیا" to "Link source: Wikipedia",
        "عکس تأییدشده‌ای پیدا نشد؛ لینک‌های جستجو پایین هست." to "No verified photo found; search links are below.",
        "منبع عکس و لینک: ویکی‌پدیا" to "Photo and link source: Wikipedia",
        "منبع عکس: Apple TV (iTunes)، لینک: ویکی‌پدیا" to "Poster: Apple TV (iTunes), link: Wikipedia",
        "منبع عکس: Apple TV (iTunes)" to "Poster source: Apple TV (iTunes)",
        "منبع عکس: TVMaze، لینک: ویکی‌پدیا" to "Poster: TVMaze, link: Wikipedia",
        "منبع عکس: TVMaze" to "Poster source: TVMaze",
        "در ویکی‌پدیا چیزی پیدا نشد؛ لینک‌های جستجو پایین هست." to "Nothing found on Wikipedia; search links are below.",
        "ویکی‌پدیا" to "Wikipedia",
        "تریلر یوتیوب" to "YouTube trailer",
        "یوتیوب" to "YouTube",
        "درباره‌اش هر سؤالی داری بپرس." to "Ask anything about it.",
        "در حال شناسایی…" to "Identifying…",
        "دربارهٔ این خواننده بپرس…" to "Ask about this artist…",
        "از این خواننده در کتابخانه‌ات" to "From this artist in your library",
        "نام خوانندهٔ این آهنگ در فایل ثبت نشده است؛ برای اطلاعات خواننده اول کلید API خودت را در تنظیمات دستیار وارد کن." to "This song's artist is not stored in the file; for artist info, first enter your own API key in the assistant settings.",
        "برای اطلاعات خواننده اول کلید API خودت را در تنظیمات دستیار وارد کن. کلید رایگان Gemini از aistudio.google.com/apikey گرفته می‌شود و فقط رمزنگاری‌شده روی گوشی تو می‌ماند." to "For artist info, first enter your own API key in the assistant settings. A free Gemini key is available at aistudio.google.com/apikey and stays encrypted on your phone only.",
    )

    /** نقشهٔ تطابق کامل فعال: پشتیبان کد + منابع strings.xml */
    private var exact: Map<String, String> = codeExact

    /**
     * جایگزینی عبارت‌ها برای متن‌های ترکیبی؛ به ترتیب از بلند به کوتاه
     * اعمال می‌شوند تا عبارت‌های خاص‌تر اول ترجمه شوند.
     */
    private val fragments: List<Pair<String, String>> = listOf(
        " اتصال" to " connections",
        // متن‌های ترکیبی صفحهٔ تنظیمات و درباره (۱٫۷)
        "نسخهٔ" to "Version",
        "ورودی" to "entries",
        "آدرس" to "URLs",
        "هدر معتبر ذخیره شد" to "valid headers saved",
        "هدر" to "headers",
        "٪" to "%",
        // نام گزینه‌های سورت در متن ترکیبی وضعیت (۱٫۶٫۲)
        "اسم (الف تا ی)" to "Name (A to Z)",
        "اسم (ی تا الف)" to "Name (Z to A)",
        "حجم (بزرگ به کوچک)" to "Size (largest first)",
        "حجم (کوچک به بزرگ)" to "Size (smallest first)",
        "تاریخ (جدید به قدیم)" to "Date (newest first)",
        "تاریخ (قدیم به جدید)" to "Date (oldest first)",
        "در پیش‌نمایش آمد؛ برای نهایی‌شدن «اعمال» را بزن" to
            "is in preview; tap “Apply” to make it final",
        "اعمال شد (اندازه" to "applied (size",
        "فایل LUT ناقص است:" to "Incomplete LUT file:",
        "ردیف از" to "rows of",
        "مستقیم" to "Direct",
        "آدرس واردشده:" to "Entered URL:",
        "اگه استریم باز نشد، آدرس و اینترنت رو چک کن؛ بعضی سرورها هدر یا User-Agent خاص می‌خوان" to
            "If the stream won't open, check the URL and your connection; some servers need a special header or User-Agent",
        "(تنظیمات برنامه ← استریم)." to "(App settings → Streaming).",
        "پوزیشن زیرنویس از پایین:" to "Subtitle position from bottom:",
        "رنگ زیرنویس:" to "Subtitle color:",
        "فایل واردشدهٔ خودت:" to "Your imported file:",
        "فایل سفارشی:" to "Custom file:",
        "شدت LUT:" to "LUT intensity:",
        "نسبت تصویر:" to "Aspect ratio:",
        "پر کردن صفحه" to "Fill screen",
        "برش و زوم" to "Crop & zoom",
        "اجباری ۱۶:۹" to "Force 16:9",
        "اجباری ۴:۳" to "Force 4:3",
        "اندازهٔ اصلی" to "Original size",
        "برازش" to "Fit",
        "کشیده" to "Stretch",
        "سرعت پخش:" to "Playback speed:",
        "روشنایی" to "Brightness",
        "صدا" to "Volume",
        "ویدیو روی گوشی" to "videos on this phone",
        "نتیجه برای" to "results for",
        "ویدیویی پیدا نشد." to "no video found.",
        "برای" to "For",
        " • سورت: " to " • Sort: ",
        "مگابایت" to "MB",
        "ثانیه" to "sec",
        "دقیقه" to "min",
        "ورودی" to "entries",
        "هدر معتبر ذخیره شد" to "valid headers saved",
        "هدر" to "headers",
        "آدرس" to "URLs",
        "کانال" to "channels",
        "نقطهٔ A:" to "Point A:",
        "پخش بعد از" to "Playback stops after",
        "متوقف می‌شود" to "",
        "ادامه بده" to "resume",
        "ادامه می‌دیم" to "resuming",
        "فایل:" to "File:",
        "کد خطا:" to "Error code:",
        "پیام:" to "Message:",
        "علت:" to "Cause:",
        "افکت تصویر:" to "Picture effects:",
        "نوع جریان:" to "Stream type:",
        "فعال" to "On",
        "خاموش" to "Off",
        "۱۶:۹" to "16:9",
        "۴:۳" to "4:3",
        "٪" to "%",
        "ویدیو انتخاب شد" to "videos selected",
        " آهنگ" to " songs",
        "قدرت شارپنینگ:" to "Sharpening strength:",
        "ویدیو حذف شوند؟" to "videos be deleted?",
        "ویدیو منتقل شد" to "videos moved",
        "پسوند فایل" to "The file extension",
        "دست‌نخورده می‌ماند تا فایل خراب نشود." to "stays untouched so the file isn't broken.",
    ).sortedByDescending { it.first.length }
}

/**
 * گروه‌بندی ویدیوها بر اساس پوشه (نسخهٔ ۱٫۶)؛ منطق خالص و قابل تست.
 * نام پوشه از MediaStore (BUCKET_DISPLAY_NAME) می‌آید؛ ویدیوهای بدون
 * پوشه در گروه خالی قرار می‌گیرند و رابط کاربری برایشان نام پیش‌فرض می‌گذارد.
 */
object LibraryBrowse {
    const val BROWSE_ALL = 0
    const val BROWSE_FOLDERS = 1
    const val LAYOUT_GRID = 0
    const val LAYOUT_LIST = 1
    const val TAB_LOCAL = 0
    const val TAB_STREAM = 1
    const val TAB_MUSIC = 2

    /**
     * بخش مقصد ناوبری خانه (۱٫۱۵٫۲): درخواست کاربر همیشه اعمال می‌شود،
     * حتی اگر تب ذخیره‌شده از قبل همان باشد ولی صفحهٔ دیگری دیده شود
     * (برگشت از موسیقی با Local ذخیره‌شده، درحالی‌که استریم روی صفحه بود
     * و کلیک Local به‌خاطر گارد برابری بی‌اثر می‌شد).
     */
    fun resolveHomeTab(requested: Int): Int =
        if (requested == TAB_STREAM) TAB_STREAM else TAB_LOCAL

    /** آیکون چینش (۱٫۶٫۳): لمس، بین دو ستونه و لیست جابه‌جا می‌شود */
    fun nextLayoutMode(current: Int): Int =
        if (current == LAYOUT_GRID) LAYOUT_LIST else LAYOUT_GRID

    data class FolderGroup<T>(val folder: String, val items: List<T>)

    /** گروه‌ها بر اساس نام پوشه (بدون حساسیت به بزرگی حروف) مرتب می‌شوند؛
     *  ترتیب ویدیوهای داخل هر گروه همان ترتیب ورودی (سورت انتخابی) است. */
    fun <T> groupByFolder(items: List<T>, folderOf: (T) -> String): List<FolderGroup<T>> =
        items.groupBy { folderOf(it).trim() }
            .entries
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.key })
            .map { FolderGroup(it.key, it.value) }

    /** نمایش حجم فایل برای حالت لیست: B / KB / MB / GB با یک رقم اعشار */
    fun formatSize(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format("%.0f KB", bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 -> String.format("%.1f MB", bytes / (1024.0 * 1024))
        else -> String.format("%.2f GB", bytes / (1024.0 * 1024 * 1024))
    }

    /** تاریخ تغییر فایل به صورت yyyy/MM/dd برای حالت لیست */
    fun formatDate(epochSec: Long): String {
        if (epochSec <= 0) return ""
        val fmt = java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale.US)
        return fmt.format(java.util.Date(epochSec * 1000))
    }
}
