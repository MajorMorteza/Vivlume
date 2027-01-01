package com.vivlume.media

import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.Player
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executors

/**
 * صفحهٔ موزیک‌پلیر آزمایشی (۱٫۱۰٫۰): کتابخانه (آهنگ/علاقه‌مندی/آلبوم/
 * هنرمند/پوشه/پلی‌لیست)، کارت ادامهٔ پخش، مینی‌پلیر شناور، ناوبری
 * قرصی و پخش‌کنندهٔ تمام‌صفحه به سبک اسپاتیفای + WinUI 3.
 */
class MusicActivity : Activity() {
    private companion object {
        // زبانه‌های کتابخانهٔ موسیقی (0.0.29): کارت‌ها در Home هستند،
        // Songs فقط فهرست آهنگ‌هاست (درخواست مرتضی)
        const val TAB_HOME = 0
        const val TAB_SONGS = 1
        const val TAB_FAVORITES = 2
        const val TAB_ALBUMS = 3
        const val TAB_ARTISTS = 4
        const val TAB_FOLDERS = 5
        const val TAB_PLAYLISTS = 6
    }

    private lateinit var prefs: Prefs
    private lateinit var store: MusicStore
    private var songs: List<Song> = emptyList()
    private var tab = TAB_HOME // ۰ خانه ۱ آهنگ ۲ علاقه‌مندی ۳ آلبوم ۴ هنرمند ۵ پوشه ۶ پلی‌لیست
    private var groupTitle: String? = null
    private var groupSongs: List<Song> = emptyList()
    private var searchQuery = ""
    private val io = Executors.newFixedThreadPool(2)
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var listView: RecyclerView
    private lateinit var adapter: MusicAdapter
    private lateinit var continueBox: LinearLayout
    private lateinit var tabsRow: LinearLayout
    private lateinit var searchField: EditText
    private lateinit var emptyLabel: TextView
    private lateinit var bottomBox: FrameLayout
    private lateinit var layoutButton: ImageView
    private lateinit var nowPlaying: FrameLayout
    private var nowPlayingOpen = false
    // چهار صفحهٔ Liquid Glass (0.0.28): هنرمند، چارت محلی و صف پخش
    // تمام‌صفحه روی کتابخانه باز می‌شوند؛ صف روی صفحهٔ در حال پخش است
    private lateinit var artistPage: FrameLayout
    private lateinit var chartPage: FrameLayout
    private lateinit var queuePage: FrameLayout
    private var artistPageOpen = false
    private var chartPageOpen = false
    private var queuePageOpen = false
    private var artistPageName = ""
    private var artistPageSongs: List<Song> = emptyList()
    private var queuePageSig = ""
    private var qSeek: SeekBar? = null
    private var qPos: TextView? = null
    private var qDur: TextView? = null
    private var qSeeking = false
    // بخش‌های خانهٔ موسیقی کش می‌شوند تا اسکرول
    // افقی کارت‌ها با هر بازسازی لیست از اول شروع نشود
    private var homeSectionsView: LinearLayout? = null
    private var homeSectionsSig = ""
    private var lyricsMode = false
    private var currentLrc: List<LrcLine> = emptyList()
    private var lrcForId: Long = -1
    private var saveTick = 0
    // حالت قبلی برای انیمیشن تغییر آهنگ/پخش (۱٫۱۰٫۸)
    private var lastSongId = -1L
    private var lastQueueIndex = -1
    private var lastPlaying: Boolean? = null
    private var pendingTrackDir = 0
    private var trackDirHint = 0 // جهت صریح دکمه/سوایپ/صف برای انیمیشن تعویض (۱٫۱۶٫۱)
    private var capsuleSig = ""
    private var npSig = ""
    private var pendingPlayPop = false
    private var npCover: View? = null
    private var npDiscView: View? = null
    private var npDiscAnimator: android.animation.ObjectAnimator? = null
    private var npDiscRotation = 0f
    private var npTitles: View? = null
    // گذار مشترک کاور لیست/کپسول -> پلیر و برعکس (۱٫۱۶٫۰)
    private var npSourceView: View? = null
    private var npSourceRect: IntArray? = null
    private var npTransitioning = false
    // نشانگرهای متحرک آهنگ جاری در لیست/صف و نوار پیشرفت ردیف و مینی‌پلیر (۱٫۱۰٫۱۰)
    private val eqViews = mutableListOf<NowPlayingBarsView>()
    private val progressFills = mutableListOf<View>()
    private var miniProgressFill: View? = null
    private var suppressRowClickUntil = 0L
    // اسلایدر پارالاکس آلبوم‌های برگزیده + کپسول Dynamic Island (۱٫۱۵٫۰)
    private lateinit var featuredBox: LinearLayout
    private var featuredSignature = ""
    private var featuredIndex = 0
    private var featuredCount = 0
    private var capsuleExpanded = false
    private var capsuleAnimate = false
    // بلور پشت کپسول با اسکرول لیست تازه می‌شود (۱٫۱۵٫۲)
    private var capsuleFrame: FrameLayout? = null
    private var capsuleBackdrop: ImageView? = null
    private var lastBackdropRefresh = 0L
    private var miniPosLabel: TextView? = null
    private var miniDurLabel: TextView? = null

    private val playerListener: () -> Unit = { refreshPlaybackUi(); saveLastState() }
    private val ticker = object : Runnable {
        override fun run() {
            refreshProgress()
            if (++saveTick % 10 == 0) saveLastState()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Motion.applyActivityAnimations(this)
        AppLog.init(this)
        prefs = Prefs(this)
        store = MusicStore(this)
        L10n.init(this, prefs)
        AppTheme.apply(this, prefs)
        window.statusBarColor = Palette.petrol
        window.navigationBarColor = Palette.petrolDeep
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (Palette.isDark) 0
            else (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
        if (!prefs.musicEnabled) { finish(); return }
        buildUi()
        MusicPlayer.addListener(playerListener)
        MusicPlayer.connect(this) { refreshPlaybackUi() }
        ensurePermissionAndLoad()
        handler.post(ticker)
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        npDiscAnimator?.cancel(); npDiscAnimator = null
        MusicPlayer.removeListener(playerListener)
        saveLastState()
        io.shutdownNow()
        super.onDestroy()
    }

    @Deprecated("legacy")
    override fun onBackPressed() {
        when {
            queuePageOpen -> closeQueuePage()
            nowPlayingOpen -> closeNowPlaying()
            chartPageOpen -> closeChartPage()
            artistPageOpen -> closeArtistPage()
            groupTitle != null -> {
                groupTitle = null; renderTabs()
                renderList(animate = true, fromXDp = if (L10n.isEn) -36f else 36f)
            }
            ::searchField.isInitialized && searchField.visibility == View.VISIBLE -> {
                toggleSearch()
            }
            else -> super.onBackPressed()
        }
    }

    // ---------- ساخت رابط ----------

    private fun buildUi() {
        val frame = FrameLayout(this).apply { background = screenBg(this@MusicActivity) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            setPadding(dp(16f), dp(16f), dp(16f), 0)
        }
        frame.addView(root, FrameLayout.LayoutParams(-1, -1))

        // سربرگ
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            setPadding(0, dp(4f), 0, dp(12f))
        }
        header.addView(iconButton(R.drawable.ic_arrow_back, 44f, 23f) { onBackPressed() }
            .apply { layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f))
                .apply { marginEnd = dp(10f) } })
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        // ۱٫۱۵٫۱: بج «آزمایشی» و زیرعنوان حذف شدند (بازخورد مرتضی)؛
        // عنوان تک‌خطی می‌ماند تا در فونت بزرگ هدر نامرتب نشود
        titles.addView(label("موسیقی", 21f, Palette.text, bold = true)
            .singleLineAutoSize(21f))
        header.addView(titles)
        header.addView(iconButton(R.drawable.ic_search, 44f, 23f) { toggleSearch() })
        // دکمهٔ AI بخش موسیقی (۱٫۱۴٫۲) کنار آیکون جستجو (۱٫۱۶٫۲): چت دستیار
        header.addView(iconButton(R.drawable.ic_ai, 44f, 25f, Palette.mustardBright) {
            startActivity(android.content.Intent(this, AiChatActivity::class.java))
        }.apply {
            contentDescription = L10n.t("دستیار هوش مصنوعی")
            layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { marginStart = dp(8f) }
        })
        // چینش گرید/لیست (۱٫۱۰٫۶) کنار سورت؛ آیکون حالت فعلی را نشان می‌دهد
        layoutButton = iconButton(
            if (prefs.musicLayoutMode == LibraryBrowse.LAYOUT_GRID)
                R.drawable.ic_grid else R.drawable.ic_list, 44f, 23f) {
            prefs.musicLayoutMode = LibraryBrowse.nextLayoutMode(prefs.musicLayoutMode)
            refreshLayoutButton(); Motion.flip(layoutButton)
            applyLayoutManager(); renderList(animate = true)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { marginStart = dp(8f) }
        }
        header.addView(layoutButton)
        refreshLayoutButton()
        header.addView(iconButton(R.drawable.ic_sort, 44f, 23f) { sortSheet() }.apply {
            contentDescription = L10n.t("مرتب‌سازی آهنگ‌ها")
            layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { marginStart = dp(8f) }
        })
        root.addView(header)

        // ناوبری یگانهٔ بالای صفحه (۱٫۱۰٫۱): پخش محلی | موسیقی | استریم
        root.addView(tabBarView(LibraryBrowse.TAB_MUSIC, { tab ->
            prefs.homeTab = tab; finish()
        }, musicEnabled = true) { })

        searchField = EditText(this).apply {
            hint = L10n.t("جست‌وجو در موسیقی…")
            setHintTextColor(Palette.textFaint)
            setTextColor(Palette.text)
            textSize = TypeScale.BODY
            typeface = Fonts.regular(this@MusicActivity)
            layoutDirection = L10n.dir
            background = glassBg(this@MusicActivity, WinUi.CONTROL_RADIUS)
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(s: android.text.Editable?) {
                    searchQuery = s?.toString()?.trim() ?: ""
                    // جستجو نتیجه‌اش فهرست آهنگ‌هاست؛ از Home به Songs برو
                    if (searchQuery.isNotEmpty() && tab == TAB_HOME &&
                        groupTitle == null) {
                        tab = TAB_SONGS
                        renderTabs()
                    }
                    renderList()
                }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        root.addView(searchField)

        continueBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(continueBox)
        featuredBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(featuredBox)

        // زبانه‌ها
        tabsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = L10n.dir
            setPadding(0, dp(4f), 0, dp(10f))
        }
        val tabsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutDirection = L10n.dir
        }
        tabsScroll.addView(tabsRow)
        root.addView(tabsScroll)
        renderTabs()

        emptyLabel = label("", 14f, Palette.textDim).apply {
            gravity = Gravity.CENTER
            setPadding(dp(20f), dp(40f), dp(20f), dp(20f))
            visibility = View.GONE
        }
        root.addView(emptyLabel)

        adapter = MusicAdapter()
        listView = RecyclerView(this).apply {
            layoutManager = musicLayoutManager()
            adapter = this@MusicActivity.adapter
            layoutDirection = L10n.dir
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, 0, 0, dp(MiniPlayerLayout.LIST_BOTTOM_PAD_DP))
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        root.addView(listView)
        listView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val now = System.currentTimeMillis()
                if (now - lastBackdropRefresh < 140) return
                lastBackdropRefresh = now
                val f = capsuleFrame; val b = capsuleBackdrop
                if (f != null && b != null) BackdropBlur.refresh(f, b)
            }
        })
        installTabSwipe()

        // مینی‌پلیر شناور روی محتوا (۱٫۱۵٫۳، بازخورد مرتضی): نوار
        // پس‌زمینهٔ جامد ندارد تا با نوار ناوبری سیستم یکی نشود؛ فقط
        // گرادیان تیرهٔ محوی پشت کپسول است و لیست از زیرش اسکرول می‌شود.
        // خود کپسول چند میلی‌متر بالاتر از ناوبری سیستم می‌ماند و
        // لمس بیرون کپسول به لیست می‌رسد (کانتینر کلیک‌پذیر نیست).
        bottomBox = FrameLayout(this).apply {
            layoutDirection = L10n.dir
            background = null
            layoutParams = FrameLayout.LayoutParams(-1, -2).apply {
                gravity = Gravity.BOTTOM
            }
        }
        frame.addView(bottomBox)

        // ترتیب لایه‌ها: هنرمند/چارت زیر صفحهٔ در حال پخش‌اند تا پخش
        // از آن‌ها رویشان باز شود؛ صف پخش روی صفحهٔ در حال پخش است
        artistPage = FrameLayout(this).apply { visibility = View.GONE }
        frame.addView(artistPage, FrameLayout.LayoutParams(-1, -1))
        chartPage = FrameLayout(this).apply { visibility = View.GONE }
        frame.addView(chartPage, FrameLayout.LayoutParams(-1, -1))
        nowPlaying = FrameLayout(this).apply { visibility = View.GONE }
        frame.addView(nowPlaying, FrameLayout.LayoutParams(-1, -1))
        queuePage = FrameLayout(this).apply { visibility = View.GONE }
        frame.addView(queuePage, FrameLayout.LayoutParams(-1, -1))

        setContentView(frame)
        refreshPlaybackUi()
    }

    /** سوایپ افقی روی لیست بین زبانه‌های کتابخانه جابه‌جا می‌شود (۱٫۱۰٫۱۰) */
    private fun installTabSwipe() {
        var downX = 0f; var downY = 0f
        listView.addOnItemTouchListener(object : RecyclerView.OnItemTouchListener {
            override fun onInterceptTouchEvent(rv: RecyclerView,
                                               e: android.view.MotionEvent): Boolean {
                when (e.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y }
                    android.view.MotionEvent.ACTION_UP -> {
                        val delta = SwipeMath.delta(e.x - downX, e.y - downY,
                            dp(72f).toFloat(), rtl = !L10n.isEn)
                        if (delta != 0 && groupTitle == null) {
                            val next = (tab + delta).coerceIn(0, tabNames.size - 1)
                            if (next != tab) {
                                suppressRowClickUntil = System.currentTimeMillis() + 350
                                tab = next
                                renderTabs()
                                renderList(animate = true,
                                    fromXDp = delta * if (L10n.isEn) 36f else -36f)
                            }
                        }
                    }
                }
                return false
            }
            override fun onTouchEvent(rv: RecyclerView, e: android.view.MotionEvent) {}
            override fun onRequestDisallowInterceptTouchEvent(disallow: Boolean) {}
        })
    }

    private fun refreshLayoutButton() {
        if (!::layoutButton.isInitialized) return
        val grid = prefs.musicLayoutMode == LibraryBrowse.LAYOUT_GRID
        layoutButton.setImageDrawable(icon(
            if (grid) R.drawable.ic_grid else R.drawable.ic_list, Palette.text))
        layoutButton.contentDescription = L10n.t(
            if (grid) "چینش موسیقی: دو ستونه" else "چینش موسیقی: لیست")
    }

    /** چیدمان لیست؛ بخش‌های خانهٔ موسیقی در حالت گرید تمام‌عرض‌اند */
    private fun musicLayoutManager(): RecyclerView.LayoutManager =
        if (prefs.musicLayoutMode == LibraryBrowse.LAYOUT_GRID)
            GridLayoutManager(this, 2).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int): Int =
                        if (::adapter.isInitialized && adapter.isHomeRow(position)) 2 else 1
                }
            }
        else LinearLayoutManager(this)

    private fun applyLayoutManager() {
        if (!::listView.isInitialized) return
        listView.layoutManager = musicLayoutManager()
    }

    private fun toggleSearch() {
        val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
            as android.view.inputmethod.InputMethodManager
        if (searchField.visibility == View.VISIBLE) {
            imm.hideSoftInputFromWindow(searchField.windowToken, 0)
            searchField.clearFocus()
            Motion.expandCollapse(searchField, open = false,
                onClosed = { searchField.setText("") })
        } else {
            Motion.expandCollapse(searchField, open = true, onOpened = {
                searchField.requestFocus()
                imm.showSoftInput(searchField,
                    android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            })
        }
        AppLog.i("Motion", "نوار جستجوی موسیقی جابه‌جا شد")
    }

    private val tabNames = listOf("خانه", "آهنگ‌ها", "علاقه‌مندی‌ها", "آلبوم‌ها", "هنرمندان", "پوشه‌ها", "پلی‌لیست‌ها")

    private fun renderTabs() {
        tabsRow.removeAllViews()
        tabNames.forEachIndexed { i, name ->
            val selected = tab == i && groupTitle == null
            tabsRow.addView(label(name, 13.5f,
                if (selected) Palette.ink else Palette.text, bold = selected).apply {
                background = if (selected) roundedBg(Palette.mustardBright, 999f, this@MusicActivity)
                    else glassBg(this@MusicActivity, 999f)
                setPadding(dp(14f), dp(7f), dp(14f), dp(7f))
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8f) }
                isClickable = true
                Motion.pressable(this, 0.94f)
                setOnClickListener {
                    if (tab == i && groupTitle == null) { Motion.pop(this, 1.06f); return@setOnClickListener }
                    Motion.pop(this, 1.06f)
                    val dir = if (i > tab) 1 else -1
                    tab = i; groupTitle = null
                    renderTabs()
                    renderList(animate = true,
                        fromXDp = dir * if (L10n.isEn) 36f else -36f)
                }
            })
        }
    }

    // ---------- بارگذاری و فهرست ----------

    private fun ensurePermissionAndLoad() {
        val perm = MusicLibrary.permission()
        val needed = mutableListOf<String>()
        if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) needed.add(perm)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED) {
            needed.add(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isEmpty()) loadSongs() else requestPermissions(needed.toTypedArray(), 41)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (code == 41) {
            if (checkSelfPermission(MusicLibrary.permission()) ==
                PackageManager.PERMISSION_GRANTED) loadSongs()
            else {
                emptyLabel.text = L10n.t("دسترسی به موسیقی داده نشد؛ از تنظیمات گوشی اجازهٔ فایل‌های صوتی را بده.")
                emptyLabel.visibility = View.VISIBLE
            }
        }
    }

    private fun loadSongs() {
        io.execute {
            val loaded = MusicLibrary.query(this)
            runOnUiThread {
                songs = loaded
                MusicPlayer.register(loaded)
                AppLog.i("Music", "کتابخانهٔ موسیقی: ${loaded.size} آهنگ")
                renderList()
                refreshPlaybackUi()
            }
        }
    }

    private fun filtered(list: List<Song>): List<Song> =
        if (searchQuery.isBlank()) list else list.filter {
            it.title.contains(searchQuery, true) ||
            it.artist.contains(searchQuery, true) ||
            it.album.contains(searchQuery, true)
        }

    private sealed class Row
    private data class SongRow(val song: Song, val context: List<Song>) : Row()
    private data class GroupRow(val title: String, val subtitle: String,
                                val iconRes: Int, val songs: List<Song>,
                                val playlist: Playlist? = null,
                                val isArtist: Boolean = false) : Row()
    /** بخش‌های خانهٔ موسیقی در زبانهٔ Home (0.0.29) */
    private object HomeRow : Row()

    private fun renderList(animate: Boolean = false, fromXDp: Float = 0f) {
        if (!::adapter.isInitialized) return
        eqViews.clear(); progressFills.clear()
        renderContinue()
        renderFeatured()
        val rows = mutableListOf<Row>()
        when {
            groupTitle != null -> {
                val list = filtered(MusicSort.sort(groupSongs, prefs.musicSort))
                rows.addAll(list.map { SongRow(it, list) })
            }
            tab == TAB_HOME -> {
                // خانهٔ موسیقی (0.0.29): فقط کارت‌های پلی‌لیست،
                // ایستگاه‌های محلی و ورودی چارت؛ فهرست آهنگ‌ها در
                // زبانهٔ Songs است تا آن صفحه شلوغ نباشد
                if (songs.isNotEmpty()) rows.add(HomeRow)
            }
            tab == TAB_SONGS -> {
                val list = filtered(MusicSort.sort(songs, prefs.musicSort))
                rows.addAll(list.map { SongRow(it, list) })
            }
            tab == TAB_FAVORITES -> {
                val list = filtered(MusicSort.sort(
                    songs.filter { store.favorites.contains(it.id) }, prefs.musicSort))
                rows.addAll(list.map { SongRow(it, list) })
            }
            tab == TAB_ALBUMS -> songs.groupBy { it.album }.entries
                .sortedBy { it.key.lowercase() }
                .filter { searchQuery.isBlank() || it.key.contains(searchQuery, true) }
                .forEach { (album, list) -> rows.add(GroupRow(album,
                    "${list.first().artist} • ${list.size} آهنگ", R.drawable.ic_album, list)) }
            tab == TAB_ARTISTS -> songs.groupBy { it.artist }.entries
                .sortedBy { it.key.lowercase() }
                .filter { searchQuery.isBlank() || it.key.contains(searchQuery, true) }
                .forEach { (artist, list) -> rows.add(GroupRow(artist,
                    "${list.size} آهنگ", R.drawable.ic_artist, list,
                    isArtist = true)) }
            tab == TAB_FOLDERS -> songs.groupBy { it.folder }.entries
                .sortedBy { it.key.lowercase() }
                .filter { searchQuery.isBlank() || it.key.contains(searchQuery, true) }
                .forEach { (folder, list) -> rows.add(GroupRow(folder,
                    "${list.size} آهنگ", R.drawable.ic_folder, list)) }
            tab == TAB_PLAYLISTS -> {
                for (p in store.playlists) {
                    val list = p.songIds.mapNotNull { id -> songs.firstOrNull { it.id == id } }
                    rows.add(GroupRow(p.name, "${list.size} آهنگ",
                        R.drawable.ic_playlist, list, p))
                }
            }
        }
        adapter.submit(rows)
        if (animate) Motion.fadeSlideIn(listView,
            fromXDp = fromXDp, fromYDp = if (fromXDp == 0f) 16f else 0f, dur = 240)
        emptyLabel.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        if (rows.isEmpty()) emptyLabel.text = L10n.t(when {
            tab == TAB_FAVORITES && groupTitle == null -> "هنوز آهنگی را به علاقه‌مندی‌ها اضافه نکرده‌ای؛ روی قلب کنار آهنگ بزن."
            tab == TAB_PLAYLISTS && groupTitle == null -> "هنوز پلی‌لیستی نساخته‌ای؛ از منوی هر آهنگ «افزودن به پلی‌لیست» را بزن."
            songs.isEmpty() -> "آهنگی روی گوشی پیدا نشد."
            else -> "نتیجه‌ای نیست"
        })
    }


    // ---------- اسلایدر پارالاکس آلبوم‌های برگزیده (۱٫۱۵٫۰، Inspora) ----------

    private fun renderFeatured() {
        if (!::featuredBox.isInitialized) return
        val albums = FeaturedAlbums.pick(songs, store.favorites)
        // اسلایدر آلبوم برگزیده در زبانهٔ آلبوم‌ها می‌ماند
        val show = groupTitle == null && searchQuery.isBlank() &&
            tab == TAB_ALBUMS && albums.size >= 2
        if (!show) {
            featuredBox.visibility = View.GONE
            featuredSignature = ""
            return
        }
        featuredBox.visibility = View.VISIBLE
        val signature = albums.joinToString("|") {
            it.title + ":" + it.songs.size + ":" +
                if (FeaturedAlbums.allFavorite(it, store.favorites)) "1" else "0"
        } + "#" + UiStyles.current.id + Palette.isDark + L10n.isEn
        if (signature == featuredSignature && featuredBox.childCount > 0) return
        featuredSignature = signature
        featuredCount = albums.size
        featuredIndex = featuredIndex.coerceIn(0, albums.size - 1)
        featuredBox.removeAllViews()

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            setPadding(0, dp(2f), 0, dp(8f))
        }
        header.addView(label("گردآوری منتخب", 16f, Palette.text, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        val indexLabel = label(ParallaxGeometry.indexLabel(featuredIndex, albums.size),
            12.5f, Palette.textDim, bold = true, translate = false).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            textDirection = View.TEXT_DIRECTION_LTR
        }
        header.addView(indexLabel)
        featuredBox.addView(header)

        val screenW = resources.displayMetrics.widthPixels
        val cardW = (screenW * 0.78f).toInt()
        val cardH = dp(188f)
        val sidePad = ((screenW - cardW) / 2 - dp(16f)).coerceAtLeast(dp(4f))
        val carousel = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MusicActivity,
                LinearLayoutManager.HORIZONTAL, false)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            clipToPadding = false
            clipChildren = false
            setPadding(sidePad, dp(6f), sidePad, dp(10f))
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(-1, cardH + dp(16f))
            contentDescription = L10n.t("برای دیدن آلبوم‌های بیشتر بکشید")
        }
        carousel.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = albums.size
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
                object : RecyclerView.ViewHolder(FrameLayout(parent.context)) {}
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val card = holder.itemView as FrameLayout
                card.removeAllViews()
                card.layoutParams = RecyclerView.LayoutParams(cardW, cardH).apply {
                    marginStart = dp(6f); marginEnd = dp(6f)
                }
                buildFeaturedCard(card, albums[position])
            }
        }
        androidx.recyclerview.widget.LinearSnapHelper().attachToRecyclerView(carousel)
        fun applyParallax() {
            val center = carousel.width / 2f
            var bestPos = featuredIndex; var bestDist = Float.MAX_VALUE
            for (i in 0 until carousel.childCount) {
                val child = carousel.getChildAt(i)
                val childCenter = child.left + child.width / 2f
                val offset = if (cardW > 0) (childCenter - center) / cardW else 0f
                val t = ParallaxGeometry.transform(offset, Motion.enabled(this))
                child.scaleX = t.scale; child.scaleY = t.scale
                child.alpha = t.alpha
                child.translationY = dp(t.translationYDp).toFloat()
                (child as? FrameLayout)?.getChildAt(0)?.translationX =
                    dp(t.coverShiftDp).toFloat()
                val pos = carousel.getChildAdapterPosition(child)
                if (pos >= 0 && kotlin.math.abs(offset) < bestDist) {
                    bestDist = kotlin.math.abs(offset); bestPos = pos
                }
            }
            if (bestPos != featuredIndex) {
                featuredIndex = bestPos
                indexLabel.text = ParallaxGeometry.indexLabel(featuredIndex, albums.size)
            }
        }
        carousel.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) = applyParallax()
        })
        featuredBox.addView(carousel)
        if (featuredIndex > 0) carousel.post {
            (carousel.layoutManager as LinearLayoutManager)
                .scrollToPositionWithOffset(featuredIndex, 0)
            carousel.post { applyParallax() }
        } else carousel.post { applyParallax() }
        featuredBox.addView(label("برای دیدن آلبوم‌های بیشتر بکشید", 11.5f,
            Palette.textDim).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(0, dp(2f), 0, dp(10f))
        })
    }

    private fun buildFeaturedCard(card: FrameLayout, album: FeaturedAlbums.Album) {
        val radius = WinUi.radiusFor(20f)
        card.background = roundedBg(Palette.teal, radius, this, Palette.glassBorder)
        card.clipToOutline = true
        card.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        card.elevation = dp(8f).toFloat()
        card.isClickable = true
        Motion.pressable(card, 0.98f)
        card.setOnClickListener {
            groupTitle = album.title; groupSongs = album.songs
            renderTabs()
            renderList(animate = true, fromXDp = if (L10n.isEn) 36f else -36f)
        }
        // کاور تمام‌کارت با جابه‌جایی پارالاکس (فرزند اول کارت)
        val cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(-1, -1)
            setImageDrawable(icon(R.drawable.ic_album, Palette.mustardBright))
            setPadding(dp(56f), dp(56f), dp(56f), dp(56f))
        }
        card.addView(cover)
        val first = album.songs.firstOrNull()
        if (first != null) io.execute {
            val bmp = CoverCache.get(this, first, dp(320f))
            if (bmp != null) runOnUiThread {
                cover.setPadding(0, 0, 0, 0)
                cover.setImageBitmap(bmp)
            }
        }
        // پردهٔ گرادیانی پایین برای خوانایی متن روی کاور (کنتراست تضمین‌شده)
        card.addView(View(this).apply {
            background = gradientBg(intArrayOf(0x00000000, 0x66000000, 0xE6000000.toInt()),
                radius, this@MusicActivity,
                GradientDrawable.Orientation.TOP_BOTTOM)
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        })
        val badge = label("آلبوم برگزیده", 11.5f, Palette.ink, bold = true).apply {
            background = roundedBg(Palette.mustardBright, 999f, this@MusicActivity)
            setPadding(dp(9f), dp(3f), dp(9f), dp(3f))
            layoutParams = FrameLayout.LayoutParams(-2, -2,
                Gravity.TOP or if (L10n.isEn) Gravity.START else Gravity.END).apply {
                setMargins(dp(12f), dp(12f), dp(12f), 0)
            }
        }
        card.addView(badge)
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            setPadding(dp(14f), 0, dp(14f), dp(12f))
            layoutParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
        }
        bottom.addView(label(album.title, 20f, Color.WHITE, bold = true,
            translate = false).singleLineAutoSize(20f))
        bottom.addView(label("${album.artist} • ${album.songs.size} آهنگ", 12.5f,
            Color.parseColor("#E8F2F0"), translate = false).singleLineAutoSize())
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            setPadding(0, dp(8f), 0, 0)
        }
        val playBtn = iconButton(R.drawable.ic_play, 48f, 26f, Palette.ink,
            bg = ripple(this, roundedBg(Palette.mustardBright, 999f, this), 999f)) {
            val list = MusicSort.sort(album.songs, prefs.musicSort)
            MusicPlayer.playQueue(this, list, 0)
            openNowPlaying(card)
        }.apply {
            contentDescription = L10n.t("پخش آلبوم")
            layoutParams = LinearLayout.LayoutParams(dp(48f), dp(48f))
        }
        actions.addView(playBtn)
        val allFav = FeaturedAlbums.allFavorite(album, store.favorites)
        lateinit var favBtn: ImageView
        favBtn = iconButton(R.drawable.ic_heart, 44f, 22f,
            if (allFav) Color.parseColor("#FF6B81") else Color.WHITE,
            bg = ripple(this, roundedBg(0x66000000, 999f, this), 999f)) {
            val target = !FeaturedAlbums.allFavorite(album, store.favorites)
            album.songs.forEach { s ->
                if (store.favorites.contains(s.id) != target) store.toggleFavorite(s.id)
            }
            Motion.pop(favBtn, 1.35f)
            featuredSignature = ""
            renderFeatured()
            if (tab == TAB_FAVORITES) renderList()
        }.apply {
            contentDescription = L10n.t(
                if (allFav) "حذف آلبوم از علاقه‌مندی‌ها" else "افزودن آلبوم به علاقه‌مندی‌ها")
            layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f))
                .apply { marginStart = dp(10f) }
        }
        actions.addView(favBtn)
        bottom.addView(actions)
        card.addView(bottom)
    }

    private fun renderContinue() {
        // کارت «ادامهٔ پخش» بالای فهرست حذف شد (۱٫۱۰٫۸، درخواست مرتضی)؛
        // مینی‌پلیر شناور برای ادامهٔ پخش کافی است
        if (::continueBox.isInitialized) continueBox.removeAllViews()
    }

    private fun resumeLast(last: Song) {
        val queue = store.lastQueueIds.mapNotNull { id -> songs.firstOrNull { it.id == id } }
            .ifEmpty { listOf(last) }
        val idx = queue.indexOfFirst { it.id == last.id }.coerceAtLeast(0)
        MusicPlayer.playQueue(this, queue, idx, store.lastPositionMs)
        openNowPlaying()
    }

    private fun coverView(song: Song, sizeDp: Float, fillWidth: Boolean = false): ImageView {
        val iv = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                if (fillWidth) -1 else dp(sizeDp), dp(sizeDp))
            scaleType = ImageView.ScaleType.CENTER_CROP
            // شعاع کاور هم‌خانواده با کارت/کپسول گرد (۱٫۱۵٫۲)
            background = roundedBgExact(Palette.teal,
                MiniPlayerLayout.coverRadiusDp(sizeDp), this@MusicActivity)
            roundedClip(MiniPlayerLayout.coverRadiusDp(sizeDp))
            setImageDrawable(icon(R.drawable.ic_music, Palette.mustardBright))
            setPadding(dp(sizeDp * 0.24f), dp(sizeDp * 0.24f),
                dp(sizeDp * 0.24f), dp(sizeDp * 0.24f))
        }
        io.execute {
            val bmp = CoverCache.get(this, song, dp(sizeDp))
            if (bmp != null) runOnUiThread {
                iv.setPadding(0, 0, 0, 0)
                iv.setImageBitmap(bmp)
            }
        }
        return iv
    }

    private inner class MusicAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var rows: List<Row> = emptyList()
        fun submit(r: List<Row>) { rows = r; notifyDataSetChanged() }
        fun isHomeRow(position: Int): Boolean = rows.getOrNull(position) is HomeRow
        override fun getItemCount() = rows.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v = LinearLayout(parent.context).apply {
                layoutDirection = L10n.dir
                layoutParams = RecyclerView.LayoutParams(-1, -2)
            }
            return object : RecyclerView.ViewHolder(v) {}
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val v = holder.itemView as LinearLayout
            v.removeAllViews()
            val grid = prefs.musicLayoutMode == LibraryBrowse.LAYOUT_GRID
            v.layoutParams = RecyclerView.LayoutParams(-1, -2).apply {
                if (grid) {
                    marginStart = dp(3f); marginEnd = dp(3f); bottomMargin = dp(8f)
                } else bottomMargin = dp(6f)
            }
            when (val row = rows[position]) {
                is HomeRow -> bindHomeSections(v)
                is SongRow -> if (grid) bindSongGrid(v, row) else bindSong(v, row)
                is GroupRow -> if (grid) bindGroupGrid(v, row) else bindGroup(v, row)
            }
        }
    }

    /** نشانگر اکولایزر متحرک + نوار پیشرفت آهنگ جاری در ردیف (۱٫۱۰٫۱۰) */
    private fun nowPlayingIndicator(endGapDp: Float = 2f): NowPlayingBarsView =
        NowPlayingBarsView(this, Palette.mustardBright).apply {
            layoutParams = LinearLayout.LayoutParams(dp(18f), dp(16f))
                .apply { marginStart = dp(6f); marginEnd = dp(endGapDp) }
            setPlaying(MusicPlayer.player?.isPlaying == true)
            if (eqViews.size > 60) eqViews.removeAt(0)
            eqViews.add(this)
        }

    /** نوار پیشرفت باریک زیر ردیف آهنگ جاری؛ پرشدن چپ‌به‌راست مثل سیک‌بار */
    private fun rowProgressBar(): FrameLayout {
        val track = FrameLayout(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = roundedBg(withAlpha(Palette.text, 0x2E), 999f, this@MusicActivity)
            layoutParams = LinearLayout.LayoutParams(-1, dp(3f))
                .apply { topMargin = dp(7f) }
        }
        val fill = View(this).apply {
            background = roundedBg(Palette.mustardBright, 999f, this@MusicActivity)
            layoutParams = FrameLayout.LayoutParams(-1, -1)
            scaleX = currentProgressFraction()
            post { pivotX = 0f }
        }
        track.addView(fill)
        if (progressFills.size > 60) progressFills.removeAt(0)
        progressFills.add(fill)
        return track
    }

    private fun currentProgressFraction(): Float {
        val player = MusicPlayer.player ?: return 0f
        val dur = player.duration
        return if (dur > 0) (player.currentPosition.toFloat() / dur).coerceIn(0f, 1f) else 0f
    }

    private fun bindSong(v: LinearLayout, row: SongRow) {
        val song = row.song
        val isCurrent = MusicPlayer.currentSong()?.id == song.id
        v.orientation = LinearLayout.HORIZONTAL
        v.gravity = Gravity.CENTER_VERTICAL
        v.setOnLongClickListener { songMenu(song); true }
        v.background = ripple(this,
            if (isCurrent) roundedBg(withAlpha(Palette.teal, 0x66), WinUi.CARD_RADIUS, this)
            else glassBg(this), WinUi.CARD_RADIUS)
        v.setPadding(dp(10f), dp(8f), dp(6f), dp(8f))
        v.isClickable = true
        Motion.pressable(v, 0.98f)
        v.setOnClickListener {
            if (System.currentTimeMillis() < suppressRowClickUntil) return@setOnClickListener
            MusicPlayer.playQueue(this, row.context,
                row.context.indexOfFirst { it.id == song.id }.coerceAtLeast(0))
            // ۱٫۱۵٫۱: لمس آهنگ صفحهٔ پخش را هم باز می‌کند (قبلاً فقط
            // پخش شروع می‌شد و صفحه باز نمی‌شد؛ لاگ ۱٫۱۵٫۰ همین را نشان داد)
            openNowPlaying(v)
        }
        v.addView(coverView(song, 48f))
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(dp(12f), 0, dp(8f), 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        texts.addView(label(song.title, 14.5f,
            if (isCurrent) Palette.mustardBright else Palette.text,
            bold = isCurrent, translate = false).singleLineAutoSize())
        texts.addView(label("${song.artist} • ${TimeFmt.format(song.durationMs)}",
            12.5f, Palette.textDim, translate = false).singleLineAutoSize())
        if (isCurrent) texts.addView(rowProgressBar())
        v.addView(texts)
        if (isCurrent) v.addView(nowPlayingIndicator())
        val fav = store.favorites.contains(song.id)
        lateinit var favBtn: ImageView
        favBtn = iconButton(R.drawable.ic_heart, 40f, 20f,
            if (fav) Color.parseColor("#FF6B81") else Palette.textFaint,
            bg = ripple(this, roundedBg(Color.TRANSPARENT, 999f, this), 999f)) {
            store.toggleFavorite(song.id)
            favBtn.setImageDrawable(icon(R.drawable.ic_heart,
                if (store.favorites.contains(song.id)) Color.parseColor("#FF6B81")
                else Palette.textFaint))
            Motion.pop(favBtn, 1.35f)
            if (tab == TAB_FAVORITES && groupTitle == null)
                favBtn.postDelayed({ renderList(animate = true) }, 200)
        }.apply { layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f)) }
        v.addView(favBtn)
        lateinit var moreBtn: ImageView
        moreBtn = iconButton(R.drawable.ic_more, 40f, 20f, Palette.textDim,
            bg = ripple(this, roundedBg(Color.TRANSPARENT, 999f, this), 999f)) {
            Motion.pop(moreBtn, 1.15f); songMenu(song, moreBtn)
        }.apply { layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f)) }
        v.addView(moreBtn)
    }

    private fun bindGroup(v: LinearLayout, row: GroupRow) {
        v.orientation = LinearLayout.HORIZONTAL
        v.gravity = Gravity.CENTER_VERTICAL
        if (row.playlist != null) v.setOnLongClickListener {
            playlistMenu(row.playlist); true
        } else v.setOnLongClickListener(null)
        v.background = ripple(this, glassBg(this), WinUi.CARD_RADIUS)
        v.setPadding(dp(12f), dp(10f), dp(8f), dp(10f))
        v.isClickable = true
        Motion.pressable(v, 0.98f)
        v.setOnClickListener {
            if (System.currentTimeMillis() < suppressRowClickUntil) return@setOnClickListener
            if (row.songs.isEmpty()) {
                toast("این پلی‌لیست خالی است")
            } else if (row.isArtist) {
                // 0.0.28: هنرمند صفحهٔ تمام‌صفحهٔ خودش را دارد
                openArtistPage(row.title, row.songs)
            } else {
                groupTitle = row.title; groupSongs = row.songs
                renderTabs()
                renderList(animate = true, fromXDp = if (L10n.isEn) 36f else -36f)
            }
        }
        val first = row.songs.firstOrNull()
        if (first != null && row.playlist == null) v.addView(coverView(first, 48f))
        else v.addView(ImageView(this).apply {
            setImageDrawable(icon(row.iconRes, Palette.tealGlow))
            background = roundedBg(withAlpha(Palette.teal, 0x40), WinUi.CARD_RADIUS, this@MusicActivity)
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
            layoutParams = LinearLayout.LayoutParams(dp(48f), dp(48f))
        })
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(dp(12f), 0, dp(8f), 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        texts.addView(label(row.title, 15f, Palette.text, bold = true,
            translate = false).singleLineAutoSize())
        texts.addView(label(row.subtitle, 12.5f, Palette.textDim, translate = false))
        v.addView(texts)
        if (row.playlist != null) {
            v.addView(iconButton(R.drawable.ic_more, 40f, 20f, Palette.textDim,
                bg = ripple(this, roundedBg(Color.TRANSPARENT, 999f, this), 999f)) {
                playlistMenu(row.playlist)
            }.apply { layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f)) })
        }
        v.addView(ImageView(this).apply {
            setImageDrawable(icon(R.drawable.ic_chevron, Palette.textFaint))
            layoutParams = LinearLayout.LayoutParams(dp(20f), dp(20f))
        })
    }

    /** کارت دو ستونهٔ آهنگ (۱٫۱۰٫۶): کاور بالا، عنوان و هنرمند پایین */
    private fun bindSongGrid(v: LinearLayout, row: SongRow) {
        val song = row.song
        val isCurrent = MusicPlayer.currentSong()?.id == song.id
        v.orientation = LinearLayout.VERTICAL
        v.gravity = Gravity.START
        v.background = ripple(this,
            if (isCurrent) roundedBg(withAlpha(Palette.teal, 0x66), WinUi.CARD_RADIUS, this)
            else glassBg(this), WinUi.CARD_RADIUS)
        v.setPadding(dp(10f), dp(10f), dp(10f), dp(6f))
        v.isClickable = true
        Motion.pressable(v, 0.97f)
        v.setOnClickListener {
            if (System.currentTimeMillis() < suppressRowClickUntil) return@setOnClickListener
            MusicPlayer.playQueue(this, row.context,
                row.context.indexOfFirst { it.id == song.id }.coerceAtLeast(0))
            // ۱٫۱۵٫۱: لمس آهنگ صفحهٔ پخش را هم باز می‌کند (قبلاً فقط
            // پخش شروع می‌شد و صفحه باز نمی‌شد؛ لاگ ۱٫۱۵٫۰ همین را نشان داد)
            openNowPlaying(v)
        }
        v.setOnLongClickListener { songMenu(song); true }
        v.addView(coverView(song, 148f, fillWidth = true))
        v.addView(label(song.title, 14.5f,
            if (isCurrent) Palette.mustardBright else Palette.text,
            bold = isCurrent, translate = false).apply {
            setPadding(0, dp(8f), 0, 0)
        }.singleLineAutoSize())
        v.addView(label("${song.artist} • ${TimeFmt.format(song.durationMs)}",
            12.5f, Palette.textDim, translate = false).singleLineAutoSize())
        if (isCurrent) v.addView(rowProgressBar())
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        val fav = store.favorites.contains(song.id)
        lateinit var favBtn: ImageView
        favBtn = iconButton(R.drawable.ic_heart, 40f, 20f,
            if (fav) Color.parseColor("#FF6B81") else Palette.textFaint,
            bg = ripple(this, roundedBg(Color.TRANSPARENT, 999f, this), 999f)) {
            store.toggleFavorite(song.id)
            favBtn.setImageDrawable(icon(R.drawable.ic_heart,
                if (store.favorites.contains(song.id)) Color.parseColor("#FF6B81")
                else Palette.textFaint))
            Motion.pop(favBtn, 1.35f)
            if (tab == TAB_FAVORITES && groupTitle == null)
                favBtn.postDelayed({ renderList(animate = true) }, 200)
        }.apply { layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f)) }
        if (isCurrent) actions.addView(nowPlayingIndicator())
        actions.addView(favBtn)
        lateinit var moreBtn: ImageView
        moreBtn = iconButton(R.drawable.ic_more, 40f, 20f, Palette.textDim,
            bg = ripple(this, roundedBg(Color.TRANSPARENT, 999f, this), 999f)) {
            Motion.pop(moreBtn, 1.15f); songMenu(song, moreBtn)
        }.apply { layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f)) }
        actions.addView(moreBtn)
        v.addView(actions)
    }

    /** کارت دو ستونهٔ گروه (آلبوم/هنرمند/پوشه/پلی‌لیست، ۱٫۱۰٫۶) */
    private fun bindGroupGrid(v: LinearLayout, row: GroupRow) {
        v.orientation = LinearLayout.VERTICAL
        v.gravity = Gravity.START
        v.background = ripple(this, glassBg(this), WinUi.CARD_RADIUS)
        v.setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
        v.isClickable = true
        Motion.pressable(v, 0.97f)
        v.setOnClickListener {
            if (System.currentTimeMillis() < suppressRowClickUntil) return@setOnClickListener
            if (row.songs.isEmpty()) toast("این پلی‌لیست خالی است")
            else if (row.isArtist) openArtistPage(row.title, row.songs)
            else {
                groupTitle = row.title; groupSongs = row.songs
                renderTabs()
                renderList(animate = true, fromXDp = if (L10n.isEn) 36f else -36f)
            }
        }
        if (row.playlist != null) v.setOnLongClickListener {
            playlistMenu(row.playlist); true
        } else v.setOnLongClickListener(null)
        val first = row.songs.firstOrNull()
        if (first != null && row.playlist == null) v.addView(coverView(first, 148f, fillWidth = true))
        else v.addView(ImageView(this).apply {
            setImageDrawable(icon(row.iconRes, Palette.tealGlow))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            background = roundedBg(withAlpha(Palette.teal, 0x40), WinUi.CARD_RADIUS, this@MusicActivity)
            setPadding(dp(42f), dp(42f), dp(42f), dp(42f))
            layoutParams = LinearLayout.LayoutParams(-1, dp(148f))
        })
        v.addView(label(row.title, 15f, Palette.text, bold = true,
            translate = false).apply {
            setPadding(0, dp(8f), 0, 0)
        }.singleLineAutoSize())
        val subRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        subRow.addView(label(row.subtitle, 12.5f, Palette.textDim, translate = false)
            .apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) })
        if (row.playlist != null) {
            subRow.addView(iconButton(R.drawable.ic_more, 40f, 20f, Palette.textDim,
                bg = ripple(this, roundedBg(Color.TRANSPARENT, 999f, this), 999f)) {
                playlistMenu(row.playlist)
            }.apply { layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f)) })
        }
        v.addView(subRow)
    }

    // ---------- خانهٔ موسیقی، هنرمند، چارت و صف پخش (0.0.28) ----------

    private fun songCountLabel(n: Int): String =
        if (L10n.isEn) "$n songs" else "$n آهنگ"

    private fun playCountLabel(n: Int): String =
        if (L10n.isEn) "$n plays" else "$n پخش"

    /** شمارهٔ رتبه با رقم فارسی در رابط فارسی، مثل کانسپت چارت */
    private fun rankLabel(rank: Int): String =
        if (L10n.isEn) rank.toString()
        else rank.toString().map { c -> '۰' + (c - '0') }.joinToString("")

    private fun paletteCardColors(): List<Int> = listOf(
        Palette.teal, Palette.mustard, Palette.tealBright,
        Palette.petrolLight, Palette.mustardBright, Palette.tealGlow)

    private fun glassCircleButton(iconRes: Int, sizeDp: Float, iconDp: Float,
                                  tint: Int = Color.WHITE,
                                  onClick: () -> Unit): ImageView =
        iconButton(iconRes, sizeDp, iconDp, tint,
            bg = ripple(this, roundedBg(0x59000000, 999f, this, Palette.glassBorder), 999f),
            onClick = onClick).apply {
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        }

    private fun openSearch() {
        if (::searchField.isInitialized &&
            searchField.visibility != View.VISIBLE) toggleSearch()
        else if (::searchField.isInitialized) searchField.requestFocus()
        if (::listView.isInitialized) listView.scrollToPosition(0)
    }

    private fun goToTab(target: Int) {
        tab = target; groupTitle = null
        renderTabs()
        renderList(animate = true,
            fromXDp = if (L10n.isEn) 36f else -36f)
        listView.scrollToPosition(0)
    }

    private fun sectionHeader(title: String, subtitle: String? = null,
                              actionTitle: String? = null,
                              onAction: (() -> Unit)? = null): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            setPadding(0, dp(6f), 0, dp(10f))
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
        }
        row.addView(label(title, 17f, Palette.text, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }.singleLineAutoSize(17f))
        if (actionTitle != null && onAction != null) {
            row.addView(label(actionTitle, 12.5f,
                Contrast.ensure(Palette.tealGlow, Palette.petrolDeep),
                bold = true).apply {
                setPadding(dp(10f), dp(6f), dp(2f), dp(6f))
                isClickable = true
                Motion.pressable(this, 0.94f)
                setOnClickListener { onAction() }
            })
        }
        box.addView(row)
        if (subtitle != null) box.addView(label(subtitle, 12.5f, Palette.textDim)
            .apply { setPadding(0, dp(2f), 0, 0) })
        return box
    }

    private fun horizontalCards(cards: List<View>): HorizontalScrollView {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = L10n.dir
            setPadding(0, dp(2f), 0, dp(6f))
        }
        cards.forEachIndexed { i, card ->
            (card.layoutParams as? LinearLayout.LayoutParams)?.apply {
                if (i > 0) marginStart = dp(12f)
            }
            row.addView(card)
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutDirection = L10n.dir
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(-1, -2)
                .apply { bottomMargin = dp(14f) }
            addView(row)
        }
    }

    /** کاور تمام‌کارت با محو گرادیانی؛ متن سفید رویش کنتراست دارد */
    private fun cardCoverLayer(card: FrameLayout, song: Song?, radius: Float,
                               iconRes: Int) {
        val cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(-1, -1)
            alpha = 0.5f
            setImageDrawable(icon(iconRes, Color.WHITE))
            setPadding(dp(44f), dp(44f), dp(44f), dp(44f))
        }
        card.addView(cover)
        if (song != null) io.execute {
            val bmp = CoverCache.get(this, song, dp(320f))
            if (bmp != null) runOnUiThread {
                cover.setPadding(0, 0, 0, 0)
                cover.setImageBitmap(bmp)
            }
        }
        card.addView(View(this).apply {
            background = gradientBg(
                intArrayOf(0x33000000, 0x00000000, 0xB3000000.toInt(),
                    0xE6000000.toInt()),
                radius, this@MusicActivity,
                GradientDrawable.Orientation.TOP_BOTTOM)
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        })
    }

    private fun bindHomeSections(v: LinearLayout) {
        v.orientation = LinearLayout.VERTICAL
        v.setPadding(0, 0, 0, dp(4f))
        val counts = store.playCountsSnapshot()
        val signature = "${songs.size}|${store.playlists.joinToString(",") {
            "${it.id}:${it.name}:${it.songIds.size}" }}|${store.favorites.hashCode()}|" +
            "${counts.values.sum()}|${ChartRanking.rank(songs, counts, store.favorites, 1)
                .firstOrNull()?.id}|${UiStyles.current}|${Palette.teal}|" +
            "${Palette.isDark}|${L10n.isEn}"
        val cached = homeSectionsView
        if (cached != null && signature == homeSectionsSig) {
            (cached.parent as? ViewGroup)?.removeView(cached)
            v.addView(cached)
            return
        }
        homeSectionsSig = signature
        val sections = buildHomeSections(counts)
        homeSectionsView = sections
        v.addView(sections)
        Motion.staggerIn(sections, fromYDp = 14f)
    }

    private fun buildHomeSections(counts: Map<Long, Int>): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
        }
        // کارت‌های بزرگ پلی‌لیست واقعی کاربر (یا آلبوم/علاقه‌مندی واقعی)
        val cards = HomeCards.pick(store.playlists, songs, store.favorites)
        if (cards.isNotEmpty()) {
            val firstKind = cards.first().kind
            box.addView(sectionHeader(
                when (firstKind) {
                    HomeCards.Kind.PLAYLIST -> "پلی‌لیست‌های شما"
                    HomeCards.Kind.ALBUM -> "آلبوم‌های شما"
                    HomeCards.Kind.FAVORITES -> "علاقه‌مندی‌ها"
                },
                actionTitle = "مشاهده همه",
                onAction = {
                    goToTab(when (firstKind) {
                        HomeCards.Kind.PLAYLIST -> TAB_PLAYLISTS
                        HomeCards.Kind.ALBUM -> TAB_ALBUMS
                        HomeCards.Kind.FAVORITES -> TAB_FAVORITES
                    })
                }))
            box.addView(horizontalCards(cards.mapIndexed { i, card ->
                homeBigCard(card, i)
            }))
        }
        // ایستگاه‌های محلی: میکس‌های هوشمند واقعی روی گوشی
        val mixes = LocalMixes.build(songs, store.favorites, counts,
            shuffleSeed = System.currentTimeMillis())
        if (mixes.isNotEmpty()) {
            box.addView(sectionHeader("ایستگاه‌های محلی",
                subtitle = "میکس‌های هوشمند روی گوشی تو"))
            box.addView(horizontalCards(mixes.mapIndexed { i, mix ->
                stationCard(mix, i + 2)
            }))
        }
        // ورودی چارت محلی
        box.addView(chartEntryCard())
        return box
    }

    private fun homeBigCard(card: HomeCards.Card, index: Int): FrameLayout {
        val radius = WinUi.radiusFor(20f)
        val stops = CardGradients.stops(index, paletteCardColors())
        val frame = FrameLayout(this).apply {
            background = gradientBg(intArrayOf(stops.first, stops.second),
                radius, this@MusicActivity)
                .apply { setStroke(dp(1f), Palette.glassBorder) }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            elevation = dp(8f).toFloat()
            layoutParams = LinearLayout.LayoutParams(dp(158f), dp(200f))
            isClickable = true
            Motion.pressable(this, 0.97f)
            setOnClickListener { openHomeCard(card) }
        }
        cardCoverLayer(frame, card.songs.firstOrNull(), radius,
            when (card.kind) {
                HomeCards.Kind.PLAYLIST -> R.drawable.ic_playlist
                HomeCards.Kind.ALBUM -> R.drawable.ic_album
                HomeCards.Kind.FAVORITES -> R.drawable.ic_heart
            })
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            setPadding(dp(14f), 0, dp(14f), dp(12f))
            layoutParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
        }
        val title = if (card.kind == HomeCards.Kind.FAVORITES)
            L10n.t("علاقه‌مندی‌ها") else card.title
        bottom.addView(label(title, 19f, Color.WHITE, bold = true,
            translate = false).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.15f)
        })
        val subtitle = when (card.kind) {
            HomeCards.Kind.ALBUM ->
                "${card.songs.firstOrNull()?.artist ?: ""} • ${songCountLabel(card.songs.size)}"
            else -> songCountLabel(card.songs.size)
        }
        bottom.addView(label(subtitle, 12.5f,
            Contrast.ensure(Color.parseColor("#E8F2F0"), stops.second),
            translate = false).singleLineAutoSize())
        val playRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            setPadding(0, dp(9f), 0, 0)
        }
        playRow.addView(iconButton(R.drawable.ic_play, 46f, 25f, Palette.ink,
            bg = ripple(this, roundedBg(Palette.mustardBright, 999f, this), 999f)) {
            MusicPlayer.playQueue(this, card.songs, 0)
            openNowPlaying(frame)
        }.apply {
            contentDescription = L10n.t("پخش")
            layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f))
        })
        bottom.addView(playRow)
        frame.addView(bottom)
        return frame
    }

    private fun openHomeCard(card: HomeCards.Card) {
        when (card.kind) {
            HomeCards.Kind.PLAYLIST -> {
                tab = TAB_PLAYLISTS; groupTitle = card.title; groupSongs = card.songs
            }
            HomeCards.Kind.ALBUM -> {
                tab = TAB_ALBUMS; groupTitle = card.title; groupSongs = card.songs
            }
            HomeCards.Kind.FAVORITES -> {
                tab = TAB_FAVORITES; groupTitle = null
            }
        }
        renderTabs()
        renderList(animate = true, fromXDp = if (L10n.isEn) 36f else -36f)
        listView.scrollToPosition(0)
    }

    private fun stationCard(mix: LocalMixes.Mix, index: Int): FrameLayout {
        val radius = WinUi.radiusFor(20f)
        val stops = CardGradients.stops(index, paletteCardColors())
        val title = when (mix.kind) {
            LocalMixes.Kind.FAVORITES -> "میکس علاقه‌مندی‌ها"
            LocalMixes.Kind.RECENT -> "تازه‌افزوده‌ها"
            LocalMixes.Kind.MOST_PLAYED -> "پرپخش‌ترین‌ها"
            LocalMixes.Kind.SHUFFLE_ALL -> "پخش تصادفی همه"
        }
        val iconRes = when (mix.kind) {
            LocalMixes.Kind.FAVORITES -> R.drawable.ic_heart
            LocalMixes.Kind.RECENT -> R.drawable.ic_history
            LocalMixes.Kind.MOST_PLAYED -> R.drawable.ic_music
            LocalMixes.Kind.SHUFFLE_ALL -> R.drawable.ic_shuffle
        }
        fun playMix(frame: View) {
            val queue = if (mix.kind == LocalMixes.Kind.SHUFFLE_ALL)
                LocalMixes.shuffled(songs, System.currentTimeMillis())
            else mix.songs
            if (queue.isEmpty()) return
            MusicPlayer.playQueue(this, queue, 0)
            openNowPlaying(frame)
        }
        val frame = FrameLayout(this).apply {
            background = gradientBg(intArrayOf(stops.first, stops.second),
                radius, this@MusicActivity)
                .apply { setStroke(dp(1f), Palette.glassBorder) }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            elevation = dp(8f).toFloat()
            layoutParams = LinearLayout.LayoutParams(dp(138f), dp(158f))
            isClickable = true
            contentDescription = L10n.t(title)
            Motion.pressable(this, 0.97f)
            setOnClickListener { playMix(this) }
        }
        cardCoverLayer(frame, mix.songs.firstOrNull(), radius, iconRes)
        frame.addView(ImageView(this).apply {
            setImageDrawable(icon(iconRes, Color.WHITE))
            background = roundedBg(0x59000000, 999f, this@MusicActivity,
                Palette.glassBorder)
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            layoutParams = FrameLayout.LayoutParams(dp(42f), dp(42f),
                Gravity.TOP or if (L10n.isEn) Gravity.START else Gravity.END)
                .apply { setMargins(dp(12f), dp(12f), dp(12f), 0) }
        })
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            setPadding(dp(13f), 0, dp(13f), dp(12f))
            layoutParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
        }
        bottom.addView(label(title, 16f, Color.WHITE, bold = true).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.15f)
        })
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            setPadding(0, dp(7f), 0, 0)
        }
        row.addView(label(songCountLabel(mix.songs.size), 12.5f,
            Contrast.ensure(Color.parseColor("#E8F2F0"), stops.second),
            translate = false).apply {
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }.singleLineAutoSize())
        row.addView(iconButton(R.drawable.ic_play, 40f, 22f, Palette.ink,
            bg = ripple(this, roundedBg(Color.WHITE, 999f, this), 999f)) {
            playMix(frame)
        }.apply {
            contentDescription = L10n.t("پخش")
            layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f))
        })
        bottom.addView(row)
        frame.addView(bottom)
        return frame
    }

    private fun chartEntryCard(): LinearLayout {
        val radius = WinUi.radiusFor(20f)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            background = ripple(this@MusicActivity,
                gradientBg(intArrayOf(CardGradients.CHART_RED_TOP,
                    CardGradients.CHART_RED_BOTTOM), radius, this@MusicActivity)
                    .apply { setStroke(dp(1f), Palette.glassBorder) }, radius)
            elevation = dp(8f).toFloat()
            setPadding(dp(16f), dp(14f), dp(12f), dp(14f))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
                .apply { bottomMargin = dp(16f) }
            isClickable = true
            Motion.pressable(this, 0.98f)
            setOnClickListener { openChartPage() }
        }
        card.addView(ImageView(this).apply {
            setImageDrawable(icon(R.drawable.ic_music, Color.WHITE))
            background = roundedBg(0x40FFFFFF, 999f, this@MusicActivity,
                Palette.glassBorder)
            setPadding(dp(13f), dp(13f), dp(13f), dp(13f))
            layoutParams = LinearLayout.LayoutParams(dp(52f), dp(52f))
                .apply { marginEnd = dp(13f) }
        })
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        texts.addView(label("پرپخش‌ترین‌های شما", 17f, Color.WHITE, bold = true)
            .singleLineAutoSize(17f))
        texts.addView(label("چارت محلی • بر اساس پخش‌های خودت روی این گوشی",
            12.5f, Contrast.ensure(Color.parseColor("#FFD9DC"),
                CardGradients.CHART_RED_BOTTOM)).apply {
            maxLines = 2
            setPadding(0, dp(3f), 0, 0)
        })
        card.addView(texts)
        card.addView(ImageView(this).apply {
            setImageDrawable(icon(R.drawable.ic_chevron, Color.WHITE))
            layoutParams = LinearLayout.LayoutParams(dp(22f), dp(22f))
        })
        return card
    }

    /**
     * ردیف آهنگ صفحه‌های هنرمند/چارت/صف؛ روی کارت قرمز متن سفید و
     * روی شیشهٔ کتابخانه رنگ پالت، هر دو با کنتراست تضمین‌شده.
     */
    private fun pageSongRow(song: Song, context: List<Song>, subtitle: String,
                            rank: Int? = null, onRedCard: Boolean = false,
                            showFavorite: Boolean = false,
                            showPlayButton: Boolean = false,
                            showDuration: Boolean = false,
                            onTap: (() -> Unit)? = null): LinearLayout {
        val isCurrent = MusicPlayer.currentSong()?.id == song.id
        val titleColor = when {
            onRedCard -> Color.WHITE
            isCurrent -> Contrast.ensure(Palette.mustardBright, Palette.petrolDeep)
            else -> Palette.text
        }
        val subColor = if (onRedCard)
            Contrast.ensure(Color.parseColor("#FFD9DC"), CardGradients.CHART_RED_TOP)
        else Palette.textDim
        lateinit var row: LinearLayout
        row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            background = ripple(this@MusicActivity,
                when {
                    onRedCard && isCurrent ->
                        roundedBg(0x40FFFFFF, WinUi.CARD_RADIUS, this@MusicActivity,
                            Palette.glassBorder)
                    onRedCard ->
                        roundedBg(0x1FFFFFFF, WinUi.CARD_RADIUS, this@MusicActivity)
                    isCurrent -> roundedBg(withAlpha(Palette.teal, 0x66),
                        WinUi.CARD_RADIUS, this@MusicActivity)
                    else -> glassBg(this@MusicActivity)
                }, WinUi.CARD_RADIUS)
            setPadding(dp(10f), dp(8f), dp(8f), dp(8f))
            layoutParams = LinearLayout.LayoutParams(-1, -2)
                .apply { bottomMargin = dp(7f) }
            isClickable = true
            Motion.pressable(this, 0.98f)
            setOnClickListener {
                if (onTap != null) onTap()
                else {
                    MusicPlayer.playQueue(this@MusicActivity, context,
                        context.indexOfFirst { it.id == song.id }.coerceAtLeast(0))
                    openNowPlaying(row)
                }
            }
            setOnLongClickListener { songMenu(song); true }
        }
        if (rank != null) row.addView(label(rankLabel(rank), 15f,
            if (onRedCard) Color.WHITE
            else Contrast.ensure(Palette.mustardBright, Palette.petrolDeep),
            bold = true, translate = false).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(30f), -2)
        })
        row.addView(coverView(song, 48f))
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(dp(12f), 0, dp(8f), 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        texts.addView(label(song.title, 14.5f, titleColor, bold = isCurrent,
            translate = false).singleLineAutoSize())
        texts.addView(label(subtitle, 12.5f, subColor, translate = false)
            .singleLineAutoSize())
        if (isCurrent) texts.addView(rowProgressBar())
        row.addView(texts)
        if (isCurrent) row.addView(nowPlayingIndicator())
        if (showDuration) row.addView(label(TimeFmt.format(song.durationMs),
            12f, subColor, translate = false).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(dp(4f), 0, dp(4f), 0)
        })
        if (showFavorite) {
            val fav = store.favorites.contains(song.id)
            lateinit var favBtn: ImageView
            favBtn = iconButton(R.drawable.ic_heart, 40f, 20f,
                if (fav) Color.parseColor("#FF6B81")
                else if (onRedCard) Color.WHITE else Palette.textFaint,
                bg = ripple(this, roundedBg(Color.TRANSPARENT, 999f, this), 999f)) {
                store.toggleFavorite(song.id)
                favBtn.setImageDrawable(icon(R.drawable.ic_heart,
                    if (store.favorites.contains(song.id))
                        Color.parseColor("#FF6B81")
                    else if (onRedCard) Color.WHITE else Palette.textFaint))
                Motion.pop(favBtn, 1.35f)
                homeSectionsSig = ""
            }.apply { layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f)) }
            row.addView(favBtn)
        }
        if (showPlayButton) {
            row.addView(iconButton(
                if (isCurrent && MusicPlayer.player?.isPlaying == true)
                    R.drawable.ic_pause else R.drawable.ic_play,
                42f, 22f, Color.WHITE,
                bg = ripple(this, roundedBg(0x40FFFFFF, 999f, this,
                    Palette.glassBorder), 999f)) {
                if (isCurrent) MusicPlayer.togglePlayPause()
                else {
                    MusicPlayer.playQueue(this, context,
                        context.indexOfFirst { it.id == song.id }.coerceAtLeast(0))
                    openNowPlaying(row)
                }
            }.apply {
                contentDescription = L10n.t("پخش این آهنگ")
                layoutParams = LinearLayout.LayoutParams(dp(42f), dp(42f))
            })
        }
        return row
    }

    // ---------- صفحهٔ هنرمند تمام‌صفحهٔ سینمایی ----------

    private fun openArtistPage(name: String, artistSongs: List<Song>) {
        artistPageName = name
        artistPageSongs = artistSongs
        artistPageOpen = true
        buildArtistPage()
        artistPage.visibility = View.VISIBLE
        Motion.fadeSlideIn(artistPage, fromYDp = 30f, dur = 340, fromScale = 0.98f)
        refreshPlaybackUi()
        AppLog.i("Music", "صفحهٔ هنرمند باز شد (${artistSongs.size} آهنگ)")
    }

    private fun closeArtistPage() {
        if (!artistPageOpen) return
        artistPageOpen = false
        Motion.fadeSlideOut(artistPage, toYDp = 24f, dur = 220) {
            artistPage.visibility = View.GONE
        }
        refreshPlaybackUi()
    }

    private fun buildArtistPage() {
        val name = artistPageName
        val artistSongs = artistPageSongs
        val counts = store.playCountsSnapshot()
        artistPage.removeAllViews()
        artistPage.background = screenBg(this)
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
        }
        col.applyNavBarBottomPadding(dp(30f))
        scroll.addView(col)
        artistPage.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        // قهرمان سینمایی: کاور بزرگ از آلبوم‌های خود هنرمند + اسکریم
        val hero = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(404f))
            background = gradientBg(
                intArrayOf(CardGradients.darkenForWhiteText(Palette.teal),
                    Palette.ink),
                0f, this@MusicActivity, GradientDrawable.Orientation.TOP_BOTTOM)
        }
        val heroSong = ArtistPageLogic.heroSong(artistSongs, counts, store.favorites)
        val heroCover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(-1, -1)
            setImageDrawable(icon(R.drawable.ic_artist, Palette.mustardBright))
            setPadding(dp(110f), dp(110f), dp(110f), dp(110f))
        }
        hero.addView(heroCover)
        if (heroSong != null) io.execute {
            val bmp = CoverCache.get(this, heroSong, dp(720f))
            if (bmp != null) runOnUiThread {
                if (artistPageOpen && artistPageName == name) {
                    heroCover.setPadding(0, 0, 0, 0)
                    heroCover.setImageBitmap(bmp)
                }
            }
        }
        hero.addView(View(this).apply {
            background = gradientBg(
                intArrayOf(0x80000000.toInt(), 0x00000000, 0x66000000,
                    0xF2000000.toInt()),
                0f, this@MusicActivity, GradientDrawable.Orientation.TOP_BOTTOM)
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        })
        hero.addView(glassCircleButton(R.drawable.ic_arrow_back, 46f, 24f) {
            closeArtistPage()
        }.apply {
            contentDescription = L10n.t("بازگشت")
            layoutParams = FrameLayout.LayoutParams(dp(46f), dp(46f),
                Gravity.TOP or if (L10n.isEn) Gravity.START else Gravity.END)
                .apply { setMargins(dp(16f), dp(16f), dp(16f), 0) }
        })
        val heroBottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            setPadding(dp(20f), 0, dp(20f), dp(20f))
            layoutParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
        }
        heroBottom.addView(label(name, 34f, Color.WHITE, bold = true,
            translate = false).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.15f)
        })
        val albums = ArtistPageLogic.albumCount(artistSongs)
        heroBottom.addView(label(
            if (L10n.isEn) "${artistSongs.size} songs • $albums albums"
            else "${artistSongs.size} آهنگ • $albums آلبوم",
            13.5f, Contrast.ensure(Color.parseColor("#E8F2F0"), Color.BLACK),
            translate = false).apply { setPadding(0, dp(5f), 0, 0) })
        val heroActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            setPadding(0, dp(16f), 0, 0)
        }
        val sortedAll = MusicSort.sort(artistSongs, MusicSort.ALBUM)
        heroActions.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutDirection = L10n.dir
            background = ripple(this@MusicActivity,
                roundedBg(Palette.mustardBright, 999f, this@MusicActivity), 999f)
            minimumHeight = dp(56f)
            setPadding(dp(22f), dp(12f), dp(22f), dp(12f))
            isClickable = true
            Motion.pressable(this, 0.95f)
            setOnClickListener {
                MusicPlayer.playQueue(this@MusicActivity, sortedAll, 0)
                openNowPlaying(hero)
            }
            addView(ImageView(this@MusicActivity).apply {
                setImageDrawable(icon(R.drawable.ic_play, Palette.ink))
                layoutParams = LinearLayout.LayoutParams(dp(26f), dp(26f))
                    .apply { marginEnd = dp(9f) }
            })
            addView(label("پخش همه", 16f, Palette.ink, bold = true))
        })
        val artistFav = store.favoriteArtists.contains(name)
        lateinit var favArtistBtn: ImageView
        favArtistBtn = glassCircleButton(R.drawable.ic_heart, 56f, 27f,
            if (artistFav) Color.parseColor("#FF6B81") else Color.WHITE) {
            val now = store.toggleFavoriteArtist(name)
            favArtistBtn.setImageDrawable(icon(R.drawable.ic_heart,
                if (now) Color.parseColor("#FF6B81") else Color.WHITE))
            favArtistBtn.contentDescription = L10n.t(
                if (now) "حذف هنرمند از علاقه‌مندی‌ها"
                else "افزودن هنرمند به علاقه‌مندی‌ها")
            Motion.pop(favArtistBtn, 1.35f)
            toast(if (now) "هنرمند به علاقه‌مندی‌ها اضافه شد"
                else "هنرمند از علاقه‌مندی‌ها حذف شد")
        }.apply {
            contentDescription = L10n.t(
                if (artistFav) "حذف هنرمند از علاقه‌مندی‌ها"
                else "افزودن هنرمند به علاقه‌مندی‌ها")
            layoutParams = LinearLayout.LayoutParams(dp(56f), dp(56f))
                .apply { marginStart = dp(14f) }
        }
        heroActions.addView(favArtistBtn)
        heroBottom.addView(heroActions)
        hero.addView(heroBottom)
        col.addView(hero)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            setPadding(dp(16f), dp(18f), dp(16f), 0)
        }
        col.addView(content)

        // کارت آخرین آلبوم
        val latest = ArtistPageLogic.latestAlbum(artistSongs)
        if (latest != null) {
            content.addView(sectionHeader("آخرین آلبوم"))
            lateinit var albumCard: LinearLayout
            albumCard = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = L10n.dir
                background = ripple(this@MusicActivity,
                    glassBg(this@MusicActivity, WinUi.SHEET_RADIUS),
                    WinUi.SHEET_RADIUS)
                setPadding(dp(14f), dp(12f), dp(10f), dp(12f))
                layoutParams = LinearLayout.LayoutParams(-1, -2)
                    .apply { bottomMargin = dp(18f) }
                isClickable = true
                Motion.pressable(this, 0.98f)
                setOnClickListener {
                    closeArtistPage()
                    tab = TAB_ALBUMS; groupTitle = latest.title; groupSongs = latest.songs
                    renderTabs()
                    renderList(animate = true,
                        fromXDp = if (L10n.isEn) 36f else -36f)
                }
            }
            latest.songs.firstOrNull()?.let { albumCard.addView(coverView(it, 64f)) }
            val albumTexts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPaddingRelative(dp(13f), 0, dp(8f), 0)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            albumTexts.addView(label(latest.title, 16f, Palette.text, bold = true,
                translate = false).singleLineAutoSize(16f))
            albumTexts.addView(label(
                "$name • ${songCountLabel(latest.songs.size)}",
                12.5f, Palette.textDim, translate = false).singleLineAutoSize())
            albumCard.addView(albumTexts)
            albumCard.addView(iconButton(R.drawable.ic_play, 48f, 26f, Palette.ink,
                bg = ripple(this, roundedBg(Palette.mustardBright, 999f, this), 999f)) {
                MusicPlayer.playQueue(this, latest.songs, 0)
                openNowPlaying(albumCard)
            }.apply {
                contentDescription = L10n.t("پخش آلبوم")
                layoutParams = LinearLayout.LayoutParams(dp(48f), dp(48f))
            })
            content.addView(albumCard)
        }

        // آهنگ‌های برتر هنرمند
        val top = ArtistPageLogic.topSongs(artistSongs, counts, store.favorites)
        if (top.isNotEmpty()) {
            content.addView(sectionHeader("آهنگ‌های برتر"))
            top.forEachIndexed { i, song ->
                val plays = counts[song.id] ?: 0
                content.addView(pageSongRow(song, top,
                    subtitle = song.album +
                        if (plays > 0) " • ${playCountLabel(plays)}" else "",
                    rank = i + 1, showFavorite = true))
            }
        }

        // همهٔ آهنگ‌های هنرمند
        content.addView(sectionHeader("همهٔ آهنگ‌ها").apply {
            setPadding(0, dp(14f), 0, dp(10f))
        })
        for (song in sortedAll) {
            content.addView(pageSongRow(song, sortedAll,
                subtitle = "${song.album} • ${TimeFmt.format(song.durationMs)}",
                showFavorite = true))
        }
    }

    // ---------- چارت محلی «پرپخش‌ترین‌های شما» ----------

    private fun openChartPage() {
        chartPageOpen = true
        buildChartPage()
        chartPage.visibility = View.VISIBLE
        Motion.fadeSlideIn(chartPage, fromYDp = 30f, dur = 340, fromScale = 0.98f)
        refreshPlaybackUi()
        AppLog.i("Music", "چارت محلی باز شد")
    }

    private fun closeChartPage() {
        if (!chartPageOpen) return
        chartPageOpen = false
        Motion.fadeSlideOut(chartPage, toYDp = 24f, dur = 220) {
            chartPage.visibility = View.GONE
        }
        refreshPlaybackUi()
    }

    private fun chartNavCell(iconRes: Int, title: String, active: Boolean,
                             onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = L10n.dir
            layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
            isClickable = true
            contentDescription = L10n.t(title)
            Motion.pressable(this, 0.94f)
            setOnClickListener { Motion.pop(this, 1.06f); onClick() }
            addView(ImageView(this@MusicActivity).apply {
                setImageDrawable(icon(iconRes,
                    if (active) Contrast.ensure(Palette.mustardBright,
                        Palette.petrolDeep) else Palette.text))
                layoutParams = LinearLayout.LayoutParams(dp(23f), dp(23f))
            })
            addView(label(title, 11.5f,
                if (active) Contrast.ensure(Palette.mustardBright,
                    Palette.petrolDeep) else Palette.text,
                bold = active).apply {
                maxLines = 1
                gravity = Gravity.CENTER
                setPadding(0, dp(3f), 0, 0)
            }.singleLineAutoSize(11.5f))
        }

    private fun buildChartPage() {
        val counts = store.playCountsSnapshot()
        val chart = ChartRanking.rank(songs, counts, store.favorites)
        chartPage.removeAllViews()
        chartPage.background = screenBg(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            setPadding(dp(12f), dp(12f), dp(12f), dp(10f))
        }
        col.applyNavBarBottomPadding(dp(10f))
        chartPage.addView(col, FrameLayout.LayoutParams(-1, -1))

        // کارت قرمز گرد چارت روی پس‌زمینهٔ گرادیانی صفحه
        val radius = WinUi.radiusFor(28f)
        val card = FrameLayout(this).apply {
            background = gradientBg(
                intArrayOf(CardGradients.CHART_RED_TOP,
                    CardGradients.CHART_RED_BOTTOM),
                radius, this@MusicActivity,
                GradientDrawable.Orientation.TOP_BOTTOM)
                .apply { setStroke(dp(1f), Palette.glassBorder) }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            elevation = dp(14f).toFloat()
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        col.addView(card)
        val cardCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
        }
        card.addView(cardCol, FrameLayout.LayoutParams(-1, -1))

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            setPadding(dp(16f), dp(16f), dp(16f), dp(8f))
        }
        header.addView(glassCircleButton(R.drawable.ic_arrow_back, 44f, 23f) {
            closeChartPage()
        }.apply {
            contentDescription = L10n.t("بازگشت")
            layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f))
                .apply { marginEnd = dp(12f) }
        })
        val headerTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        headerTexts.addView(label("۱۰۰ آهنگ برتر", 22f, Color.WHITE, bold = true)
            .singleLineAutoSize(22f))
        headerTexts.addView(label("پرپخش‌ترین‌های شما • چارت محلی روی این گوشی",
            12.5f, Contrast.ensure(Color.parseColor("#FFD9DC"),
                CardGradients.CHART_RED_TOP)).apply {
            maxLines = 2
            setPadding(0, dp(3f), 0, 0)
        })
        header.addView(headerTexts)
        header.addView(ImageView(this).apply {
            setImageDrawable(icon(R.drawable.ic_music, Color.WHITE))
            background = roundedBg(0x40FFFFFF, 999f, this@MusicActivity,
                Palette.glassBorder)
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
            layoutParams = LinearLayout.LayoutParams(dp(48f), dp(48f))
        })
        cardCol.addView(header)
        if (chart.isNotEmpty() && !ChartRanking.hasAnyPlay(songs, counts)) {
            cardCol.addView(label(
                "هنوز پخشی ثبت نشده؛ رتبه‌بندی فعلاً با علاقه‌مندی و تازه‌ترین آهنگ‌هاست.",
                12.5f, Contrast.ensure(Color.parseColor("#FFD9DC"),
                    CardGradients.CHART_RED_TOP)).apply {
                setPadding(dp(18f), dp(2f), dp(18f), dp(8f))
            })
        }

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            setPadding(dp(14f), dp(6f), dp(14f), dp(18f))
        }
        scroll.addView(list)
        cardCol.addView(scroll)
        if (chart.isEmpty()) {
            list.addView(label("آهنگی روی گوشی پیدا نشد.", 14f, Color.WHITE)
                .apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(16f), dp(40f), dp(16f), dp(16f))
                })
        }
        chart.forEachIndexed { i, song ->
            val plays = counts[song.id] ?: 0
            list.addView(pageSongRow(song, chart,
                subtitle = song.artist +
                    if (plays > 0) " • ${playCountLabel(plays)}" else "",
                rank = i + 1, onRedCard = true, showPlayButton = true))
        }

        // ناوبری شیشه‌ای پایین: خانه/کتابخانه/جستجو، هر سه واقعی
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutDirection = L10n.dir
            background = glassBg(this@MusicActivity, 999f)
            elevation = dp(10f).toFloat()
            setPadding(dp(8f), dp(7f), dp(8f), dp(7f))
            layoutParams = LinearLayout.LayoutParams(-1, dp(66f))
                .apply { topMargin = dp(12f) }
        }
        nav.addView(chartNavCell(R.drawable.ic_home, "خانه", active = true) {
            closeChartPage(); goToTab(TAB_HOME)
        })
        nav.addView(chartNavCell(R.drawable.ic_album, "کتابخانه", active = false) {
            closeChartPage(); goToTab(TAB_SONGS)
        })
        nav.addView(chartNavCell(R.drawable.ic_search, "جست‌وجو", active = false) {
            closeChartPage(); goToTab(TAB_SONGS); openSearch()
        })
        col.addView(nav)
    }

    // ---------- صفحهٔ صف پخش / در حال پخش تمام‌صفحه ----------

    private fun setRepeatMode(mode: Int) {
        val player = MusicPlayer.player ?: return
        player.repeatMode = mode
        prefs.musicRepeat = QueuePageLogic.repeatPrefValue(mode)
    }

    private fun queueSignature(): String {
        val player = MusicPlayer.player
        val song = MusicPlayer.currentSong()
        return "${song?.id}|${player?.isPlaying}|${player?.shuffleModeEnabled}|" +
            "${player?.repeatMode}|${player?.currentMediaItemIndex}|" +
            "${MusicPlayer.queueSongs().joinToString(",") { it.id.toString() }}|" +
            "${song != null && store.favorites.contains(song.id)}|" +
            "${UiStyles.current}|${Palette.teal}|${L10n.isEn}"
    }

    private fun openQueuePage() {
        if (MusicPlayer.currentSong() == null) return
        queuePageOpen = true
        buildQueuePage()
        queuePage.visibility = View.VISIBLE
        Motion.fadeSlideIn(queuePage, fromYDp = 30f, dur = 340, fromScale = 0.98f)
        refreshPlaybackUi()
        AppLog.i("Music", "صفحهٔ صف پخش باز شد")
    }

    private fun closeQueuePage() {
        if (!queuePageOpen) return
        queuePageOpen = false
        Motion.fadeSlideOut(queuePage, toYDp = 24f, dur = 220) {
            queuePage.visibility = View.GONE
        }
        // حالت‌های شافل/تکرار صفحهٔ در حال پخش زیر صف تازه شوند
        refreshPlaybackUi()
    }

    private fun queueModeCell(iconRes: Int, title: String, active: Boolean,
                              onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = L10n.dir
            background = if (active) roundedBg(Palette.mustardBright, 999f,
                this@MusicActivity)
            else roundedBg(Color.TRANSPARENT, 999f, this@MusicActivity)
            setPadding(dp(6f), dp(8f), dp(6f), dp(7f))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                .apply { marginStart = dp(3f); marginEnd = dp(3f) }
            isClickable = true
            contentDescription = L10n.t(title)
            Motion.pressable(this, 0.94f)
            setOnClickListener { Motion.pop(this, 1.08f); onClick() }
            addView(ImageView(this@MusicActivity).apply {
                setImageDrawable(icon(iconRes,
                    if (active) Palette.ink else Color.WHITE))
                layoutParams = LinearLayout.LayoutParams(dp(23f), dp(23f))
            })
            addView(label(title, 11.5f,
                if (active) Palette.ink else Color.WHITE, bold = active).apply {
                maxLines = 1
                gravity = Gravity.CENTER
                setPadding(0, dp(3f), 0, 0)
            }.singleLineAutoSize(11.5f))
        }

    // ---------- طرح spotlight پلیر آهنگ (0.0.35) ----------

    private fun spotlightColors(song: Song): SpotlightColors {
        val bmp = CoverCache.peek(song, dp(320f))
        return SpotlightPlayer.colors(
            Palettes.byId(prefs.paletteId), Palette.isDark,
            if (bmp != null) dominantColor(bmp) else null)
    }

    private fun spotlightBg(c: SpotlightColors): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(c.bgTop, c.bgBottom))

    /**
     * دکمهٔ قلب علاقه‌مندی؛ سر جایش داخل کپسول کنترل می‌ماند.
     * [contrastBg] پس‌زمینه‌ای است که قلب فعال رویش کنتراست ≥3:1 می‌گیرد.
     */
    private fun favoriteButton(song: Song, contrastBg: Int, inactiveTint: Int,
                               onStateChanged: () -> Unit): ImageView {
        val fav = store.favorites.contains(song.id)
        lateinit var b: ImageView
        b = iconButton(R.drawable.ic_heart, 46f, 24f,
            if (fav) Contrast.ensure(Color.parseColor("#FF6B81"), contrastBg, 3.0)
            else inactiveTint,
            bg = rippleExact(this, roundedBgExact(
                Color.TRANSPARENT, 999f, this), 999f)) {
            store.toggleFavorite(song.id)
            val nowFav = store.favorites.contains(song.id)
            b.setImageDrawable(icon(R.drawable.ic_heart,
                if (nowFav) Contrast.ensure(
                    Color.parseColor("#FF6B81"), contrastBg, 3.0)
                else inactiveTint))
            b.contentDescription = L10n.t(
                if (nowFav) "حذف از علاقه‌مندی‌ها" else "افزودن به علاقه‌مندی‌ها")
            Motion.pop(b, 1.35f)
            renderList()
            onStateChanged()
        }.apply {
            contentDescription = L10n.t(
                if (fav) "حذف از علاقه‌مندی‌ها" else "افزودن به علاقه‌مندی‌ها")
            layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f))
        }
        return b
    }

    /**
     * کنترل پخش (0.0.37، اصلاح عکس مرتضی): همهٔ دکمه‌ها داخل
     * کپسول شیشه‌ای‌اند — تصادفی، قبلی، پخش، بعدی، تکرار و قلب
     * علاقه‌مندی سر جایش — و بیرون کپسول دکمه‌ای نمی‌ماند.
     * هدف لمسی دست‌کم 46dp.
     * [onStateChanged] بعد از تغییر حالت برای تازه‌سازی صفحهٔ میزبان است.
     */
    private fun glassControlCapsule(song: Song, c: SpotlightColors,
                                    onStateChanged: () -> Unit): LinearLayout {
        val player = MusicPlayer.player
        val capsule = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            val alpha = maxOf(UiStyles.glassAlpha(), 0x8C)
            background = roundedBgExact(withAlpha(c.capsuleBg, alpha), 999f,
                this@MusicActivity, Palette.glassBorder)
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
            elevation = dp(10f).toFloat()
        }
        fun btn(target: LinearLayout, iconRes: Int, desc: String, tint: Int,
                size: Float = 46f, iconSize: Float = 23f,
                filled: Boolean = false,
                onClick: (ImageView) -> Unit): ImageView {
            lateinit var b: ImageView
            b = iconButton(iconRes, size, iconSize, tint,
                bg = rippleExact(this, roundedBgExact(
                    if (filled) c.accent else Color.TRANSPARENT, 999f, this), 999f),
                onClick = { onClick(b) }).apply {
                contentDescription = L10n.t(desc)
                layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
                    .apply { marginStart = dp(2f); marginEnd = dp(2f) }
            }
            target.addView(b)
            return b
        }
        // تصادفی داخل کپسول، اول ردیف (0.0.37)
        btn(capsule, R.drawable.ic_shuffle, "تصادفی",
            if (player?.shuffleModeEnabled == true) c.accent
            else c.capsuleIcon) { b ->
            val now = !(player?.shuffleModeEnabled ?: false)
            player?.shuffleModeEnabled = now
            prefs.musicShuffle = now
            b.setImageDrawable(icon(R.drawable.ic_shuffle,
                if (now) c.accent else c.capsuleIcon))
            Motion.pop(b, 1.3f)
            toast(if (now) "پخش تصادفی روشن شد" else "پخش تصادفی خاموش شد")
            onStateChanged()
        }
        btn(capsule, R.drawable.ic_prev, "آهنگ قبلی", c.capsuleIcon, 50f, 30f) { b ->
            Motion.pop(b, 1.18f); trackDirHint = -1
            player?.seekToPreviousMediaItem()
        }
        btn(capsule, if (player?.isPlaying == true) R.drawable.ic_pause
            else R.drawable.ic_play,
            if (player?.isPlaying == true) "مکث" else "پخش آهنگ",
            c.onAccent, 58f, 32f, filled = true) { b ->
            Motion.pop(b, 1.12f)
            MusicPlayer.togglePlayPause()
        }
        btn(capsule, R.drawable.ic_next, "آهنگ بعدی", c.capsuleIcon, 50f, 30f) { b ->
            Motion.pop(b, 1.18f); trackDirHint = 1
            player?.seekToNextMediaItem()
        }
        // تکرار داخل کپسول، کنار بعدی و قبل از قلب (0.0.37)
        btn(capsule, R.drawable.ic_repeat, "تکرار",
            if (player != null && player.repeatMode != Player.REPEAT_MODE_OFF)
                c.accent
            else c.capsuleIcon) { b ->
            val next = QueuePageLogic.nextRepeatMode(
                player?.repeatMode ?: Player.REPEAT_MODE_OFF)
            setRepeatMode(next)
            b.setImageDrawable(icon(R.drawable.ic_repeat,
                if (next != Player.REPEAT_MODE_OFF) c.accent
                else c.capsuleIcon))
            Motion.pop(b, 1.3f)
            toast(when (next) {
                Player.REPEAT_MODE_ALL -> "تکرار همهٔ صف روشن شد"
                Player.REPEAT_MODE_ONE -> "تکرار همین آهنگ روشن شد"
                else -> "تکرار خاموش شد"
            })
            onStateChanged()
        }
        // قلب علاقه‌مندی سر جایش داخل کپسول می‌ماند (اصلاح مرتضی)
        capsule.addView(
            favoriteButton(song, c.capsuleBg, c.capsuleIcon, onStateChanged))
        return capsule
    }

    /** نوار پیشرفت باریک لهجه‌ای با زمان‌ها؛ همیشه LTR */
    private fun spotlightSeek(c: SpotlightColors, accent: Int,
                              onScrub: (Int) -> Unit,
                              onStart: () -> Unit,
                              onStop: (Int) -> Unit): SeekBar =
        SeekBar(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            max = 1000
            progressTintList =
                android.content.res.ColorStateList.valueOf(accent)
            progressBackgroundTintList =
                android.content.res.ColorStateList.valueOf(c.divider)
            thumb = winUiSliderThumb(this@MusicActivity, accent, 13f)
            minimumHeight = dp(46f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int,
                                               fromUser: Boolean) {
                    if (fromUser) onScrub(progress)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = onStart()
                override fun onStopTrackingTouch(sb: SeekBar?) =
                    onStop(sb?.progress ?: 0)
            })
        }

    private fun spotlightTimes(c: SpotlightColors, posText: String,
                               durText: String): Pair<LinearLayout, Pair<TextView, TextView>> {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        val pos = label(posText, 12.5f, c.dim, translate = false)
        val dur = label(durText, 12.5f, c.dim, translate = false)
        row.addView(pos)
        row.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })
        row.addView(dur)
        return row to (pos to dur)
    }

    private fun buildQueuePage() {
        val song = MusicPlayer.currentSong() ?: run { closeQueuePage(); return }
        val player = MusicPlayer.player ?: return
        queuePageSig = queueSignature()
        val queue = MusicPlayer.queueSongs()
        val currentIndex = player.currentMediaItemIndex
        queuePage.removeAllViews()
        // پس‌زمینهٔ سادهٔ خوانا از رنگ کاور و پالت؛ شیشه فقط کپسول پایین
        val c = spotlightColors(song)
        queuePage.background = spotlightBg(c)
        if (CoverCache.peek(song, dp(320f)) == null) io.execute {
            val bmp = CoverCache.get(this, song, dp(320f)) ?: return@execute
            runOnUiThread {
                if (queuePageOpen && MusicPlayer.currentSong()?.id == song.id)
                    queuePage.background = spotlightBg(spotlightColors(song))
            }
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            setPadding(dp(20f), dp(16f), dp(20f), dp(12f))
        }
        queuePage.addView(col, FrameLayout.LayoutParams(-1, -1))

        // سربرگ: بازگشت + عنوان + بی‌نهایت (تکرار یک آهنگ)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
        }
        header.addView(iconButton(R.drawable.ic_arrow_back, 46f, 23f, c.text,
            bg = rippleExact(this, roundedBgExact(
                Color.TRANSPARENT, 999f, this), 999f)) {
            closeQueuePage()
        }.apply {
            contentDescription = L10n.t("بازگشت")
            layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f))
                .apply { marginEnd = dp(10f) }
        })
        val headerTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        headerTexts.addView(label("صف پخش", 20f, c.text, bold = true)
            .singleLineAutoSize(20f))
        headerTexts.addView(label(
            listOf(song.artist, song.album).filter { it.isNotBlank() }
                .joinToString(" • "),
            12.5f, c.dim, translate = false).singleLineAutoSize())
        header.addView(headerTexts)
        val infinityOn = player.repeatMode == Player.REPEAT_MODE_ONE
        lateinit var infBtn: ImageView
        infBtn = iconButton(R.drawable.ic_infinity, 46f, 24f,
            if (infinityOn) c.accent else c.dim,
            bg = rippleExact(this, roundedBgExact(
                Color.TRANSPARENT, 999f, this), 999f)) {
            val next = QueuePageLogic.infinityTarget(player.repeatMode)
            setRepeatMode(next)
            Motion.pop(infBtn, 1.3f)
            toast(if (next == Player.REPEAT_MODE_ONE)
                "تکرار یک آهنگ (بی‌نهایت) روشن شد" else "تکرار خاموش شد")
            buildQueuePage()
        }.apply {
            contentDescription = L10n.t("بی‌نهایت")
            layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f))
        }
        header.addView(infBtn)
        col.addView(header)
        if (infinityOn) {
            col.addView(label(
                "تکرار یک آهنگ (بی‌نهایت) روشن است؛ همین آهنگ تکرار می‌شود.",
                12.5f, c.accent).apply {
                setPadding(dp(56f), dp(4f), 0, 0)
            })
        }

        // فهرست سادهٔ خطی کل صف: شماره، عنوان، خواننده، مدت؛
        // آهنگ جاری لهجه‌ای و پررنگ، بقیه روی سطح ساده
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
                .apply { topMargin = dp(10f) }
        }
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            setPadding(0, dp(2f), 0, dp(10f))
        }
        scroll.addView(list)
        col.addView(scroll)
        if (queue.isEmpty()) {
            list.addView(label("آهنگ دیگری در صف نیست.", 14f, c.dim).apply {
                gravity = Gravity.CENTER
                setPadding(dp(16f), dp(34f), dp(16f), dp(16f))
            })
        }
        val numbers = SpotlightPlayer.queueNumbers(queue.size)
        queue.forEachIndexed { index, item ->
            val isCurrent = index == currentIndex
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = L10n.dir
                minimumHeight = dp(52f)
                setPadding(dp(6f), dp(7f), dp(6f), dp(7f))
                isClickable = true
                isFocusable = true
                background = rippleExact(this@MusicActivity, roundedBgExact(
                    Color.TRANSPARENT, 12f, this@MusicActivity), 12f)
                contentDescription = "${item.title} • ${item.artist}"
                Motion.pressable(this, 0.98f)
                setOnClickListener {
                    trackDirHint = if (index >= currentIndex) 1 else -1
                    MusicPlayer.player?.seekTo(index, 0)
                    MusicPlayer.player?.play()
                }
            }
            row.addView(label(rankLabel(numbers[index]), 13f,
                if (isCurrent) c.accent else c.dim,
                bold = isCurrent, translate = false).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(34f), -2)
            })
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                setPaddingRelative(dp(8f), 0, dp(8f), 0)
            }
            texts.addView(label(item.title, 15f,
                if (isCurrent) c.accent else c.text,
                bold = isCurrent, translate = false).singleLineAutoSize(15f))
            texts.addView(label(item.artist, 12.5f, c.dim,
                translate = false).singleLineAutoSize())
            row.addView(texts)
            if (isCurrent) row.addView(nowPlayingIndicator(6f))
            row.addView(label(TimeFmt.format(item.durationMs), 12.5f,
                if (isCurrent) c.accent else c.dim,
                bold = isCurrent, translate = false))
            list.addView(row)
            if (index < queue.lastIndex) list.addView(View(this).apply {
                setBackgroundColor(c.divider)
                layoutParams = LinearLayout.LayoutParams(-1, dp(1f))
                    .apply { marginStart = dp(48f) }
            })
        }

        // نوار پیشرفت باریک + زمان‌ها، بعد کپسول شیشه‌ای شناور کنترل
        qSeek = spotlightSeek(c, c.accent,
            onScrub = { progress ->
                val dur = player.duration.coerceAtLeast(0)
                qPos?.text = TimeFmt.format(dur * progress / 1000)
            },
            onStart = { qSeeking = true },
            onStop = { progress ->
                qSeeking = false
                val dur = player.duration
                if (dur > 0) player.seekTo(dur * progress / 1000)
            })
        col.addView(qSeek)
        val (times, labels) = spotlightTimes(c,
            TimeFmt.format(player.currentPosition),
            TimeFmt.format(song.durationMs))
        qPos = labels.first; qDur = labels.second
        col.addView(times)
        val capsule = glassControlCapsule(song, c,
            { queuePageSig = queueSignature() })
        capsule.layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(10f)
        }
        col.addView(capsule)
        col.applyNavBarBottomPadding(dp(14f))
        refreshProgress()
    }


    // ---------- منوها و شیت‌ها ----------

    private fun toast(msg: String) = Toast.makeText(this, L10n.t(msg), Toast.LENGTH_SHORT).show()

    private fun sheetRow(content: LinearLayout, iconRes: Int, title: String,
                         onClick: () -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            background = ripple(this@MusicActivity, glassBg(this@MusicActivity), WinUi.CARD_RADIUS)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8f) }
            isClickable = true
            Motion.pressable(this, 0.97f)
            setOnClickListener { onClick() }
        }
        row.addView(ImageView(this).apply {
            setImageDrawable(icon(iconRes, Palette.tealGlow))
            layoutParams = LinearLayout.LayoutParams(dp(22f), dp(22f)).apply { marginEnd = dp(12f) }
        })
        row.addView(label(title, 15f, Palette.text))
        content.addView(row)
        return row
    }

    private fun songMenu(song: Song, anchor: View? = null,
                         nowPlayingTools: Boolean = false) {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: android.app.Dialog
        sheetRow(content, R.drawable.ic_play, "پخش") {
            dialog.dismiss()
            MusicPlayer.playQueue(this, listOf(song), 0)
            openNowPlaying()
        }
        sheetRow(content, R.drawable.ic_next, "پخش بعدی") {
            dialog.dismiss(); MusicPlayer.playNext(this, song); toast("به‌عنوان آهنگ بعدی گذاشته شد")
        }
        sheetRow(content, R.drawable.ic_queue, "افزودن به صف پخش") {
            dialog.dismiss(); MusicPlayer.addToQueue(this, song); toast("به صف پخش اضافه شد")
        }
        sheetRow(content, R.drawable.ic_heart,
            if (store.favorites.contains(song.id)) "حذف از علاقه‌مندی‌ها" else "افزودن به علاقه‌مندی‌ها") {
            dialog.dismiss(); store.toggleFavorite(song.id); renderList()
        }
        sheetRow(content, R.drawable.ic_playlist, "افزودن به پلی‌لیست") {
            dialog.dismiss(); addToPlaylistSheet(song)
        }
        // 0.0.36: تایمر خواب/سرعت از ردیف شلوغ صفحهٔ پخش به همین
        // منوی سه‌نقطه آمدند تا صفحه خلوت شود؛ اکولایزر از 0.0.38
        // دکمهٔ خودش را سمت چپ ردیف پایین دارد و اینجا تکراری نیست
        if (nowPlayingTools) {
            sheetRow(content, R.drawable.ic_line_timer, "تایمر خواب") {
                dialog.dismiss(); sleepSheet()
            }
            sheetRow(content, R.drawable.ic_line_speed, "سرعت") {
                dialog.dismiss(); speedSheet()
            }
        }
        if (groupTitle != null && tab == TAB_PLAYLISTS) {
            sheetRow(content, R.drawable.ic_trash, "حذف از این پلی‌لیست") {
                dialog.dismiss()
                store.playlists.firstOrNull { it.name == groupTitle }?.let { p ->
                    p.songIds.remove(song.id); store.save()
                    groupSongs = groupSongs.filter { it.id != song.id }
                    renderList()
                }
            }
        }
        dialog = playerBottomSheet(song.title, content, anchor = anchor)
    }

    private fun addToPlaylistSheet(song: Song) {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: android.app.Dialog
        for (p in store.playlists) {
            sheetRow(content, R.drawable.ic_playlist, p.name) {
                dialog.dismiss()
                if (!p.songIds.contains(song.id)) { p.songIds.add(song.id); store.save() }
                toast("به پلی‌لیست اضافه شد")
            }
        }
        sheetRow(content, R.drawable.ic_check, "پلی‌لیست تازه…") {
            dialog.dismiss(); createPlaylistSheet(song)
        }
        dialog = playerBottomSheet("افزودن به پلی‌لیست", content)
    }

    private fun createPlaylistSheet(song: Song?) {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val field = EditText(this).apply {
            hint = L10n.t("نام پلی‌لیست")
            setHintTextColor(Palette.textFaint)
            setTextColor(Palette.text)
            textSize = TypeScale.BODY
            typeface = Fonts.regular(this@MusicActivity)
            layoutDirection = L10n.dir
            background = glassBg(this@MusicActivity, WinUi.CONTROL_RADIUS)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12f) }
        }
        content.addView(field)
        lateinit var dialog: android.app.Dialog
        val btn = pillButton("ساختن پلی‌لیست", R.drawable.ic_check) {
            val name = field.text.toString().trim()
            if (name.isEmpty()) { toast("نام پلی‌لیست را وارد کن"); return@pillButton }
            val p = store.createPlaylist(name)
            if (song != null) { p.songIds.add(song.id); store.save() }
            dialog.dismiss()
            toast("پلی‌لیست ساخته شد")
            renderList()
        }
        content.addView(btn)
        dialog = playerBottomSheet("پلی‌لیست تازه", content)
    }

    private fun playlistMenu(p: Playlist) {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: android.app.Dialog
        sheetRow(content, R.drawable.ic_play, "پخش پلی‌لیست") {
            dialog.dismiss()
            val list = p.songIds.mapNotNull { id -> songs.firstOrNull { it.id == id } }
            if (list.isNotEmpty()) {
                MusicPlayer.playQueue(this, list, 0); openNowPlaying()
            }
        }
        sheetRow(content, R.drawable.ic_edit, "تغییر نام پلی‌لیست") {
            dialog.dismiss(); renamePlaylistSheet(p)
        }
        sheetRow(content, R.drawable.ic_trash, "حذف پلی‌لیست") {
            dialog.dismiss()
            store.playlists.remove(p); store.save(); renderList()
            toast("پلی‌لیست حذف شد")
        }
        dialog = playerBottomSheet(p.name, content)
    }

    private fun renamePlaylistSheet(p: Playlist) {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val field = EditText(this).apply {
            setText(p.name); setSelection(p.name.length)
            setTextColor(Palette.text)
            textSize = TypeScale.BODY
            typeface = Fonts.regular(this@MusicActivity)
            layoutDirection = L10n.dir
            background = glassBg(this@MusicActivity, WinUi.CONTROL_RADIUS)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12f) }
        }
        content.addView(field)
        lateinit var dialog: android.app.Dialog
        content.addView(pillButton("ذخیره", R.drawable.ic_check) {
            val name = field.text.toString().trim()
            if (name.isNotEmpty()) { p.name = name; store.save(); renderList() }
            dialog.dismiss()
        })
        dialog = playerBottomSheet("تغییر نام پلی‌لیست", content)
    }

    private fun sortSheet() {
        val names = listOf("عنوان", "هنرمند", "آلبوم", "تازه‌ترین‌ها", "طولانی‌ترین‌ها")
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: android.app.Dialog
        names.forEachIndexed { i, name ->
            sheetRow(content, if (prefs.musicSort == i) R.drawable.ic_check else R.drawable.ic_sort, name) {
                prefs.musicSort = i
                dialog.dismiss(); renderList(animate = true)
            }
        }
        dialog = playerBottomSheet("مرتب‌سازی آهنگ‌ها", content)
    }

    // ---------- مینی‌پلیر کپسولی Dynamic Island (۱٫۱۵٫۰، Inspora) ----------

    private fun buildCapsule(song: Song, playing: Boolean): FrameLayout {
        val expanded = capsuleExpanded
        // ته‌رنگ شیشه‌ای نیمه‌شفاف روی بلور پس‌زمینه (۱٫۱۵٫۲)؛ کنتراست
        // متن روی بدترین پس‌زمینهٔ مؤثر سنجیده می‌شود
        val capsuleBg = MiniPlayerLayout.effectiveBg(Palette.teal, UiStyles.current)
        val capsuleRadius = if (expanded) 28f else 36f
        val capsule = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            background = capsuleGlassBg(this@MusicActivity, capsuleRadius)
            // کپسول جمع نوار پیشرفت ندارد (۱٫۱۶٫۰)؛ بازشده برای نوار
            // جست‌وجو با زمان‌ها پدینگ پایین بیشتر می‌گیرد
            setPadding(dp(10f), dp(8f), dp(10f),
                if (expanded) dp(MiniPlayerLayout.PROGRESS_BOTTOM_GAP_DP) else dp(8f))
            layoutParams = FrameLayout.LayoutParams(-1, -2)
            isClickable = true
            contentDescription = L10n.t(
                if (expanded) "بستن مینی‌پلیر" else "باز کردن مینی‌پلیر")
            Motion.pressable(this, 0.98f)
            setOnClickListener {
                if (!expanded) {
                    capsuleExpanded = CapsuleState.toggle(capsuleExpanded)
                    capsuleAnimate = true
                    refreshPlaybackUi()
                }
            }
            setOnLongClickListener { openNowPlaying(this); true }
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
        }
        val cover = coverView(song, if (expanded) 56f else 42f)
        cover.isClickable = true
        cover.setOnClickListener { if (expanded) openNowPlaying(cover) else { capsuleExpanded = true; capsuleAnimate = true; refreshPlaybackUi() } }
        topRow.addView(cover)
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            // حاشیهٔ شروع واقعی تا عنوان/هنرمند زیر کاور بریده نشوند (۱٫۱۵٫۲)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginStart = dp(MiniPlayerLayout.TEXT_GAP_DP)
                marginEnd = dp(8f)
            }
            isClickable = true
            setOnClickListener { if (expanded) openNowPlaying(cover) else { capsuleExpanded = true; capsuleAnimate = true; refreshPlaybackUi() } }
        }
        texts.addView(label(song.title, if (expanded) 16f else 14f,
            Contrast.ensure(Color.WHITE, capsuleBg), bold = true,
            translate = false).singleLineAutoSize())
        texts.addView(label(song.artist, 12f,
            Contrast.ensure(Color.parseColor("#C7D8DE"), capsuleBg),
            translate = false).singleLineAutoSize())
        topRow.addView(texts)
        if (!expanded) topRow.addView(
            nowPlayingIndicator(MiniPlayerLayout.EQ_GAP_DP))
        val playBtn = iconButton(
            if (playing) R.drawable.ic_pause else R.drawable.ic_play,
            if (expanded) 52f else 44f, if (expanded) 28f else 24f,
            Palette.ink,
            bg = ripple(this, roundedBg(Palette.mustardBright, 999f, this), 999f)) {
            MusicPlayer.togglePlayPause()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                dp(if (expanded) 52f else 44f), dp(if (expanded) 52f else 44f))
        }
        if (pendingPlayPop && !nowPlayingOpen) playBtn.post { Motion.pop(playBtn, 1.25f) }
        // دکمهٔ جستجو در کپسول مینی‌پلیر (0.0.28، کانسپت خانهٔ موسیقی)
        val searchBtn = iconButton(R.drawable.ic_search,
            if (expanded) 44f else 40f, if (expanded) 22f else 20f, Color.WHITE,
            bg = ripple(this, roundedBg(Color.TRANSPARENT, 999f, this), 999f)) {
            openSearch()
        }.apply {
            contentDescription = L10n.t("جست‌وجو در موسیقی…")
            layoutParams = LinearLayout.LayoutParams(
                dp(if (expanded) 44f else 40f), dp(if (expanded) 44f else 40f))
        }
        if (expanded) {
            topRow.addView(searchBtn)
            val fav = store.favorites.contains(song.id)
            lateinit var favBtn: ImageView
            favBtn = iconButton(R.drawable.ic_heart, 44f, 22f,
                if (fav) Color.parseColor("#FF6B81") else Color.WHITE,
                bg = ripple(this, roundedBg(Color.TRANSPARENT, 999f, this), 999f)) {
                store.toggleFavorite(song.id)
                favBtn.setImageDrawable(icon(R.drawable.ic_heart,
                    if (store.favorites.contains(song.id)) Color.parseColor("#FF6B81")
                    else Color.WHITE))
                Motion.pop(favBtn, 1.35f)
            }.apply { layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f)) }
            topRow.addView(favBtn)
            val collapseBtn = iconButton(R.drawable.ic_chevron, 40f, 20f, Color.WHITE,
                bg = ripple(this, roundedBg(Color.TRANSPARENT, 999f, this), 999f)) {
                capsuleExpanded = CapsuleState.toggle(capsuleExpanded)
                capsuleAnimate = true
                refreshPlaybackUi()
            }.apply {
                rotation = -90f
                contentDescription = L10n.t("بستن مینی‌پلیر")
                layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f))
            }
            topRow.addView(collapseBtn)
        }
        capsule.addView(topRow)
        if (expanded) {
            // پیشرفت چپ‌به‌راست با زمان سپری‌شده/کل، مثل کانسپت
            val progressRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                // تورفتگی هم‌تراز محتوا: ۱۰ پدینگ کپسول + ۱۰ این ردیف
                setPadding(dp(10f), dp(12f), dp(10f), dp(4f))
            }
            val player = MusicPlayer.player
            miniPosLabel = label(TimeFmt.format(player?.currentPosition ?: 0), 11.5f,
                Color.parseColor("#C7D8DE"), translate = false).apply {
                layoutDirection = View.LAYOUT_DIRECTION_LTR
            }
            miniDurLabel = label(TimeFmt.format(
                (player?.duration ?: 0).coerceAtLeast(0)), 11.5f,
                Color.parseColor("#C7D8DE"), translate = false).apply {
                layoutDirection = View.LAYOUT_DIRECTION_LTR
            }
            val track = FrameLayout(this).apply {
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                background = roundedBg(0x40FFFFFF, 999f, this@MusicActivity)
                layoutParams = LinearLayout.LayoutParams(
                    0, dp(MiniPlayerLayout.PROGRESS_THICKNESS_DP), 1f)
                    .apply { marginStart = dp(8f); marginEnd = dp(8f) }
            }
            miniProgressFill = View(this).apply {
                background = roundedBg(Palette.mustardBright, 999f, this@MusicActivity)
                layoutParams = FrameLayout.LayoutParams(-1, -1)
                scaleX = currentProgressFraction()
                post { pivotX = 0f }
            }
            track.addView(miniProgressFill)
            progressRow.addView(miniPosLabel)
            progressRow.addView(track)
            progressRow.addView(miniDurLabel)
            capsule.addView(progressRow)

            val controls = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                setPadding(0, dp(6f), 0, dp(2f))
            }
            lateinit var prevBtn: ImageView
            prevBtn = iconButton(R.drawable.ic_prev, 48f, 26f, Color.WHITE,
                bg = ripple(this, roundedBg(Color.TRANSPARENT, 999f, this), 999f)) {
                Motion.pop(prevBtn, 1.2f); trackDirHint = -1
                MusicPlayer.player?.seekToPreviousMediaItem()
            }.apply { layoutParams = LinearLayout.LayoutParams(dp(48f), dp(48f)) }
            controls.addView(prevBtn)
            controls.addView(playBtn.apply {
                layoutParams = LinearLayout.LayoutParams(dp(56f), dp(56f))
                    .apply { marginStart = dp(14f); marginEnd = dp(14f) }
            })
            lateinit var nextBtn: ImageView
            nextBtn = iconButton(R.drawable.ic_next, 48f, 26f, Color.WHITE,
                bg = ripple(this, roundedBg(Color.TRANSPARENT, 999f, this), 999f)) {
                Motion.pop(nextBtn, 1.2f); trackDirHint = 1
                MusicPlayer.player?.seekToNextMediaItem()
            }.apply { layoutParams = LinearLayout.LayoutParams(dp(48f), dp(48f)) }
            controls.addView(nextBtn)
            capsule.addView(controls)
        } else {
            topRow.addView(searchBtn)
            topRow.addView(playBtn)
            miniPosLabel = null; miniDurLabel = null; miniProgressFill = null
            // ۱٫۱۶٫۰: نوار پیشرفت از کپسول جمع حذف شد (درخواست مرتضی)
        }
        // قاب کپسول: لایهٔ بلور محتوای زیر + محتوای شیشه‌ای روی آن (۱٫۱۵٫۲)
        val backdrop = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }
        val frame = FrameLayout(this).apply {
            layoutDirection = L10n.dir
            elevation = dp(14f).toFloat()
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            foreground = rippleExact(this@MusicActivity,
                roundedBgExact(Color.TRANSPARENT, capsuleRadius, this@MusicActivity),
                capsuleRadius)
        }
        frame.addView(backdrop)
        frame.addView(capsule)
        capsuleFrame = frame; capsuleBackdrop = backdrop
        BackdropBlur.attach(frame, backdrop, capsuleRadius)
        return frame
    }

    // ---------- مینی‌پلیر شناور ----------

    private fun refreshPlaybackUi() {
        if (!::bottomBox.isInitialized) return
        val song = MusicPlayer.currentSong()
        val playingNow = MusicPlayer.player?.isPlaying == true
        val indexNow = MusicPlayer.player?.currentMediaItemIndex ?: -1
        val trackChanged = song != null && lastSongId != -1L && song.id != lastSongId
        if (trackChanged) {
            pendingTrackDir = TrackChange.direction(trackDirHint, indexNow,
                lastQueueIndex, auto = false,
                queueSize = MusicPlayer.player?.mediaItemCount ?: 0)
            AppLog.i("Motion", "تعویض آهنگ؛ انیمیشن جهت‌دار dir=$pendingTrackDir")
        }
        trackDirHint = 0
        if (lastPlaying != null && playingNow != lastPlaying) pendingPlayPop = true
        if (song != null) { lastSongId = song.id; lastQueueIndex = indexNow }
        lastPlaying = playingNow
        // نشانگر آهنگ جاری در لیست با تعویض آهنگ جابه‌جا شود (۱٫۱۰٫۱۰)
        if (trackChanged && !nowPlayingOpen) renderList()
        eqViews.forEach { it.setPlaying(playingNow) }
        capsuleExpanded = CapsuleState.resolve(capsuleExpanded, song != null,
            nowPlayingOpen || artistPageOpen || chartPageOpen || queuePageOpen)
        // بازسازی بی‌دلیل کپسول/پلیر در هر رویداد پخش انیمیشن تعویض آهنگ
        // را می‌کشت (۱٫۱۶٫۱)؛ فقط با تغییر واقعی وضعیت بازسازی می‌شود
        val newCapsuleSig = if (song == null || nowPlayingOpen ||
            artistPageOpen || chartPageOpen || queuePageOpen) ""
            else "${song.id}|$playingNow|$capsuleExpanded|${store.favorites.contains(song.id)}|${UiStyles.current}|${Palette.teal}|${L10n.isEn}"
        if (newCapsuleSig != capsuleSig || capsuleAnimate) {
            capsuleSig = newCapsuleSig
            bottomBox.removeAllViews()
        if (song != null && !nowPlayingOpen && !artistPageOpen &&
            !chartPageOpen && !queuePageOpen) {
            val capsule = buildCapsule(song, playingNow)
            // گرادیان تیرهٔ محو پشت کپسول؛ پس‌زمینهٔ جامد/نوار نیست
            val scrim = View(this).apply {
                background = miniPlayerScrimBg()
                layoutParams = FrameLayout.LayoutParams(-1, -1)
                isClickable = false
                isFocusable = false
            }
            bottomBox.addView(scrim)
            capsule.layoutParams = FrameLayout.LayoutParams(-1, -2).apply {
                gravity = Gravity.BOTTOM
                marginStart = dp(16f); marginEnd = dp(16f)
                topMargin = dp(MiniPlayerLayout.SCRIM_TOP_DP)
                bottomMargin = dp(MiniPlayerLayout.BOTTOM_GAP_DP)
            }
            bottomBox.addView(capsule)
            if (capsuleAnimate && Motion.enabled(this)) {
                capsule.scaleY = 0.82f; capsule.alpha = 0.35f
                capsule.pivotY = capsule.height.toFloat()
                capsule.post { capsule.pivotY = capsule.height.toFloat() }
                capsule.animate().scaleY(1f).alpha(1f).setDuration(320)
                    .setInterpolator(Motion.spring).start()
            } else if (trackChanged) Motion.fadeSlideIn(capsule,
                fromXDp = TrackChange.fromXDp(pendingTrackDir, L10n.isEn),
                fromYDp = 0f, dur = 340)
            capsuleAnimate = false
        }
        }
        if (nowPlayingOpen && !npTransitioning) {
            val sig = npSignature(song, playingNow)
            if (sig != npSig) { npSig = sig; buildNowPlaying() }
        }
        if (queuePageOpen) {
            val qSig = queueSignature()
            if (qSig != queuePageSig) buildQueuePage()
        }
        if (!nowPlayingOpen) { pendingTrackDir = 0; pendingPlayPop = false }
        renderContinue()
    }

    // ---------- پخش‌کنندهٔ تمام‌صفحه ----------

    /** بزرگ‌ترین ImageView داخل نما = کاور آهنگ (ردیف/کارت/کپسول) */
    private fun findCoverView(v: View): View {
        if (v is ImageView) return v
        var best: View = v
        var bestArea = 0
        fun walk(view: View) {
            if (view is ImageView) {
                val area = view.width * view.height
                if (area > bestArea) { bestArea = area; best = view }
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(v)
        return best
    }

    private fun rectOnScreen(v: View): IntArray {
        val loc = IntArray(2); v.getLocationOnScreen(loc)
        return intArrayOf(loc[0], loc[1], v.width, v.height)
    }

    /**
     * گذار مشترک کاور (۱٫۱۶٫۰): کاور پلیر از جای دقیق کاور لمس‌شده
     * (ردیف/کارت/آلبوم برگزیده/کپسول/صف) با فنر بزرگ و جابه‌جا می‌شود
     * و پس‌زمینه و عنوان دنبالش محو می‌آیند. قبلاً فقط مقیاس ۰٫۸۶ بود
     * و بازسازی فوری صفحه در refreshPlaybackUi همان را هم می‌کشت؛ حالا
     * در طول گذار بازسازی انجام نمی‌شود تا انیمیشن واقعاً دیده شود.
     */
    private fun animateCoverFrom(source: View?) {
        val cover = npCover ?: return
        if (!Motion.enabled(this)) return
        val srcView = source?.let { findCoverView(it) }
        if (srcView != null && srcView.width > 0) {
            npSourceView = srcView
            npSourceRect = rectOnScreen(srcView)
        }
        val src = npSourceRect
        npTransitioning = true
        cover.post {
            if (!nowPlayingOpen) { npTransitioning = false; return@post }
            val dst = rectOnScreen(cover)
            if (src != null && dst[2] > 0) {
                val tr = SharedCoverTransition.fromTo(
                    src[0], src[1], src[2], src[3], dst[0], dst[1], dst[2], dst[3])
                cover.pivotX = 0f; cover.pivotY = 0f
                cover.scaleX = tr.scaleX; cover.scaleY = tr.scaleY
                cover.translationX = tr.translationX
                cover.translationY = tr.translationY
            } else {
                cover.pivotX = cover.width / 2f; cover.pivotY = cover.height.toFloat()
                cover.scaleX = 0.55f; cover.scaleY = 0.55f
                cover.translationY = dp(120f).toFloat()
            }
            cover.alpha = 1f
            cover.animate().scaleX(1f).scaleY(1f)
                .translationX(0f).translationY(0f)
                .setDuration(SharedCoverTransition.DURATION_MS)
                .setInterpolator(Motion.springSoft)
                .withEndAction {
                    npTransitioning = false
                    cover.pivotX = cover.width / 2f
                    cover.pivotY = cover.height / 2f
                    if (nowPlayingOpen) buildNowPlaying()
                }.start()
        }
        nowPlaying.alpha = 0.45f
        nowPlaying.animate().alpha(1f)
            .setDuration(SharedCoverTransition.DURATION_MS)
            .setInterpolator(Motion.springSoft).start()
        npTitles?.let { titles ->
            titles.alpha = 0f
            titles.postDelayed({
                Motion.fadeSlideIn(titles, fromYDp = 22f, dur = 320)
            }, 110)
        }
        AppLog.i("Motion", "گذار کاور به پلیر شروع شد (مبدأ=" +
            (if (src != null) "${src[2]}x${src[3]}" else "پیش‌فرض") + ")")
    }

    private fun openNowPlaying(source: View? = null) {
        val wasOpen = nowPlayingOpen
        nowPlayingOpen = true
        nowPlaying.visibility = View.VISIBLE
        nowPlaying.alpha = 1f; nowPlaying.translationY = 0f
        buildNowPlaying()
        if (!wasOpen) animateCoverFrom(source)
        refreshPlaybackUi()
    }

    private fun closeNowPlaying() {
        npDiscView?.let { npDiscRotation = it.rotation }
        npDiscAnimator?.cancel(); npDiscAnimator = null
        if (!nowPlayingOpen) return
        nowPlayingOpen = false
        lyricsMode = false
        val cover = npCover
        if (Motion.enabled(this) && cover != null && cover.width > 0) {
            // گذار معکوس: کاور به جای خودش در لیست/کپسول برمی‌گردد
            npTransitioning = true
            val srcView = npSourceView
            val src = if (srcView != null && srcView.isAttachedToWindow &&
                srcView.width > 0) rectOnScreen(srcView) else npSourceRect
            val dst = rectOnScreen(cover)
            cover.animate().cancel()
            cover.pivotX = 0f; cover.pivotY = 0f
            val anim = cover.animate()
                .setDuration(380)
                .setInterpolator(Motion.springSoft)
            if (src != null) {
                val tr = SharedCoverTransition.fromTo(
                    src[0], src[1], src[2], src[3], dst[0], dst[1], dst[2], dst[3])
                anim.scaleX(tr.scaleX).scaleY(tr.scaleY)
                    .translationX(tr.translationX).translationY(tr.translationY)
            } else {
                anim.scaleX(0.55f).scaleY(0.55f)
                    .translationY(dp(120f).toFloat())
            }
            anim.withEndAction {
                npTransitioning = false
                nowPlaying.visibility = View.GONE
                nowPlaying.alpha = 1f; nowPlaying.translationY = 0f
                cover.scaleX = 1f; cover.scaleY = 1f
                cover.translationX = 0f; cover.translationY = 0f
            }.start()
            nowPlaying.animate().alpha(0f).setDuration(380)
                .setInterpolator(android.view.animation.AccelerateInterpolator())
                .start()
            AppLog.i("Motion", "گذار معکوس کاور به کتابخانه شروع شد")
        } else {
            npTransitioning = false
            nowPlaying.visibility = View.GONE
            nowPlaying.alpha = 1f; nowPlaying.translationY = 0f
        }
        // شمارش پخش چارت زیر صفحهٔ پخش تازه شده باشد
        if (chartPageOpen) buildChartPage()
        refreshPlaybackUi()
    }

    private var npSeek: SeekBar? = null
    private var npPos: TextView? = null
    private var npDur: TextView? = null
    private var npLyrics: TextView? = null
    private var seeking = false

    private fun dominantColor(bmp: Bitmap?): Int {
        if (bmp == null) return Palette.petrol
        return try {
            val small = Bitmap.createScaledBitmap(bmp, 8, 8, true)
            var r = 0L; var g = 0L; var b = 0L
            for (x in 0 until 8) for (y in 0 until 8) {
                val px = small.getPixel(x, y)
                r += Color.red(px); g += Color.green(px); b += Color.blue(px)
            }
            Color.rgb((r / 64).toInt(), (g / 64).toInt(), (b / 64).toInt())
        } catch (e: Exception) { Palette.petrol }
    }

    private fun npSignature(song: Song?, playing: Boolean): String {
        val player = MusicPlayer.player
        return "${song?.id}|$playing|$lyricsMode|${UiStyles.current}|${Palette.teal}|${L10n.isEn}|${player?.shuffleModeEnabled}|" +
            "${player?.repeatMode}|${song != null && store.favorites.contains(song.id)}|" +
            "${MusicPlayer.sleepTimerEndMs > 0}"
    }

    private fun buildNowPlaying() {
        val song = MusicPlayer.currentSong() ?: run { closeNowPlaying(); return }
        npSig = npSignature(song, MusicPlayer.player?.isPlaying == true)
        val player = MusicPlayer.player ?: return
        // چرخش صفحهٔ کاور از بازسازی صفحه رد می‌شود تا نپرد
        npDiscView?.let { npDiscRotation = it.rotation }
        npDiscAnimator?.cancel(); npDiscAnimator = null
        nowPlaying.removeAllViews()
        // روی نخ رابط کاربری فقط از کش بخوان؛ بارگذاری واقعی پایین، ناهمگام است
        val coverBmp = CoverCache.peek(song, dp(320f))
        val c = spotlightColors(song)
        nowPlaying.background = spotlightBg(c)

        // متن ترانهٔ واقعی کنار فایل؛ اگر نیست خطی ساخته نمی‌شود
        if (lrcForId != song.id) {
            lrcForId = song.id
            currentLrc = emptyList()
            io.execute {
                val lines = Lrc.loadFor(song)
                runOnUiThread {
                    currentLrc = lines
                    if (nowPlayingOpen && MusicPlayer.currentSong()?.id == song.id &&
                        lines.isNotEmpty()) buildNowPlaying()
                }
            }
        }

        // 0.0.39 (عکس مرتضی از 0.0.38): کپسول دیگر روی محتوای
        // اسکرول شناور نیست؛ ستون اصلی دو بخش دارد: محتوای
        // اسکرول‌شونده و بلوک کنترل ثابت پایین. این‌طوری نوار
        // پیشرفت و زمان‌ها و ردیف پایین هیچ‌وقت زیر کپسول گیر
        // نمی‌کنند و با عنوان بلند/فونت بزرگ هم کامل دیده می‌شوند.
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
        }
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            setPadding(dp(24f), dp(16f), dp(24f), dp(8f))
        }
        scroll.addView(col)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        nowPlaying.addView(root, FrameLayout.LayoutParams(-1, -1))

        // سربرگ: بازگشت + Vivlume/کتابخانهٔ محلی + AI + منو
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
        }
        header.addView(iconButton(R.drawable.ic_arrow_back, 46f, 23f, c.text,
            bg = rippleExact(this, roundedBgExact(
                Color.TRANSPARENT, 999f, this), 999f)) {
            closeNowPlaying()
        }.apply {
            contentDescription = L10n.t("بازگشت")
            layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f))
        })
        val headerTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        headerTexts.addView(label("Vivlume", 15f, c.text, bold = true,
            translate = false).apply { gravity = Gravity.CENTER })
        headerTexts.addView(label("کتابخانهٔ محلی", 12f, c.dim).apply {
            gravity = Gravity.CENTER
        })
        header.addView(headerTexts)
        lateinit var npAi: ImageView
        npAi = iconButton(R.drawable.ic_ai, 46f, 23f, c.accent,
            bg = rippleExact(this, roundedBgExact(
                Color.TRANSPARENT, 999f, this), 999f)) {
            Motion.pop(npAi, 1.15f); artistAiSheet(song)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f))
            contentDescription = L10n.t("دستیار هوش مصنوعی")
        }
        header.addView(npAi)
        lateinit var npMore: ImageView
        npMore = iconButton(R.drawable.ic_more, 46f, 23f, c.text,
            bg = rippleExact(this, roundedBgExact(
                Color.TRANSPARENT, 999f, this), 999f)) {
            Motion.pop(npMore, 1.15f); songMenu(song, npMore, nowPlayingTools = true)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f))
            contentDescription = L10n.t("گزینه‌های بیشتر")
        }
        header.addView(npMore)
        col.addView(header)

        val dm = resources.displayMetrics
        // اندازهٔ دیسک و فونت عنوان از بودجهٔ واقعی صفحه می‌آید:
        // عنوان بلند/فونت بزرگ دیسک را کوچک‌تر می‌کند تا کل
        // چیدمان بدون هم‌پوشانی جا شود (0.0.39)
        val plan = SpotlightPlayer.layoutPlan(
            widthDp = dm.widthPixels / dm.density,
            heightDp = dm.heightPixels / dm.density,
            fontScale = resources.configuration.fontScale,
            title = song.title,
            hasAlbum = song.album.isNotBlank(),
            hasLyricsLine = !lyricsMode && currentLrc.isNotEmpty())
        val discDp = plan.discDp

        if (lyricsMode) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(12f), dp(20f), dp(12f), dp(20f))
                layoutParams = LinearLayout.LayoutParams(-1, dp(discDp)).apply {
                    topMargin = dp(20f); bottomMargin = dp(10f)
                }
            }
            npLyrics = label(
                if (currentLrc.isEmpty())
                    "متن ترانه‌ای کنار این فایل پیدا نشد؛ فایل .lrc هم‌نام آهنگ را کنارش بگذار."
                else "…",
                20f, c.text, bold = true).apply { gravity = Gravity.CENTER }
            box.addView(npLyrics)
            npCover = box
            npDiscView = null
            col.addView(box)
        } else {
            // صفحهٔ دایره‌ای کاور: سوژهٔ غالب طرح؛ هنگام پخش می‌چرخد
            val discWrap = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(discDp), dp(discDp))
                    .apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        topMargin = dp(22f); bottomMargin = dp(8f)
                    }
                contentDescription = "${song.title} • ${song.artist}"
            }
            val disc = FrameLayout(this).apply {
                elevation = dp(14f).toFloat()
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c.divider)
                    setStroke(dp(1f), c.divider)
                }
                layoutParams = FrameLayout.LayoutParams(-1, -1)
            }
            val cover = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) {
                        outline.setOval(0, 0, view.width, view.height)
                    }
                }
                layoutParams = FrameLayout.LayoutParams(-1, -1)
                if (coverBmp != null) setImageBitmap(coverBmp)
                else {
                    setImageDrawable(icon(R.drawable.ic_music, c.accent))
                    val pad = dp(discDp * 0.30f)
                    setPadding(pad, pad, pad, pad)
                }
            }
            disc.addView(cover)
            // سوراخ وسط صفحه و برچسب مرکزی ساده، بدون درخشش و تزئین اضافه
            val labelSize = dp(discDp * 0.30f)
            disc.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c.capsuleBg)
                    setStroke(dp(1f), c.divider)
                }
                layoutParams = FrameLayout.LayoutParams(labelSize, labelSize)
                    .apply { gravity = Gravity.CENTER }
            })
            val holeSize = dp(14f)
            disc.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c.bgBottom)
                }
                layoutParams = FrameLayout.LayoutParams(holeSize, holeSize)
                    .apply { gravity = Gravity.CENTER }
            })
            discWrap.addView(disc)
            npCover = discWrap
            npDiscView = disc
            col.addView(discWrap)
            installCoverSwipe(discWrap)
            // چرخش هماهنگ با پخش/مکث و سوییچ انیمیشن برنامه
            disc.rotation = if (Motion.enabled(this)) npDiscRotation % 360f else 0f
            if (SpotlightPlayer.shouldSpin(player.isPlaying, Motion.enabled(this))) {
                val start = disc.rotation
                npDiscAnimator = android.animation.ObjectAnimator
                    .ofFloat(disc, View.ROTATION, start, start + 360f).apply {
                        duration = SpotlightPlayer.DISC_TURN_MS
                        interpolator = android.view.animation.LinearInterpolator()
                        repeatCount = android.animation.ValueAnimator.INFINITE
                        start()
                    }
            }
            if (coverBmp == null) io.execute {
                val bmp = CoverCache.get(this, song, dp(320f)) ?: return@execute
                runOnUiThread {
                    if (nowPlayingOpen && MusicPlayer.currentSong()?.id == song.id) {
                        cover.setPadding(0, 0, 0, 0)
                        cover.setImageBitmap(bmp)
                        nowPlaying.background = spotlightBg(spotlightColors(song))
                    }
                }
            }
        }

        // عنوان بزرگ + خواننده + آلبوم؛ سلسله‌مراتب تایپوگرافی واضح
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
                .apply { topMargin = dp(14f) }
        }
        titles.addView(label(song.title, 24f, c.text, bold = true,
            translate = false).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.12f)
            // فونت تطبیقی عنوان بلند (0.0.39): 29 یا 24 یا 21
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, plan.titleSp)
        })
        titles.addView(label(song.artist, 16f, c.dim, translate = false).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(5f), 0, 0)
        })
        if (song.album.isNotBlank()) titles.addView(
            label(song.album, 13f, c.dim, translate = false).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(3f), 0, 0)
            })
        // یک خط متن واقعی ترانه، فقط اگر فایل .lrc کنار آهنگ هست
        npLyrics = null
        if (!lyricsMode && currentLrc.isNotEmpty()) {
            npLyrics = label("…", 14.5f, c.accent).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(8f), dp(10f), dp(8f), 0)
            }
            titles.addView(npLyrics)
        }
        npTitles = titles
        col.addView(titles)

        // نوار پیشرفت باریک لهجه‌ای + زمان‌ها
        npSeek = spotlightSeek(c, c.accent,
            onScrub = { progress ->
                val dur = player.duration.coerceAtLeast(0)
                npPos?.text = TimeFmt.format(dur * progress / 1000)
            },
            onStart = { seeking = true },
            onStop = { progress ->
                seeking = false
                val dur = player.duration
                if (dur > 0) player.seekTo(dur * progress / 1000)
            }).apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2)
                .apply { topMargin = dp(12f) }
        }
        col.addView(npSeek)
        val (times, labels) = spotlightTimes(c, "0:00",
            TimeFmt.format(song.durationMs))
        npPos = labels.first; npDur = labels.second
        col.addView(times)

        // 0.0.37 (عکس مرتضی): آیکون متن ترانه و قرص وسط یک کار
        // می‌کردند؛ آیکون تکراری حذف شد و فقط قرص وسط برای
        // جابه‌جایی کاور/متن ماند، آیکون صف سر جایش است. همهٔ
        // دکمه‌های پخش داخل کپسول‌اند و بین کپسول و این ردیف
        // فاصلهٔ عمودی واقعی هست تا چسبیده نباشند.
        // تایمر خواب/سرعت در منوی سه‌نقطهٔ بالا هستند؛ اکولایزر
        // از 0.0.38 سمت چپ همین ردیف است (عکس مرتضی: تقارن با
        // آیکون صف سمت راست) و از منو حذف شد تا تکراری نباشد.
        val capsule = glassControlCapsule(song, c, {
            npSig = npSignature(song, MusicPlayer.player?.isPlaying == true)
        })
        capsule.layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val quietRow = FrameLayout(this).apply {
            // چپ/راست فیزیکی صفحه در هر دو زبان یکسان می‌ماند تا
            // اکولایزر چپ و صف راست متقارن بمانند (0.0.38)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(SpotlightPlayer.CAPSULE_QUIET_GAP_DP)
                marginStart = dp(28f); marginEnd = dp(28f)
            }
        }
        // قرص وسط: نمای جاری (کاور/متن ترانه) را نشان می‌دهد و با
        // لمس بین صفحهٔ چرخان کاور و متن ترانه جابه‌جا می‌شود؛
        // تنها راه جابه‌جایی نما همین قرص است
        val viewNow = SpotlightPlayer.viewOf(lyricsMode)
        val coverPill = label(SpotlightPlayer.coverPillLabelFa(viewNow),
            13.5f, c.text, bold = true).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            minimumHeight = dp(46f)
            setPadding(dp(22f), dp(10f), dp(22f), dp(10f))
            background = rippleExact(this@MusicActivity, roundedBgExact(
                withAlpha(c.capsuleBg, maxOf(UiStyles.glassAlpha(), 0x8C)),
                999f, this@MusicActivity, Palette.glassBorder), 999f)
            isClickable = true
            isFocusable = true
            contentDescription = L10n.t(
                SpotlightPlayer.coverPillLabelFa(
                    SpotlightPlayer.viewAfterCoverPill(viewNow)))
            layoutParams = FrameLayout.LayoutParams(-2, -2).apply {
                gravity = Gravity.CENTER
            }
            setOnClickListener {
                Motion.pop(this, 1.08f)
                lyricsMode = SpotlightPlayer.viewAfterCoverPill(viewNow) ==
                    SpotlightPlayer.NowPlayingView.LYRICS
                buildNowPlaying()
            }
        }
        quietRow.addView(coverPill)
        lateinit var eqBtn: ImageView
        eqBtn = iconButton(R.drawable.ic_line_equalizer, 46f, 23f, c.dim,
            bg = rippleExact(this, roundedBgExact(
                Color.TRANSPARENT, 999f, this), 999f)) {
            Motion.pop(eqBtn, 1.15f); equalizerSheet()
        }.apply {
            contentDescription = L10n.t("اکولایزر")
            layoutParams = FrameLayout.LayoutParams(dp(46f), dp(46f)).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
            }
        }
        quietRow.addView(eqBtn)
        lateinit var queueBtn: ImageView
        queueBtn = iconButton(R.drawable.ic_line_queue, 46f, 23f, c.dim,
            bg = rippleExact(this, roundedBgExact(
                Color.TRANSPARENT, 999f, this), 999f)) {
            Motion.pop(queueBtn, 1.15f); openQueuePage()
        }.apply {
            contentDescription = L10n.t("صف پخش")
            layoutParams = FrameLayout.LayoutParams(dp(46f), dp(46f)).apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            }
        }
        quietRow.addView(queueBtn)

        // بلوک کنترل ثابت پایین ستون (0.0.39): روی محتوا نمی‌نشیند
        val capsuleBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            setPadding(0, dp(4f), 0, dp(14f))
        }
        capsuleBox.applyNavBarBottomPadding(dp(14f))
        capsuleBox.addView(capsule)
        capsuleBox.addView(quietRow)
        root.addView(capsuleBox)

        refreshProgress()
        // گذار تعویض آهنگ: کاور و عنوان از سمت آهنگ بعدی/قبلی می‌آیند
        if (pendingTrackDir != 0) {
            val fromX = TrackChange.fromXDp(pendingTrackDir, L10n.isEn)
            npCover?.let { Motion.fadeSlideIn(it, fromXDp = fromX, fromYDp = 0f, dur = 380) }
            npTitles?.let { t ->
                t.postDelayed({
                    Motion.fadeSlideIn(t, fromXDp = fromX * 0.6f, fromYDp = 0f, dur = 320)
                }, 60)
            }
            pendingTrackDir = 0
        }
        if (pendingPlayPop) {
            npCover?.let { Motion.coverSettle(it, player.isPlaying) }
            pendingPlayPop = false
        }
    }


    /** سوایپ افقی روی کاور: آهنگ بعدی/قبلی (۱٫۱۰٫۱۰) */
    private fun installCoverSwipe(cover: View) {
        var downX = 0f; var downY = 0f
        cover.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    true
                }
                android.view.MotionEvent.ACTION_UP -> {
                    val delta = SwipeMath.delta(e.x - downX, e.y - downY,
                        dp(56f).toFloat(), rtl = !L10n.isEn)
                    if (delta > 0) { trackDirHint = 1; MusicPlayer.player?.seekToNextMediaItem() }
                    else if (delta < 0) { trackDirHint = -1; MusicPlayer.player?.seekToPreviousMediaItem() }
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    true
                }
                android.view.MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false); true
                }
                else -> true
            }
        }
    }

    private fun refreshProgress() {
        val player = MusicPlayer.player ?: return
        // نوار وضعیت آهنگ در لیست و مینی‌پلیر نرم جلو برود (۱٫۱۰٫۱۰)
        val fraction = currentProgressFraction()
        val fills = progressFills + listOfNotNull(miniProgressFill)
        for (fill in fills) {
            if (fill.pivotX == 0f && fill.width > 0) fill.pivotX = 0f
            if (Motion.enabled(this) && player.isPlaying) {
                fill.animate().scaleX(fraction).setDuration(520)
                    .setInterpolator(android.view.animation.LinearInterpolator()).start()
            } else {
                fill.animate().cancel(); fill.scaleX = fraction
            }
        }
        if (queuePageOpen && !qSeeking) {
            val qDurMs = player.duration
            if (qDurMs > 0) {
                qSeek?.progress = (player.currentPosition * 1000 / qDurMs).toInt()
                qDur?.text = TimeFmt.format(qDurMs)
            }
            qPos?.text = TimeFmt.format(player.currentPosition)
        }
        miniPosLabel?.text = TimeFmt.format(player.currentPosition)
        if (player.duration > 0) miniDurLabel?.text = TimeFmt.format(player.duration)
        if (nowPlayingOpen && !seeking) {
            val dur = player.duration
            if (dur > 0) {
                npSeek?.progress = (player.currentPosition * 1000 / dur).toInt()
                npDur?.text = TimeFmt.format(dur)
            }
            npPos?.text = TimeFmt.format(player.currentPosition)
            if (currentLrc.isNotEmpty() && npLyrics != null) {
                val idx = Lrc.lineAt(currentLrc, player.currentPosition)
                val text = if (idx >= 0) currentLrc[idx].text else "…"
                if (npLyrics?.text != text) npLyrics?.text = text
            }
        }
    }

    private fun saveLastState() {
        val player = MusicPlayer.player ?: return
        val song = MusicPlayer.currentSong() ?: return
        store.lastSongId = song.id
        store.lastPositionMs = player.currentPosition.coerceAtLeast(0)
        store.lastQueueIds = MusicPlayer.queueSongs().map { it.id }
        store.lastQueueIndex = player.currentMediaItemIndex
        io.execute { store.save() }
    }


    /** شیت AI موسیقی (۱٫۱۶٫۱): اطلاعات خواننده | چت، مثل شیت فیلم */
    private fun artistAiSheet(song: Song) {
        val artist = song.artist.trim()
        val unknown = artist.isBlank() || artist.lowercase() in setOf(
            "unknown", "unknown artist", "هنرمند ناشناس", "<unknown>")
        val langFa = !L10n.isEn
        val others = if (unknown) emptyList()
            else songs.filter { it.artist.trim() == artist && it.id != song.id }
        val content = aiTabsContent(
            prefs = prefs,
            infoTabTitle = "اطلاعات خواننده",
            heading = if (unknown) L10n.t("هنرمند ناشناس") else artist,
            subheading = song.title + if (song.album.isNotBlank())
                " • " + song.album else "",
            wikiQuery = if (unknown) null else artist,
            photoKind = Wikipedia.Kind.ARTIST,
            infoPrompt = if (unknown) null
                else AiPrompts.artistInfo(artist, song.title, langFa),
            chatHint = "دربارهٔ این خواننده بپرس…",
            chatContextNote = if (langFa)
                "(دربارهٔ خوانندهٔ «$artist» و آهنگ «${song.title}» جواب بده.)"
            else "(Answer about the artist \"$artist\" and song \"${song.title}\")",
            noKeyText = if (unknown)
                "نام خوانندهٔ این آهنگ در فایل ثبت نشده است؛ برای اطلاعات خواننده اول کلید API خودت را در تنظیمات دستیار وارد کن."
            else "برای اطلاعات خواننده اول کلید API خودت را در تنظیمات دستیار وارد کن. " +
                "کلید رایگان Gemini از aistudio.google.com/apikey گرفته می‌شود و فقط رمزنگاری‌شده روی گوشی تو می‌ماند.",
            links = if (unknown) emptyList() else listOf(
                (if (langFa) "یوتیوب" else "YouTube") to
                    Wikipedia.youtubeSearchUrl(artist),
                "Spotify" to Wikipedia.spotifySearchUrl(artist)),
            extraInfo = { pane ->
                if (others.isNotEmpty()) {
                    pane.addView(label("از این خواننده در کتابخانه‌ات", 14f,
                        Palette.text, bold = true).apply {
                        setPadding(0, dp(16f), 0, dp(8f))
                    })
                    val queue = listOf(song) + others
                    others.take(12).forEachIndexed { i, other ->
                        val row = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            layoutDirection = L10n.dir
                            background = ripple(this@MusicActivity,
                                glassBg(this@MusicActivity), WinUi.CARD_RADIUS)
                            setPadding(dp(12f), dp(9f), dp(12f), dp(9f))
                            layoutParams = LinearLayout.LayoutParams(-1, -2)
                                .apply { bottomMargin = dp(6f) }
                            isClickable = true
                            Motion.pressable(this, 0.97f)
                            setOnClickListener {
                                trackDirHint = 1
                                MusicPlayer.playQueue(this@MusicActivity, queue, i + 1)
                            }
                        }
                        row.addView(coverView(other, 40f))
                        val texts = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            setPaddingRelative(dp(10f), 0, dp(8f), 0)
                            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                        }
                        texts.addView(label(other.title, 14f, Palette.text,
                            bold = true, translate = false).singleLineAutoSize())
                        texts.addView(label(other.album, 12f, Palette.textDim,
                            translate = false).singleLineAutoSize())
                        row.addView(texts)
                        pane.addView(row)
                    }
                }
            },
            onSettings = {
                startActivity(android.content.Intent(this, SettingsActivity::class.java))
            })
        playerBottomSheet("دستیار هوش مصنوعی", content)
        AppLog.i("AI", "شیت AI موسیقی باز شد؛ خواننده: $artist")
    }

    private fun sleepSheet() {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: android.app.Dialog
        for (min in listOf(5, 10, 15, 30, 45, 60)) {
            sheetRow(content, R.drawable.ic_timer, "$min دقیقه") {
                MusicPlayer.setSleepTimer(min)
                dialog.dismiss()
                toast("تایمر خواب تنظیم شد")
                if (nowPlayingOpen) buildNowPlaying()
            }
        }
        sheetRow(content, R.drawable.ic_close, "خاموش‌کردن تایمر خواب") {
            MusicPlayer.setSleepTimer(0)
            dialog.dismiss()
            if (nowPlayingOpen) buildNowPlaying()
        }
        dialog = playerBottomSheet("تایمر خواب", content)
    }

    private fun speedSheet() {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: android.app.Dialog
        for (speed in listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)) {
            sheetRow(content,
                if (prefs.musicSpeed == speed) R.drawable.ic_check else R.drawable.ic_speed,
                "${speed}×") {
                prefs.musicSpeed = speed
                MusicPlayer.player?.setPlaybackSpeed(speed)
                dialog.dismiss()
            }
        }
        dialog = playerBottomSheet("سرعت پخش موسیقی", content)
    }

    private fun equalizerSheet() {
        // اکولایزر سمت سرویس پخش است (۱٫۱۰٫۳)؛ وضعیتش با فرمان سفارشی خوانده می‌شود
        MusicPlayer.eqGet(this) { extras ->
            val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val bands = extras?.getInt("bands", 0) ?: 0
            if (extras == null || bands == 0) {
                content.addView(label(
                    "اکولایزر روی این گوشی در دسترس نیست؛ اول یک آهنگ پخش کن و دوباره امتحان کن.",
                    14f, Palette.textDim))
                playerBottomSheet("اکولایزر", content)
                return@eqGet
            }
            val rangeMin = extras.getInt("rangeMin")
            val rangeMax = extras.getInt("rangeMax")
            val levels = extras.getIntArray("levels") ?: IntArray(bands)
            val freqs = extras.getIntArray("freqs") ?: IntArray(bands)
            val bandSeeks = mutableListOf<SeekBar>()
            for (b in 0 until bands) {
                val freq = freqs.getOrElse(b) { 0 }
                val labelText = if (freq >= 1000) "${freq / 1000} kHz" else "$freq Hz"
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutDirection = View.LAYOUT_DIRECTION_LTR
                    setPadding(0, dp(4f), 0, dp(4f))
                }
                row.addView(label(labelText, 12.5f, Palette.textDim, translate = false).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(64f), -2)
                })
                val seek = SeekBar(this).apply {
                    layoutDirection = View.LAYOUT_DIRECTION_LTR
                    max = rangeMax - rangeMin
                    progress = levels.getOrElse(b) { 0 } - rangeMin
                    progressTintList = android.content.res.ColorStateList.valueOf(Palette.tealGlow)
                    thumb = winUiSliderThumb(this@MusicActivity, Palette.tealGlow, 14f)
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                            if (fromUser) MusicPlayer.eqSetLevel(b, rangeMin + p)
                        }
                        override fun onStartTrackingTouch(sb: SeekBar?) {}
                        override fun onStopTrackingTouch(sb: SeekBar?) {}
                    })
                }
                row.addView(seek)
                bandSeeks.add(seek)
                content.addView(row)
            }
            val presets = extras.getStringArray("presets") ?: emptyArray()
            if (presets.isNotEmpty()) {
                content.addView(label("پیش‌تنظیم‌ها", 14f, Palette.text, bold = true).apply {
                    setPadding(0, dp(14f), 0, dp(8f))
                })
                // انتخاب پیش‌تنظیم درجا اعمال می‌شود؛ شیت بسته و از نو باز نمی‌شود
                // تا صفحه چشمک نزند (۱٫۱۰٫۷: قبلاً dismiss + ساخت دوبارهٔ شیت بود)
                val presetRows = mutableListOf<LinearLayout>()
                presets.forEachIndexed { idx, name ->
                    lateinit var row: LinearLayout
                    row = sheetRow(content, R.drawable.ic_line_equalizer, name) {
                        MusicPlayer.eqUsePreset(idx)
                        presetRows.forEach {
                            it.background = ripple(this@MusicActivity,
                                glassBg(this@MusicActivity), WinUi.CARD_RADIUS)
                        }
                        row.background = ripple(this@MusicActivity,
                            roundedBg(withAlpha(Palette.teal, 0x66), WinUi.CARD_RADIUS,
                                this@MusicActivity), WinUi.CARD_RADIUS)
                        // سطح باندها را از سرویس بخوان و اسلایدرها را درجا به‌روز کن
                        content.postDelayed({
                            MusicPlayer.eqGet(this@MusicActivity) { updated ->
                                val newLevels = updated?.getIntArray("levels")
                                    ?: return@eqGet
                                bandSeeks.forEachIndexed { b, seek ->
                                    val target = (newLevels.getOrElse(b) { 0 } - rangeMin)
                                        .coerceIn(0, seek.max)
                                    if (android.os.Build.VERSION.SDK_INT >= 24)
                                        seek.setProgress(target, true)
                                    else seek.progress = target
                                }
                            }
                        }, 120)
                    }
                    presetRows.add(row)
                }
            }
            playerBottomSheet("اکولایزر", content)
        }
    }
}
