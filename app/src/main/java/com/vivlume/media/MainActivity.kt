package com.vivlume.media

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import android.widget.HorizontalScrollView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executors

data class VideoItem(val uri: Uri, val title: String, val durationMs: Long, val sizeBytes: Long, val dateModified: Long = 0L, val folder: String = "")

/** وضعیت صفحهٔ اصلی که هنگام بازسازی به‌خاطر تغییر تم حفظ می‌شود (نسخهٔ ۱٫۸٫۱) */
private data class HomeRestoreState(
    val openFolder: String?,
    val searchQuery: String,
    val searchVisible: Boolean,
    val scrollPosition: Int,
    val scrollOffset: Int
)

class MainActivity : Activity() {
    companion object {
        /** وضعیت خانه برای بازسازی بعد از تغییر تم در تنظیمات (نسخهٔ ۱٫۸٫۱) */
        private var pendingHomeState: HomeRestoreState? = null
        // قفل خودکار گاوصندوق: شمار فعالیت‌های در پیش‌زمینه (۱٫۹٫۰)
        private var foregroundCount = 0
        private var foregroundCallbacksRegistered = false
    }

    private lateinit var prefs: Prefs
    /** امضای تمی که صفحهٔ اصلی با آن ساخته شده؛ در onResume با تنظیمات مقایسه می‌شود */
    private var builtThemeSignature: ThemeSignature? = null
    private lateinit var homeList: RecyclerView
    private lateinit var homeLayoutManager: GridLayoutManager
    private lateinit var homeAdapter: HomeAdapter
    private var restoreScroll: Pair<Int, Int>? = null
    private lateinit var root: LinearLayout
    private lateinit var searchField: EditText
    private var allVideos: List<VideoItem> = emptyList()
    /** null = هنوز در حال جست‌وجو؛ Pair عنوان/متن = حالت خالی یا بدون اجازه */
    private var emptyState: Pair<String, String>? = null
    private var videosLoaded = false
    // نسخهٔ ۱٫۶: زبانه‌های محلی/استریم و نمایش پوشه‌ای/لیستی
    private lateinit var streamScroll: ScrollView
    private lateinit var streamTabBarContainer: LinearLayout
    private var openFolder: String? = null
    // موزیک‌پلیر آزمایشی (۱٫۱۰٫۰): ناوبری قرصی + مینی‌پلیر شناور
    private var musicBottomBox: FrameLayout? = null
    private var outerFrame: FrameLayout? = null
    // بلور پشت مینی‌پلیر خانه با اسکرول تازه می‌شود (۱٫۱۵٫۲)
    private var miniFrame: FrameLayout? = null
    private var miniBackdrop: ImageView? = null
    private var lastMiniBackdropRefresh = 0L
    private var homeMiniSig = ""
    private var homeLastSongId = -1L
    private var homeLastQueueIndex = -1
    private var homeTrackDirHint = 0
    private fun refreshMiniBackdrop() {
        val now = System.currentTimeMillis()
        if (now - lastMiniBackdropRefresh < 140) return
        lastMiniBackdropRefresh = now
        val f = miniFrame; val b = miniBackdrop
        if (f != null && b != null) BackdropBlur.refresh(f, b)
    }
    private var musicOptInShown = false
    private val musicListener: () -> Unit = { refreshMusicBottom() }
    // دانلود استریم (۱٫۱۳٫۰): تازه‌سازی فهرست دانلودها با پیشرفت
    private val downloadListener: () -> Unit = { runOnUiThread { renderDownloads() } }
    private val io = Executors.newFixedThreadPool(3)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Motion.applyActivityAnimations(this)
        registerVaultAutoLock()
        AppLog.init(this)
        AppLog.i("App", "Vivlume باز شد (اندروید ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})")
        prefs = Prefs(this)
        L10n.init(this, prefs)
        // حالت تلویزیون (۱٫۱۷٫۰): روی Android TV/Mi Box صفحهٔ افقی ریموت‌محور
        // باز می‌شود؛ روی گوشی این مسیر هرگز اجرا نمی‌شود
        if (TvMode.isTv(this)) {
            AppLog.i("TV", "دستگاه تلویزیون تشخیص داده شد؛ رفتن به صفحهٔ تلویزیون")
            startActivity(Intent(this, TvActivity::class.java))
            finish()
            return
        }
        AppTheme.apply(this, prefs)
        builtThemeSignature = AppTheme.signature(this, prefs)
        // نوار وضعیت/ناوبری هماهنگ با پالت و حالت شب/روز
        window.statusBarColor = Palette.petrol
        window.navigationBarColor = Palette.petrolDeep
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (Palette.isDark) 0
            else (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
        buildUi()
        DownloadManager.addListener(downloadListener)
        // ارسال خودکار لاگ بعد از کرش، فقط اگر کاربر روشن و تنظیم کرده باشد (۱٫۱۳٫۰)
        LogUpload.maybeAutoUpload(this)
        restorePendingHomeState()
        // راه‌انداز تمام‌صفحهٔ اولین اجرا (۱٫۱۶٫۰): فقط نصب تازه؛
        // کاربران قبلی دوباره نمی‌بینند و اجازهٔ حافظه داخل خود
        // راه‌انداز خواسته می‌شود، پس قبل از آن اجازه‌ای نمی‌خواهیم
        if (!prefs.setupDone) {
            if (savedInstanceState == null) {
                startActivity(Intent(this, SetupActivity::class.java))
            }
        } else ensurePermissionAndLoad()
    }

    /**
     * قفل خودکار گاوصندوق (۱٫۹٫۰): وقتی آخرین صفحهٔ برنامه از
     * پیش‌زمینه بیرون رفت (دکمهٔ خانه، تعویض برنامه) نشست گاوصندوق
     * قفل می‌شود؛ جابه‌جایی بین صفحه‌های خود برنامه قفل نمی‌کند تا
     * انتقال ویدیو از نوار مدیریت بعد از بازکردن گاوصندوق ممکن باشد.
     */
    private fun registerVaultAutoLock() {
        if (foregroundCallbacksRegistered) return
        foregroundCallbacksRegistered = true
        application.registerActivityLifecycleCallbacks(
            object : android.app.Application.ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) { foregroundCount++ }
                override fun onActivityStopped(activity: Activity) {
                    foregroundCount--
                    if (foregroundCount <= 0) {
                        foregroundCount = 0
                        if (VaultSession.unlocked) {
                            VaultSession.lock()
                            AppLog.i("Vault", "گاوصندوق با رفتن برنامه به پس‌زمینه قفل شد")
                        }
                    }
                }
                override fun onActivityCreated(activity: Activity, state: Bundle?) {}
                override fun onActivityResumed(activity: Activity) {}
                override fun onActivityPaused(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {}
            })
    }

    override fun onBackPressed() {
        // مدیریت ویدیوها: بازگشت اول انتخاب/نوار شناور را می‌بندد
        if (selectionMode) { exitSelection(); return }
        if (manageBarView != null) { hideManageBar(); return }
        // در نمایش پوشه‌ای، بازگشت اول به فهرست پوشه‌ها برمی‌گردد
        if (openFolder != null && prefs.browseMode == LibraryBrowse.BROWSE_FOLDERS) {
            openFolder = null
            renderGrid()
        } else super.onBackPressed()
    }

    override fun onResume() {
        super.onResume()
        // نسخهٔ ۱٫۸٫۱: تغییر پالت/شب‌روز/زبان در تنظیمات، صفحهٔ تنظیمات را
        // بازسازی می‌کرد ولی صفحهٔ اصلی زیر آن با تم قبلی می‌ماند؛ حالا در
        // بازگشت، امضای تم مقایسه و در صورت تغییر صفحه درجا بازسازی می‌شود
        if (::prefs.isInitialized &&
            AppTheme.needsRefresh(builtThemeSignature, AppTheme.signature(this, prefs))) {
            val current = AppTheme.signature(this, prefs)
            AppLog.i("UI", "تم صفحهٔ اصلی تازه شد: پالت=${current.paletteId} " +
                "حالت=${current.themeMode} شب=${current.isDark} زبان=${current.language}")
            pendingHomeState = HomeRestoreState(
                openFolder = openFolder,
                searchQuery = if (::searchField.isInitialized) searchField.text.toString() else "",
                searchVisible = ::searchField.isInitialized &&
                    searchField.visibility == View.VISIBLE,
                scrollPosition = if (::homeLayoutManager.isInitialized)
                    homeLayoutManager.findFirstVisibleItemPosition() else 0,
                scrollOffset = if (::homeList.isInitialized)
                    homeList.getChildAt(0)?.top ?: 0 else 0
            )
            // امضا همین حالا به‌روز می‌شود تا onResume نمونهٔ جدید حلقه نسازد
            builtThemeSignature = current
            recreate()
            return
        }
        if (prefs.setupDone && !videosLoaded && emptyState == null) {
            ensurePermissionAndLoad()
        }
        if (::homeAdapter.isInitialized) renderGrid()
        // همگام‌سازی بخش دیده‌شده با تب ذخیره‌شده (۱٫۱۵٫۲): برگشت از
        // موسیقی با Local/Stream انتخاب‌شده باید همان بخش را نشان دهد
        applyTab(animate = false)
        renderStreamHistory()
        renderDownloads()
        // موزیک‌پلیر آزمایشی: پرسش فعال‌سازی در اولین ورود (نصب تازه
        // بعد از راه‌اندازی، کاربران قبلی در اولین ورود بعد از به‌روزرسانی)
        if (prefs.setupDone && !prefs.musicAsked && !musicOptInShown) {
            musicOptInShown = true
            musicOptInSheet()
        }
        if (prefs.musicEnabled) {
            MusicPlayer.connect(this) { refreshMusicBottom() }
            refreshMusicBottom()
        } else {
            musicBottomBox?.visibility = View.GONE
        }
        // حاشیهٔ امن نوارهای شناور در هر بازگشت دوباره اعمال شود (۱٫۹٫۲)
        manageBarView?.applyNavBarBottomMargin(dp(20f))
        selectionBarView?.applyStatusBarTopMargin(dp(80f))
    }

    /** برگرداندن وضعیت خانه (پوشهٔ باز، جست‌وجو، اسکرول) بعد از بازسازی تم */
    private fun restorePendingHomeState() {
        val state = pendingHomeState ?: return
        pendingHomeState = null
        openFolder = state.openFolder
        if (state.searchVisible) {
            toggleSearch()
            if (state.searchQuery.isNotEmpty()) {
                searchField.setText(state.searchQuery)
                searchField.setSelection(state.searchQuery.length)
            }
            searchField.clearFocus()
        }
        restoreScroll = state.scrollPosition to state.scrollOffset
        applyRestoreScroll()
    }

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            background = screenBg(this@MainActivity)
            setPadding(dp(16f), dp(16f), dp(16f), 0)
        }
        // قاب بیرونی برای مینی‌پلیر شناور روی محتوا (۱٫۱۵٫۳)
        val outer = FrameLayout(this).apply { layoutDirection = L10n.dir }
        outer.addView(root, FrameLayout.LayoutParams(-1, -1))
        outerFrame = outer
        setContentView(outer)
        root.addView(appBar())

        val content = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        root.addView(content)

        // زبانهٔ پخش محلی: RecyclerView (نسخهٔ ۱٫۸٫۹)؛ سربرگ‌ها و کارت‌ها
        // آیتم‌های آداپترند و فقط کارت‌های روی صفحه ساخته می‌شوند
        homeAdapter = HomeAdapter(HomeCallbacks(
            onTab = { tab -> selectHomeTab(tab) },
            onMusicTab = {
                startActivity(Intent(this, MusicActivity::class.java))
            },
            onBrowseMode = { mode ->
                prefs.browseMode = mode
                openFolder = null
                AppLog.i("UI", "نمایش ویدیوها: " +
                    if (mode == LibraryBrowse.BROWSE_ALL) "همهٔ ویدیوها" else "پوشه‌ها")
                renderGrid()
            },
            onLayoutToggle = {
                prefs.layoutMode = LibraryBrowse.nextLayoutMode(prefs.layoutMode)
                AppLog.i("UI", "چینش ویدیوها: " +
                    if (prefs.layoutMode == LibraryBrowse.LAYOUT_GRID) "دو ستونه" else "لیست")
                renderGrid()
            },
            onSort = { sortSheet() },
            onFolder = { folder ->
                openFolder = folder
                AppLog.i("UI", "پوشه باز شد")
                renderGrid()
            },
            onBackFolder = {
                openFolder = null
                renderGrid()
            },
            onPlay = { item -> onVideoClick(item) },
            onVideoMenu = { item ->
                if (!selectionMode) showManageBar(listOf(item))
            },
            onVideoLongPress = { item -> onVideoLongPress(item) },
            onRecent = { recent -> play(Uri.parse(recent.uri), recent.title) },
            onPickVideo = { pickVideo() }
        ))
        homeLayoutManager = GridLayoutManager(this, 2).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int = homeAdapter.spanSize(position)
            }
        }
        homeList = RecyclerView(this).apply {
            layoutManager = homeLayoutManager
            adapter = homeAdapter
            layoutDirection = L10n.dir
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, 0, 0, dp(36f))
            setHasFixedSize(false)
            addItemDecoration(HomeSpacingDecoration(this@MainActivity))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        homeList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) =
                refreshMiniBackdrop()
        })
        content.addView(homeList)

        // زبانهٔ استریم
        streamScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val streamContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            setPadding(0, 0, 0, dp(36f))
        }
        streamContent.addView(heroCardView())
        streamTabBarContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        streamContent.addView(streamTabBarContainer)
        streamContent.addView(streamSection())
        streamScroll.addView(streamContent)
        streamScroll.setOnScrollChangeListener { _, _, _, _, _ -> refreshMiniBackdrop() }
        content.addView(streamScroll)

        applyTab()
        renderGrid()
        if (prefs.musicEnabled) {
            MusicPlayer.addListener(musicListener)
            refreshMusicBottom()
        }
    }

    override fun onDestroy() {
        DownloadManager.removeListener(downloadListener)
        MusicPlayer.removeListener(musicListener)
        io.shutdownNow()
        super.onDestroy()
    }

    /** پرسش فعال‌سازی موزیک‌پلیر آزمایشی (۱٫۱۰٫۰) */
    private fun musicOptInSheet() {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(label(
            "یک موزیک‌پلیر آزمایشی به برنامه اضافه شده: کتابخانهٔ آهنگ‌ها، آلبوم و هنرمند، پلی‌لیست و علاقه‌مندی، پخش در پس‌زمینه و متن ترانه. اگر خوشت نیامد، از تنظیمات بخش «موسیقی» کامل خاموشش کن تا همهٔ نشانه‌هایش پاک شود.",
            14.5f, Palette.textDim).apply { setPadding(dp(4f), 0, dp(4f), dp(16f)) })
        lateinit var dialog: android.app.Dialog
        val enableBtn = pillButton("فعال‌کردن موسیقی", R.drawable.ic_music) {
            prefs.musicAsked = true
            prefs.musicEnabled = true
            AppLog.i("Music", "موزیک‌پلیر آزمایشی فعال شد")
            dialog.dismiss()
            MusicPlayer.addListener(musicListener)
            MusicPlayer.connect(this) { refreshMusicBottom() }
            refreshMusicBottom()
            applyTab(); renderGrid()
            startActivity(Intent(this, MusicActivity::class.java))
        }
        enableBtn.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) }
        content.addView(enableBtn)
        val laterBtn = pillButton("فعلاً نه", null, filled = false) {
            prefs.musicAsked = true
            dialog.dismiss()
        }
        laterBtn.layoutParams = LinearLayout.LayoutParams(-1, -2)
        content.addView(laterBtn)
        dialog = appSheet("موزیک‌پلیر آزمایشی", content)
        dialog.setOnDismissListener { prefs.musicAsked = true }
    }

    /** مینی‌پلیر شناور (فقط وقتی موسیقی فعال و آهنگی در صف است) */
    private fun refreshMusicBottom() {
        if (!::prefs.isInitialized || !prefs.musicEnabled) {
            musicBottomBox?.visibility = View.GONE
            return
        }
        // ۱٫۱۵٫۳: مینی‌پلیر شناور روی محتواست و نوار پس‌زمینهٔ جامد
        // ندارد تا با نوار ناوبری سیستم یکی نشود؛ فقط گرادیان تیرهٔ
        // محوی پشت کپسول است و محتوا از زیرش اسکرول می‌شود. کپسول
        // چند میلی‌متر بالاتر از ناوبری سیستم می‌ماند.
        val outer = outerFrame ?: return
        var box = musicBottomBox
        if (box == null || box.parent !== outer) {
            (box?.parent as? ViewGroup)?.removeView(box)
            box = FrameLayout(this).apply {
                layoutDirection = L10n.dir
                background = null
                layoutParams = FrameLayout.LayoutParams(-1, -2).apply {
                    gravity = Gravity.BOTTOM
                }
            }
            outer.addView(box)
            musicBottomBox = box
        }
        box.visibility = if (manageBarView != null) View.GONE else View.VISIBLE
        val song = MusicPlayer.currentSong()
        val playingNow = MusicPlayer.player?.isPlaying == true
        val sig = "${song?.id}|$playingNow|${manageBarView != null}|${UiStyles.current}|${Palette.teal}|${L10n.isEn}"
        // بازسازی در هر رویداد پخش انیمیشن تعویض آهنگ را می‌کشت (۱٫۱۶٫۱)
        if (sig == homeMiniSig && box.childCount > 0) return
        val trackChanged = song != null && homeLastSongId != -1L &&
            song.id != homeLastSongId
        val indexNow = MusicPlayer.player?.currentMediaItemIndex ?: -1
        val trackDir = if (trackChanged) TrackChange.direction(
            homeTrackDirHint, indexNow, homeLastQueueIndex, auto = false,
            queueSize = MusicPlayer.player?.mediaItemCount ?: 0) else 0
        homeTrackDirHint = 0
        if (song != null) { homeLastSongId = song.id; homeLastQueueIndex = indexNow }
        homeMiniSig = sig
        box.removeAllViews()
        if (song != null) {
            val mini = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutDirection = L10n.dir
                // ته‌رنگ شیشه‌ای روی بلور پس‌زمینه (۱٫۱۵٫۲)
                background = capsuleGlassBg(this@MainActivity, 36f)
                setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
                layoutParams = FrameLayout.LayoutParams(-1, -2)
                isClickable = true
                setOnClickListener {
                    startActivity(Intent(this@MainActivity, MusicActivity::class.java))
                }
            }
            val cover = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f))
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = roundedBgExact(Palette.teal,
                    MiniPlayerLayout.coverRadiusDp(44f), this@MainActivity)
                roundedClip(MiniPlayerLayout.coverRadiusDp(44f))
                setImageDrawable(icon(R.drawable.ic_music, Palette.mustardBright))
                setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            }
            io.execute {
                val bmp = CoverCache.get(this, song, dp(44f))
                if (bmp != null) runOnUiThread {
                    cover.setPadding(0, 0, 0, 0)
                    cover.setImageBitmap(bmp)
                }
            }
            val miniRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = L10n.dir
            }
            mini.addView(miniRow)
            miniRow.addView(cover)
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutDirection = L10n.dir
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                    marginStart = dp(MiniPlayerLayout.TEXT_GAP_DP)
                    marginEnd = dp(8f)
                }
            }
            val miniBg = MiniPlayerLayout.effectiveBg(Palette.teal, UiStyles.current)
            texts.addView(label(song.title, 14f,
                Contrast.ensure(Color.WHITE, miniBg), bold = true,
                translate = false).singleLineAutoSize())
            texts.addView(label(song.artist, 12f,
                Contrast.ensure(Color.parseColor("#C7D8DE"), miniBg),
                translate = false).singleLineAutoSize())
            miniRow.addView(texts)
            val playing = MusicPlayer.player?.isPlaying == true
            miniRow.addView(iconButton(
                if (playing) R.drawable.ic_pause else R.drawable.ic_play, 44f, 24f,
                Palette.mustardBright,
                bg = ripple(this, roundedBg(Color.TRANSPARENT, 999f, this), 999f)) {
                MusicPlayer.togglePlayPause()
            }.apply { layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f)) })
            miniRow.addView(iconButton(R.drawable.ic_next, 44f, 24f, Color.WHITE,
                bg = ripple(this, roundedBg(Color.TRANSPARENT, 999f, this), 999f)) {
                homeTrackDirHint = 1
                MusicPlayer.player?.seekToNextMediaItem()
            }.apply { layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f)) })
            // ۱٫۱۶٫۰: مینی‌پلیر خانه نوار پیشرفت ندارد (درخواست مرتضی)
            val backdrop = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(-1, -1)
            }
            val frame = FrameLayout(this).apply {
                layoutDirection = L10n.dir
                elevation = dp(12f).toFloat()
                layoutParams = FrameLayout.LayoutParams(-1, -2).apply {
                    gravity = Gravity.BOTTOM
                    marginStart = dp(16f); marginEnd = dp(16f)
                    topMargin = dp(MiniPlayerLayout.SCRIM_TOP_DP)
                    bottomMargin = dp(MiniPlayerLayout.BOTTOM_GAP_DP)
                }
                foreground = rippleExact(this@MainActivity,
                    roundedBgExact(Color.TRANSPARENT, 36f, this@MainActivity), 36f)
            }
            frame.addView(backdrop)
            frame.addView(mini)
            miniFrame = frame; miniBackdrop = backdrop
            BackdropBlur.attach(frame, backdrop, 36f)
            // گرادیان تیرهٔ محو پشت کپسول؛ پس‌زمینهٔ جامد/نوار نیست
            val scrim = View(this).apply {
                background = miniPlayerScrimBg()
                layoutParams = FrameLayout.LayoutParams(-1, -1)
                isClickable = false
                isFocusable = false
            }
            box.addView(scrim)
            box.addView(frame)
            if (trackChanged) Motion.fadeSlideIn(frame,
                fromXDp = TrackChange.fromXDp(trackDir, L10n.isEn),
                fromYDp = 0f, dur = 340)
        }
        // ۱٫۱۰٫۱: ناوبری قرصی پایین حذف شد (ناوبری یگانه بالای صفحه است)؛
        // پایین فقط مینی‌پلیر شناور می‌ماند و اگر آهنگی نیست چیزی نیست
        if (song == null) box.visibility = View.GONE
        val pad = if (song != null && box.visibility == View.VISIBLE)
            MiniPlayerLayout.LIST_BOTTOM_PAD_DP else 24f
        if (::homeList.isInitialized) {
            homeList.setPadding(0, 0, 0, dp(pad))
        }
        if (::streamScroll.isInitialized) {
            streamScroll.setPadding(0, 0, 0, dp(pad))
        }
    }

    /**
     * انتخاب بخش خانه (۱٫۱۵٫۲): درخواست همیشه اعمال می‌شود، حتی اگر تب
     * ذخیره‌شده همان باشد ولی بخش دیگری روی صفحه دیده شود (علت باگ
     * «از استریم به پخش محلی نمی‌رود» بعد از برگشت از موسیقی).
     */
    private fun selectHomeTab(tab: Int) {
        val target = LibraryBrowse.resolveHomeTab(tab)
        if (prefs.homeTab != target) {
            prefs.homeTab = target
            AppLog.i("UI", "زبانهٔ صفحهٔ اصلی: " +
                if (target == LibraryBrowse.TAB_LOCAL) "پخش محلی" else "استریم")
        }
        applyTab()
    }

    private fun applyTab(animate: Boolean = true) {
        if (!::homeList.isInitialized || !::streamScroll.isInitialized) return
        val local = prefs.homeTab == LibraryBrowse.TAB_LOCAL
        homeList.visibility = if (local) View.VISIBLE else View.GONE
        streamScroll.visibility = if (local) View.GONE else View.VISIBLE
        if (animate) Motion.fadeSlideIn(if (local) homeList else streamScroll,
            fromXDp = if (local) -18f else 18f, fromYDp = 0f, dur = 220)
        streamTabBarContainer.removeAllViews()
        streamTabBarContainer.addView(tabBarView(prefs.homeTab,
            { tab -> selectHomeTab(tab) }, prefs.musicEnabled) {
            startActivity(Intent(this, MusicActivity::class.java))
        })
        renderGrid()
    }

    /** برگرداندن اسکرول خانه بعد از بازسازی تم (موقعیت آیتم + آفست) */
    private fun applyRestoreScroll() {
        val (position, offset) = restoreScroll ?: return
        if (!::homeList.isInitialized) return
        homeList.post {
            if (position in 0 until homeAdapter.itemCount) {
                homeLayoutManager.scrollToPositionWithOffset(position, offset)
            }
        }
    }

    private fun appBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            setPadding(0, dp(4f), 0, dp(18f))
        }
        // لوگوی جدید Vivlume به زبان طراحی WinUI 3 / Fluent
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.ic_logo)
            layoutParams = LinearLayout.LayoutParams(dp(50f), dp(50f))
            contentDescription = "Vivlume"
        }
        bar.addView(logo)
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(dp(12f), 0, dp(8f), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        // ۱٫۱۵٫۱: عنوان و زیرعنوان تک‌خطی تا در فونت بزرگ هدر نامرتب نشود
        titles.addView(label("Vivlume", 21f, Palette.text, bold = true).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }.singleLineAutoSize(21f))
        titles.addView(label("سینمای شخصی تو", 12.5f, Palette.textDim)
            .singleLineAutoSize(12f))
        bar.addView(titles)
        bar.addView(iconButton(R.drawable.ic_lock, 44f, 23f) {
            startActivity(Intent(this, VaultActivity::class.java))
        }.apply {
            contentDescription = L10n.t("گاوصندوق ویدیوهای مخفی")
            layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { marginEnd = dp(8f) }
        })
        bar.addView(iconButton(R.drawable.ic_search, 44f, 23f) { toggleSearch() })
        // دکمهٔ AI صفحهٔ اصلی (۱٫۱۴٫۲) کنار تنظیمات: چت دستیار
        bar.addView(iconButton(R.drawable.ic_ai, 44f, 25f, Palette.mustardBright) {
            startActivity(Intent(this, AiChatActivity::class.java))
        }.apply {
            contentDescription = L10n.t("دستیار هوش مصنوعی")
            layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { marginStart = dp(8f) }
        })
        bar.addView(iconButton(R.drawable.ic_settings, 44f, 23f) {
            startActivity(Intent(this, SettingsActivity::class.java))
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { marginStart = dp(8f) }
        })
        return bar
    }

    private fun toggleSearch() {
        val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
            as android.view.inputmethod.InputMethodManager
        if (::searchField.isInitialized && searchField.visibility == View.VISIBLE) {
            imm.hideSoftInputFromWindow(searchField.windowToken, 0)
            searchField.clearFocus()
            Motion.expandCollapse(searchField, open = false,
                onClosed = { searchField.setText("") })
            return
        }
        if (!::searchField.isInitialized) {
            searchField = EditText(this).apply {
                hint = L10n.t("جست‌وجو در ویدیوها…")
                setHintTextColor(Palette.textFaint)
                setTextColor(Palette.text)
                textSize = TypeScale.BODY
                typeface = Fonts.regular(this@MainActivity)
                layoutDirection = L10n.dir
                background = glassBg(this@MainActivity, 16f)
                setPadding(dp(18f), dp(13f), dp(18f), dp(13f))
                setCompoundDrawablesWithIntrinsicBounds(null, null,
                    icon(R.drawable.ic_search, Palette.mustardBright), null)
                compoundDrawablePadding = dp(10f)
                addTextChangedListener(object : TextWatcher {
                    override fun afterTextChanged(s: Editable?) { renderGrid() }
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                })
            }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.bottomMargin = dp(16f)
            root.addView(searchField, 1, lp)
        }
        Motion.expandCollapse(searchField, open = true, onOpened = {
            searchField.requestFocus()
            imm.showSoftInput(searchField,
                android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        })
        AppLog.i("Motion", "نوار جستجوی خانه جابه‌جا شد")
    }

    private fun ensurePermissionAndLoad() {
        val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO
                   else Manifest.permission.READ_EXTERNAL_STORAGE
        if (checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) loadDeviceVideos()
        else requestPermissions(arrayOf(perm), 10)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 10 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) loadDeviceVideos()
        else {
            videosLoaded = true
            emptyState = "دسترسی به ویدیوها داده نشد" to
                "بدون اجازه، فهرست ویدیوهای گوشی نشون داده نمی‌شه؛ با دکمهٔ زیر فایلت رو باز کن."
            renderGrid()
        }
    }

    private fun loadDeviceVideos() {
        io.execute {
            val items = mutableListOf<VideoItem>()
            val projection = arrayOf(
                MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.DATE_MODIFIED,
                MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            try {
                contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI, projection, null, null,
                    MediaStore.Video.Media.DATE_MODIFIED + " DESC")?.use { c ->
                    val idI = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val nameI = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val durI = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val sizeI = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                    val dateI = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)
                    val bucketI = c.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                    while (c.moveToNext() && items.size < 1000) {
                        val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(idI))
                        val folder = if (bucketI >= 0) c.getString(bucketI) ?: "" else ""
                        items.add(VideoItem(uri, c.getString(nameI) ?: "ویدیو", c.getLong(durI), c.getLong(sizeI), c.getLong(dateI), folder))
                    }
                }
            } catch (e: Exception) { /* empty state */ }
            runOnUiThread {
                allVideos = items
                videosLoaded = true
                emptyState = if (items.isEmpty())
                    "هنوز ویدیویی پیدا نشد" to
                        "روی گوشی ویدیویی پیدا نکردیم؛ با دکمهٔ زیر از هر پوشه‌ای فایل باز کن."
                else null
                renderGrid()
                // اسکرول خانه بعد از بازسازی تم، وقتی فهرست لود شد برگردد
                applyRestoreScroll()
                restoreScroll = null
            }
        }
    }

    /** سربرگ‌های ثابت صفحهٔ اصلی در آداپتر RecyclerView */
    private fun headerItems(status: String, openFolderName: String?): List<HomeItem> {
        val items = mutableListOf<HomeItem>(HomeItem.Hero, HomeItem.Tabs(prefs.homeTab, prefs.musicEnabled))
        val recents = prefs.recents()
        if (recents.isNotEmpty()) {
            items.add(HomeItem.Recents(recents, recents.map { prefs.position(it.uri) }))
        }
        items.add(HomeItem.LibraryHeader(
            status = status,
            browseMode = prefs.browseMode,
            layoutMode = prefs.layoutMode,
            openFolderName = openFolderName,
            openFolderCount = 0
        ))
        return items
    }

    private fun renderGrid() {
        if (!::homeAdapter.isInitialized) return
        val query = if (::searchField.isInitialized) searchField.text.toString().trim() else ""
        val filtered = if (query.isEmpty()) allVideos
                    else allVideos.filter { it.title.contains(query, ignoreCase = true) }
        val items = VideoSort.sort(filtered, prefs.sortMode, { it.title }, { it.sizeBytes }, { it.dateModified })

        if (!videosLoaded) {
            homeAdapter.submitList(headerItems(L10n.t("در حال جست‌وجوی ویدیوها…"), null))
            return
        }
        emptyState?.let { (title, body) ->
            homeAdapter.submitList(
                headerItems("", null) + HomeItem.EmptyState(title, body))
            return
        }
        val status = L10n.t((if (query.isEmpty()) "${allVideos.size} ویدیو روی گوشی"
                           else "${items.size} نتیجه برای «$query»") +
            " • سورت: ${L10n.t(VideoSort.namesFa.getOrElse(prefs.sortMode) { "" })}")
        if (items.isEmpty()) {
            homeAdapter.submitList(headerItems(status, null) +
                HomeItem.EmptyState("نتیجه‌ای نیست", "برای «$query» ویدیویی پیدا نشد."))
            return
        }
        // نمایش پوشه‌ای (نسخهٔ ۱٫۶): اول فهرست پوشه‌ها، با لمس هر پوشه
        // ویدیوهای همان پوشه با همان سورت و چینش انتخابی نشان داده می‌شوند
        if (prefs.browseMode == LibraryBrowse.BROWSE_FOLDERS && query.isEmpty()) {
            val groups = LibraryBrowse.groupByFolder(items) { it.folder }
            val current = openFolder
            if (current == null) {
                homeAdapter.submitList(headerItems(status, null) + groups.map { group ->
                    HomeItem.FolderRow(group.folder, group.items.size,
                        group.items.sumOf { it.sizeBytes })
                })
                return
            }
            val group = groups.firstOrNull { it.folder == current }
            if (group == null) {
                openFolder = null
                homeAdapter.submitList(headerItems(status, null) + groups.map { g ->
                    HomeItem.FolderRow(g.folder, g.items.size, g.items.sumOf { it.sizeBytes })
                })
                return
            }
            homeAdapter.submitList(headerItems(status, group.folder) +
                group.items.map { HomeItem.VideoRow(it, prefs.layoutMode,
                    it.uri.toString() in selectedUris, selectionMode) })
            return
        }
        homeAdapter.submitList(headerItems(status, null) +
            items.map { HomeItem.VideoRow(it, prefs.layoutMode,
                it.uri.toString() in selectedUris, selectionMode) })
    }

    // ---------- استریم از طریق URL (نسخهٔ ۱٫۴) ----------
    private lateinit var streamHistoryContainer: LinearLayout
    private lateinit var downloadsContainer: LinearLayout
    private lateinit var streamUrlField: EditText

    private fun streamSection(): LinearLayout {
        val section = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        section.addView(sectionHeaderView(R.drawable.ic_stream, "استریم از طریق URL"))
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassBg(this@MainActivity, 22f)
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
        }
        card.addView(label(
            "لینک مستقیم ویدیو یا جریان زنده را وارد کن؛ MP4/WebM و HLS ‏(.m3u8) و DASH ‏(.mpd) پشتیبانی می‌شوند.",
            13f, Palette.textDim
        ).apply { setLineSpacing(0f, 1.35f) })
        streamUrlField = EditText(this).apply {
            hint = "https://example.com/movie.m3u8"
            setHintTextColor(Palette.textFaint)
            setTextColor(Palette.text)
            textSize = 14f
            typeface = Fonts.regular(this@MainActivity)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
            background = glassBg(this@MainActivity, 14f)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12f) }
        }
        card.addView(streamUrlField)
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = L10n.dir
            setPadding(0, dp(12f), 0, 0)
        }
        // ۱٫۱۵٫۲ (درخواست مرتضی): ردیف بالا پخش + الصاق هم‌عرض،
        // دانلود تمام‌عرض زیرشان (جای قبلی الصاق)
        buttons.addView(pillButton("پخش استریم", R.drawable.ic_play) {
            playStream(streamUrlField.text.toString())
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val pasteBtn = pillButton("الصاق از کلیپ‌بورد", R.drawable.ic_clipboard, filled = false) {
            val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            val clip = clipboard.primaryClip
            val text = if (clip != null && clip.itemCount > 0) {
                clip.getItemAt(0).coerceToText(this)?.toString()?.trim() ?: ""
            } else ""
            if (text.isEmpty()) {
                android.widget.Toast.makeText(this, L10n.t("کلیپ‌بورد خالی است"), android.widget.Toast.LENGTH_SHORT).show()
            } else {
                streamUrlField.setText(text)
                streamUrlField.setSelection(text.length)
            }
        }
        pasteBtn.layoutParams = LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ).apply { marginStart = dp(10f) }
        buttons.addView(pasteBtn)
        val downloadBtn = pillButton("دانلود", R.drawable.ic_download, filled = false) {
            downloadStream(streamUrlField.text.toString())
        }
        downloadBtn.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10f) }
        card.addView(buttons)
        card.addView(downloadBtn)
        downloadsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(downloadsContainer)
        streamHistoryContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(streamHistoryContainer)
        section.addView(card)
        renderStreamHistory()
        return section
    }

    private fun renderStreamHistory() {
        if (!::streamHistoryContainer.isInitialized) return
        streamHistoryContainer.removeAllViews()
        val history = prefs.streamHistory()
        if (history.isEmpty()) return
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            setPadding(0, dp(16f), 0, dp(4f))
        }
        header.addView(label("آدرس‌های اخیر", 14.5f, Palette.mustardBright, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        header.addView(label("پاک‌کردن همه", 12.5f, Palette.textDim).apply {
            isClickable = true
            setPadding(dp(8f), dp(4f), dp(8f), dp(4f))
            setOnClickListener {
                prefs.clearStreamHistory()
                AppLog.i("Stream", "تاریخچهٔ استریم پاک شد")
                renderStreamHistory()
            }
        })
        streamHistoryContainer.addView(header)
        for (item in history) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = L10n.dir
                background = ripple(this@MainActivity, roundedBg(Color.TRANSPARENT, 14f, this@MainActivity), 14f)
                setPadding(dp(8f), dp(9f), dp(8f), dp(9f))
                isClickable = true; isFocusable = true
                setOnClickListener { playStream(item.uri) }
            }
            row.addView(ImageView(this).apply {
                setImageDrawable(icon(R.drawable.ic_stream, Palette.tealGlow))
                layoutParams = LinearLayout.LayoutParams(dp(24f), dp(24f)).apply { marginEnd = dp(12f) }
            })
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            texts.addView(label(item.title, 14f, Palette.text, bold = true, translate = false).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            texts.addView(label(
                "${L10n.t(StreamUrl.kindNameFa(StreamUrl.kindOf(item.uri)))} • ${item.uri}",
                11.5f, Palette.textFaint
            ).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            })
            row.addView(texts)
            row.addView(iconButton(R.drawable.ic_close, 38f, 19f) {
                prefs.removeStreamHistory(item.uri)
                renderStreamHistory()
            }.apply { layoutParams = LinearLayout.LayoutParams(dp(38f), dp(38f)) })
            streamHistoryContainer.addView(row)
        }
    }


    // ---------- دانلود فایل استریم چندرشته‌ای (۱٫۱۳٫۰) ----------

    private fun downloadStream(rawUrl: String) {
        when (val result = StreamUrl.validate(rawUrl)) {
            is StreamUrl.Result.Error -> {
                AppLog.w("Download", "آدرس دانلود نامعتبر: ${result.messageFa}")
                showCopyableError(this, "آدرس استریم درست نیست",
                    result.messageFa + "\n\nآدرس واردشده:\n" + rawUrl.trim())
            }
            is StreamUrl.Result.Ok -> {
                if (result.kind != StreamUrl.Kind.PROGRESSIVE) {
                    showCopyableError(this, "دانلود ممکن نیست",
                        "دانلود جریان‌های HLS و DASH ممکن نیست؛ فقط لینک مستقیم فایل (MP4/WebM/MKV و صوتی) دانلود می‌شود.")
                    return
                }
                android.widget.Toast.makeText(this,
                    L10n.t("در حال بررسی لینک…"), android.widget.Toast.LENGTH_SHORT).show()
                io.execute {
                    try {
                        val probe = DownloadManager.probe(this, result.url)
                        runOnUiThread { confirmDownload(result.url, probe) }
                    } catch (e: Exception) {
                        AppLog.e("Download", "بررسی لینک دانلود ناموفق: ${e.message}", e)
                        runOnUiThread {
                            val msg = if (e.message == "HLS/DASH")
                                "دانلود جریان‌های HLS و DASH ممکن نیست؛ فقط لینک مستقیم فایل (MP4/WebM/MKV و صوتی) دانلود می‌شود."
                            else e.message ?: "بررسی لینک ناموفق بود"
                            showCopyableError(this, "دانلود ممکن نیست", msg)
                        }
                    }
                }
            }
        }
    }

    private fun confirmDownload(url: String, probe: ProbeResult) {
        val nameField = EditText(this).apply {
            setText(probe.fileName); setSelection(probe.fileName.length)
            setTextColor(Palette.text); setHintTextColor(Palette.textFaint)
            textSize = 14f; typeface = Fonts.regular(this@MainActivity)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            background = glassBg(this@MainActivity, 14f)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        }
        val connections = DownloadMath.chooseConnections(
            probe.totalBytes, prefs.downloadConnections, probe.rangeSupported)
        val folder = prefs.downloadFolderName.ifBlank { "Downloads/Vivlume" }
        val free = DownloadManager.freeBytes(this)
        val lowStorage = probe.totalBytes > 0 && free in 0 until (probe.totalBytes * 11 / 10)
        val info = StringBuilder()
        info.append(L10n.t("حجم فایل")).append(": ")
            .append(if (probe.totalBytes > 0) DownloadMath.formatBytes(probe.totalBytes)
                    else L10n.t("نامعلوم")).append("\n")
        info.append(L10n.t("اتصال هم‌زمان")).append(": ").append(connections).append("\n")
        info.append(L10n.t("پوشهٔ دانلود")).append(": ").append(folder)
        if (lowStorage) info.append("\n\n").append(
            L10n.t("حافظهٔ آزاد گوشی از حجم فایل کمتر است؛ ممکن است دانلود کامل نشود."))
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            setPadding(dp(20f), dp(8f), dp(20f), 0)
            addView(label("نام فایل", 13f, Palette.textDim, bold = true))
            addView(nameField.apply {
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8f) }
            })
            addView(label(info.toString(), 13f, Palette.textDim, translate = false).apply {
                setPadding(0, dp(14f), 0, 0); setLineSpacing(0f, 1.4f)
            })
        }
        Motion.showAlert(android.app.AlertDialog.Builder(this)
            .setTitle(L10n.t("دانلود فایل"))
            .setView(content)
            .setPositiveButton(L10n.t("شروع دانلود")) { _, _ ->
                if (Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 4711)
                }
                prefs.addStreamHistory(url, probe.fileName)
                renderStreamHistory()
                DownloadManager.enqueue(this, url, nameField.text.toString(), probe)
                renderDownloads()
                android.widget.Toast.makeText(this,
                    L10n.t("دانلود شروع شد"), android.widget.Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(L10n.t("انصراف"), null)
            )
    }

    private fun renderDownloads() {
        if (!::downloadsContainer.isInitialized) return
        val items = DownloadManager.items(this)
        downloadsContainer.removeAllViews()
        if (items.isEmpty()) return
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            setPadding(0, dp(16f), 0, dp(4f))
        }
        header.addView(label("دانلودها", 14.5f, Palette.mustardBright, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        header.addView(label("بازکردن پوشهٔ دانلود", 12.5f, Palette.textDim).apply {
            isClickable = true
            setPadding(dp(8f), dp(4f), dp(8f), dp(4f))
            setOnClickListener { openDownloadFolder() }
        })
        downloadsContainer.addView(header)
        for (item in items) downloadsContainer.addView(downloadRow(item))
    }

    private fun downloadRow(item: DownloadItem): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            background = glassBg(this@MainActivity, 16f)
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8f) }
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
        }
        top.addView(ImageView(this).apply {
            setImageDrawable(icon(R.drawable.ic_download, Palette.tealGlow))
            layoutParams = LinearLayout.LayoutParams(dp(24f), dp(24f)).apply { marginEnd = dp(10f) }
        })
        top.addView(label(item.fileName, 14f, Palette.text, bold = true, translate = false).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        val stateFa = when (item.state) {
            DownloadState.RUNNING -> "در حال دانلود"
            DownloadState.PAUSED -> "مکث‌شده"
            DownloadState.DONE -> "تمام‌شده"
            DownloadState.FAILED -> "ناموفق"
            DownloadState.CANCELED -> "لغوشده"
            DownloadState.QUEUED -> "در صف"
        }
        top.addView(label(stateFa, 12f, Palette.mustardBright, bold = true))
        row.addView(top)
        if (item.state != DownloadState.DONE) {
            row.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                max = 100
                progress = item.percent.coerceAtLeast(0)
                isIndeterminate = item.percent < 0 && item.state == DownloadState.RUNNING
                progressTintList = android.content.res.ColorStateList.valueOf(Palette.tealBright)
                layoutParams = LinearLayout.LayoutParams(-1, dp(6f)).apply { topMargin = dp(8f) }
            })
        }
        val eta = DownloadMath.etaSeconds(
            maxOf(0, item.totalBytes - item.downloadedBytes), item.speedBps)
        val detail = StringBuilder()
        if (item.percent >= 0) detail.append(item.percent).append("٪ • ")
        detail.append(DownloadMath.formatBytes(item.downloadedBytes))
        if (item.totalBytes > 0) detail.append(" از ").append(DownloadMath.formatBytes(item.totalBytes))
        if (item.state == DownloadState.RUNNING) {
            detail.append(" • ").append(DownloadMath.formatSpeed(item.speedBps))
            if (eta > 0) detail.append(" • ").append(DownloadMath.formatEta(eta))
        }
        if (item.state == DownloadState.FAILED && item.error.isNotBlank())
            detail.append("\n").append(item.error)
        row.addView(label(detail.toString(), 12f, Palette.textDim, translate = false).apply {
            setPadding(0, dp(6f), 0, 0)
        })
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = L10n.dir
            setPadding(0, dp(8f), 0, 0)
        }
        fun actionBtn(text: String, iconRes: Int, filled: Boolean = false, onClick: () -> Unit) {
            actions.addView(pillButton(text, iconRes, filled) { onClick() }.apply {
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    .apply { marginEnd = dp(8f) }
            })
        }
        when (item.state) {
            DownloadState.RUNNING -> {
                actionBtn("مکث", R.drawable.ic_pause) { DownloadManager.pause(this, item.id) }
                actionBtn("لغو", R.drawable.ic_close) { DownloadManager.cancel(this, item.id) }
            }
            DownloadState.PAUSED, DownloadState.FAILED, DownloadState.CANCELED -> {
                actionBtn("ادامه", R.drawable.ic_play, filled = true) {
                    DownloadManager.start(this, item.id)
                }
                actionBtn("حذف", R.drawable.ic_trash) { confirmDeleteDownload(item) }
            }
            DownloadState.DONE -> {
                actionBtn("پخش فایل", R.drawable.ic_play, filled = true) {
                    if (item.outputUri.isNotBlank())
                        play(Uri.parse(item.outputUri), item.fileName)
                }
                actionBtn("حذف", R.drawable.ic_trash) { confirmDeleteDownload(item) }
            }
            DownloadState.QUEUED -> {
                actionBtn("لغو", R.drawable.ic_close) { DownloadManager.cancel(this, item.id) }
            }
        }
        row.addView(actions)
        return row
    }

    private fun confirmDeleteDownload(item: DownloadItem) {
        val builder = android.app.AlertDialog.Builder(this)
            .setTitle(L10n.t("حذف دانلود"))
            .setMessage(item.fileName)
            .setPositiveButton(L10n.t("حذف از فهرست")) { _, _ ->
                DownloadManager.remove(this, item.id, deleteFile = false)
            }
            .setNegativeButton(L10n.t("انصراف"), null)
        if (item.state == DownloadState.DONE && item.outputUri.isNotBlank()) {
            builder.setNeutralButton(L10n.t("حذف فایل هم")) { _, _ ->
                DownloadManager.remove(this, item.id, deleteFile = true)
            }
        }
        Motion.showAlert(builder)
    }

    private fun openDownloadFolder() {
        try {
            val intent = if (prefs.downloadFolderUri.isNotBlank()) {
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(prefs.downloadFolderUri),
                        "vnd.android.document/directory")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            } else if (Build.VERSION.SDK_INT >= 29) {
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        "vnd.android.document/directory")
                }
            } else {
                Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
            }
            startActivity(intent)
        } catch (e: Exception) {
            AppLog.w("Download", "بازکردن پوشهٔ دانلود ناموفق: ${e.message}")
            android.widget.Toast.makeText(this,
                L10n.t("پوشه باز نشد"), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun playStream(rawUrl: String) {
        when (val result = StreamUrl.validate(rawUrl)) {
            is StreamUrl.Result.Error -> {
                AppLog.w("Stream", "آدرس استریم نامعتبر: ${result.messageFa}")
                showCopyableError(this, "آدرس استریم درست نیست",
                    result.messageFa + "\n\nآدرس واردشده:\n" + rawUrl.trim())
            }
            is StreamUrl.Result.Ok -> {
                prefs.addStreamHistory(result.url, result.title)
                renderStreamHistory()
                AppLog.i("Stream", "پخش استریم: نوع=${StreamUrl.kindNameFa(result.kind)}")
                play(Uri.parse(result.url), result.title)
            }
        }
    }

    // ---------- تنظیمات برنامه: پالت رنگی + حالت شب/روز + سورت ----------
    private fun appSheet(title: String, content: LinearLayout,
                         onBack: (() -> Unit)? = null): android.app.Dialog {
        val dialog = android.app.Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            background = glassPanelBg(this@MainActivity, 26f)
            setPadding(dp(20f), dp(10f), dp(20f), dp(26f))
            // محتوای شیت زیر دکمه‌های ناوبری سیستم نرود (۱٫۹٫۱)
            applyNavBarBottomPadding(dp(26f))
        }
        container.addView(View(this).apply {
            background = roundedBg(withAlpha(Palette.text, 0x59), 999f, this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(dp(44f), dp(5f)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(10f)
            }
        })
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            setPadding(0, 0, 0, dp(8f))
        }
        if (onBack != null) {
            header.addView(iconButton(R.drawable.ic_arrow_back, 40f, 23f) {
                dialog.dismiss(); onBack()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f)).apply { marginEnd = dp(8f) }
            })
        }
        header.addView(label(title, 18f, Palette.text, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        header.addView(iconButton(R.drawable.ic_close, 40f, 21f, Palette.textDim,
            bg = ripple(this, roundedBg(Color.TRANSPARENT, 999f, this), 999f)) {
            dialog.dismiss()
        }.apply { layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f)) })
        container.addView(header)
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        scroll.addView(content)
        container.addView(scroll, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        dialog.setContentView(container)
        if (onBack != null) {
            dialog.setOnKeyListener { _, keyCode, event ->
                if (keyCode == android.view.KeyEvent.KEYCODE_BACK &&
                    event.action == android.view.KeyEvent.ACTION_UP) {
                    dialog.dismiss(); onBack(); true
                } else false
            }
        }
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setDimAmount(0.35f)
            Motion.applySheetAnimations(dialog)
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                attributes = attributes.apply { blurBehindRadius = dp(UiStyles.blurRadiusDp()) }
            }
        }
        dialog.show()
        return dialog
    }

    private fun settingsRow(iconRes: Int, title: String, value: String = "",
                            checked: Boolean = false, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            background = ripple(this@MainActivity, roundedBg(Color.TRANSPARENT, 14f, this@MainActivity), 14f)
            setPadding(dp(10f), dp(13f), dp(10f), dp(13f))
            isClickable = true; isFocusable = true
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(icon(iconRes, if (checked) Palette.mustardBright else Palette.tealGlow))
                layoutParams = LinearLayout.LayoutParams(dp(25f), dp(25f)).apply { marginEnd = dp(14f) }
            })
            addView(label(title, 15.5f, Palette.text, bold = checked).apply {
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            if (value.isNotEmpty()) addView(label(value, 13.5f, Palette.textDim).apply {
                setPadding(dp(8f), 0, dp(4f), 0)
            })
            if (checked) addView(ImageView(this@MainActivity).apply {
                setImageDrawable(icon(R.drawable.ic_check, Palette.mustardBright))
                layoutParams = LinearLayout.LayoutParams(dp(22f), dp(22f))
            })
            setOnClickListener { onClick() }
        }

    // ---------- مدیریت ویدیوها (۱٫۹٫۰) ----------
    // سه‌نقطه کنار عنوان هر فایل نوار شناور قرصی آکریلیک پایین صفحه را
    // باز می‌کند (کانسپت تأییدشدهٔ مرتضی)؛ نگه‌داشتن روی ویدیو انتخاب
    // چندتایی را شروع می‌کند و همان نوار برای عملگرهای گروهی می‌ماند.

    private val selectedUris = LinkedHashSet<String>()
    private val selectionMode: Boolean get() = selectedUris.isNotEmpty()
    private var manageBarView: View? = null
    private var selectionBarView: View? = null
    private var pendingConsent: (() -> Unit)? = null

    private fun selectedItems(): List<VideoItem> =
        allVideos.filter { it.uri.toString() in selectedUris }

    private fun onVideoClick(item: VideoItem) {
        if (selectionMode) toggleSelect(item) else play(item.uri, item.title)
    }

    private fun onVideoLongPress(item: VideoItem) {
        if (!selectionMode) {
            AppLog.i("Manage", "انتخاب چندتایی شروع شد")
        }
        toggleSelect(item)
    }

    private fun toggleSelect(item: VideoItem) {
        val key = item.uri.toString()
        if (key in selectedUris) selectedUris.remove(key) else selectedUris.add(key)
        renderGrid()
        refreshManageUi()
    }

    private fun exitSelection() {
        selectedUris.clear()
        renderGrid()
        refreshManageUi()
    }

    private fun refreshManageUi() {
        if (selectionMode) {
            showSelectionBar()
            showManageBar(selectedItems())
        } else {
            hideSelectionBar()
            hideManageBar()
        }
    }

    private fun decorFrame(): android.widget.FrameLayout =
        window.decorView as android.widget.FrameLayout

    private fun showSelectionBar() {
        hideSelectionBar()
        val items = selectedItems()
        val total = items.sumOf { it.sizeBytes }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            background = roundedBg(withAlpha(Palette.teal, 0xE6), 999f, this@MainActivity,
                Palette.glassBorder)
            elevation = dp(10f).toFloat()
            setPadding(dp(18f), dp(8f), dp(10f), dp(8f))
        }
        bar.addView(label(
            "${items.size} ویدیو انتخاب شد • ${FileOps.formatSize(total)}",
            14f, Color.WHITE, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        bar.addView(iconButton(R.drawable.ic_close, 38f, 20f, Color.WHITE,
            bg = ripple(this, roundedBg(Color.TRANSPARENT, 999f, this), 999f)) {
            exitSelection()
        }.apply { layoutParams = LinearLayout.LayoutParams(dp(38f), dp(38f)) })
        val lp = android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP).apply {
            // ۸۰dp + inset نوار وضعیت ≈ همان جای قبلی، ولی زیر نوار وضعیت نمی‌رود
            topMargin = dp(80f); marginStart = dp(14f); marginEnd = dp(14f)
        }
        decorFrame().addView(bar, lp)
        bar.applyStatusBarTopMargin(dp(80f))
        selectionBarView = bar
        Motion.fadeSlideIn(bar, fromYDp = -20f, dur = 220)
    }

    private fun hideSelectionBar() {
        selectionBarView?.let { decorFrame().removeView(it) }
        selectionBarView = null
    }

    private data class ManageAction(
        val iconRes: Int, val title: String, val enabled: Boolean,
        val primary: Boolean = false, val danger: Boolean = false,
        val action: () -> Unit
    )

    private fun showManageBar(items: List<VideoItem>) {
        hideManageBar()
        if (items.isEmpty()) return
        val single = items.size == 1
        val actions = listOf(
            ManageAction(R.drawable.ic_line_play, "پخش", single, primary = true) {
                hideManageBar(); play(items[0].uri, items[0].title)
            },
            ManageAction(R.drawable.ic_line_info, "اطلاعات", single) { showFileInfo(items[0]) },
            ManageAction(R.drawable.ic_line_edit, "تغییر نام", single) { renameVideo(items[0]) },
            ManageAction(R.drawable.ic_line_share, "اشتراک‌گذاری", true) {
                FileOps.share(this, items.map { it.uri to it.title })
            },
            ManageAction(R.drawable.ic_line_lock, "گاوصندوق", true) { importToVault(items) },
            ManageAction(R.drawable.ic_line_trash, "حذف", true, danger = true) { deleteVideos(items) },
            ManageAction(R.drawable.ic_line_copy, "کپی مسیر", single) {
                val path = FileOps.copyPath(this, items[0].uri)
                toast(if (path != null) "مسیر فایل کپی شد" else "کپی مسیر ناموفق بود")
            }
        )
        // ۱٫۹٫۳ (بازخورد مرتضی، تلگرام ۶۶۶ و ۶۷۰؛ پیش‌نمایش تأییدشده
        // vibe-manage-icons-preview2): آیکون‌های خطی Fluent کوچک‌تر و
        // هم‌سبک اپ (۱۸dp، ضخامت حدود ۱٫۵dp)، عنوان ۱۰sp و ارتفاع نوار
        // حدود ۵۶dp به‌جای حدود ۷۵dp قبلی؛ عرض هر آیتم ۵۸dp تا هدف
        // لمسی دست‌کم حدود ۴۸dp حفظ شود
        // ۱٫۱۰٫۰: رنگ نوشته/آیکون با کنتراست تضمین‌شده روی پس‌زمینهٔ
        // واقعی نوار برای پالت و حالت شب/روز جاری (بازخورد تلگرام ۶۸۰)
        val barColors = ManageBarPalette.current(prefs, Palette.isDark)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = L10n.dir
            setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
        }
        for (a in actions) {
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutDirection = L10n.dir
                isClickable = a.enabled; isFocusable = a.enabled
                alpha = if (a.enabled) 1f else 0.35f
                layoutParams = LinearLayout.LayoutParams(dp(58f), ViewGroup.LayoutParams.WRAP_CONTENT)
                if (a.primary) {
                    background = roundedBg(barColors.primaryCapsule, 999f, this@MainActivity)
                }
                setPadding(dp(2f), dp(5f), dp(2f), dp(5f))
            }
            val tint = when {
                a.primary -> barColors.primaryLabel
                a.danger -> barColors.danger
                else -> barColors.icon
            }
            cell.addView(ImageView(this).apply {
                setImageDrawable(icon(a.iconRes, tint))
                layoutParams = LinearLayout.LayoutParams(dp(18f), dp(18f))
            })
            // عنوان کوچک‌تر و کم‌رنگ‌تر از آیکون (پیش‌نمایش تأییدشده)؛
            // اندازه صریح ۱۰sp است چون label() روی مقیاس تایپوگرافی
            // می‌نشاند و singleLineAutoSize کف ۱۱sp دارد
            val labelColor = when {
                a.primary -> barColors.primaryLabel
                a.danger -> barColors.danger
                else -> barColors.label
            }
            cell.addView(label(a.title, 12f, labelColor, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(2f), 0, 0)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setLineSpacing(0f, 1.15f)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10.5f)
                androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                    this, 9, 11, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            })
            if (a.enabled) {
                Motion.pressable(cell, 0.92f)
                cell.setOnClickListener { Motion.pop(cell, 1.08f); a.action() }
            }
            row.addView(cell)
        }
        // نوار قرص شناور آکریلیک با اسکرول افقی و محوشدگی لبه‌ها
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(36f))
            layoutDirection = L10n.dir
            background = roundedBg(
                withAlpha(barColors.barBg, 0xF5),
                999f, this@MainActivity, Palette.glassBorder)
            elevation = dp(14f).toFloat()
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        scroll.addView(row)
        val lp = android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM).apply {
            bottomMargin = dp(20f); marginStart = dp(14f); marginEnd = dp(14f)
        }
        decorFrame().addView(scroll, lp)
        // ۱٫۹٫۱: نوار روی دکمه‌های ناوبری سیستم می‌افتاد (اسکرین‌شات
        // مرتضی)؛ حالا inset ناوبری به حاشیهٔ شناور اضافه می‌شود تا در
        // ناوبری دکمه‌ای و حرکتی هر دو بالای دکمه‌های سیستم بماند
        scroll.applyNavBarBottomMargin(dp(20f))
        // کارت‌های آخر فهرست زیر نوار شناور گیر نکنند
        if (::homeList.isInitialized) homeList.setPadding(0, 0, 0, dp(128f))
        manageBarView = scroll
        musicBottomBox?.visibility = View.GONE
        // ورود لغزشی نوار مدیریت (۱٫۱۰٫۱۰)؛ با انیمیشن خاموش فوری است
        if (Motion.enabled(this)) {
            scroll.alpha = 0f
            scroll.translationY = dp(72f).toFloat()
            scroll.animate().alpha(1f).translationY(0f).setDuration(240)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.7f)).start()
            Motion.staggerIn(row, fromYDp = 10f)
        }
    }

    private fun hideManageBar() {
        val bar = manageBarView
        manageBarView = null
        if (bar != null) {
            if (Motion.enabled(this) && bar.parent != null) {
                bar.animate().alpha(0f).translationY(dp(56f).toFloat())
                    .setDuration(190)
                    .setInterpolator(android.view.animation.AccelerateInterpolator())
                    .withEndAction { decorFrame().removeView(bar) }.start()
            } else decorFrame().removeView(bar)
        }
        if (::homeList.isInitialized) homeList.setPadding(0, 0, 0, dp(36f))
        if (::prefs.isInitialized && prefs.musicEnabled) refreshMusicBottom()
    }

    private fun toast(msg: String) =
        Toast.makeText(this, L10n.t(msg), Toast.LENGTH_LONG).show()

    private fun showFileInfo(item: VideoItem) {
        toast("در حال خواندن اطلاعات فایل…")
        io.execute {
            val info = FileOps.queryInfo(this, item.uri, item.title)
            runOnUiThread {
                val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                fun row(title: String, value: String) {
                    if (value.isBlank()) return
                    val r = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutDirection = L10n.dir
                        setPadding(dp(10f), dp(9f), dp(10f), dp(9f))
                    }
                    r.addView(label(title, 13.5f, Palette.textDim).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(120f), -2)
                    })
                    r.addView(label(value, 13.5f, Palette.text, translate = false).apply {
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    })
                    content.addView(r)
                }
                fun dateText(ms: Long): String = if (ms <= 0) "" else
                    java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.US)
                        .format(java.util.Date(ms))
                row("نام فایل", info.name)
                row("مسیر", info.path)
                row("حجم", FileOps.formatSize(info.sizeBytes))
                row("مدت", if (info.durationMs > 0) FileOps.formatDuration(info.durationMs) else "")
                row("رزولوشن", if (info.width > 0) "${info.width}×${info.height}" else "")
                row("نرخ فریم", info.fps?.let { String.format(java.util.Locale.US, "%.2f fps", it) } ?: "")
                row("کدک ویدیو", info.videoCodec ?: "")
                row("بیت‌ریت", info.videoBitrate?.let {
                    String.format(java.util.Locale.US, "%.1f Mbps", it / 1_000_000.0) } ?: "")
                row("قالب", info.mimeType ?: "")
                info.audioTracks.forEachIndexed { i, t -> row("ترک صدا ${i + 1}", t) }
                info.subtitleTracks.forEachIndexed { i, t -> row("زیرنویس ${i + 1}", t) }
                row("تاریخ افزودن", dateText(info.dateAddedMs))
                row("آخرین تغییر", dateText(info.dateModifiedMs))
                val copyBtn = pillButton("کپی مسیر فایل", R.drawable.ic_copy, filled = false) {
                    val path = FileOps.copyPath(this, item.uri)
                    toast(if (path != null) "مسیر فایل کپی شد" else "کپی مسیر ناموفق بود")
                }
                copyBtn.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14f) }
                content.addView(copyBtn)
                appSheet("اطلاعات فایل", content)
            }
        }
    }

    private fun renameVideo(item: VideoItem) {
        val (base, ext) = FileOps.splitName(item.title)
        val field = EditText(this).apply {
            setText(base)
            setSelection(base.length)
            setTextColor(Palette.text)
            setHintTextColor(Palette.textFaint)
            hint = L10n.t("نام جدید")
            textSize = TypeScale.BODY
            typeface = Fonts.regular(this@MainActivity)
            layoutDirection = L10n.dir
            background = glassBg(this@MainActivity, 14f)
            setPadding(dp(16f), dp(13f), dp(16f), dp(13f))
        }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(label(
            "پسوند فایل ($ext) دست‌نخورده می‌ماند تا فایل خراب نشود.",
            12.5f, Palette.textDim).apply {
            setPadding(dp(10f), 0, dp(10f), dp(12f)); setLineSpacing(0f, 1.35f)
        })
        content.addView(field)
        lateinit var dialog: android.app.Dialog
        val okBtn = pillButton("تغییر نام", R.drawable.ic_edit) {
            val newBase = field.text.toString().trim()
            if (newBase.isEmpty() || newBase.contains('/')) {
                toast("نام جدید درست نیست"); return@pillButton
            }
            val newName = newBase + ext
            if (newName == item.title) { dialog.dismiss(); return@pillButton }
            if (allVideos.any { it.uri != item.uri && it.title.equals(newName, true) &&
                    it.folder == item.folder }) {
                toast("فایلی با این نام در همین پوشه هست"); return@pillButton
            }
            dialog.dismiss()
            doRename(item, newName)
        }
        okBtn.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16f) }
        content.addView(okBtn)
        dialog = appSheet("تغییر نام ویدیو", content)
        field.requestFocus()
    }

    private fun doRename(item: VideoItem, newName: String) {
        io.execute {
            val result = FileOps.rename(this, item.uri, newName)
            runOnUiThread {
                when (result) {
                    is FileOps.RenameResult.Success -> {
                        AppLog.i("Manage", "تغییر نام انجام شد")
                        toast("نام ویدیو عوض شد")
                        hideManageBar(); loadDeviceVideos()
                    }
                    is FileOps.RenameResult.NeedsConsent -> {
                        pendingConsent = { doRename(item, newName) }
                        try {
                            startIntentSenderForResult(result.intentSender, 61, null, 0, 0, 0)
                        } catch (e: Exception) {
                            AppLog.e("Manage", "باز کردن رضایت تغییر نام ناموفق بود", e)
                            toast("تغییر نام ناموفق بود")
                        }
                    }
                    is FileOps.RenameResult.Failed -> {
                        AppLog.w("Manage", "تغییر نام ناموفق: ${result.message}")
                        showCopyableError(this, "تغییر نام ناموفق بود",
                            "فایل: ${item.title}\nپیام: ${result.message}")
                    }
                }
            }
        }
    }

    private fun deleteVideos(items: List<VideoItem>) {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: android.app.Dialog
        content.addView(label(
            if (items.size == 1) "این ویدیو حذف شود؟"
            else "${items.size} ویدیو حذف شوند؟",
            14f, Palette.text).apply {
            setPadding(dp(10f), 0, dp(10f), dp(12f)); setLineSpacing(0f, 1.35f)
        })
        content.addView(settingsRow(R.drawable.ic_trash, "انتقال به سطل زباله",
            "تا ۳۰ روز قابل برگشت") {
            dialog.dismiss(); doTrash(items)
        })
        content.addView(settingsRow(R.drawable.ic_close, "حذف همیشگی",
            "قابل برگشت نیست") {
            dialog.dismiss(); confirmPermanentDelete(items)
        })
        dialog = appSheet("حذف ویدیو", content)
    }

    private fun doTrash(items: List<VideoItem>) {
        val uris = items.map { it.uri }
        val sender = FileOps.trashRequest(this, uris)
        if (sender != null) {
            pendingConsent = {
                AppLog.i("Manage", "${items.size} ویدیو به سطل زباله رفت")
                toast("به سطل زباله منتقل شد؛ تا ۳۰ روز قابل برگشته")
                afterLibraryChange()
            }
            try {
                startIntentSenderForResult(sender, 62, null, 0, 0, 0)
            } catch (e: Exception) {
                AppLog.e("Manage", "باز کردن رضایت سطل زباله ناموفق بود", e)
                toast("حذف ناموفق بود")
            }
        } else {
            // اندروید قدیمی‌تر از ۱۱ سطل زبالهٔ سیستمی ندارد
            confirmPermanentDelete(items)
        }
    }

    private fun confirmPermanentDelete(items: List<VideoItem>) {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: android.app.Dialog
        content.addView(label(
            "حذف همیشگی قابل برگشت نیست. مطمئنی؟",
            14f, Palette.text).apply {
            setPadding(dp(10f), 0, dp(10f), dp(12f)); setLineSpacing(0f, 1.35f)
        })
        val btn = pillButton("بله، همیشگی حذف کن", R.drawable.ic_trash) {
            dialog.dismiss(); doPermanentDelete(items)
        }
        btn.layoutParams = LinearLayout.LayoutParams(-1, -2)
        content.addView(btn)
        dialog = appSheet("حذف همیشگی", content)
    }

    private fun doPermanentDelete(items: List<VideoItem>) {
        val uris = items.map { it.uri }
        val sender = FileOps.deleteRequest(this, uris)
        if (sender != null) {
            pendingConsent = {
                AppLog.i("Manage", "${items.size} ویدیو همیشگی حذف شد")
                toast("حذف شد")
                afterLibraryChange()
            }
            try {
                startIntentSenderForResult(sender, 63, null, 0, 0, 0)
            } catch (e: Exception) {
                AppLog.e("Manage", "باز کردن رضایت حذف ناموفق بود", e)
                toast("حذف ناموفق بود")
            }
        } else {
            io.execute {
                var ok = 0
                for (item in items) if (FileOps.deleteDirect(this, item.uri)) ok++
                runOnUiThread {
                    AppLog.i("Manage", "$ok از ${items.size} ویدیو حذف شد (مستقیم)")
                    toast(if (ok == items.size) "حذف شد" else "$ok ویدیو حذف شد")
                    afterLibraryChange()
                }
            }
        }
    }

    private fun afterLibraryChange() {
        selectedUris.clear()
        hideManageBar(); hideSelectionBar()
        loadDeviceVideos()
    }

    private fun importToVault(items: List<VideoItem>) {
        val store = VaultStore(this)
        if (!store.exists() || !VaultSession.unlocked) {
            toast(if (!store.exists())
                "اول گاوصندوق را بساز و PIN تعیین کن؛ بعد برگرد و دوباره «گاوصندوق» را بزن"
            else
                "اول گاوصندوق را با PIN باز کن؛ بعد برگرد و دوباره «گاوصندوق» را بزن")
            startActivity(Intent(this, VaultActivity::class.java))
            return
        }
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; progress = 0
        }
        val progressLabel = label("در حال رمزنگاری و انتقال به گاوصندوق…", 13.5f, Palette.text)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            background = glassPanelBg(this@MainActivity, 20f)
            setPadding(dp(22f), dp(20f), dp(22f), dp(22f))
            addView(progressLabel)
            addView(progress, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14f) })
        }
        val dialog = android.app.Dialog(this, android.R.style.Theme_Material_Dialog_NoActionBar).apply {
            setContentView(box)
            setCancelable(false)
            window?.setBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        }
        Motion.applyDialogAnimations(dialog)
        dialog.show()
        io.execute {
            var done = 0
            var failure: Exception? = null
            for ((index, item) in items.withIndex()) {
                try {
                    val mime = contentResolver.getType(item.uri) ?: "video/*"
                    store.import(item.uri, item.title, mime, item.durationMs) { fraction ->
                        val overall = (index + fraction) / items.size
                        runOnUiThread { progress.progress = (overall * 1000).toInt() }
                    }
                    done++
                } catch (e: Exception) {
                    failure = e
                    AppLog.e("Vault", "انتقال ویدیو به گاوصندوق ناموفق بود", e)
                    break
                }
            }
            runOnUiThread {
                dialog.dismiss()
                if (failure != null) {
                    showCopyableError(this, "انتقال به گاوصندوق ناموفق بود",
                        "$done ویدیو منتقل شد.\nپیام: ${failure.message ?: "-"}\n\n" +
                            AppLog.stackTrace(failure))
                } else {
                    AppLog.i("Vault", "$done ویدیو به گاوصندوق منتقل شد")
                    askDeleteOriginals(items)
                }
            }
        }
    }

    private fun askDeleteOriginals(items: List<VideoItem>) {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: android.app.Dialog
        content.addView(label(
            "ویدیوها رمزنگاری و به گاوصندوق منتقل شدند. فایل‌های اصلی از گالری حذف شوند؟",
            14f, Palette.text).apply {
            setPadding(dp(10f), 0, dp(10f), dp(12f)); setLineSpacing(0f, 1.35f)
        })
        val yes = pillButton("بله، اصلی‌ها حذف شوند", R.drawable.ic_trash) {
            dialog.dismiss(); doTrash(items)
        }
        yes.layoutParams = LinearLayout.LayoutParams(-1, -2)
        content.addView(yes)
        val no = pillButton("نه، نگهشان دار", null, filled = false) {
            dialog.dismiss()
            toast("به گاوصندوق منتقل شد")
            afterLibraryChange()
        }
        no.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10f) }
        content.addView(no)
        dialog = appSheet("انتقال به گاوصندوق", content)
    }

    private fun sortSheet() {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: android.app.Dialog
        VideoSort.namesFa.forEachIndexed { mode, name ->
            content.addView(settingsRow(R.drawable.ic_sort, name,
                checked = prefs.sortMode == mode) {
                prefs.sortMode = mode
                dialog.dismiss()
                renderGrid()
            })
        }
        dialog = appSheet("سورت ویدیوها", content)
    }

    private fun pickVideo() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, 20)
    }

    @Deprecated("legacy")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        // رضایت سیستمی مدیریت فایل (تغییر نام/سطل زباله/حذف)
        if (requestCode in 61..63) {
            val action = pendingConsent
            pendingConsent = null
            if (resultCode == RESULT_OK) action?.invoke()
            else toast("لغو شد")
            return
        }
        if (requestCode == 20 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) {}
            play(uri, displayName(uri))
        }
    }

    private fun displayName(uri: Uri): String {
        var name = L10n.t("ویدیو")
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) name = it.getString(0) ?: name
            }
        } catch (e: Exception) {}
        return name
    }

    private fun play(uri: Uri, title: String) {
        prefs.addRecent(uri.toString(), title)
        startActivity(Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_URI, uri.toString())
            putExtra(PlayerActivity.EXTRA_TITLE, title)
            putExtra(InternalPlayerLaunch.EXTRA_TOKEN,
                InternalPlayerLaunch.register(uri.toString()))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
    }
}
