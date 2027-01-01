package com.vivlume.media

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.*
import android.view.animation.DecelerateInterpolator
import android.widget.*
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlin.math.abs

@androidx.media3.common.util.UnstableApi
class PlayerActivity : Activity() {
    companion object {
        const val EXTRA_URI = "uri"
        const val EXTRA_TITLE = "title"
    }

    private lateinit var prefs: Prefs
    /** امضای تم هنگام ساخت پلیر؛ تغییر تم در بازگشت بدون قطع پخش اعمال می‌شود */
    private var builtThemeSignature: ThemeSignature? = null
    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var topScrim: LinearLayout
    private lateinit var bottomScrim: LinearLayout
    private lateinit var centerControls: LinearLayout
    private lateinit var indicator: LinearLayout
    private lateinit var indicatorIcon: ImageView
    private lateinit var indicatorText: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var timeLabel: TextView
    private lateinit var centerPlayIcon: ImageView
    private lateinit var centerPlayBtn: FrameLayout
    private lateinit var bottomPlayIcon: ImageView
    private lateinit var unlockBtn: ImageView
    private lateinit var centerBufferRing: ProgressBar
    private lateinit var bufferingOverlay: LinearLayout
    private var bufferingSinceMs = 0L
    private var bufferingShown = false
    private var subtitleFractionCurrent: Float = -1f
    private lateinit var tapLeft: LinearLayout
    private lateinit var tapRight: LinearLayout
    private var videoUri: Uri? = null
    /** شروع از داخل Vivlume بوده؟ فقط آن‌وقت هدرهای ذخیره‌شده اعمال می‌شوند */
    private var internalLaunch = false
    private var videoTitle: String = "ویدیو"
    private var locked = false
    private var controlsVisible = true
    private var seeking = false
    private var isLandscape = true
    /** چرخش خودکار بر اساس ابعاد ویدیو فقط یک بار برای هر ویدیو (0.0.2) */
    private var autoOrientDone = false
    /** کاربر با دکمهٔ چرخش جهت را خودش انتخاب کرده؛ دیگر خودکار عوض نمی‌شود */
    private var userOrientChosen = false
    private var abA: Long = -1; private var abB: Long = -1
    private var sleepAtMs: Long = 0
    private val handler = Handler(Looper.getMainLooper())
    private var lut: LutParser.Lut? = null
    // افکت‌های ثابت و قابل تغییر زنده (بدون بازسازی خط لولهٔ GL — رفع فریز نسخهٔ ۱٫۱)
    private val colorMatrix = MutableColorMatrix()
    private val mutableLut = MutableLut()
    // نسخهٔ ۱٫۹٫۰: شارپنینگ CAS آخرین حلقهٔ زنجیرهٔ افکت است
    private val mutableCas = MutableCas()
    private val mutableEasu = MutableEasu()
    private val mutableRcas = MutableRcas()
    private var sharpenMode = SharpenMode.CAS
    // نرم‌سازی حرکت Optical Flow (۷ دی ۱۴۰۵)؛ بعد از CAS، پیش‌فرض خاموش
    private val mutableOpticalFlow = MutableOpticalFlow()
    // انتخاب دیکدر فقط در منوی تنظیمات پلیر؛ null = هنوز انتخاب نشده
    // (پیش‌فرض سخت‌افزاری، مگر ترجیح نرم‌افزاری استریم روشن باشد)
    private var decoderSoftware: Boolean? = null
    private var pendingCasEnabled = false
    private var pendingCasStrength = 0.5f
    private var pendingSharpenMode = SharpenMode.CAS
    private var pendingOpticalFlowEnabled = false
    // فریم‌سازی واقعی (فاز ۱ آزمایشی، ۸ دی ۱۴۰۵): وقتی سوییچ نرم‌سازی حرکت
    // روشن است خروجی پلیر از FrameInterpolator رد می‌شود
    private var interpolator: FrameInterpolator? = null
    private var interpRouted = false
    private var interpFailedForSession = false
    private var storedVideoHdr = false
    private var storedFrameRate = 0f
    /** تأخیر تصویر فریم‌ساز که به تأخیر صدا اضافه می‌شود (0.0.7) */
    private var interpAudioCompMs = 0
    private var modePickerRef: LinearLayout? = null
    private var sharpenPickerRef: LinearLayout? = null
    private var interpHolder: InterpSurfaceHolder? = null
    private var renderersFactory: PlayerRenderersFactory? = null
    // نسخهٔ ۱٫۴: ترکیب زنجیرهٔ افکت داینامیک است (EffectChain)؛ LUT فقط
    // وقتی فعال است داخل زنجیره می‌آید. در ۱٫۲/۱٫۳ LUT خاموش هم داخل
    // زنجیره بود و روی گوشی مرتضی با تغییر کنتراست پخش خطای پردازش
    // فریم می‌داد (علت از لاگ خودش پیدا شد)
    private var installedComposition: EffectChain.Composition? = null
    private val effectsInstalled: Boolean get() = installedComposition != null
    // نسخهٔ ۱٫۷٫۱: آیا قبل از prepare یک‌بار setVideoEffects صدا زده
    // شده تا خط لولهٔ افکت Media3 ساخته شود؟ بدون آن، اولین فعال‌سازی
    // افکت وسط پخش (مثل استریم خنثی‌شروع در لاگ مرتضی) بی‌اثر است
    private var effectsPipelinePrimed = false
    // مقادیر در انتظار بخش تنظیم تصویر (پیش‌نمایش زنده، اعمال با دکمهٔ «اعمال»)
    private var pendingBrightness = 0f
    private var pendingContrast = 0f
    private var pendingSaturation = 0f
    private var pendingLutSource: String = LutPresets.SOURCE_NONE
    private var pendingLutIntensity = 1f
    private var onLutImported: (() -> Unit)? = null
    private var effectsDisabledForSession = false
    private var frameErrorRetried = false
    // نگهبان گیرکردن پخش بعد از تعویض زنجیرهٔ افکت (۱٫۹٫۱)
    private var effectsWatchdogGeneration = 0
    private var destroying = false
    // کش آخرین LUT همگام‌شده تا پیش‌نمایش اسلایدرها بافت را بیهوده عوض نکند
    private var lastSyncedLutKey: String? = null
    private var layoutListenerAdded = false
    // قصد پخش کاربر (۱٫۹٫۲): منبع حقیقت ادامهٔ پخش. playWhenReady
    // لحظه‌ای ممکن است به‌خاطر onPause (رفتن به پس‌زمینه/انتخاب‌گر
    // فایل) یا مکث کوتاه تعویض زنجیرهٔ افکت false شود، ولی قصد کاربر
    // فقط با دکمهٔ پخش/مکث و تایمر خواب عوض می‌شود. لاگ ۱٫۹٫۱ مرتضی
    // playWhenReady=false نشان می‌داد و پخش بعد از شیت ادامه نمی‌یافت.
    private var intendedPlaying = true
    private var resumeOnForeground = false
    private var sheetOpenCount = 0

    private val ticker = object : Runnable {
        override fun run() {
            val p = player
            if (p != null) {
                if (!seeking && p.duration > 0) {
                    seekBar.progress = (p.currentPosition * 1000 / p.duration).toInt()
                    seekBar.secondaryProgress = (p.bufferedPosition * 1000 / p.duration).toInt()
                }
                timeLabel.text = "${TimeFmt.format(p.currentPosition)} / ${TimeFmt.format(p.duration.coerceAtLeast(0))}"
                val playing = p.isPlaying
                centerPlayIcon.setImageDrawable(icon(if (playing) R.drawable.ic_pause else R.drawable.ic_play, Color.WHITE))
                bottomPlayIcon.setImageDrawable(icon(if (playing) R.drawable.ic_pause else R.drawable.ic_play, Color.WHITE))
                updateBufferingIndicator(p)
                if (abA >= 0 && abB > abA && p.currentPosition >= abB) p.seekTo(abA)
                if (sleepAtMs > 0 && System.currentTimeMillis() >= sleepAtMs) {
                    sleepAtMs = 0; intendedPlaying = false; p.pause(); toast("تایمر خواب: پخش متوقف شد")
                }
            }
            handler.postDelayed(this, 400)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Motion.applyActivityAnimations(this)
        AppLog.init(this)
        prefs = Prefs(this)
        L10n.init(this, prefs)
        AppTheme.apply(this, prefs)
        builtThemeSignature = AppTheme.signature(this, prefs)
        if (prefs.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        videoUri = intent.getStringExtra(EXTRA_URI)?.let { Uri.parse(it) } ?: intent.data
        videoTitle = intent.getStringExtra(EXTRA_TITLE) ?: "ویدیو"
        if (videoUri == null) { finish(); return }
        internalLaunch = InternalPlayerLaunch.consume(
            intent.getStringExtra(InternalPlayerLaunch.EXTRA_TOKEN), videoUri.toString())
        // پخش گاوصندوق: فریم در Recents و اسکرین‌شات دیده نشود
        if (videoUri?.scheme == VaultStore.SCHEME) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        buildUi()
        initPlayer()
        updateTechOverlay()
        applyImmersive()
        handler.post(ticker)
        scheduleHideControls()
    }

    // ---------- UI به سبک یوتیوب ----------
    private fun buildUi() {
        val frame = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        // نسخهٔ ۱٫۵٫۱: PlayerView از XML با surface_type=texture_view ساخته
        // می‌شود؛ مقیاس View روی SurfaceView اعمال نمی‌شد و حالت‌های نسبت
        // تصویر بی‌اثر بودند (رفع رگرسیون گزارش‌شده توسط مرتضی)
        playerView = (layoutInflater.inflate(R.layout.player_view, frame, false)
            as PlayerView).apply {
            useController = false
            setShutterBackgroundColor(Color.BLACK)
        }
        frame.addView(playerView, FrameLayout.LayoutParams(-1, -1))

        val gestureView = View(this)
        frame.addView(gestureView, FrameLayout.LayoutParams(-1, -1))
        attachGestures(gestureView)

        // نشانگر دوبار لمس (چپ/راست)
        tapLeft = tapOverlay(R.drawable.ic_replay10, "${prefs.doubleTapSeekSec} ثانیه")
        frame.addView(tapLeft, FrameLayout.LayoutParams(dp(190f), -1, Gravity.START or Gravity.CENTER_VERTICAL))
        tapRight = tapOverlay(R.drawable.ic_forward10, "${prefs.doubleTapSeekSec} ثانیه")
        frame.addView(tapRight, FrameLayout.LayoutParams(dp(190f), -1, Gravity.END or Gravity.CENTER_VERTICAL))

        // نشانگر حرکات (روشنایی/صدا/جست‌وجو)
        indicator = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutDirection = L10n.dir
            // نشانگر حرکات به شکل flyout شیشه‌ای WinUI روی ویدیو
            background = acrylicPlayerBg(this@PlayerActivity)
            setPadding(dp(20f), dp(12f), dp(20f), dp(12f))
            visibility = View.GONE
            elevation = dp(10f).toFloat()
        }
        indicatorIcon = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(24f), dp(24f)).apply { marginEnd = dp(9f) }
        }
        indicatorText = label("", 16f, Color.WHITE, bold = true)
        indicator.addView(indicatorIcon)
        indicator.addView(indicatorText)
        frame.addView(indicator, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER).apply { topMargin = -dp(90f) })

        // نوار عنوان Acrylic کانسپت WinUI 3 (نسخهٔ ۱٫۸٫۱)
        topScrim = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            background = acrylicPlayerBg(this@PlayerActivity)
            elevation = dp(10f).toFloat()
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
        }
        topScrim.addView(iconButton(R.drawable.ic_arrow_back, 44f, 26f, Color.WHITE,
            bg = ripple(this, acrylicPlayerBg(this), WinUi.CARD_RADIUS)) { finish() })
        val titleColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            setPadding(dp(8f), 0, dp(10f), 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        titleColumn.addView(label("Vivlume", 11f, 0xCCFFFFFF.toInt(), bold = true, translate = false).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        })
        titleColumn.addView(label(videoTitle, 16.5f, Color.WHITE, bold = true, translate = false).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        topScrim.addView(titleColumn)
        // دکمهٔ AI در نوار بالا (۱٫۱۴٫۰): اطلاعات فیلم + باکس پرسش
        topScrim.addView(iconButton(R.drawable.ic_ai, 44f, 25f, Palette.mustardBright,
            bg = ripple(this, acrylicPlayerBg(this), WinUi.CARD_RADIUS)) { aiSheet() }
            .apply {
                layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f))
                    .apply { marginEnd = dp(6f) }
                contentDescription = L10n.t("دستیار هوش مصنوعی")
            })
        topScrim.addView(iconButton(R.drawable.ic_lock, 44f, 24f, Color.WHITE,
            bg = ripple(this, acrylicPlayerBg(this), WinUi.CARD_RADIUS)) { setLocked(true) })
        topScrim.addView(iconButton(R.drawable.ic_settings, 44f, 25f, Color.WHITE,
            bg = ripple(this, acrylicPlayerBg(this), WinUi.CARD_RADIUS)) { settingsSheet() }
            .apply { layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { marginStart = dp(6f) } })
        // عرض نوار با قاب ویدیو هم‌اندازه می‌شود (updateOverlayBarWidths)
        frame.addView(topScrim, FrameLayout.LayoutParams(-1, -2,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            setMargins(dp(12f), dp(12f), dp(12f), 0)
        })
        // وقتی نوار وضعیت موقتاً ظاهر می‌شود، نوار عنوان زیرش نرود (۱٫۹٫۱)
        topScrim.applyStatusBarTopMargin(dp(12f))

        // کنترل‌های مرکزی بزرگ
        // کنترل مرکزی یکپارچه (۱٫۱۶٫۳): کپسول شیشه‌ای Acrylic واحد با
        // دکمه‌های عقب/جلو و برچسب ثانیه و دکمهٔ پخش تأکیدی وسط
        centerControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = acrylicPlayerBg(this@PlayerActivity, 999f)
            elevation = dp(10f).toFloat()
            setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
        }
        centerControls.addView(centerSideBtn(R.drawable.ic_replay10) { seekBy(-prefs.doubleTapSeekSec * 1000L) })
        centerPlayBtn = FrameLayout(this).apply {
            // دکمهٔ پخش مرکزی با رنگ تأکیدی کانسپت WinUI
            background = roundedBg(Palette.tealBright, 999f, this@PlayerActivity, 0x66FFFFFF)
            elevation = dp(8f).toFloat()
            isClickable = true; isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(72f), dp(72f)).apply {
                marginStart = dp(18f); marginEnd = dp(18f)
            }
            setOnClickListener { togglePlayAnimated() }
        }
        centerPlayIcon = ImageView(this).apply {
            setImageDrawable(icon(R.drawable.ic_pause, Color.WHITE))
            layoutParams = FrameLayout.LayoutParams(dp(42f), dp(42f), Gravity.CENTER)
        }
        centerPlayBtn.addView(centerPlayIcon)
        centerControls.addView(centerPlayBtn)
        centerControls.addView(centerSideBtn(R.drawable.ic_forward10) { seekBy(prefs.doubleTapSeekSec * 1000L) })
        frame.addView(centerControls, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        // نشانگر بافرینگ مستقل از کنترل‌ها (0.0.34): قبلاً حلقه داخل دکمهٔ
        // پخش مرکزی بود و با مخفی‌شدن خودکار کنترل‌ها هنگام توقف استریم
        // دیده نمی‌شد (گزارش مرتضی). حالا لایهٔ جدا وسط صفحه است و فقط با
        // بافرینگ پایدار و قصد پخش می‌آید تا روی فایل محلی برق نزند.
        bufferingOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = L10n.dir
            background = acrylicPlayerBg(this@PlayerActivity, 999f)
            elevation = dp(12f).toFloat()
            setPadding(dp(22f), dp(16f), dp(22f), dp(14f))
            visibility = View.GONE
            isClickable = false; isFocusable = false
        }
        centerBufferRing = ProgressBar(this).apply {
            indeterminateTintList =
                android.content.res.ColorStateList.valueOf(Palette.mustardBright)
            layoutParams = LinearLayout.LayoutParams(dp(52f), dp(52f))
        }
        bufferingOverlay.addView(centerBufferRing)
        bufferingOverlay.addView(label("در حال بافرینگ…", 14f, Color.WHITE, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8f) }
        })
        frame.addView(bufferingOverlay, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        // نوار کنترل Acrylic پایین کانسپت WinUI 3: نیمه‌شفاف، حاشیهٔ نازک، گوشهٔ ۸
        bottomScrim = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = acrylicPlayerBg(this@PlayerActivity)
            elevation = dp(10f).toFloat()
            setPadding(dp(14f), dp(8f), dp(14f), dp(6f))
        }
        seekBar = SeekBar(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            max = 1000
            progressTintList = android.content.res.ColorStateList.valueOf(seekAccentColor())
            secondaryProgressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#66FFFFFF"))
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#40FFFFFF"))
            thumb = winUiSliderThumb(this@PlayerActivity, seekAccentColor(), 16f)
            splitTrack = false
            // مسیر باریک اسلایدر WinUI (۴dp) با دستگیرهٔ دایره‌ای
            minHeight = dp(4f); maxHeight = dp(4f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                    val p = player ?: return
                    if (fromUser && p.duration > 0) {
                        showIndicator(R.drawable.ic_forward10, TimeFmt.format(p.duration * progress / 1000))
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar) { seeking = true; cancelHide() }
                override fun onStopTrackingTouch(sb: SeekBar) {
                    seeking = false
                    val p = player ?: return
                    if (p.duration > 0) p.seekTo(p.duration * sb.progress / 1000)
                    hideIndicatorSoon(); scheduleHideControls()
                }
            })
        }
        bottomScrim.addView(seekBar, LinearLayout.LayoutParams(-1, -2))
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        bottomPlayIcon = ImageView(this).apply {
            setImageDrawable(icon(R.drawable.ic_pause, Color.WHITE))
            val pad = dp(8f); setPadding(pad, pad, pad, pad)
            background = ripple(this@PlayerActivity, roundedBg(Color.TRANSPARENT, 999f, this@PlayerActivity), 999f)
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f))
            setOnClickListener { togglePlayAnimated() }
        }
        bottomRow.addView(bottomPlayIcon)
        timeLabel = label("0:00 / 0:00", 13.5f, Color.WHITE).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(dp(8f), 0, 0, 0)
        }
        bottomRow.addView(timeLabel)
        bottomRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        // دکمه‌های نوار پایین (۱٫۸٫۷: دیزاین جدید به درخواست مرتضی؛
        // آیکون یکی‌شدهٔ زیرنویس و صدا حذف شد و در نوار فقط دکمهٔ
        // زیرنویس با آیکون کلاسیک CC هست؛ ترک صدا و تأخیرش داخل
        // شیت زیرنویس (بخش «ترک صدا») و منوی تنظیمات پخش در دسترس است)
        bottomRow.addView(iconButton(R.drawable.ic_subtitles, 44f, 26f, Color.WHITE,
            bg = ripple(this, roundedBg(Color.TRANSPARENT, WinUi.CARD_RADIUS, this), WinUi.CARD_RADIUS)) { subtitleSheet() }
            .apply { contentDescription = L10n.t("زیرنویس") })
        bottomRow.addView(iconButton(R.drawable.ic_picture_adjust, 44f, 26f, Color.WHITE,
            bg = ripple(this, roundedBg(Color.TRANSPARENT, WinUi.CARD_RADIUS, this), WinUi.CARD_RADIUS)) { pictureSheet() }
            .apply { contentDescription = L10n.t("تنظیم تصویر") })
        bottomRow.addView(iconButton(R.drawable.ic_fullscreen, 44f, 24f, Color.WHITE,
            bg = ripple(this, roundedBg(Color.TRANSPARENT, WinUi.CARD_RADIUS, this), WinUi.CARD_RADIUS)) { toggleOrientation() })
        bottomScrim.addView(bottomRow)
        frame.addView(bottomScrim, FrameLayout.LayoutParams(-1, -2,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            setMargins(dp(12f), 0, dp(12f), dp(12f))
        })
        // وقتی دکمه‌های ناوبری موقتاً ظاهر می‌شوند، نوار کنترل رویشان نیفتد (۱٫۹٫۱)
        bottomScrim.applyNavBarBottomMargin(dp(12f))

        // پوشش اطلاعات فنی (0.0.25، فقط حالت پیشرفته): جعبهٔ نیمه‌شفاف
        // گوشهٔ بالا، زیر نوار عنوان؛ لمس را نمی‌گیرد تا حرکات پلیر
        // از رویش رد شوند. متن سفید روی مشکی نیمه‌شفاف کنتراست بالا دارد
        techOverlay = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 11f
            typeface = android.graphics.Typeface.MONOSPACE
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            setLineSpacing(0f, 1.3f)
            background = roundedBg(Color.parseColor("#B3000000"), 10f, this@PlayerActivity)
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
            isClickable = false
            isFocusable = false
            visibility = View.GONE
            elevation = dp(9f).toFloat()
        }
        frame.addView(techOverlay, FrameLayout.LayoutParams(-2, -2,
            Gravity.TOP or Gravity.END).apply {
            setMargins(dp(12f), dp(84f), dp(12f), 0)
        })
        techOverlay.applyStatusBarTopMargin(dp(84f))

        unlockBtn = iconButton(R.drawable.ic_lock_open, 48f, 26f, Palette.mustardBright) { setLocked(false) }.apply {
            visibility = View.GONE
        }
        frame.addView(unlockBtn, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            topMargin = dp(18f); marginStart = dp(18f)
        })
        unlockBtn.applyStatusBarTopMargin(dp(18f))
        setContentView(frame)
    }

    private fun centerSideBtn(resId: Int, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = ripple(this@PlayerActivity,
                roundedBg(Color.TRANSPARENT, 999f, this@PlayerActivity), 999f)
            isClickable = true; isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(56f), dp(56f))
            contentDescription = "${prefs.doubleTapSeekSec} " + L10n.t("ثانیه")
            Motion.pressable(this, 0.9f)
            setOnClickListener { onClick(); scheduleHideControls() }
            addView(ImageView(this@PlayerActivity).apply {
                setImageDrawable(icon(resId, Color.WHITE))
                layoutParams = LinearLayout.LayoutParams(dp(30f), dp(30f))
            })
            addView(label("${prefs.doubleTapSeekSec}", 10.5f, Color.WHITE,
                bold = true, translate = false).apply {
                gravity = Gravity.CENTER
                layoutDirection = View.LAYOUT_DIRECTION_LTR
            })
        }

    private fun tapOverlay(resId: Int, text: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = roundedBg(Color.parseColor("#40000000"), 999f, this@PlayerActivity)
        alpha = 0f
        visibility = View.INVISIBLE
        addView(ImageView(this@PlayerActivity).apply {
            setImageDrawable(icon(resId, Color.WHITE))
            layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f))
        })
        addView(label(text, 14f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER })
    }

    private fun flashTapOverlay(forward: Boolean) {
        val v = if (forward) tapRight else tapLeft
        v.animate().cancel()
        v.visibility = View.VISIBLE
        v.alpha = 1f
        if (!Motion.enabled(this)) {
            // انیمیشن خاموش: نشان ثابت و فوری محو می‌شود (۱٫۱۶٫۲)
            v.scaleX = 1f; v.scaleY = 1f
            v.postDelayed({ v.visibility = View.INVISIBLE }, 350)
            return
        }
        v.scaleX = 0.85f; v.scaleY = 0.85f
        v.animate().scaleX(1.15f).scaleY(1.15f).alpha(0f)
            .setDuration(550).setInterpolator(DecelerateInterpolator())
            .withEndAction { v.visibility = View.INVISIBLE }
            .start()
    }

    /**
     * جهت پلیر بر اساس ابعاد واقعی ویدیو (0.0.2): ویدیوی عمودی (ارتفاع
     * نمایشی بیشتر از عرض، با احتساب چرخش و نسبت پیکسل) عمودی باز می‌شود
     * و افقی/مربعی افقی می‌ماند. فقط اولین اندازهٔ معتبر هر ویدیو اعمال
     * می‌شود تا تغییر کیفیت HLS صفحه را نچرخاند.
     */
    private fun autoOrientForVideo(w: Int, h: Int, rotation: Int, par: Float, source: String) {
        if (autoOrientDone || userOrientChosen || w <= 0 || h <= 0) return
        autoOrientDone = true
        val portrait = VideoOrientation.isPortrait(w, h, rotation, par)
        AppLog.i("Player", "جهت خودکار از $source: ${w}×$h چرخش=$rotation ← ${if (portrait) "عمودی" else "افقی"}")
        if (portrait == !isLandscape) return
        isLandscape = !portrait
        requestedOrientation = if (isLandscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                               else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    private fun toggleOrientation() {
        userOrientChosen = true
        isLandscape = !isLandscape
        requestedOrientation = if (isLandscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                               else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        scheduleHideControls()
    }

    /** رنگ نوار پیشرفت طبق تنظیمات محیط پلیر */
    private fun seekAccentColor(): Int = when (prefs.seekAccent) {
        1 -> Palette.tealGlow
        2 -> Color.WHITE
        3 -> Color.parseColor("#FF5252")
        else -> Palette.mustardBright
    }

    private fun seekBy(deltaMs: Long) {
        val p = player ?: return
        p.seekTo((p.currentPosition + deltaMs).coerceIn(0, p.duration.coerceAtLeast(0)))
    }

    private fun togglePlayAnimated() {
        if (Motion.enabled(this)) centerPlayBtn.animate()
            .scaleX(1.18f).scaleY(1.18f).setDuration(110)
            .withEndAction {
                centerPlayBtn.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }.start()
        togglePlay()
        scheduleHideControls()
    }

    private fun isStream(): Boolean =
        videoUri?.scheme?.lowercase() in listOf("http", "https")

    /** شرح منبع پخش برای لاگ: محلی یا استریم با نوع جریان */
    private fun sourceFa(): String =
        if (isStream()) "استریم(${StreamUrl.kindNameFa(StreamUrl.kindOf(videoUri.toString()))})"
        else "محلی"

    private fun initPlayer(
        startPositionMs: Long? = null,
        startPlayWhenReady: Boolean = true,
        mediaItemOverride: MediaItem? = null,
        trackParamsOverride: TrackSelectionParameters? = null
    ) {
        val stream = isStream()
        // دیکدر جاری: انتخاب کاربر در منوی پلیر، وگرنه پیش‌فرض سخت‌افزاری
        // (ترجیح نرم‌افزاری تنظیمات استریم فقط مقدار آغازین استریم است)
        val software = decoderSoftware ?: (stream && prefs.streamPreferSoftware)
        decoderSoftware = software
        // PlayerRenderersFactory: دیکدرهای FFmpeg (NextLib) + تأخیر صدا + تأخیر زیرنویس
        val factory = PlayerRenderersFactory(this).apply {
            setExtensionRendererMode(
                if (software)
                    androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                else
                    androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            audioDelay.delayMs = prefs.audioDelayMs
            subtitleDelay.delayMs = prefs.subtitleDelayMs
        }
        renderersFactory = factory
        val builder = ExoPlayer.Builder(this, factory)
        if (stream) {
            // استریم URL: هدر/User-Agent سفارشی + بافر قابل تنظیم؛
            // DefaultMediaSourceFactory نوع HLS/DASH/پیش‌رونده را خودش تشخیص می‌دهد
            // هدر ذخیره‌شده فقط برای شروع داخلی و میزبان مقصد؛ ریدایرکت
            // https→http و نشت هدر حساس به میزبان دیگر در GuardedHttpDataSource
            val headers = if (internalLaunch) StreamHeaders.parse(prefs.streamHeaders)
                else emptyMap()
            val httpFactory = GuardedHttpDataSource.Factory(
                userAgent = if (internalLaunch) prefs.streamUserAgent.trim().ifBlank { null } else null,
                customHeaders = headers,
                destinationHost = videoUri?.host)
            val dataSourceFactory = androidx.media3.datasource.DefaultDataSource.Factory(this, httpFactory)
            builder.setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
                    vaultRoutingDataSourceFactory(this, dataSourceFactory)))
            val bufferMs = prefs.streamBufferSec.coerceIn(3, 120) * 1000
            builder.setLoadControl(
                androidx.media3.exoplayer.DefaultLoadControl.Builder()
                    .setBufferDurationsMs(bufferMs, bufferMs * 2, 2_500, 5_000)
                    .build())
            AppLog.i("Stream", "استریم شروع شد: نوع=${StreamUrl.kindNameFa(StreamUrl.kindOf(videoUri.toString()))} " +
                "بافر=${prefs.streamBufferSec}ثانیه هدر=${headers.size} " +
                "User-Agent=${if (!internalLaunch || prefs.streamUserAgent.isBlank()) "پیش‌فرض" else "سفارشی"} " +
                "دیکدرنرم‌افزاری=${prefs.streamPreferSoftware}")
        } else if (videoUri?.scheme == VaultStore.SCHEME) {
            // پخش از گاوصندوق: رمزگشایی تکه‌تکه در حافظه، بدون فایل سادهٔ موقت
            builder.setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
                    VaultStore(this).openDataSourceFactory()))
            AppLog.i("Vault", "پخش ویدیوی گاوصندوق شروع شد")
        }
        val p = builder.build()
        player = p
        storedVideoW = 0; storedVideoH = 0; storedRotation = 0; storedPar = 1f; storedSizeSource = ""
        autoOrientDone = false; userOrientChosen = false
        storedVideoHdr = false
        storedFrameRate = 0f
        interpAudioCompMs = 0
        // اطلاعات فنی پلیر تازه از صفر (0.0.25)
        techVideoCodec = ""; techVideoBitrate = -1; techAudioBitrate = -1
        techBitrateEstimator.reset()
        techDecoderName = ""; techDroppedFrames = 0L
        p.addAnalyticsListener(object :
            androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onDroppedVideoFrames(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                droppedFrames: Int, elapsedMs: Long
            ) {
                techDroppedFrames += droppedFrames
            }
            override fun onLoadCompleted(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo,
                mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData
            ) {
                if (mediaLoadData.dataType == C.DATA_TYPE_MEDIA) {
                    techBitrateEstimator.onLoad(
                        loadEventInfo.bytesLoaded, p.bufferedPosition)
                }
            }
            override fun onLoadCanceled(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo,
                mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData
            ) {
                // بارگذاری پیش‌رونده وقتی بافر پر شود لغو می‌شود و
                // بایت‌های خوانده‌شده‌اش همان نمونهٔ اصلی استریم است
                if (mediaLoadData.dataType == C.DATA_TYPE_MEDIA) {
                    techBitrateEstimator.onLoad(
                        loadEventInfo.bytesLoaded, p.bufferedPosition)
                }
            }
            override fun onVideoDecoderInitialized(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                decoderName: String, initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                techDecoderName = decoderName
                AppLog.i("Decoder", "دیکدر ویدیو آماده شد: $decoderName")
            }
        })
        // سطح TextureView باید قبل از اتصال پلیر تازه از فریم‌ساز آزاد شود
        detachInterpolationOutput("پلیر تازه")
        playerView.player = p
        applySubtitleStyle()
        // نسخهٔ ۱٫۷٫۱: قبل از prepare همیشه یک‌بار setVideoEffects صدا
        // زده می‌شود (زنجیرهٔ واقعی یا فهرست خالی در حالت خنثی) تا خط
        // لولهٔ افکت Media3 ساخته شود؛ وگرنه اولین فعال‌سازی افکت وسط
        // پخش بی‌اثر می‌ماند (باگ استریم URL در لاگ مرتضی). خودِ افکت
        // همچنان تنبل است: در حالت خنثی هیچ افکتی روی فریم‌ها نیست
        loadSavedLut()
        syncEffectsFromPrefs()
        refreshEffects("شروع پخش", beforePrepare = true)
        applyResizeMode(prefs.resizeMode, "شروع پخش")
        if (!layoutListenerAdded) {
            layoutListenerAdded = true
            playerView.addOnLayoutChangeListener { _, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                applyResizeMode(prefs.resizeMode, "تغییر اندازهٔ قاب")
            }
            }
        }
        p.setPlaybackSpeed(prefs.speed)
        val uri = videoUri!!
        // نام و نشانی در لاگ نمی‌آید (گاوصندوق/فایل محلی/توکن استریم)
        AppLog.i("Player", "شروع پخش: منبع=${sourceFa()} " +
            "افکت‌تصویر=${if (effectsInstalled) "فعال" else "خاموش"} " +
            "خط‌لوله‌افکت=${if (effectsPipelinePrimed) "آماده" else "آماده‌نیست"} " +
            "(روشنایی=${prefs.brightnessAdj} کنتراست=${prefs.contrastAdj} اشباع=${prefs.saturationAdj} " +
            "LUT=${LutPresets.displayNameFa(effectiveLutSource(), prefs.lutName)})")
        val itemBuilder = MediaItem.Builder().setUri(uri)
        if (uri.scheme == VaultStore.SCHEME) {
            // نشانی گاوصندوق پسوند ندارد؛ قالب از فهرست رمزنگاری‌شده می‌آید
            val vaultItem = try {
                VaultStore(this).itemById(uri.host ?: "")
            } catch (e: Exception) { null }
            if (vaultItem != null && vaultItem.mime.isNotBlank()) {
                itemBuilder.setMimeType(vaultItem.mime)
            }
        }
        if (stream) {
            // راهنمای نوع جریان برای آدرس‌های HLS/DASH
            when (StreamUrl.kindOf(uri.toString())) {
                StreamUrl.Kind.HLS -> itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
                StreamUrl.Kind.DASH -> itemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
                StreamUrl.Kind.PROGRESSIVE -> {}
            }
        }
        // شنونده قبل از prepare نصب می‌شود تا رویداد اندازهٔ ویدیو از دست نرود (۱٫۱۶٫۴)
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                onPlaybackError(error)
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    storedVideoW = videoSize.width; storedVideoH = videoSize.height
                    storedRotation = videoSize.unappliedRotationDegrees
                    storedPar = if (videoSize.pixelWidthHeightRatio > 0f)
                        videoSize.pixelWidthHeightRatio else 1f
                    storedSizeSource = "رویداد اندازهٔ ویدیو"
                    autoOrientForVideo(videoSize.width, videoSize.height,
                        videoSize.unappliedRotationDegrees, storedPar, "رویداد اندازه")
                    interpolator?.setVideoSize(videoSize.width, videoSize.height)
                    FrameInterpolation.storageSize(videoSize.width, videoSize.height).let { (w, h) ->
                        interpHolder?.updateSize(w, h)
                    }
                    updateInterpolationRouting("اندازهٔ ویدیو")
                }
                AppLog.i("Player", "اندازهٔ ویدیو: ${videoSize.width}×${videoSize.height} " +
                    "چرخش=${videoSize.unappliedRotationDegrees}")
                applyResizeMode(prefs.resizeMode, "تغییر اندازهٔ ویدیو")
            }
            override fun onTracksChanged(tracks: Tracks) {
                for (group in tracks.groups) {
                    for (i in 0 until group.length) {
                        if (group.isTrackSelected(i)) {
                            val f = group.getTrackFormat(i)
                            if (group.type == C.TRACK_TYPE_VIDEO && f.width > 0 && f.height > 0 &&
                                storedVideoW <= 0) {
                                storedVideoW = f.width; storedVideoH = f.height
                                storedRotation = f.rotationDegrees
                                storedPar = if (f.pixelWidthHeightRatio > 0f)
                                    f.pixelWidthHeightRatio else 1f
                                storedSizeSource = "قالب ترک ویدیو"
                                autoOrientForVideo(f.width, f.height, f.rotationDegrees, storedPar, "ترک ویدیو")
                                applyResizeMode(prefs.resizeMode, "رسیدن اندازه از ترک")
                                interpolator?.setVideoSize(f.width, f.height)
                                updateInterpolationRouting("اندازه از ترک")
                            }
                            if (group.type == C.TRACK_TYPE_VIDEO) {
                                if (f.frameRate > 0f) storedFrameRate = f.frameRate
                                // اطلاعات فنی (0.0.25): کدک و بیت‌ریت واقعی ترک
                                techVideoCodec = f.codecs ?: f.sampleMimeType ?: ""
                                techVideoBitrate = TechInfo.trackBitrate(f.bitrate, f.averageBitrate, f.peakBitrate)
                                val hdr = ColorInfo.isTransferHdr(f.colorInfo)
                                if (hdr != storedVideoHdr) {
                                    storedVideoHdr = hdr
                                    updateInterpolationRouting("HDR=$hdr")
                                }
                            }
                            if (group.type == C.TRACK_TYPE_AUDIO) {
                                techAudioBitrate = TechInfo.trackBitrate(f.bitrate, f.averageBitrate, f.peakBitrate)
                            }
                            AppLog.i("Decoder", "ترک انتخاب‌شده نوع=${group.type} " +
                                "mime=${f.sampleMimeType} کدک=${f.codecs} " +
                                "${f.width}×${f.height} کانال‌صدا=${f.channelCount} نرخ‌نمونه=${f.sampleRate}")
                        }
                    }
                }
            }
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo,
                reason: Int
            ) {
                techBitrateEstimator.onDiscontinuity()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                AppLog.i("Player", "playWhenReady عوض شد: $playWhenReady علت=$reason " +
                    "intendedPlaying=$intendedPlaying موقعیت=${TimeFmt.format(p.currentPosition.coerceAtLeast(0))}")
            }
            override fun onPlaybackStateChanged(state: Int) {
                updateBufferingIndicator(p)
                if (state == Player.STATE_READY) {
                    AppLog.i("Player", "پخش آماده شد؛ مدت=${TimeFmt.format(p.duration.coerceAtLeast(0))} " +
                        "playWhenReady=${p.playWhenReady} intendedPlaying=$intendedPlaying")
                    applyResizeMode(prefs.resizeMode, "آماده‌شدن پخش")
                }
            }
        })
        if (trackParamsOverride != null) p.trackSelectionParameters = trackParamsOverride
        p.setMediaItem(mediaItemOverride ?: itemBuilder.build())
        // زنجیرهٔ افکت بالاتر، قبل از prepare، یک‌بار نصب شده است
        // (۱٫۹٫۱: نصب دوبارهٔ همان زنجیره حذف شد)
        p.prepare()
        val resume = startPositionMs
            ?: if (prefs.resumeBehavior == 1) 0L else prefs.position(uri.toString())
        if (resume > 0) {
            p.seekTo(resume)
            if (startPositionMs == null) toast("از ${TimeFmt.format(resume)} ادامه می‌دیم")
        }
        intendedPlaying = startPlayWhenReady
        p.playWhenReady = startPlayWhenReady
        if (startPlayWhenReady) p.play()
        AppLog.i("Player", "قصد پخش هنگام شروع: intendedPlaying=$intendedPlaying " +
            "playWhenReady=${p.playWhenReady} موقعیت=${TimeFmt.format(resume.coerceAtLeast(0))}")
        // شروع پخش با افکت ازقبل‌فعال هم زیر نظر نگهبان است (۱٫۹٫۱)
        if (startPlayWhenReady && effectsInstalled) {
            armEffectsWatchdog(resume.coerceAtLeast(0), "شروع پخش با افکت")
        }
    }

    // ---------- فریم‌سازی واقعی (فاز ۱ آزمایشی، ۸ دی ۱۴۰۵) ----------

    private fun displayRefreshHz(): Float = try {
        val d = if (android.os.Build.VERSION.SDK_INT >= 30) display
            else @Suppress("DEPRECATION") windowManager.defaultDisplay
        d?.refreshRate?.takeIf { it > 1f } ?: 60f
    } catch (e: Exception) { 60f }

    /**
     * مسیر خروجی ویدیو را با وضعیت سوییچ و شرایط ویدیو هماهنگ می‌کند:
     * روشن + تا 1080p + غیر HDR ← خروجی پلیر به فریم‌ساز و فریم‌ساز روی
     * TextureView؛ وگرنه مسیر عادی PlayerView.
     */
    private fun updateInterpolationRouting(reason: String) {
        val p = player ?: return
        if (destroying) return
        val want = mutableOpticalFlow.active && !interpFailedForSession &&
            FrameInterpolation.eligible(storedVideoW, storedVideoH, storedVideoHdr)
        if (want == interpRouted) return
        if (want) routeThroughInterpolator(p, reason) else routeNative(p, reason)
    }

    private var interpStarting = false

    private fun routeThroughInterpolator(p: ExoPlayer, reason: String) {
        val tv = playerView.videoSurfaceView as? android.view.TextureView ?: run {
            AppLog.w("Interp", "سطح ویدیو TextureView نیست؛ فریم‌ساز روشن نشد")
            return
        }
        // شروع ناهمگام (0.0.30): تا سطح ورودی آماده نشده پخش عادی ادامه
        // دارد و نخ اصلی قفل نمی‌شود؛ آماده که شد همین مسیر دوباره می‌آید
        val existing = interpolator
        if (existing == null || !existing.isReady) {
            if (interpStarting) return
            interpStarting = true
            val interp = existing ?: FrameInterpolator(displayRefreshHz()) { where, t ->
                onInterpolatorFailed(where, t)
            }.also { interpolator = it }
            interp.startAsync {
                interpStarting = false
                if (!destroying && player === p) {
                    updateInterpolationRouting("سطح فریم‌ساز آماده شد")
                }
            }
            AppLog.i("Interp", "فریم‌ساز در پس‌زمینه در حال آماده‌شدن است ($reason)")
            return
        }
        try {
            val interp = existing
            interp.setVideoSize(storedVideoW, storedVideoH)
            // پلهٔ Census از حافظهٔ دستگاه برای همین رزولوشن شروع می‌شود
            // تا رسیدن به پلهٔ مناسب ۱۵ ثانیه طول نکشد (0.0.34)
            val censusBucket = CensusTierPolicy.bucket(storedVideoW, storedVideoH)
            interp.rememberedTier = prefs.censusTier(censusBucket)
            interp.onTierChanged = { tier -> prefs.setCensusTier(censusBucket, tier) }
            interp.reset()
            // تصویر یک دورهٔ فریم عقب‌تر نمایش داده می‌شود تا فریم بعدی همیشه
            // در دست باشد؛ صدا هم به همان اندازه عقب می‌رود (0.0.7)
            interp.doubleRate = prefs.interpDoubleRate
            applyInterpDisplayMode(prefs.interpDoubleRate, interp)
            val delayMs = FrameInterpolation.presentationDelayMs(storedFrameRate)
            interp.presentationDelayNs = delayMs * 1_000_000L
            interpAudioCompMs = delayMs
            renderersFactory?.audioDelay?.delayMs = prefs.audioDelayMs + interpAudioCompMs
            val input = interp.inputSurface ?: throw IllegalStateException("سطح ورودی ندارد")
            // ExoPlayer شنوندهٔ TextureView را برمی‌دارد و به سطح ما وصل می‌شود؛
            // از راه SurfaceHolder تا اندازهٔ سطح را بداند (رفع 7001 «width -1»)
            val (hw, hh) = FrameInterpolation.storageSize(
                storedVideoW, storedVideoH)
            val holder = InterpSurfaceHolder(input, hw, hh)
            interpHolder = holder
            p.setVideoSurfaceHolder(holder)
            tv.surfaceTextureListener = interpTextureListener
            if (tv.isAvailable) interp.setOutput(tv.surfaceTexture)
            interpRouted = true
            AppLog.i("Interp", "فریم‌سازی واقعی روشن شد ($reason): ویدیو=${storedVideoW}×$storedVideoH " +
                "نرخ‌منبع=${"%.3f".format(storedFrameRate)} نمایشگر=${"%.0f".format(displayRefreshHz())}Hz " +
                "تأخیر‌تصویر‌و‌صدا=${delayMs}ms")
        } catch (e: Exception) {
            AppLog.e("Interp", "روشن‌کردن فریم‌ساز ناموفق بود ($reason)؛ پخش عادی ادامه می‌یابد", e)
            interpFailedForSession = true
            detachInterpolationOutput("خطای روشن‌کردن")
            try { p.setVideoTextureView(tv) } catch (_: Exception) { }
            interpRouted = false
        }
    }

    private fun routeNative(p: ExoPlayer, reason: String) {
        interpStarting = false
        detachInterpolationOutput(reason)
        val tv = playerView.videoSurfaceView as? android.view.TextureView
        if (tv != null) p.setVideoTextureView(tv)
        interpRouted = false
        interpHolder = null
        interpAudioCompMs = 0
        applyInterpDisplayMode(false, null)
        renderersFactory?.audioDelay?.delayMs = prefs.audioDelayMs
        interpolator?.release(); interpolator = null
        applyResizeMode(prefs.resizeMode, "خاموش‌شدن فریم‌ساز")
        AppLog.i("Interp", "فریم‌سازی خاموش شد و مسیر عادی برگشت ($reason)")
    }

    /**
     * حالت دو برابر (0.0.10): اگر نمایشگر حالتی با نرخ مضرب دو برابرِ نرخ
     * منبع دارد (مثلاً ۴۸/۹۶/۱۴۴ برای ۲۴ فریم)، همان انتخاب می‌شود؛ وگرنه
     * روی نمایشگر ۶۰ هرتز ۴۸ فریم کمی نامنظم دیده می‌شود
     */
    private fun applyInterpDisplayMode(double: Boolean, interp: FrameInterpolator?) {
        try {
            val disp = (if (android.os.Build.VERSION.SDK_INT >= 30) display
                else @Suppress("DEPRECATION") windowManager.defaultDisplay) ?: return
            val lp = window.attributes
            if (!double) {
                if (lp.preferredDisplayModeId != 0) {
                    lp.preferredDisplayModeId = 0; window.attributes = lp
                    AppLog.i("Interp", "حالت نمایشگر به پیش‌فرض برگشت")
                }
                return
            }
            val fps = if (storedFrameRate in 10f..120f) storedFrameRate else 24f
            val target = fps * 2f
            val cur = disp.mode
            val pick = InterpDisplayModes.pick(
                disp.supportedModes.filter {
                    it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight
                }.map { it.modeId to it.refreshRate }, target)
            if (pick == null) {
                AppLog.i("Interp", "حالت دو برابر: نمایشگر نرخی مضرب ${"%.0f".format(target)} ندارد " +
                    "(نرخ‌ها=${disp.supportedModes.joinToString { "%.0f".format(it.refreshRate) }})؛ روی ${"%.0f".format(cur.refreshRate)}Hz پخش می‌شود")
                return
            }
            if (lp.preferredDisplayModeId != pick.first) {
                lp.preferredDisplayModeId = pick.first; window.attributes = lp
            }
            interp?.setRefreshHz(pick.second)
            AppLog.i("Interp", "حالت دو برابر: نمایشگر روی ${"%.0f".format(pick.second)}Hz برای ${"%.0f".format(target)} فریم")
        } catch (e: Exception) {
            AppLog.w("Interp", "تنظیم نرخ نمایشگر ناموفق بود: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** آزادکردن سطح TextureView از فریم‌ساز (بدون تغییر خروجی پلیر) */
    private fun detachInterpolationOutput(reason: String) {
        if (!interpRouted) return
        val tv = playerView.videoSurfaceView as? android.view.TextureView
        if (tv != null && tv.surfaceTextureListener === interpTextureListener) tv.surfaceTextureListener = null
        interpolator?.setOutput(null)
        // 0.0.11: فریم‌ساز اندازهٔ بافر TextureView را هم‌اندازهٔ ویدیو کرده بود؛
        // بعد از خاموش‌شدن، Media3 با اندازهٔ قاب رسم می‌کند و بافر کوچک
        // نسبت تصویر را به هم می‌ریخت (بازخورد مرتضی). به اندازهٔ قاب برگردد.
        if (tv != null && tv.isAvailable && tv.width > 0 && tv.height > 0) {
            tv.surfaceTexture?.setDefaultBufferSize(tv.width, tv.height)
        }
        interpRouted = false
        AppLog.i("Interp", "خروجی فریم‌ساز جدا شد ($reason)")
    }

    private fun onInterpolatorFailed(where: String, t: Throwable?) {
        if (destroying) return
        interpFailedForSession = true
        AppLog.e("Interp", "فریم‌ساز در «$where» خطا داد؛ این جلسه بدون فریم‌سازی ادامه می‌یابد", t)
        interpStarting = false
        val p = player
        if (p != null && interpRouted) routeNative(p, "خطای فریم‌ساز")
        else { interpolator?.release(); interpolator = null }
        toast("فریم‌سازی روی این گوشی کار نکرد و خاموش شد")
    }

    private val interpTextureListener = object : android.view.TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
            interpolator?.setOutput(st)
        }
        override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
            interpolator?.refreshOutputSize()
        }
        override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
            interpolator?.setOutput(null)
            return true
        }
        override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
    }

    /**
     * مدیریت زنجیرهٔ داینامیک افکت تصویر (نسخهٔ ۱٫۴).
     *
     * ترکیب زنجیره از وضعیت فعلی محاسبه می‌شود (EffectChain): تنظیم رنگ
     * غیرخنثی ← ماتریس رنگ؛ LUT فعال ← افکت LUT؛ هر دو خاموش ← بدون
     * افکت روی فریم‌ها. setVideoEffects وقتی ترکیب عوض شده صدا زده
     * می‌شود؛ حرکت اسلایدرها فقط مقادیر mutable را عوض می‌کند (بدون
     * بازسازی و بدون فریز — رفع فریز ۱٫۲ حفظ شده). نسخهٔ ۱٫۷٫۱: قبل
     * از prepare همیشه یک‌بار صدا زده می‌شود (حتی با فهرست خالی) تا
     * خط لولهٔ Media3 ساخته شود؛ وگرنه اولین فعال‌سازی وسط پخش روی
     * استریم خنثی‌شروع بی‌اثر بود (EffectPipeline).
     */
    private fun refreshEffects(reason: String, beforePrepare: Boolean = false) {
        val p = player ?: return
        if (effectsDisabledForSession) return
        // 0.0.18: اندازهٔ صفحه برای بزرگ‌نمایی EASU؛ با فریم‌سازی روشن
        // بزرگ‌نمایی نمی‌شود چون فریم‌ساز با اندازهٔ ویدیو کار می‌کند
        val dm = resources.displayMetrics
        mutableEasu.screenW = dm.widthPixels; mutableEasu.screenH = dm.heightPixels
        mutableRcas.strength = mutableCas.strength
        val composition = EffectChain.compose(
            adjustmentsActive = !colorMatrix.isNeutral(),
            lutActive = mutableLut.active,
            casActive = mutableCas.active && mutableCas.strength > 0.001f,
            sharpenMode = sharpenMode,
            upscale = !mutableOpticalFlow.active,
            // ۸ دی ۱۴۰۵: ترکیب فریم قبلی (نسخهٔ 0.0.4) کنار رفت؛ سوییچ
            // حالا فریم‌ساز واقعی خارج از زنجیره را روشن می‌کند
            opticalFlowActive = false
        )
        val decision = EffectPipeline.decide(
            primedBeforePrepare = effectsPipelinePrimed,
            installed = installedComposition,
            desired = composition,
            beforePrepare = beforePrepare
        )
        if (decision.action == EffectPipeline.Action.NONE) return
        try {
            val effects = mutableListOf<Effect>()
            if (composition.includeMatrix) effects.add(colorMatrix)
            if (composition.includeLut) effects.add(mutableLut)
            // CAS همیشه آخرین حلقه است تا روی خروجی نهایی رنگ و LUT بنشیند
            if (composition.includeCas) {
                if (composition.sharpenMode == SharpenMode.FSR1) {
                    // FSR 1: اول بزرگ‌نمایی لبه‌آگاه EASU (اگر لازم باشد)، بعد RCAS
                    if (composition.upscale) effects.add(mutableEasu)
                    effects.add(mutableRcas)
                } else effects.add(mutableCas)
            }
            // نرم‌سازی حرکت بعد از CAS روی تصویر نهایی کار می‌کند
            if (composition.includeOpticalFlow) effects.add(mutableOpticalFlow)
            // PRIME_EMPTY هم همین‌جا با فهرست خالی انجام می‌شود: صدای
            // اول قبل از prepare خط لوله را می‌سازد تا فعال‌سازی بعدی
            // وسط پخش (پیش‌نمایش/اعمال روی استریم و محلی) اثر بگذارد
            //
            // ۱٫۹٫۱ (لاگ مرتضی، ۳۰ آذر): تعویض ترکیب زنجیره وسط پخش
            // روی گوشی او پخش را در حالت READY گیر می‌انداخت؛ موقعیت
            // ثانیه‌ها جلو نمی‌رفت و release هم تایم‌اوت می‌خورد
            // (ERROR_CODE_TIMEOUT). تعویض زنجیره حالا با مکث کوتاه،
            // نصب زنجیره، seek به همان موقعیت (flush دیکدر و خط لولهٔ
            // GL تا فریم تازه از زنجیرهٔ جدید رد شود) و ادامهٔ پخش
            // انجام می‌شود؛ نگهبان هم اگر پخش باز گیر کرد اول seek و
            // پخش دوباره و در نهایت خاموش‌کردن افکت همین ویدیو را
            // امتحان می‌کند تا پخش هیچ‌وقت مرده نماند.
            val posBefore = p.currentPosition.coerceAtLeast(0)
            // ۱٫۹٫۲: قصد کاربر ملاک ادامه است، نه playWhenReady لحظه‌ای
            // که ممکن است با onPause/مکث زنجیره false شده باشد
            val wasPlaying = intendedPlaying && !destroying
            val midPlayback = !beforePrepare &&
                p.playbackState != Player.STATE_IDLE &&
                p.playbackState != Player.STATE_ENDED
            if (midPlayback && wasPlaying) p.pause()
            p.setVideoEffects(effects)
            if (beforePrepare) effectsPipelinePrimed = true
            installedComposition = if (composition.isEmpty) null else composition
            AppLog.i("Effects", "زنجیرهٔ افکت: ${composition.describeFa()} ($reason) " +
                "منبع=${sourceFa()} خط‌لوله=${if (effectsPipelinePrimed) "آماده" else "آماده‌نیست"} " +
                "حالت‌پخش=${p.playbackState} موقعیت=${TimeFmt.format(posBefore)} " +
                "playWhenReady=${p.playWhenReady} intendedPlaying=$intendedPlaying")
            if (decision.needsReprepare) {
                // خط لوله قبل از prepare آماده نشده بود؛ بدون prepare
                // دوباره افکت وسط پخش نمی‌نشیند (قرارداد Media3)
                AppLog.w("Effects", "خط لولهٔ افکت آماده نبود؛ پخش از ${TimeFmt.format(posBefore)} " +
                    "دوباره آماده می‌شود تا افکت روی ${sourceFa()} اعمال شود")
                p.prepare()
                effectsPipelinePrimed = true
            }
            if (midPlayback) {
                p.seekTo(posBefore)
                p.playWhenReady = wasPlaying
                if (wasPlaying) {
                    p.play()
                    armEffectsWatchdog(posBefore, reason)
                }
                AppLog.i("Effects", "تعویض زنجیره وسط پخش: seek به ${TimeFmt.format(posBefore)} و " +
                    if (wasPlaying) "ادامهٔ پخش" else "ماندن در مکث")
            }
            // نصب/حذف زنجیرهٔ GL سطح خروجی را عوض می‌کند؛ نسبت تصویر دوباره اعمال شود
            applyResizeMode(prefs.resizeMode, "تغییر زنجیرهٔ افکت")
        } catch (e: Exception) {
            effectsDisabledForSession = true
            installedComposition = null
            AppLog.e("Effects", "نصب افکت تصویر ناموفق بود ($reason)؛ پخش بدون افکت ادامه می‌یابد", e)
        }
    }

    /**
     * نگهبان گیرکردن پخش بعد از تعویض زنجیرهٔ افکت (۱٫۹٫۱): اگر سه
     * ثانیه بعد از تعویض، پخش با playWhenReady روشن هنوز جلو نرفته
     * باشد، اول seek و پخش دوباره؛ اگر باز هم گیر بود، افکت همین
     * ویدیو خاموش و پخش بدون افکت از همان نقطه ادامه می‌یابد.
     */
    private fun armEffectsWatchdog(startPosMs: Long, reason: String, stage: Int = 0) {
        val generation = ++effectsWatchdogGeneration
        handler.postDelayed({
            if (destroying || generation != effectsWatchdogGeneration) return@postDelayed
            val p = player ?: return@postDelayed
            if (!p.playWhenReady || p.playbackState == Player.STATE_ENDED ||
                p.playbackState == Player.STATE_IDLE) return@postDelayed
            // بافرینگ واقعی (استریم کند) گیرکردن افکت نیست؛ دوباره چک کن
            if (p.playbackState == Player.STATE_BUFFERING) {
                armEffectsWatchdog(startPosMs, reason, stage)
                return@postDelayed
            }
            val pos = p.currentPosition.coerceAtLeast(0)
            val advanced = pos - startPosMs
            AppLog.i("Effects", "نگهبان افکت (مرحلهٔ $stage، $reason): موقعیت=${TimeFmt.format(pos)} " +
                "پیشرفت=${advanced}ms حالت‌پخش=${p.playbackState} playWhenReady=${p.playWhenReady}")
            if (advanced > 250) return@postDelayed
            if (stage == 0) {
                AppLog.w("Effects", "پخش بعد از تعویض زنجیره جلو نرفت؛ seek و پخش دوباره از ${TimeFmt.format(pos)}")
                p.seekTo(pos)
                p.play()
                armEffectsWatchdog(pos, reason, stage = 1)
            } else {
                AppLog.w("Effects", "پخش با افکت باز هم گیر کرد؛ افکت این ویدیو خاموش و پخش بدون افکت ادامه می‌یابد")
                effectsDisabledForSession = true
                installedComposition = null
                try {
                    p.setVideoEffects(emptyList())
                } catch (e: Exception) {
                    AppLog.e("Effects", "خاموش‌کردن افکت در نگهبان ناموفق بود", e)
                }
                p.seekTo(pos)
                intendedPlaying = true
                p.playWhenReady = true
                p.play()
                toast("افکت‌های تصویر روی این گوشی پخش را گیر انداختند؛ برای این ویدیو خاموششون کردم تا پخش ادامه پیدا کنه")
            }
        }, 3_000)
    }

    /**
     * مدیریت خطای پخش (نسخهٔ ۱٫۳):
     * - خطای پردازش فریم GL: یک‌بار خودکار بدون افکت تصویر از همان نقطه
     *   ادامه می‌دهیم تا صفحهٔ سیاه و پخش مرده نداشته باشیم.
     * - بقیهٔ خطاها: دیالوگ قابل‌کپی با کد و علت کامل.
     */
    private fun onPlaybackError(error: PlaybackException) {
        // تایم‌اوت release هنگام خروج (۱٫۹٫۱): مصنوعِ برچیدن پلیر است،
        // نه خطای پخش؛ فقط در لاگ می‌ماند و دیالوگ نشان داده نمی‌شود
        if (destroying) {
            AppLog.w("Player", "خطا هنگام خروج نادیده گرفته شد: کد=${error.errorCode} " +
                "(${error.errorCodeName}) ${error.message ?: ""}")
            return
        }
        val frameProcessingError =
            error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED
        AppLog.e("Player",
            "خطای پخش «$videoTitle»: کد=${error.errorCode} (${error.errorCodeName}) " +
            "افکت‌تصویر=${if (effectsInstalled) "فعال" else "خاموش"}", error)
        val p = player
        if (frameProcessingError && effectsInstalled && !frameErrorRetried && p != null) {
            frameErrorRetried = true
            effectsDisabledForSession = true
            val pos = p.currentPosition.coerceAtLeast(0)
            try {
                p.setVideoEffects(emptyList())
            } catch (e: Exception) {
                AppLog.e("Effects", "خاموش‌کردن افکت بعد از خطای فریم ناموفق بود", e)
            }
            installedComposition = null
            AppLog.w("Effects",
                "خطای پردازش فریم؛ افکت تصویر برای این ویدیو خاموش شد و پخش از ${TimeFmt.format(pos)} ادامه یافت")
            p.prepare()
            p.seekTo(pos)
            intendedPlaying = true
            p.playWhenReady = true
            p.play()
            applyResizeMode(prefs.resizeMode, "ادامهٔ پخش بدون افکت")
            toast("افکت‌های تصویر روی این گوشی خطا دادن؛ برای این ویدیو خاموششون کردم تا پخش ادامه پیدا کنه")
            return
        }
        val cause = error.cause
        showCopyableError(this, "خطا در پخش ویدیو",
            "فایل: $videoTitle\n" +
            "کد خطا: ${error.errorCode} (${error.errorCodeName})\n" +
            "پیام: ${error.message ?: "-"}\n" +
            "علت: ${cause?.let { it.javaClass.name + ": " + (it.message ?: "-") } ?: "-"}\n" +
            "افکت تصویر: ${if (effectsInstalled) "فعال" else "خاموش"}\n" +
            (if (isStream()) "نوع جریان: ${StreamUrl.kindNameFa(StreamUrl.kindOf(videoUri.toString()))}\n" +
                "اگه استریم باز نشد، آدرس و اینترنت رو چک کن؛ بعضی سرورها هدر یا User-Agent خاص می‌خوان " +
                "(تنظیمات برنامه ← استریم).\n" else "") +
            "\n" + AppLog.stackTrace(error))
    }

    /**
     * پوزیشن زیرنویس (۱٫۱۶٫۳): پوزیشن تنظیم‌شدهٔ کاربر مبناست؛ وقتی
     * نوار کنترل پایین ظاهر است زیرنویس با انیمیشن بالای نوار می‌رود
     * و با پنهان‌شدن نوار به جای خودش برمی‌گردد تا زیر نوار نماند.
     */
    private fun subtitleTargetFraction(): Float {
        val barH = if (::bottomScrim.isInitialized && bottomScrim.height > 0)
            bottomScrim.height + dp(24f) else dp(110f)
        return SubtitleLift.fraction(prefs.subtitleBottomFraction,
            barH, playerView.height, controlsVisible)
    }

    private fun updateSubtitleLift(animate: Boolean = true) {
        val sv = playerView.subtitleView ?: return
        val target = subtitleTargetFraction()
        val from = if (subtitleFractionCurrent >= 0f) subtitleFractionCurrent
            else target
        subtitleFractionCurrent = target
        if (!animate || !Motion.enabled(this) || from == target) {
            sv.setBottomPaddingFraction(target); return
        }
        android.animation.ValueAnimator.ofFloat(from, target).apply {
            duration = 240
            addUpdateListener {
                sv.setBottomPaddingFraction(it.animatedValue as Float)
            }
            start()
        }
    }

    /** اعمال رنگ/اندازه/پوزیشن زیرنویس روی SubtitleView */
    private fun applySubtitleStyle() {
        playerView.subtitleView?.apply {
            setApplyEmbeddedStyles(false)
            setApplyEmbeddedFontSizes(false)
            setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, prefs.subtitleSizeSp)
            subtitleFractionCurrent = subtitleTargetFraction()
            setBottomPaddingFraction(subtitleFractionCurrent)
            val bg = if (SubtitleColors.isLight(prefs.subtitleColor)) 0x99000000.toInt() else 0x99FFFFFF.toInt()
            val edge = if (SubtitleColors.isLight(prefs.subtitleColor)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            setStyle(androidx.media3.ui.CaptionStyleCompat(
                prefs.subtitleColor, bg, 0, androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                edge, Fonts.bold(this@PlayerActivity)))
        }
    }

    // ---------- gestures ----------
    private fun attachGestures(view: View) {
        var downX = 0f; var downY = 0f; var downTime = 0L
        var mode = 0
        var startBrightness = 0.5f; var startVolume = 0; var startPos = 0L
        var lastTapTime = 0L; var lastTapX = 0f
        val audio = getSystemService(AUDIO_SERVICE) as AudioManager
        view.setOnTouchListener { v, e ->
            if (locked) return@setOnTouchListener true
            val w = v.width.toFloat(); val h = v.height.toFloat()
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y; downTime = System.currentTimeMillis(); mode = 0
                    startBrightness = window.attributes.screenBrightness.takeIf { it > 0 } ?: 0.5f
                    startVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                    startPos = player?.currentPosition ?: 0
                    cancelHide()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.x - downX; val dy = e.y - downY
                    if (mode == 0 && (abs(dx) > dp(24f) || abs(dy) > dp(24f)))
                        mode = if (abs(dy) > abs(dx)) 1 else 2
                    when (mode) {
                        1 -> {
                            val frac = -dy / h * prefs.gestureSensitivity
                            if (downX < w / 2) {
                                if (!prefs.gestureBrightness) return@setOnTouchListener true
                                val b = (startBrightness + frac).coerceIn(0.01f, 1f)
                                window.attributes = window.attributes.apply { screenBrightness = b }
                                showIndicator(R.drawable.ic_brightness, "روشنایی ${(b * 100).toInt()}٪")
                            } else {
                                if (!prefs.gestureVolume) return@setOnTouchListener true
                                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                val vol = (startVolume + frac * max).toInt().coerceIn(0, max)
                                audio.setStreamVolume(AudioManager.STREAM_MUSIC, vol, 0)
                                showIndicator(R.drawable.ic_volume, "صدا ${(vol * 100 / max.coerceAtLeast(1))}٪")
                            }
                        }
                        2 -> {
                            if (!prefs.gestureSeek) return@setOnTouchListener true
                            val p = player
                            if (p != null && p.duration > 0) {
                                val delta = (dx / w * p.duration * 0.5f * prefs.gestureSensitivity).toLong()
                                val target = (startPos + delta).coerceIn(0, p.duration)
                                showIndicator(
                                    if (delta >= 0) R.drawable.ic_forward10 else R.drawable.ic_replay10,
                                    "${TimeFmt.formatSigned(delta)}  •  ${TimeFmt.format(target)}")
                            }
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val dt = System.currentTimeMillis() - downTime
                    if (mode == 2) {
                        val p = player
                        if (p != null && p.duration > 0 && prefs.gestureSeek) {
                            val delta = ((e.x - downX) / w * p.duration * 0.5f * prefs.gestureSensitivity).toLong()
                            p.seekTo((startPos + delta).coerceIn(0, p.duration))
                        }
                        hideIndicatorSoon()
                    } else if (mode == 1) {
                        hideIndicatorSoon()
                    } else if (dt < 300) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapTime < 350 && abs(e.x - lastTapX) < w / 3) {
                            val forward = e.x >= w / 2
                            seekBy(if (forward) prefs.doubleTapSeekSec * 1000L else -prefs.doubleTapSeekSec * 1000L)
                            flashTapOverlay(forward)
                            lastTapTime = 0
                        } else {
                            lastTapTime = now; lastTapX = e.x
                            handler.postDelayed({
                                if (lastTapTime == now) toggleControls()
                            }, 360)
                        }
                    }
                    scheduleHideControls()
                }
            }
            true
        }
    }

    /**
     * کنترل با ریموت تلویزیون (۱٫۱۷٫۰): OK پخش/مکث، چپ/راست جست‌وجو،
     * بالا/پایین نمایش کنترل‌ها، برگشت اول کنترل‌ها را پنهان می‌کند.
     * روی گوشی کلید سخت‌افزاری‌ای نیست که این مسیر را فعال کند و کنترل
     * لمسی دست نمی‌خورد؛ وقتی شیت باز است کلیدها به خود شیت می‌رسند.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || sheetOpenCount > 0 || locked)
            return super.dispatchKeyEvent(event)
        if (event.keyCode == KeyEvent.KEYCODE_BACK && controlsVisible &&
            TvMode.isTv(this)) {
            setControlsVisible(false)
            return true
        }
        return when (TvMode.remoteAction(event.keyCode)) {
            TvMode.RemoteAction.TOGGLE_PLAY -> {
                togglePlay(); setControlsVisible(true); true
            }
            TvMode.RemoteAction.PLAY -> {
                if (!intendedPlaying) togglePlay()
                setControlsVisible(true); true
            }
            TvMode.RemoteAction.PAUSE -> {
                if (intendedPlaying) togglePlay()
                setControlsVisible(true); true
            }
            TvMode.RemoteAction.SEEK_BACK -> {
                seekBy(-prefs.doubleTapSeekSec * 1000L)
                setControlsVisible(true); true
            }
            TvMode.RemoteAction.SEEK_FORWARD -> {
                seekBy(prefs.doubleTapSeekSec * 1000L)
                setControlsVisible(true); true
            }
            TvMode.RemoteAction.SHOW_CONTROLS -> {
                setControlsVisible(true); true
            }
            TvMode.RemoteAction.NONE -> super.dispatchKeyEvent(event)
        }
    }

    private fun togglePlay() {
        val p = player ?: return
        intendedPlaying = !intendedPlaying
        if (intendedPlaying) p.play() else p.pause()
        AppLog.i("Player", "دکمهٔ پخش/مکث: intendedPlaying=$intendedPlaying " +
            "playWhenReady=${p.playWhenReady} موقعیت=${TimeFmt.format(p.currentPosition.coerceAtLeast(0))}")
    }

    /** بازشدن شیت پلیر: پخش قطع نمی‌شود؛ فقط وضعیت برای لاگ ثبت می‌شود */
    private fun onSheetOpened(title: String) {
        sheetOpenCount++
        val p = player
        AppLog.i("Player", "شیت «$title» باز شد: playWhenReady=${p?.playWhenReady} " +
            "intendedPlaying=$intendedPlaying موقعیت=${TimeFmt.format(p?.currentPosition?.coerceAtLeast(0) ?: 0)}")
    }

    /**
     * بسته‌شدن شیت پلیر (۱٫۹٫۲): اگر قصد کاربر پخش بوده، پخش حتماً
     * ادامه می‌یابد (اعمال یا لغو تنظیم تصویر، زیرنویس، صدا، تنظیمات)؛
     * اگر خودش مکث کرده بوده، مکث می‌ماند.
     */
    private fun onSheetClosed(title: String) {
        sheetOpenCount = (sheetOpenCount - 1).coerceAtLeast(0)
        val p = player ?: return
        AppLog.i("Player", "شیت «$title» بسته شد: playWhenReady=${p.playWhenReady} " +
            "intendedPlaying=$intendedPlaying حالت‌پخش=${p.playbackState} " +
            "موقعیت=${TimeFmt.format(p.currentPosition.coerceAtLeast(0))}")
        if (PlaybackResume.shouldResume(intendedPlaying, p.playbackState, destroying)) {
            if (!p.playWhenReady) {
                AppLog.i("Player", "ادامهٔ خودکار پخش بعد از بستن شیت «$title»")
            }
            p.playWhenReady = true
            p.play()
        }
    }

    /**
     * نشانگر بافرینگ (0.0.34): از تیکر و تغییر حالت پخش صدا زده می‌شود.
     * بافرینگ کوتاهِ seek/شروع فایل محلی نشانگر نمی‌آورد؛ توقف واقعی
     * استریم بعد از آستانهٔ کوتاه واضح دیده می‌شود و با ادامهٔ پخش یا
     * مکث کاربر محو می‌شود. مستقل از دیده‌شدن کنترل‌هاست.
     */
    private fun updateBufferingIndicator(p: ExoPlayer) {
        if (!::bufferingOverlay.isInitialized) return
        val buffering = p.playbackState == Player.STATE_BUFFERING
        val now = System.currentTimeMillis()
        if (buffering && intendedPlaying) {
            if (bufferingSinceMs == 0L) bufferingSinceMs = now
        } else bufferingSinceMs = 0L
        val elapsed = if (bufferingSinceMs == 0L) 0L else now - bufferingSinceMs
        val show = BufferingIndicator.shouldShow(buffering, intendedPlaying, elapsed)
        if (show == bufferingShown) return
        bufferingShown = show
        bufferingOverlay.animate().cancel()
        if (show) {
            bufferingOverlay.visibility = View.VISIBLE
            if (Motion.enabled(this)) {
                bufferingOverlay.alpha = 0f
                bufferingOverlay.animate().alpha(1f).setDuration(180).start()
            } else bufferingOverlay.alpha = 1f
            AppLog.i("Player", "بافرینگ پایدار؛ نشانگر چرخشی نمایش داده شد")
        } else if (Motion.enabled(this)) {
            bufferingOverlay.animate().alpha(0f).setDuration(180)
                .withEndAction { if (!bufferingShown) bufferingOverlay.visibility = View.GONE }
                .start()
        } else {
            bufferingOverlay.alpha = 1f
            bufferingOverlay.visibility = View.GONE
        }
    }

    private fun setControlsVisible(visible: Boolean, animate: Boolean = true) {
        // سوییچ انیمیشن‌ها بر محو کنترل‌ها هم حاکم است (۱٫۱۶٫۲)
        @Suppress("NAME_SHADOWING") val animate = animate && Motion.enabled(this)
        controlsVisible = visible
        updateSubtitleLift(animate)
        val bars = mutableListOf<View>(topScrim, bottomScrim, centerControls)
        for (v in bars) {
            if (visible) {
                v.visibility = View.VISIBLE
                if (animate) {
                    v.alpha = 0f
                    v.animate().alpha(1f).setDuration(220).start()
                } else v.alpha = 1f
            } else {
                if (animate) v.animate().alpha(0f).setDuration(220)
                    .withEndAction { v.visibility = View.GONE }.start()
                else v.visibility = View.GONE
            }
        }
        if (visible) scheduleHideControls()
    }

    private fun toggleControls() = setControlsVisible(!controlsVisible)

    private fun setLocked(value: Boolean) {
        locked = value
        unlockBtn.visibility = if (value) View.VISIBLE else View.GONE
        if (value) {
            setControlsVisible(false, animate = false)
            toast("صفحه قفل شد")
        } else {
            setControlsVisible(true)
        }
    }

    private val hideRunnable = Runnable {
        if (!locked && player?.isPlaying == true) setControlsVisible(false)
    }
    private fun scheduleHideControls() {
        cancelHide()
        val sec = prefs.controlsHideSec
        if (sec > 0) handler.postDelayed(hideRunnable, sec * 1000L)
    }
    private fun cancelHide() { handler.removeCallbacks(hideRunnable) }

    private fun showIndicator(iconRes: Int, text: String) {
        indicatorIcon.setImageDrawable(icon(iconRes, Palette.mustardBright))
        indicatorText.text = L10n.t(text)
        indicator.visibility = View.VISIBLE
    }
    private fun hideIndicatorSoon() { handler.postDelayed({ indicator.visibility = View.GONE }, 700) }
    private fun toast(msg: String) { Toast.makeText(this, L10n.t(msg), Toast.LENGTH_LONG).show() }

    /**
     * شیت AI پلیر (۱٫۱۴٫۰): دستیار از روی نام فایل فیلم را شناسایی
     * می‌کند و خلاصهٔ بدون اسپویل، ژانر، عوامل و نکات جالب می‌دهد؛
     * پایین شیت باکس پرسش دربارهٔ همان فیلم است. بدون کلید، راهنمای
     * راه‌اندازی داخل خود شیت می‌آید. قصد پخش دست نمی‌خورد و با
     * بستن شیت طبق قانون همیشگی ادامه می‌یابد.
     */
    private fun aiSheet() {
        cancelHide()
        val info = AiFilename.parse(videoTitle)
        val langFa = !L10n.isEn
        val heading = info.title + (info.year?.let { " ($it)" } ?: "")
        val sub = when {
            info.season != null && info.episode != null ->
                if (langFa) "فصل ${info.season}، قسمت ${info.episode}"
                else "Season ${info.season}, episode ${info.episode}"
            info.ambiguous ->
                if (langFa) "نام فایل مبهم است؛ شناسایی ممکن است دقیق نباشد"
                else "Ambiguous file name; identification may be imprecise"
            else -> ""
        }
        val content = aiTabsContent(
            prefs = prefs,
            infoTabTitle = "اطلاعات فیلم",
            heading = heading,
            subheading = sub,
            wikiQuery = if (info.ambiguous) null else info.title,
            mediaTitle = if (info.ambiguous) null else info.title,
            mediaYear = info.year,
            mediaIsSeries = info.season != null || info.episode != null,
            infoPrompt = AiPrompts.movieInfo(info, langFa),
            chatHint = "دربارهٔ این فیلم بپرس…",
            chatContextNote = if (langFa)
                "(دربارهٔ همین فیلم جواب بده؛ اسپویل فقط با هشدار قبلی.)"
            else "(Answer about this same title; spoilers only with a warning first.)",
            noKeyText = "برای اطلاعات فیلم اول کلید API خودت را در تنظیمات دستیار وارد کن. " +
                "کلید رایگان Gemini از aistudio.google.com/apikey گرفته می‌شود و فقط رمزنگاری‌شده روی گوشی تو می‌ماند.",
            links = listOf(
                "IMDb" to Wikipedia.imdbSearchUrl(info.title, info.year),
                (if (langFa) "تریلر یوتیوب" else "YouTube trailer") to
                    Wikipedia.youtubeSearchUrl(info.title +
                        (info.year?.let { " $it" } ?: "") + " trailer")),
            onSettings = {
                startActivity(android.content.Intent(this, SettingsActivity::class.java))
            })
        playerBottomSheet("دستیار هوش مصنوعی", content, null,
            { onSheetOpened("دستیار هوش مصنوعی") },
            { onSheetClosed("دستیار هوش مصنوعی"); scheduleHideControls() })
        AppLog.i("AI", "شیت AI پلیر باز شد؛ عنوان شناسایی‌شده: ${info.title}" +
            (if (info.ambiguous) " (مبهم)" else ""))
    }

    private fun settingsSheet() {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: Dialog
        fun row(iconRes: Int, title: String, value: String, action: () -> Unit) {
            content.addView(playerSheetRow(iconRes, title, value) { dialog.dismiss(); action() })
        }
        val back: () -> Unit = { settingsSheet() }
        // اطلاعات فنی فقط با حالت پیشرفته در منو ظاهر می‌شود و ردیف
        // اول است (0.0.26): وقتی آخر بود، با فونت بزرگ زیر سقف ۷۲٪
        // شیت می‌افتاد و بدون نشانهٔ اسکرول پیدا نمی‌شد.
        if (TechInfo.menuOptionVisible(prefs.advancedMode)) {
            row(R.drawable.ic_info, "نمایش اطلاعات فنی",
                if (prefs.techInfoOverlay) "روشن" else "خاموش") {
                prefs.techInfoOverlay = !prefs.techInfoOverlay
                AppLog.i("TechInfo", "نمایش اطلاعات فنی ${if (prefs.techInfoOverlay) "روشن" else "خاموش"} شد")
                updateTechOverlay()
            }
        }
        row(R.drawable.ic_speed, "سرعت پخش", "${prefs.speed}×") { speedSheet(back) }
        row(R.drawable.ic_aspect, "نسبت تصویر", aspectNames.getOrElse(prefs.resizeMode) { "" }) {
            pictureSheet(back, initialTab = PictureTabs.ASPECT)
        }
        row(R.drawable.ic_subtitles, "زیرنویس و شخصی‌سازی",
            TimeFmt.formatDelayMs(prefs.subtitleDelayMs)) { subtitleSheet(back) }
        row(R.drawable.ic_audio, "ترک صدا و تأخیر صدا",
            TimeFmt.formatDelayMs(prefs.audioDelayMs)) { audioSheet(back) }
        row(R.drawable.ic_picture_adjust, "تنظیم تصویر و LUT", "") { pictureSheet(back) }
        row(R.drawable.ic_decoder, "دیکدر ویدیو",
            if (decoderSoftware == true) "نرم‌افزاری (SW)" else "سخت‌افزاری (HW)") { decoderSheet(back) }
        row(R.drawable.ic_timer, "تایمر خواب", if (sleepAtMs > 0) "فعال" else "خاموش") { sleepSheet(back) }
        row(R.drawable.ic_repeat, "تکرار A-B", when {
            abA < 0 -> "خاموش"; abB < 0 -> "نقطهٔ A ثبت شد"; else -> "فعال"
        }) { abRepeat() }
        row(R.drawable.ic_lock, "قفل صفحه", "") { setLocked(true) }
        dialog = playerBottomSheet("تنظیمات پخش", content, null, { onSheetOpened("تنظیمات پخش") }, { onSheetClosed("تنظیمات پخش") })
    }

    /**
     * هماهنگ‌کردن پوشش اطلاعات فنی با تنظیمات (0.0.25): خاموش‌کردن
     * حالت پیشرفته پوشش را همان لحظه پنهان می‌کند، حتی اگر سوییچ
     * خودش روشن مانده باشد.
     */
    private fun updateTechOverlay() {
        if (!::techOverlay.isInitialized) return
        val show = TechInfo.overlayVisible(prefs.advancedMode, prefs.techInfoOverlay)
        handler.removeCallbacks(techTicker)
        techOverlay.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            refreshTechOverlay()
            handler.postDelayed(techTicker, 500)
        }
    }

    /** تازه‌کردن متن پوشش از وضعیت واقعی پلیر و فریم‌ساز (0.0.25) */
    private fun refreshTechOverlay() {
        if (!::techOverlay.isInitialized) return
        val p = player
        val interp = if (interpRouted) interpolator?.statsSnapshot() else null
        val bufferSec = if (isStream() && p != null && p.duration > 0)
            ((p.bufferedPosition - p.currentPosition).coerceAtLeast(0) / 1000f)
        else -1f
        val bitrates = TechInfo.resolveBitrates(
            techVideoBitrate, techAudioBitrate, techBitrateEstimator.estimate)
        techOverlay.text = TechInfo.lines(TechInfo.Snapshot(
            sourceFps = storedFrameRate,
            inputFps = interp?.inputFps ?: -1f,
            outputFps = interp?.outputFps ?: -1f,
            interpFps = interp?.interpFps ?: -1f,
            videoW = storedVideoW, videoH = storedVideoH,
            videoCodec = techVideoCodec,
            videoBitrate = bitrates[0],
            audioBitrate = bitrates[2],
            videoBitrateApprox = bitrates[1] == 1,
            audioBitrateApprox = bitrates[3] == 1,
            decoderSoftware = decoderSoftware,
            decoderName = techDecoderName,
            droppedFrames = techDroppedFrames,
            interpActive = interp != null,
            flowMs = interp?.flowMs ?: -1.0,
            drawMs = interp?.drawMs ?: -1.0,
            maskMs = interp?.maskMs ?: -1.0,
            fillMs = interp?.fillMs ?: -1.0,
            censusTier = if (interp?.doubleRate == true)
                interp.censusTier else -1,
            internalW = interp?.internalW ?: 0,
            internalH = interp?.internalH ?: 0,
            internalCapped = interp?.capped ?: false,
            bufferSec = bufferSec
        )).joinToString("\n")
    }

    /**
     * انتخاب دیکدر فقط در منوی تنظیمات پلیر (۱٫۹٫۰): سخت‌افزاری (HW،
     * چیپ گوشی) یا نرم‌افزاری (SW، FFmpeg روی پردازنده). تعویض وسط پخش
     * پلیر را از همان موقعیت و با همان وضعیت پخش/سرعت/ترک‌ها بازسازی
     * می‌کند؛ در تنظیمات اصلی برنامه چنین گزینه‌ای نیست.
     */
    private fun decoderSheet(back: (() -> Unit)? = null) {
        val options = listOf(
            "سخت‌افزاری (HW) — سریع و کم‌مصرف",
            "نرم‌افزاری (SW) — FFmpeg، برای فرمت‌های خاص"
        )
        playerChoiceSheet("دیکدر ویدیو", R.drawable.ic_decoder, options,
            if (decoderSoftware == true) 1 else 0, back,
            { onSheetOpened("دیکدر ویدیو") }, { onSheetClosed("دیکدر ویدیو") }) { i ->
            val software = i == 1
            if (software == (decoderSoftware == true)) {
                toast(if (software) "دیکدر نرم‌افزاری از قبل فعال است"
                      else "دیکدر سخت‌افزاری از قبل فعال است")
            } else switchDecoder(software)
        }
    }

    private fun switchDecoder(software: Boolean) {
        val old = player ?: return
        val pos = old.currentPosition.coerceAtLeast(0)
        val wasPlaying = intendedPlaying && !destroying
        val item = old.currentMediaItem
        val trackParams = old.trackSelectionParameters
        AppLog.i("Decoder", "تعویض دیکدر به ${if (software) "نرم‌افزاری (SW)" else "سخت‌افزاری (HW)"} " +
            "در موقعیت ${TimeFmt.format(pos)}، وضعیت پخش=${if (wasPlaying) "در حال پخش" else "متوقف"}")
        decoderSoftware = software
        old.release()
        player = null
        installedComposition = null
        effectsPipelinePrimed = false
        initPlayer(startPositionMs = pos, startPlayWhenReady = wasPlaying,
            mediaItemOverride = item, trackParamsOverride = trackParams)
        applyResizeMode(prefs.resizeMode, "تعویض دیکدر")
        toast(if (software) "دیکدر نرم‌افزاری (SW) فعال شد"
              else "دیکدر سخت‌افزاری (HW) فعال شد")
    }

    private fun speedSheet(back: (() -> Unit)? = null) {
        val speeds = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f)
        playerChoiceSheet("سرعت پخش", R.drawable.ic_speed, speeds.map { "${it}×" },
            speeds.indexOfFirst { abs(it - prefs.speed) < 0.01f }, back,
            { onSheetOpened("سرعت پخش") }, { onSheetClosed("سرعت پخش") }) { i ->
            prefs.speed = speeds[i]; player?.setPlaybackSpeed(speeds[i])
            toast("سرعت پخش: ${speeds[i]}×")
        }
    }

    private val aspectNames = listOf(
        "برازش", "پر کردن صفحه", "برش و زوم", "کشیده",
        "اجباری ۱۶:۹", "اجباری ۴:۳", "اندازهٔ اصلی")
    // آخرین وضعیت اعمال‌شدهٔ نسبت تصویر، برای ثبت لاگ فقط هنگام تغییر واقعی
    private var lastAspectLogKey: String? = null
    // اندازهٔ ویدیو از رویداد/ترک ذخیره می‌شود (۱٫۱۶٫۴): player.videoSize
    // روی گوشی مرتضی ۰×۰ می‌ماند و نسبت تصویر هیچ‌وقت اعمال نمی‌شد
    private var storedVideoW = 0
    private var storedVideoH = 0
    private var storedRotation = 0
    private var storedPar = 1f
    private var storedSizeSource = ""
    // اطلاعات فنی (0.0.25، حالت پیشرفته): از ترک انتخاب‌شده و
    // AnalyticsListener پر می‌شود؛ ناموجود «—» نشان داده می‌شود
    private lateinit var techOverlay: TextView
    private var techVideoCodec = ""
    private var techVideoBitrate = -1
    private var techAudioBitrate = -1
    // برآورد بیت‌ریت کلی از بایت‌های بارگذاری‌شده (0.0.27): برای
    // استریم MKV بیت‌ریت ترک ‎-1‎ است و این مسیر عدد تقریبی می‌دهد
    private val techBitrateEstimator = OverallBitrateEstimator()
    private var techDecoderName = ""
    private var techDroppedFrames = 0L
    private val techTicker = object : Runnable {
        override fun run() {
            if (::techOverlay.isInitialized &&
                techOverlay.visibility == View.VISIBLE) {
                refreshTechOverlay()
                handler.postDelayed(this, 500)
            }
        }
    }

    /**
     * اعمال نسبت تصویر روی سطح ویدیو (نسخهٔ ۱٫۵٫۱).
     *
     * علت رگرسیون: سطح ویدیو SurfaceView بود و تبدیل‌های View
     * (scaleX/scaleY) روی محتوای SurfaceView اعمال نمی‌شوند؛ پس انتخاب
     * حالت هیچ تغییری در تصویر نمی‌داد. حالا سطح TextureView است
     * (res/layout/player_view.xml) و مقیاس واقعاً روی تصویر می‌نشیند.
     * برش (clip) والدهای داخلی برداشته می‌شود تا حالت‌های پرکردن/زوم
     * تا لبهٔ صفحه دیده شوند و قاب ریشه آن‌ها را به اندازهٔ صفحه می‌بُرد.
     * هر تغییر واقعی حالت/مقیاس در لاگ ثبت می‌شود.
     */
    private fun applyResizeMode(mode: Int, reason: String = "اعمال نسبت تصویر") {
        // پرکردن/زوم با حالت بومی خود Media3 (چیدمان واقعی قاب)، بقیه
        // با تبدیل ماتریس TextureView؛ مقیاس View به‌تنهایی روی گوشی
        // مرتضی اثر نمی‌گذاشت (۱٫۱۶٫۳)
        playerView.resizeMode = when (mode) {
            AspectMath.MODE_FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            AspectMath.MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        playerView.scaleX = 1f; playerView.scaleY = 1f
        val surface = playerView.videoSurfaceView
        if (surface == null) {
            AppLog.w("Aspect", "سطح ویدیو هنوز ساخته نشده؛ حالت=" +
                "${aspectNames.getOrElse(mode) { mode.toString() }} ($reason)")
            playerView.post { applyResizeMode(mode, "$reason/تلاش دوباره") }
            return
        }
        var parent: ViewParent? = surface.parent
        while (parent is ViewGroup) {
            parent.clipChildren = false
            parent.clipToPadding = false
            if (parent === playerView) break
            parent = parent.parent
        }
        playerView.clipChildren = false
        playerView.clipToPadding = false
        // اندازهٔ ویدیو از چند منبع (۱٫۱۶٫۴): لاگ مرتضی نشان داد
        // player.videoSize روی گوشی او ۰×۰ می‌ماند؛ حالت بومی پر/زوم
        // بالاتر بدون قید اندازه اعمال شده و تبدیل هم با اولین منبع
        // معتبر (رویداد/پلیر/ترک/سطح) اعمال می‌شود
        val vs = player?.videoSize
        val trackFormat = try {
            player?.currentTracks?.groups
                ?.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }
                ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }
                    ?.let { g.getTrackFormat(it) } }
        } catch (e: Exception) { null }
        val resolved = AspectMath.resolveSize(listOf(
            Triple(storedVideoW, storedVideoH, storedSizeSource.ifBlank { "ذخیره‌شده" }),
            Triple(vs?.width ?: 0, vs?.height ?: 0, "player.videoSize"),
            Triple(trackFormat?.width ?: 0, trackFormat?.height ?: 0, "قالب ترک ویدیو"),
            Triple(surface.width, surface.height, "اندازهٔ سطح")))
        if (resolved == null || playerView.width <= 0 || playerView.height <= 0) {
            AppLog.w("Aspect", "هنوز اندازه‌ای نیست: ویدیو=${vs?.width}×${vs?.height} " +
                "ذخیره=${storedVideoW}×$storedVideoH ترک=${trackFormat?.width}×${trackFormat?.height} " +
                "سطح=${surface.width}×${surface.height} قاب=${playerView.width}×${playerView.height} حالت=" +
                "${aspectNames.getOrElse(mode) { mode.toString() }} ($reason)؛ " +
                "حالت بومی اعمال شد و با رسیدن اندازه تبدیل هم اعمال می‌شود")
            if (playerView.width <= 0 || playerView.height <= 0)
                playerView.post { applyResizeMode(mode, "$reason/بعد از چیدمان") }
            return
        }
        val sizeSource = resolved.third
        val rotDeg = when (sizeSource) {
            "player.videoSize" -> vs?.unappliedRotationDegrees ?: 0
            "قالب ترک ویدیو" -> trackFormat?.rotationDegrees ?: storedRotation
            "اندازهٔ سطح" -> 0
            else -> storedRotation
        }
        val rotation = if (rotDeg == 90 || rotDeg == 270) 1 else 0
        val videoW = if (rotation == 1) resolved.second else resolved.first
        val videoH = if (rotation == 1) resolved.first else resolved.second
        val par = when (sizeSource) {
            "player.videoSize" -> if ((vs?.pixelWidthHeightRatio ?: 0f) > 0f)
                vs!!.pixelWidthHeightRatio else 1f
            "قالب ترک ویدیو" -> if ((trackFormat?.pixelWidthHeightRatio ?: 0f) > 0f)
                trackFormat!!.pixelWidthHeightRatio else storedPar
            "اندازهٔ سطح" -> 1f
            else -> storedPar
        }
        val nativeW = (videoW * par).toInt().coerceAtLeast(1)
        val (displayW, displayH) = AspectMath.fitSize(
            playerView.width, playerView.height, nativeW, videoH)
        val (sx, sy) = AspectMath.scale(
            mode, playerView.width, playerView.height, displayW, displayH, nativeW, videoH)
        // محور مقیاس وسط سطح است؛ اگر سطح هنوز چیدمان نگرفته، وسط قاب
        val pivotX = (if (surface.width > 0) surface.width else displayW) / 2f
        val pivotY = (if (surface.height > 0) surface.height else displayH) / 2f
        surface.pivotX = pivotX; surface.pivotY = pivotY
        val nativeMode = mode == AspectMath.MODE_FILL || mode == AspectMath.MODE_ZOOM
        if (nativeMode && sizeSource == "player.videoSize") {
            // حالت بومی Media3 خودش قاب را پر/زوم می‌کند؛ تبدیل اضافه نیست
            surface.scaleX = 1f; surface.scaleY = 1f
            (surface as? android.view.TextureView)?.setTransform(null)
        } else {
            // وقتی اندازه از منبع پشتیبان آمده، نسبت قاب PlayerView ممکن
            // است هرگز ست نشده باشد؛ مقیاس تبدیل خودش پر/زوم را می‌سازد
            surface.scaleX = 1f; surface.scaleY = 1f
            (surface as? android.view.TextureView)?.setTransform(
                android.graphics.Matrix().apply { setScale(sx, sy, pivotX, pivotY) })
                ?: run { surface.scaleX = sx; surface.scaleY = sy }
        }
        updateOverlayBarWidths(displayW, sx)
        val key = "$mode|${playerView.width}x${playerView.height}|${nativeW}x$videoH|" +
            "${"%.3f".format(sx)}x${"%.3f".format(sy)}|${effectsInstalled}"
        // انتخاب کاربر همیشه لاگ می‌شود تا لاگ آنلاین بعدی اثباتش کند
        if (key != lastAspectLogKey || reason == "انتخاب کاربر") {
            lastAspectLogKey = key
            AppLog.i("Aspect",
                "نسبت تصویر: ${aspectNames.getOrElse(mode) { mode.toString() }} " +
                "ویدیو=${nativeW}×$videoH قاب=${playerView.width}×${playerView.height} " +
                "سطح=${surface.javaClass.simpleName} ${surface.width}×${surface.height} " +
                "نمایش‌برازش=${displayW}×$displayH مقیاس=${"%.3f".format(sx)}×${"%.3f".format(sy)} " +
                "حالت‌بومی=${playerView.resizeMode} منبع‌اندازه=$sizeSource " +
                "افکت‌تصویر=${if (effectsInstalled) "فعال" else "خاموش"} ($reason)")
        }
    }

    /**
     * هم‌عرض‌کردن نوار عنوان و کنترل با قاب واقعی ویدیو (۱٫۸٫۲):
     * در ویدیوی ۴:۳/عمودی روی صفحهٔ عریض، نوارها وسط‌چین و به اندازهٔ
     * خود ویدیو می‌شوند و روی نوارهای سیاه کش نمی‌آیند؛ در حالت
     * پرکردن/کشیده عرض کامل صفحه را می‌گیرند.
     */
    private fun updateOverlayBarWidths(displayW: Int, scaleX: Float) {
        if (!::topScrim.isInitialized || !::bottomScrim.isInitialized) return
        val width = AspectMath.overlayBarWidth(
            playerView.width, displayW, scaleX, dp(12f), dp(420f))
        if (width <= 0) return
        for (bar in listOf(topScrim, bottomScrim)) {
            val lp = bar.layoutParams as? FrameLayout.LayoutParams ?: continue
            if (lp.width != width) {
                lp.width = width
                lp.gravity = (lp.gravity and Gravity.VERTICAL_GRAVITY_MASK) or
                    Gravity.CENTER_HORIZONTAL
                bar.layoutParams = lp
            }
        }
    }

    /** ترک صدا + تأخیر صدا */
    private fun audioSheet(back: (() -> Unit)? = null) {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: Dialog
        val self: () -> Unit = { audioSheet(back) }
        content.addView(playerSheetRow(R.drawable.ic_audio, "انتخاب ترک صدا") {
            dialog.dismiss(); trackPicker(C.TRACK_TYPE_AUDIO, "ترک صدا", self)
        })
        playerStepperRow(content, R.drawable.ic_timer, "تأخیر صدا",
            valueText = { TimeFmt.formatDelayMs(prefs.audioDelayMs) },
            onStep = { dir ->
                val v = (prefs.audioDelayMs + dir * 100).coerceIn(-5000, 5000)
                prefs.audioDelayMs = v
                renderersFactory?.audioDelay?.delayMs = v + interpAudioCompMs
            },
            onReset = {
                prefs.audioDelayMs = 0
                renderersFactory?.audioDelay?.delayMs = interpAudioCompMs
            })
        content.addView(label(
            "مثبت یعنی صدا دیرتر از تصویر پخش شود؛ منفی یعنی صدا جلو بیفتد. هر قدم ۱۰۰ میلی‌ثانیه است.",
            12.5f, Palette.textDim).apply {
            setPadding(dp(10f), dp(4f), dp(10f), dp(8f))
            setLineSpacing(0f, 1.35f)
        })
        dialog = playerBottomSheet("ترک صدا", content, back, { onSheetOpened("ترک صدا") }, { onSheetClosed("ترک صدا") })
    }

    /** زیرنویس: انتخاب، فایل خارجی، تأخیر، رنگ، پوزیشن و اندازه */
    private fun subtitleSheet(back: (() -> Unit)? = null) {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: Dialog
        val self: () -> Unit = { subtitleSheet(back) }
        content.addView(playerSheetRow(R.drawable.ic_subtitles, "انتخاب زیرنویس داخلی") {
            dialog.dismiss(); trackPicker(C.TRACK_TYPE_TEXT, "زیرنویس", self)
        })
        content.addView(playerSheetRow(R.drawable.ic_subtitle_file, "بارگذاری زیرنویس خارجی", ".srt / .vtt / .ass") {
            dialog.dismiss(); pickSubtitle()
        })
        playerStepperRow(content, R.drawable.ic_timer, "تأخیر زیرنویس",
            valueText = { TimeFmt.formatDelayMs(prefs.subtitleDelayMs) },
            onStep = { dir ->
                val v = (prefs.subtitleDelayMs + dir * 100).coerceIn(-5000, 5000)
                prefs.subtitleDelayMs = v
                renderersFactory?.subtitleDelay?.delayMs = v
            },
            onReset = {
                prefs.subtitleDelayMs = 0
                renderersFactory?.subtitleDelay?.delayMs = 0
            })
        // رنگ زیرنویس: نمونه‌های رنگی
        content.addView(label("رنگ زیرنویس: ${SubtitleColors.nameOf(prefs.subtitleColor)}",
            15f, Palette.text, bold = true).apply { setPadding(dp(10f), dp(12f), 0, dp(8f)) })
        val swatches = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = L10n.dir
            setPadding(dp(10f), 0, dp(10f), dp(4f))
        }
        for ((name, color) in SubtitleColors.presets) {
            val selected = prefs.subtitleColor == color
            val swatch = FrameLayout(this).apply {
                background = roundedBg(color, 999f, this@PlayerActivity,
                    if (selected) Palette.mustardBright else Palette.glassBorder)
                layoutParams = LinearLayout.LayoutParams(dp(38f), dp(38f)).apply { marginEnd = dp(10f) }
                isClickable = true; isFocusable = true
                contentDescription = name
                setOnClickListener {
                    prefs.subtitleColor = color
                    applySubtitleStyle()
                    dialog.dismiss(); subtitleSheet(back)
                }
            }
            if (selected) swatch.addView(ImageView(this).apply {
                setImageDrawable(icon(R.drawable.ic_check,
                    if (SubtitleColors.isLight(color)) Color.BLACK else Color.WHITE))
                layoutParams = FrameLayout.LayoutParams(dp(20f), dp(20f), Gravity.CENTER)
            })
            swatches.addView(swatch)
        }
        val swatchScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(swatches)
        }
        content.addView(swatchScroll)
        // پوزیشن عمودی زیرنویس
        val posLabel = label("پوزیشن زیرنویس از پایین: ${(prefs.subtitleBottomFraction * 100).toInt()}٪",
            15f, Palette.text, bold = true).apply { setPadding(dp(10f), dp(14f), 0, 0) }
        content.addView(posLabel)
        content.addView(playerStyledSeekBar(45, (prefs.subtitleBottomFraction * 100).toInt()) { p, _ ->
            prefs.subtitleBottomFraction = p / 100f
            posLabel.text = L10n.t("پوزیشن زیرنویس از پایین: $p٪")
            applySubtitleStyle()
        })
        content.addView(playerSheetRow(R.drawable.ic_text_size, "اندازهٔ متن زیرنویس", "${prefs.subtitleSizeSp.toInt()}") {
            dialog.dismiss(); subtitleSizeSheet(self)
        })
        // بخش صدا (۱٫۸٫۷): در نوار پایین فقط زیرنویس هست؛ ترک صدا و
        // تأخیرش اینجا با عنوان جدا و در منوی تنظیمات پخش در دسترس است
        content.addView(label("ترک صدا", 15f, Palette.text, bold = true).apply {
            setPadding(dp(10f), dp(16f), 0, dp(4f))
        })
        content.addView(playerSheetRow(R.drawable.ic_audio, "ترک صدا و تأخیر صدا",
            TimeFmt.formatDelayMs(prefs.audioDelayMs)) {
            dialog.dismiss(); audioSheet(self)
        })
        dialog = playerBottomSheet("زیرنویس", content, back, { onSheetOpened("زیرنویس") }, { onSheetClosed("زیرنویس") })
    }

    private fun trackPicker(type: Int, title: String, back: (() -> Unit)? = null) {
        val p = player ?: return
        val groups = p.currentTracks.groups.filter { it.type == type }
        if (groups.isEmpty()) { toast("ترکی از این نوع در فایل نیست"); back?.invoke(); return }
        val labels = mutableListOf<String>()
        val refs = mutableListOf<Pair<Int, Int>>()
        if (type == C.TRACK_TYPE_TEXT) { labels.add("خاموش"); refs.add(-1 to -1) }
        var checked = -1
        groups.forEachIndexed { gi, group ->
            for (ti in 0 until group.length) {
                val f = group.getTrackFormat(ti)
                val lang = f.language ?: "نامشخص"
                val name = f.label ?: lang
                val extra = when (type) {
                    C.TRACK_TYPE_AUDIO -> " • ${f.channelCount} کانال • ${(f.sampleRate / 1000)}kHz"
                    else -> " • ${f.sampleMimeType ?: ""}"
                }
                labels.add("$name ($lang)$extra")
                refs.add(gi to ti)
                if (group.isTrackSelected(ti)) checked = labels.size - 1
            }
        }
        val iconRes = if (type == C.TRACK_TYPE_AUDIO) R.drawable.ic_audio else R.drawable.ic_subtitles
        playerChoiceSheet(title, iconRes, labels, checked, back, { onSheetOpened(title) }, { onSheetClosed(title) }) { i ->
            val (gi, ti) = refs[i]
            val builder = p.trackSelectionParameters.buildUpon()
            if (gi < 0) {
                builder.setTrackTypeDisabled(type, true)
            } else {
                builder.setTrackTypeDisabled(type, false)
                builder.setOverrideForType(TrackSelectionOverride(groups[gi].mediaTrackGroup, ti))
            }
            p.trackSelectionParameters = builder.build()
        }
    }

    private fun subtitleSizeSheet(back: (() -> Unit)? = null) {
        val sizes = listOf(14f, 16f, 18f, 20f, 24f, 28f)
        playerChoiceSheet("اندازهٔ متن زیرنویس", R.drawable.ic_text_size, sizes.map { "${it.toInt()}" },
            sizes.indexOfFirst { abs(it - prefs.subtitleSizeSp) < 0.1f }, back,
            { onSheetOpened("اندازهٔ متن زیرنویس") }, { onSheetClosed("اندازهٔ متن زیرنویس") }) { i ->
            prefs.subtitleSizeSp = sizes[i]
            applySubtitleStyle()
        }
    }

    private fun pickSubtitle() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, 30)
    }

    private fun abRepeat() {
        val pos = player?.currentPosition ?: 0
        when {
            abA < 0 -> { abA = pos; toast("نقطهٔ A: ${TimeFmt.format(pos)}") }
            abB < 0 -> {
                if (pos > abA) { abB = pos; toast("تکرار A-B فعال شد") }
                else toast("نقطهٔ پایان باید بعد از شروع باشد")
            }
            else -> { abA = -1; abB = -1; toast("تکرار A-B خاموش شد") }
        }
    }

    private fun sleepSheet(back: (() -> Unit)? = null) {
        val mins = listOf(0, 15, 30, 45, 60)
        playerChoiceSheet("تایمر خواب", R.drawable.ic_timer,
            mins.map { if (it == 0) "خاموش" else "$it دقیقه" }, -1, back,
            { onSheetOpened("تایمر خواب") }, { onSheetClosed("تایمر خواب") }) { i ->
            if (mins[i] == 0) { sleepAtMs = 0; toast("تایمر خواب خاموش شد") }
            else {
                sleepAtMs = System.currentTimeMillis() + mins[i] * 60_000L
                toast("پخش بعد از ${mins[i]} دقیقه متوقف می‌شود")
            }
        }
    }
    // ---------- تنظیم تصویر و LUT ----------
    /** مقادیر در انتظار بخش تنظیم تصویر */
    private data class PendingPicture(
        val brightness: Float, val contrast: Float, val saturation: Float,
        val lutSource: String, val lutIntensity: Float,
        val casEnabled: Boolean = false, val casStrength: Float = 0.5f,
        val opticalFlowEnabled: Boolean = false, val sharpenMode: Int = SharpenMode.CAS,
        val resizeMode: Int = 0
    )

    /**
     * تنظیم تصویر با سه تب (0.0.31، درخواست مرتضی): «رنگ و LUT»،
     * «تیزی و حرکت» و «نسبت تصویر» به‌جای اسکرول طولانی. اسلایدرها و
     * سوییچ‌ها مقادیر در انتظار را با پیش‌نمایش زنده عوض می‌کنند و
     * تعویض تب پیش‌نمایش را قطع نمی‌کند؛ دکمهٔ ثابت «اعمال» ذخیره و
     * نهایی می‌کند و بستن بدون اعمال همه را به مقادیر ذخیره‌شده
     * برمی‌گرداند. «بازنشانی» هم با «اعمال» نهایی می‌شود و در همان تب
     * می‌ماند. حالت افقی دوستونه و فشرده است تا تا حد ممکن اسکرول
     * لازم نشود؛ اسکرول فقط با فونت خیلی بزرگ می‌آید (لبهٔ محو دارد).
     */
    private fun pictureSheet(back: (() -> Unit)? = null, initial: PendingPicture? = null,
                             initialTab: Int = PictureTabs.COLOR_LUT) {
        val start = initial ?: PendingPicture(
            prefs.brightnessAdj, prefs.contrastAdj, prefs.saturationAdj,
            effectiveLutSource(), prefs.lutIntensity,
            prefs.casEnabled, prefs.casStrength, prefs.opticalFlowEnabled, prefs.sharpenMode,
            prefs.resizeMode
        )
        pendingBrightness = start.brightness
        pendingContrast = start.contrast
        pendingSaturation = start.saturation
        pendingLutSource = start.lutSource
        pendingLutIntensity = start.lutIntensity
        pendingCasEnabled = start.casEnabled
        pendingCasStrength = start.casStrength
        pendingSharpenMode = start.sharpenMode
        pendingOpticalFlowEnabled = start.opticalFlowEnabled
        var pendingResizeMode = PictureTabs.validAspectMode(start.resizeMode)
        var lastPreviewAspect = prefs.resizeMode
        var committed = false
        var currentTab = PictureTabs.validTab(initialTab)
        val dm = resources.displayMetrics
        val landscape = PictureTabs.isLandscape(dm.widthPixels, dm.heightPixels)
        // مقیاس کوچک‌تر اجزا با فضای تنفس بیشتر (0.0.33، عکس مرتضی)
        val sc = PictureTabs.scale(landscape)
        val tabColors = PictureTabs.colors(Palettes.byId(prefs.paletteId), Palette.isDark)

        val statusLabel = label(
            if (initial != null) "بازنشانی در پیش‌نمایش است؛ برای نهایی‌شدن دکمهٔ «اعمال» را بزن."
            else "پیش‌نمایش زنده است؛ برای ذخیره و اعمال نهایی دکمهٔ «اعمال» را بزن. " +
                "اگه بدون اعمال ببندی، تغییرات برمی‌گردد.",
            sc.statusSp,
            if (initial != null) Palette.mustardBright else Palette.textDim
        ).apply {
            setPadding(dp(4f), if (landscape) dp(4f) else dp(8f), dp(4f), if (landscape) dp(4f) else dp(6f))
            setLineSpacing(0f, 1.3f)
            if (landscape) { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        }
        fun markDirty() {
            committed = false
            statusLabel.text = L10n.t("تغییرات ذخیره نشده‌اند؛ برای اعمال نهایی دکمهٔ «اعمال» را بزن.")
            statusLabel.setTextColor(Palette.mustardBright)
        }
        fun preview() {
            colorMatrix.brightness = pendingBrightness
            colorMatrix.contrast = pendingContrast
            colorMatrix.saturation = pendingSaturation
            mutableCas.active = pendingCasEnabled
            mutableCas.strength = pendingCasStrength
            sharpenMode = pendingSharpenMode
            mutableOpticalFlow.active = pendingOpticalFlowEnabled
            syncLut(pendingLutSource, pendingLutIntensity)
            refreshEffects("پیش‌نمایش تنظیم تصویر")
            updateInterpolationRouting("پیش‌نمایش تنظیم تصویر")
            if (pendingResizeMode != lastPreviewAspect) {
                lastPreviewAspect = pendingResizeMode
                applyResizeMode(pendingResizeMode, "پیش‌نمایش تنظیم تصویر")
            }
        }
        if (initial != null) preview()

        fun section(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
        }
        fun sliderRow(parent: LinearLayout, iconRes: Int, title: String, value: Float,
                      onChange: (Float) -> Unit) {
            val head = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = L10n.dir
                setPadding(dp(10f), if (landscape) dp(6f) else dp(8f), 0, 0)
            }
            head.addView(ImageView(this).apply {
                setImageDrawable(icon(iconRes, Palette.tealGlow))
                layoutParams = LinearLayout.LayoutParams(dp(sc.iconDp), dp(sc.iconDp)).apply { marginEnd = dp(8f) }
            })
            val lbl = label("$title: ${value.toInt()}", sc.titleSp, Palette.text, bold = true)
            head.addView(lbl)
            parent.addView(head)
            parent.addView(playerStyledSeekBar(200, (value + 100).toInt()) { p, _ ->
                val v = (p - 100).toFloat(); lbl.text = L10n.t("$title: ${v.toInt()}"); onChange(v)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(-1, dp(sc.sliderDp))
            })
        }
        fun switchHead(parent: LinearLayout, iconRes: Int, title: String, checked: Boolean,
                       infoText: String? = null,
                       onChange: (Boolean) -> Unit): Switch {
            val head = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = L10n.dir
                setPadding(dp(10f), if (landscape) dp(4f) else dp(10f), dp(10f), 0)
            }
            head.addView(ImageView(this).apply {
                setImageDrawable(icon(iconRes, Palette.tealGlow))
                layoutParams = LinearLayout.LayoutParams(dp(sc.iconDp), dp(sc.iconDp)).apply { marginEnd = dp(10f) }
            })
            head.addView(label(title, sc.titleSp, Palette.text, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            // توضیح طولانی کنار عنوان با ⓘ و حباب (0.0.33)
            if (infoText != null) head.addView(InfoBubble.button(this) { infoText })
            val sw = Switch(this).apply {
                isChecked = checked
                setOnCheckedChangeListener { _, c -> onChange(c) }
            }
            head.addView(sw)
            parent.addView(head)
            return sw
        }

        // ---------- تب ۱: رنگ و LUT ----------
        val colorSection = section()
        sliderRow(colorSection, R.drawable.ic_brightness, "روشنایی تصویر", pendingBrightness) {
            pendingBrightness = it; preview(); markDirty()
        }
        sliderRow(colorSection, R.drawable.ic_palette, "کنتراست", pendingContrast) {
            pendingContrast = it; preview(); markDirty()
        }
        sliderRow(colorSection, R.drawable.ic_palette, "اشباع رنگ", pendingSaturation) {
            pendingSaturation = it; preview(); markDirty()
        }

        val lutSection = section()
        // توضیح پریست انتخابی و اعتبار CC0 روی شیت نیست؛ با ⓘ کنار
        // عنوان LUT در حباب توضیح دیده می‌شود (0.0.33)
        val lutDescLabel = label("", sc.captionSp, Palette.textDim)
        fun lutDescFa(): String = when {
            pendingLutSource == LutPresets.SOURCE_NONE -> "هیچ پالت رنگی اعمال نمی‌شود."
            pendingLutSource == LutPresets.SOURCE_CUSTOM ->
                if (prefs.lutName.isEmpty()) "یک فایل .cube از گوشی انتخاب کن."
                else "فایل واردشدهٔ خودت: ${prefs.lutName}"
            else -> LutPresets.presetOfSource(pendingLutSource)?.descFa ?: ""
        }
        val lutCredit = "پریست‌های Clipabay با مجوز CC0 (مالکیت عمومی) از clipabay.com/free-luts آمده‌اند؛ " +
            "بقیهٔ پریست‌ها ساختهٔ خود برنامه‌اند."
        val lutHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            setPadding(dp(10f), if (landscape) dp(6f) else dp(12f), dp(10f), if (landscape) dp(2f) else dp(4f))
        }
        lutHead.addView(ImageView(this).apply {
            setImageDrawable(icon(R.drawable.ic_palette, Palette.tealGlow))
            layoutParams = LinearLayout.LayoutParams(dp(sc.iconDp), dp(sc.iconDp)).apply { marginEnd = dp(10f) }
        })
        lutHead.addView(label("پالت رنگی LUT", sc.titleSp, Palette.text, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        lutHead.addView(InfoBubble.button(this) {
            // متن حباب فارسی خام است و در خود حباب ترجمه می‌شود؛ توضیح
            // پریست از برچسب پنهان خوانده نمی‌شود تا ترجمه دوبار نشود
            lutDescFa() + "\n" + lutCredit
        })
        lutSection.addView(lutHead)
        fun lutSources(): List<String> =
            listOf(LutPresets.SOURCE_NONE) +
                LutPresets.presets.map { it.source } +
                listOf(LutPresets.SOURCE_CUSTOM)
        fun lutLabels(): List<String> =
            listOf("بدون LUT") +
                LutPresets.presets.map { it.dropdownLabel } +
                listOf(
                    if (prefs.lutName.isEmpty()) "فایل سفارشی (.cube)…"
                    else "فایل سفارشی: ${prefs.lutName}"
                )
        fun updateLutDesc() {
            lutDescLabel.text = L10n.t(lutDescFa())
        }
        var suppressLutSpinner = true
        val lutSpinner = Spinner(this).apply {
            layoutDirection = L10n.dir
            background = ripple(this@PlayerActivity,
                glassBg(this@PlayerActivity, 14f), 14f)
            setPadding(dp(12f), if (landscape) dp(4f) else dp(8f), dp(12f), if (landscape) dp(4f) else dp(8f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = if (landscape) dp(4f) else dp(6f) }
        }
        fun bindLutSpinner() {
            val labels = lutLabels()
            lutSpinner.adapter = object : ArrayAdapter<String>(
                this@PlayerActivity, android.R.layout.simple_spinner_item, labels
            ) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                    lutSpinnerRow(labels[position], selected = true)
                override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
                    lutSpinnerRow(labels[position], selected = false)
            }
            suppressLutSpinner = true
            val idx = lutSources().indexOf(pendingLutSource).coerceAtLeast(0)
            lutSpinner.setSelection(idx, false)
            suppressLutSpinner = false
            updateLutDesc()
        }
        lutSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (suppressLutSpinner) return
                val source = lutSources()[position]
                if (source == pendingLutSource) return
                if (source == LutPresets.SOURCE_CUSTOM && lut == null) {
                    // فایل سفارشی هنوز وارد نشده: انتخاب‌گر فایل باز می‌شود و
                    // بعد از واردکردن، همین گزینه در پیش‌نمایش فعال می‌شود
                    pickLut()
                    bindLutSpinner()
                    return
                }
                pendingLutSource = source
                updateLutDesc()
                preview(); markDirty()
                AppLog.i("Settings",
                    "LUT در پیش‌نمایش: ${LutPresets.displayNameFa(source, prefs.lutName)}")
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        lutSection.addView(lutSpinner)
        bindLutSpinner()
        val intLbl = label("شدت LUT: ${(pendingLutIntensity * 100).toInt()}٪", sc.bodySp, Palette.text).apply {
            setPadding(dp(10f), if (landscape) dp(6f) else dp(8f), 0, 0)
        }
        lutSection.addView(intLbl)
        lutSection.addView(playerStyledSeekBar(100, (pendingLutIntensity * 100).toInt()) { p, stopped ->
            pendingLutIntensity = p / 100f; intLbl.text = L10n.t("شدت LUT: $p٪"); markDirty()
            if (stopped) preview()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(sc.sliderDp))
        })
        val pickBtn = pillButton("وارد کردن فایل LUT (.cube)", R.drawable.ic_folder,
            textSp = sc.buttonSp, iconDp = sc.buttonIconDp,
            minHeightDp = sc.buttonMinDp) { pickLut() }
        pickBtn.setPadding(dp(12f), if (landscape) dp(5f) else dp(8f),
            dp(12f), if (landscape) dp(5f) else dp(8f))
        pickBtn.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = if (landscape) dp(10f) else dp(12f) }
        lutSection.addView(pickBtn)
        // بعد از واردکردن فایل، پیش‌نمایش با LUT جدید به‌روز می‌شود
        onLutImported = {
            pendingLutSource = LutPresets.SOURCE_CUSTOM
            bindLutSpinner()
            preview(); markDirty()
        }

        // ---------- تب ۲: تیزی و حرکت ----------
        val sharpenSection = section()
        switchHead(sharpenSection, R.drawable.ic_tune, "تیزی و بزرگ‌نمایی (AMD)",
            pendingCasEnabled) { checked ->
            pendingCasEnabled = checked
            sharpenPickerRef?.let { InterpModeUi.setEnabled(it, checked) }
            preview(); markDirty()
            AppLog.i("Effects", "CAS در پیش‌نمایش: ${if (checked) "روشن" else "خاموش"} " +
                "قدرت=${(pendingCasStrength * 100).toInt()}٪")
        }
        // روش تیزی با کارت‌های توضیح‌دار، مثل حالت فریم‌سازی؛ افقی کنار هم
        val sharpenPicker = OptionCards.picker(this, SharpenUi.HEADER, SharpenUi.options(),
            pendingSharpenMode.coerceIn(0, 1), horizontal = landscape, compact = true) { idx ->
            pendingSharpenMode = idx
            if (pendingCasEnabled) preview()
            markDirty()
            AppLog.i("Effects", "روش تیزی در پیش‌نمایش: ${SharpenUi.nameFa(idx)}")
        }.apply { setPadding(dp(10f), if (landscape) dp(6f) else dp(8f), dp(10f), 0) }
        InterpModeUi.setEnabled(sharpenPicker, pendingCasEnabled)
        sharpenPickerRef = sharpenPicker
        sharpenSection.addView(sharpenPicker)
        val casLbl = label("قدرت شارپنینگ: ${(pendingCasStrength * 100).toInt()}٪",
            sc.bodySp, Palette.text).apply {
            setPadding(dp(10f), if (landscape) dp(6f) else dp(8f), 0, 0)
        }
        sharpenSection.addView(casLbl)
        sharpenSection.addView(playerStyledSeekBar(100, (pendingCasStrength * 100).toInt()) { p, _ ->
            pendingCasStrength = p / 100f
            casLbl.text = L10n.t("قدرت شارپنینگ: $p٪")
            if (pendingCasEnabled) preview()
            markDirty()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(sc.sliderDp))
        })

        val motionSection = section()
        switchHead(motionSection, R.drawable.ic_speed, "نرم‌سازی حرکت (Optical Flow)",
            pendingOpticalFlowEnabled,
            infoText = "آزمایشی: با برآورد حرکت فریم میانی واقعی می‌سازد. فقط تا 1080p و غیر HDR و باتری بیشتری مصرف می‌کند.") { checked ->
            pendingOpticalFlowEnabled = checked
            modePickerRef?.let { InterpModeUi.setEnabled(it, checked) }
            preview(); markDirty()
            AppLog.i("Effects", "نرم‌سازی حرکت در پیش‌نمایش: ${if (checked) "روشن" else "خاموش"}")
        }
        // حالت فریم‌سازی: دو کارت روشن (۶۰ فریم یا فریم دو برابر)؛
        // فوری اعمال و ذخیره می‌شود، مثل قبل
        val modePicker = InterpModeUi.picker(this, prefs.interpDoubleRate,
            horizontal = landscape, compact = true) { dbl ->
            prefs.interpDoubleRate = dbl
            interpolator?.doubleRate = dbl
            if (interpRouted) applyInterpDisplayMode(dbl, interpolator)
            AppLog.i("Interp", "حالت فریم‌سازی: ${if (dbl) "دو برابر" else "۶۰ فریم"}")
        }.apply { setPadding(dp(10f), if (landscape) dp(6f) else dp(8f), dp(10f), 0) }
        InterpModeUi.setEnabled(modePicker, pendingOpticalFlowEnabled)
        motionSection.addView(modePicker)
        modePickerRef = modePicker
        // هشدار کوتاه آزمایشی روی بخش می‌ماند؛ توضیح کامل در حباب ⓘ است
        motionSection.addView(label(
            "آزمایشی؛ فقط تا 1080p و غیر HDR",
            sc.captionSp, Palette.textDim
        ).apply {
            setPadding(dp(10f), dp(6f), dp(10f), 0); setLineSpacing(0f, 1.3f)
            if (landscape) { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        })

        // ---------- تب ۳: نسبت تصویر ----------
        // همان هفت حالت واقعی AspectMath؛ اسلایدر بزرگ‌نمایی و برش
        // لبهٔ سیاه جدا در کد نیست (برش و زوم خودش همان حالت است)
        val aspectSection = section()
        val aspectCards = mutableListOf<Triple<LinearLayout, ImageView, TextView>>()
        fun paintAspect() {
            aspectCards.forEachIndexed { i, (card, iconView, nameView) ->
                val on = i == pendingResizeMode
                card.background = if (on) ripple(this,
                    roundedBg(tabColors.activeBg, WinUi.CARD_RADIUS, this), WinUi.CARD_RADIUS)
                else ripple(this, glassBg(this, WinUi.CARD_RADIUS), WinUi.CARD_RADIUS)
                iconView.setImageDrawable(icon(R.drawable.ic_aspect,
                    if (on) tabColors.activeIcon else Palette.tealGlow))
                nameView.setTextColor(if (on) tabColors.activeText else Palette.text)
            }
        }
        val aspectCols = PictureTabs.aspectColumns(landscape)
        var aspectRow: LinearLayout? = null
        aspectNames.forEachIndexed { i, name ->
            if (i % aspectCols == 0) {
                aspectRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutDirection = L10n.dir
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                        topMargin = if (i == 0) dp(6f) else dp(10f)
                    }
                }
                aspectSection.addView(aspectRow)
            }
            val iconView = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(sc.aspectIconDp), dp(sc.aspectIconDp))
            }
            val nameView = label(name, sc.aspectNameSp, Palette.text, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(4f), 0, 0)
            }.singleLineAutoSize(sc.aspectNameSp)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutDirection = L10n.dir
                setPadding(dp(6f), if (landscape) dp(5f) else dp(8f),
                    dp(6f), if (landscape) dp(5f) else dp(8f))
                isClickable = true; isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    0, dp(sc.aspectCardDp), 1f
                ).apply { if (i % aspectCols > 0) marginStart = dp(10f) }
                addView(iconView)
                addView(nameView)
                Motion.pressable(this, 0.96f)
                setOnClickListener {
                    if (pendingResizeMode != i) {
                        pendingResizeMode = i
                        paintAspect(); preview(); markDirty()
                        AppLog.i("Aspect", "نسبت تصویر در پیش‌نمایش: ${aspectNames[i]}")
                    }
                }
            }
            aspectCards += Triple(card, iconView, nameView)
            aspectRow?.addView(card)
        }
        // ردیف آخر با کارت خالی هم‌عرض می‌شود تا کارت‌ها کش نیایند
        val remainder = aspectNames.size % aspectCols
        if (remainder != 0) repeat(aspectCols - remainder) {
            aspectRow?.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(1f), 1f)
                    .apply { marginStart = dp(10f) }
            })
        }
        paintAspect()
        aspectSection.addView(label(
            "نسبت تصویر هم پیش‌نمایش زنده دارد و با دکمهٔ «اعمال» ذخیره می‌شود.",
            sc.captionSp, Palette.textDim
        ).apply {
            setPadding(dp(10f), if (landscape) dp(8f) else dp(10f), dp(10f), 0)
            setLineSpacing(0f, 1.3f)
            if (landscape) { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        })

        // ---------- چیدن صفحه‌های تب ----------
        fun pageOf(first: LinearLayout, second: LinearLayout): LinearLayout {
            val page = LinearLayout(this).apply {
                orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                layoutDirection = L10n.dir
            }
            if (landscape) {
                page.addView(first, LinearLayout.LayoutParams(0, -2, 1f))
                page.addView(second, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    marginStart = dp(sc.columnGapDp)
                })
            } else {
                page.addView(first)
                page.addView(second)
            }
            return page
        }
        val pages = listOf(
            pageOf(colorSection, lutSection),
            pageOf(sharpenSection, motionSection),
            aspectSection
        )
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        pages.forEachIndexed { i, page ->
            page.visibility = if (i == currentTab) View.VISIBLE else View.GONE
            content.addView(page)
        }

        // ---------- نوار تب ----------
        val tabIcons = listOf(R.drawable.ic_palette, R.drawable.ic_tune, R.drawable.ic_aspect)
        val tabViews = mutableListOf<Triple<LinearLayout, ImageView, TextView>>()
        fun paintTabs() {
            tabViews.forEachIndexed { i, (tab, iconView, nameView) ->
                val on = i == currentTab
                tab.background = if (on) ripple(this,
                    roundedBg(tabColors.activeBg, 999f, this), 999f)
                else ripple(this, roundedBg(Color.TRANSPARENT, 999f, this), 999f)
                iconView.setImageDrawable(icon(tabIcons[i],
                    if (on) tabColors.activeIcon else tabColors.inactiveIcon))
                nameView.setTextColor(if (on) tabColors.activeText else tabColors.inactiveText)
            }
        }
        fun selectTab(tab: Int) {
            val target = PictureTabs.validTab(tab)
            if (target == currentTab) return
            val from = currentTab
            currentTab = target
            pages.forEachIndexed { i, page ->
                page.visibility = if (i == target) View.VISIBLE else View.GONE
            }
            // تعویض تب با سوییچ انیمیشن برنامه؛ خاموش یعنی آنی
            Motion.fadeSlideIn(pages[target],
                fromXDp = PictureTabs.slideFromXDp(from, target, rtl = !L10n.isEn),
                fromYDp = 0f, dur = 220)
            paintTabs()
            AppLog.i("Settings", "تب تنظیم تصویر: ${PictureTabs.TITLES[target]}")
        }
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = L10n.dir
            background = glassBg(this@PlayerActivity, 999f)
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            layoutParams = if (landscape) LinearLayout.LayoutParams(0, -2, 1f)
            else LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) }
        }
        PictureTabs.TITLES.forEachIndexed { i, title ->
            val iconView = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(sc.tabIconDp), dp(sc.tabIconDp)).apply {
                    marginEnd = dp(5f)
                }
            }
            val nameView = label(title, sc.tabSp, Palette.text, bold = true)
                .singleLineAutoSize(sc.tabSp)
            val tab = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutDirection = L10n.dir
                setPadding(dp(8f), if (landscape) dp(5f) else dp(7f),
                    dp(8f), if (landscape) dp(5f) else dp(7f))
                isClickable = true; isFocusable = true
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                addView(iconView)
                addView(nameView)
                Motion.pressable(this, 0.97f)
                setOnClickListener { selectTab(i) }
            }
            tabViews += Triple(tab, iconView, nameView)
            tabBar.addView(tab)
        }
        paintTabs()

        // ---------- دکمه‌های ثابت پایین ----------
        lateinit var dialog: Dialog
        val applyBtn = pillButton("اعمال تغییرات تصویر", R.drawable.ic_check,
            textSp = sc.buttonSp, iconDp = sc.buttonIconDp,
            minHeightDp = sc.buttonMinDp) {
            prefs.brightnessAdj = pendingBrightness
            prefs.contrastAdj = pendingContrast
            prefs.saturationAdj = pendingSaturation
            prefs.lutSource = pendingLutSource
            prefs.lutEnabled = pendingLutSource != LutPresets.SOURCE_NONE
            prefs.lutIntensity = pendingLutIntensity
            prefs.casEnabled = pendingCasEnabled
            prefs.casStrength = pendingCasStrength
            prefs.sharpenMode = pendingSharpenMode
            prefs.opticalFlowEnabled = pendingOpticalFlowEnabled
            prefs.resizeMode = pendingResizeMode
            committed = true
            preview()
            AppLog.i("Settings",
                "تنظیم تصویر اعمال شد: روشنایی=$pendingBrightness کنتراست=$pendingContrast " +
                    "اشباع=$pendingSaturation LUT=${LutPresets.displayNameFa(pendingLutSource, prefs.lutName)} " +
                    "شدت=$pendingLutIntensity CAS=${if (pendingCasEnabled) "روشن" else "خاموش"} " +
                    "قدرتCAS=${(pendingCasStrength * 100).toInt()}٪ روش‌تیزی=${SharpenUi.nameFa(pendingSharpenMode)} " +
                    "نرم‌سازی‌حرکت=${if (pendingOpticalFlowEnabled) "روشن" else "خاموش"} " +
                    "نسبت‌تصویر=${aspectNames.getOrElse(pendingResizeMode) { pendingResizeMode.toString() }}")
            statusLabel.text = L10n.t("اعمال و ذخیره شد ✓")
            statusLabel.setTextColor(Palette.tealGlow)
            toast("تنظیمات تصویر اعمال شد")
        }
        var reopeningForReset = false
        val resetBtn = pillButton("بازنشانی تنظیمات تصویر", R.drawable.ic_repeat, filled = false,
            textSp = sc.buttonSp, iconDp = sc.buttonIconDp,
            minHeightDp = sc.buttonMinDp) {
            reopeningForReset = true
            dialog.dismiss()
            AppLog.i("Settings", "بازنشانی تنظیم تصویر در پیش‌نمایش (با «اعمال» نهایی می‌شود)")
            toast("بازنشانی شد؛ برای نهایی‌شدن «اعمال» را بزن")
            pictureSheet(back, PendingPicture(0f, 0f, 0f, LutPresets.SOURCE_NONE,
                pendingLutIntensity, false, pendingCasStrength, false, pendingSharpenMode,
                resizeMode = 0), initialTab = currentTab)
        }
        listOf(applyBtn, resetBtn).forEach { btn ->
            btn.setPadding(dp(12f), if (landscape) dp(5f) else dp(8f),
                dp(12f), if (landscape) dp(5f) else dp(8f))
        }
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            setPadding(0, if (landscape) dp(8f) else dp(6f), 0, 0)
            if (landscape) {
                // افقی: وضعیت و دکمه‌ها یک ردیف تا ارتفاع ذخیره شود
                addView(LinearLayout(this@PlayerActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutDirection = L10n.dir
                    addView(statusLabel, LinearLayout.LayoutParams(0, -2, 1f).apply {
                        marginEnd = dp(14f)
                    })
                    addView(applyBtn, LinearLayout.LayoutParams(dp(176f), -2))
                    addView(resetBtn, LinearLayout.LayoutParams(dp(160f), -2).apply {
                        marginStart = dp(10f)
                    })
                })
            } else {
                addView(statusLabel)
                addView(LinearLayout(this@PlayerActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutDirection = L10n.dir
                    addView(applyBtn, LinearLayout.LayoutParams(0, -2, 1.35f))
                    addView(resetBtn, LinearLayout.LayoutParams(0, -2, 1f).apply {
                        marginStart = dp(10f)
                    })
                })
            }
        }
        dialog = playerBottomSheet("تنظیم تصویر و LUT", content, back,
            { onSheetOpened("تنظیم تصویر و LUT") }, null,
            headerExtra = tabBar, fixedFooter = footer,
            contentMaxFraction = PictureTabs.contentMaxFraction(landscape),
            compact = landscape, fitToScreen = landscape, staggerContent = false)
        dialog.setOnDismissListener {
            InfoBubble.dismiss()
            // این شنونده جای شنوندهٔ playerBottomSheet را می‌گیرد؛
            // ادامهٔ پخش بعد از بستن شیت اینجا هم صدا زده می‌شود (۱٫۹٫۲)
            if (!reopeningForReset) onSheetClosed("تنظیم تصویر و LUT")
            if (!reopeningForReset) {
                onLutImported = null
                if (!committed) {
                    // بستن بدون اعمال: برگشت به مقادیر ذخیره‌شده
                    syncEffectsFromPrefs()
                    refreshEffects("لغو پیش‌نمایش تنظیم تصویر")
                    if (pendingResizeMode != prefs.resizeMode)
                        applyResizeMode(prefs.resizeMode, "لغو پیش‌نمایش تنظیم تصویر")
                    AppLog.i("Settings", "پیش‌نمایش تنظیم تصویر بدون اعمال بسته شد؛ مقادیر ذخیره‌شده برگشت")
                }
            }
        }
    }

    private fun pickLut() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, 40)
    }

    /**
     * خواندن LUT ذخیره‌شده در پس‌زمینه (0.0.30). متن قدیمی داخل
     * SharedPreferences به فایل filesDir مهاجرت می‌کند و پاک می‌شود؛
     * LUT مرتضی گم نمی‌شود. تا آماده‌شدن، پخش بدون LUT ادامه دارد و
     * بعد افکت درجا اعمال می‌شود.
     */
    private fun loadSavedLut() {
        if (lut != null) return
        Thread {
            try {
                val dir = java.io.File(filesDir, "luts").apply { mkdirs() }
                val file = java.io.File(dir, "custom.cube")
                val legacy = prefs.lutText
                if (legacy.isNotEmpty()) {
                    if (legacy.length <= LutParser.MAX_TEXT_CHARS) {
                        file.writeText(legacy)
                        prefs.lutFilePath = "luts/custom.cube"
                    }
                    prefs.lutText = ""
                }
                val target = prefs.lutFilePath.takeIf { it.isNotBlank() }
                    ?.let { java.io.File(filesDir, it) } ?: file
                if (!target.exists() || target.length() > LutParser.MAX_FILE_BYTES) return@Thread
                val parsed = LutParser.parse(target.readText())
                handler.post {
                    if (destroying) return@post
                    lut = parsed
                    lastSyncedLutKey = null
                    syncEffectsFromPrefs()
                    refreshEffects("LUT ذخیره‌شده آماده شد")
                }
            } catch (e: Exception) {
                AppLog.w("LUT", "خواندن LUT ذخیره‌شده ناموفق بود: ${e.javaClass.simpleName}")
            }
        }.apply { isDaemon = true; name = "vivlume-lut-load" }.start()
    }

    /** همگام‌سازی مقادیر افکت‌های ثابت با تنظیمات ذخیره‌شده (بدون نصب دوبارهٔ افکت) */
    private fun syncEffectsFromPrefs() {
        colorMatrix.brightness = prefs.brightnessAdj
        colorMatrix.contrast = prefs.contrastAdj
        colorMatrix.saturation = prefs.saturationAdj
        mutableCas.active = prefs.casEnabled
        mutableCas.strength = prefs.casStrength
        sharpenMode = prefs.sharpenMode
        mutableOpticalFlow.active = prefs.opticalFlowEnabled
        syncLut()
        if (player != null) updateInterpolationRouting("همگام‌سازی تنظیمات")
    }

    /** منبع مؤثر LUT با مهاجرت از انتخاب نسخهٔ ۱٫۴ (فایل فعال ← سفارشی) */
    private fun effectiveLutSource(): String =
        LutPresets.effectiveSource(prefs.lutSource, prefs.lutEnabled,
            lut != null || prefs.lutFilePath.isNotBlank() || prefs.lutText.isNotEmpty())

    private fun syncLut() = syncLut(effectiveLutSource(), prefs.lutIntensity)

    private fun syncLut(source: String, intensity: Float) {
        // ۱٫۹٫۱: پیش‌نمایش با هر حرکت اسلایدر (حتی روشنایی/CAS) این را
        // صدا می‌زند؛ بدون کش، مکعب دوباره blend و بافت LUT روی نخ GL
        // دوباره آپلود می‌شد و می‌توانست پخش را گیر بیندازد. فقط وقتی
        // منبع/شدت/فایل واقعاً عوض شده باشد بافت عوض می‌شود.
        val key = "$source|${(intensity * 1000).toInt()}|${System.identityHashCode(lut)}"
        if (key == lastSyncedLutKey) return
        lastSyncedLutKey = key
        val currentLut = when {
            source == LutPresets.SOURCE_CUSTOM -> lut
            else -> LutPresets.presetOfSource(source)?.let { LutPresets.lutFor(it, this) }
        }
        if (currentLut != null) {
            mutableLut.setCube(LutParser.blendWithIdentity(currentLut, intensity))
        } else {
            mutableLut.setCube(null)
        }
    }

    /** سطر منوی کشویی LUT با فونت و رنگ تم برنامه */
    private fun lutSpinnerRow(text: String, selected: Boolean): TextView =
        label(text, if (selected) 13.5f else 13f,
            if (selected) Palette.mustardBright else Palette.text, bold = selected).apply {
            layoutDirection = L10n.dir
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            val dm = resources.displayMetrics
            val rowPad = if (selected && dm.widthPixels > dm.heightPixels) dp(6f) else dp(9f)
            setPadding(dp(10f), rowPad, dp(10f), rowPad)
            if (!selected) setBackgroundColor(Palette.card)
        }

    @Deprecated("legacy")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) {}
        when (requestCode) {
            30 -> attachExternalSubtitle(uri)
            40 -> importLut(uri)
        }
    }

    private fun attachExternalSubtitle(uri: Uri) {
        val p = player ?: return
        val name = displayName(uri).lowercase()
        val mime = when {
            name.endsWith(".vtt") -> MimeTypes.TEXT_VTT
            name.endsWith(".ass") || name.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            else -> MimeTypes.APPLICATION_SUBRIP
        }
        val pos = p.currentPosition
        val item = MediaItem.Builder()
            .setUri(videoUri)
            .setSubtitleConfigurations(listOf(
                MediaItem.SubtitleConfiguration.Builder(uri)
                    .setMimeType(mime).setLanguage("fa")
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()))
            .build()
        p.setMediaItem(item); p.prepare(); p.seekTo(pos); p.playWhenReady = intendedPlaying; if (intendedPlaying) p.play()
        toast("زیرنویس خارجی بارگذاری شد")
    }

    /** واردکردن LUT در پس‌زمینه با سقف حجم؛ ذخیره در filesDir، نه SharedPreferences */
    private fun importLut(uri: Uri) {
        val name = displayName(uri)
        Thread {
            try {
                val bytes = contentResolver.openInputStream(uri)?.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(64 * 1024)
                    var total = 0
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        require(total <= LutParser.MAX_FILE_BYTES) {
                            "فایل LUT بیش از حد بزرگ است (حداکثر ${LutParser.MAX_FILE_BYTES / 1024 / 1024} مگابایت)"
                        }
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                } ?: throw IllegalStateException("فایل خوانده نشد")
                val text = String(bytes, Charsets.UTF_8)
                val parsed = LutParser.parse(text)
                val dir = java.io.File(filesDir, "luts").apply { mkdirs() }
                java.io.File(dir, "custom.cube").writeBytes(bytes)
                handler.post {
                    if (destroying) return@post
                    lut = parsed
                    prefs.lutFilePath = "luts/custom.cube"
                    prefs.lutText = ""
                    prefs.lutName = name
                    lastSyncedLutKey = null
                    AppLog.i("LUT", "LUT وارد شد: اندازه=${parsed.size}")
                    val callback = onLutImported
                    if (callback != null) {
                        callback()
                        toast("LUT «$name» در پیش‌نمایش آمد؛ برای نهایی‌شدن «اعمال» را بزن")
                    } else {
                        prefs.lutSource = LutPresets.SOURCE_CUSTOM
                        prefs.lutEnabled = true
                        syncLut()
                        refreshEffects("وارد کردن LUT")
                        toast("LUT «$name» اعمال شد (اندازه ${parsed.size})")
                    }
                }
            } catch (e: Exception) {
                handler.post {
                    if (!destroying) showCopyableError(this, "خطا در وارد کردن LUT",
                        "پیام: ${e.message ?: "-"}\n\n" + AppLog.stackTrace(e))
                }
            }
        }.apply { isDaemon = true; this.name = "vivlume-lut-import" }.start()
    }

    private fun displayName(uri: Uri): String {
        var name = L10n.t("فایل")
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) name = it.getString(0) ?: name
            }
        } catch (e: Exception) {}
        return name
    }

    private fun applyImmersive() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersive()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // چرخش صفحه: نسبت تصویر با قاب جدید دوباره اعمال و در لاگ ثبت می‌شود
        playerView.post { applyResizeMode(prefs.resizeMode, "چرخش صفحه") }
        // حاشیهٔ امن نوارها بعد از چرخش دوباره اعمال شود (۱٫۹٫۲)
        if (::topScrim.isInitialized) topScrim.applyStatusBarTopMargin(dp(12f))
        if (::bottomScrim.isInitialized) bottomScrim.applyNavBarBottomMargin(dp(12f))
    }

    override fun onResume() {
        super.onResume()
        // بازگشت از تنظیمات: حالت پیشرفته ممکن است عوض شده باشد (0.0.25)
        if (::prefs.isInitialized) updateTechOverlay()
        // بازگشت از پس‌زمینه/انتخاب‌گر فایل (۱٫۹٫۲): onPause پخش را
        // متوقف می‌کرد ولی onResume ادامه نمی‌داد و ویدیو در مکث
        // می‌ماند. اگر قبل از رفتن قصد پخش بوده، حالا ادامه می‌یابد.
        val p = player
        if (resumeOnForeground && p != null &&
            PlaybackResume.shouldResume(intendedPlaying, p.playbackState, destroying)) {
            AppLog.i("Player", "ادامهٔ خودکار پخش در بازگشت به پیش‌زمینه: " +
                "موقعیت=${TimeFmt.format(p.currentPosition.coerceAtLeast(0))}")
            p.playWhenReady = true
            p.play()
        }
        resumeOnForeground = false
        // نسخهٔ ۱٫۸٫۱: اگر تم بیرون پلیر عوض شده، رنگ‌های تأکیدی درجا
        // تازه شوند؛ بازسازی کامل پلیر پخش را قطع می‌کند و لازم نیست
        // (منوها هنگام بازشدن از Palette جاری ساخته می‌شوند)
        if (::prefs.isInitialized &&
            AppTheme.needsRefresh(builtThemeSignature, AppTheme.signature(this, prefs))) {
            L10n.init(this, prefs)
            AppTheme.apply(this, prefs)
            builtThemeSignature = AppTheme.signature(this, prefs)
            if (::centerBufferRing.isInitialized) centerBufferRing.indeterminateTintList =
                android.content.res.ColorStateList.valueOf(Palette.mustardBright)
            if (::seekBar.isInitialized) {
                seekBar.progressTintList =
                    android.content.res.ColorStateList.valueOf(seekAccentColor())
                seekBar.thumb = winUiSliderThumb(this, seekAccentColor(), 16f)
            }
            if (::unlockBtn.isInitialized)
                unlockBtn.setImageDrawable(icon(R.drawable.ic_lock_open, Palette.mustardBright))
            AppLog.i("UI", "تم پلیر تازه شد: پالت=${prefs.paletteId} حالت=${prefs.themeMode}")
        }
    }

    override fun onPause() {
        super.onPause()
        val p = player
        if (p != null && videoUri != null) prefs.savePosition(videoUri.toString(), p.currentPosition, p.duration)
        resumeOnForeground = intendedPlaying && !destroying &&
            p != null && p.playbackState != Player.STATE_ENDED
        AppLog.i("Player", "onPause: intendedPlaying=$intendedPlaying " +
            "playWhenReady=${p?.playWhenReady} ادامه‌در‌بازگشت=$resumeOnForeground " +
            "موقعیت=${TimeFmt.format(p?.currentPosition?.coerceAtLeast(0) ?: 0)}")
        p?.pause()
    }

    override fun onDestroy() {
        destroying = true
        effectsWatchdogGeneration++
        handler.removeCallbacksAndMessages(null)
        try {
            player?.stop()
            player?.release()
        } catch (e: Exception) {
            AppLog.w("Player", "آزادسازی پلیر هنگام خروج خطا داد: ${e.message ?: e.javaClass.simpleName}")
        }
        player = null
        try {
            interpolator?.release()
        } catch (e: Exception) {
            AppLog.w("Interp", "آزادسازی فریم‌ساز خطا داد: ${e.message ?: e.javaClass.simpleName}")
        }
        interpolator = null
        interpRouted = false
        super.onDestroy()
    }
}

/** منطق خالص بالا رفتن زیرنویس با نوار کنترل (۱٫۱۶٫۳) */
object SubtitleLift {
    fun fraction(base: Float, barHeightPx: Int, viewHeightPx: Int,
                 controlsVisible: Boolean): Float {
        val b = base.coerceIn(0f, 0.45f)
        if (!controlsVisible || viewHeightPx <= 0 || barHeightPx <= 0) return b
        val lift = barHeightPx.toFloat() / viewHeightPx.toFloat()
        return maxOf(b, lift).coerceAtMost(0.6f)
    }
}

/** منطق خالص ادامهٔ پخش (۱٫۹٫۲)؛ جدا و قابل تست واحد */
/** منطق خالص نشانگر بافرینگ (0.0.34، قابل تست واحد) */
object BufferingIndicator {
    /** بافرینگ کوتاه‌تر از این (seek/شروع محلی) نشانگر نمی‌آورد */
    const val SHOW_AFTER_MS = 450L
    fun shouldShow(buffering: Boolean, intendedPlaying: Boolean, bufferingForMs: Long): Boolean =
        buffering && intendedPlaying && bufferingForMs >= SHOW_AFTER_MS
}

object PlaybackResume {
    // حالت‌های Media3: IDLE=1, BUFFERING=2, READY=3, ENDED=4
    fun shouldResume(intendedPlaying: Boolean, playbackState: Int, destroying: Boolean): Boolean =
        intendedPlaying && !destroying && playbackState != 1 && playbackState != 4
}
