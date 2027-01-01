package com.vivlume.media

import android.Manifest
import android.app.Activity
import android.app.UiModeManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * حالت تلویزیون (۱٫۱۷٫۰): روی Android TV / Mi Box صفحهٔ اصلی افقی با
 * ناوبری عمودی و فوکوس ریموت باز می‌شود؛ روی گوشی هیچ تغییری نیست.
 * تشخیص: UiModeManager (UI_MODE_TYPE_TELEVISION) یا ویژگی leanback.
 */
object TvMode {
    /** منطق خالص تشخیص برای تست واحد */
    fun isTv(uiModeType: Int, hasLeanback: Boolean): Boolean =
        uiModeType == Configuration.UI_MODE_TYPE_TELEVISION || hasLeanback

    fun isTv(ctx: Context): Boolean {
        val uiMode = (ctx.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)
            ?.currentModeType ?: Configuration.UI_MODE_TYPE_NORMAL
        val leanback = ctx.packageManager
            .hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        return isTv(uiMode, leanback)
    }

    enum class RemoteAction { TOGGLE_PLAY, PLAY, PAUSE, SEEK_BACK, SEEK_FORWARD, SHOW_CONTROLS, NONE }

    /** نگاشت کلید ریموت به عمل پلیر؛ منطق خالص برای تست واحد */
    fun remoteAction(keyCode: Int): RemoteAction = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_SPACE -> RemoteAction.TOGGLE_PLAY
        KeyEvent.KEYCODE_MEDIA_PLAY -> RemoteAction.PLAY
        KeyEvent.KEYCODE_MEDIA_PAUSE -> RemoteAction.PAUSE
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND,
        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> RemoteAction.SEEK_BACK
        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
        KeyEvent.KEYCODE_MEDIA_NEXT -> RemoteAction.SEEK_FORWARD
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_MENU -> RemoteAction.SHOW_CONTROLS
        else -> RemoteAction.NONE
    }

    /** نسبت پیشرفت ادامهٔ تماشا (۰..۱)؛ منطق خالص برای تست واحد */
    fun progressFraction(positionMs: Long, durationMs: Long): Float =
        if (durationMs <= 0L) 0f
        else (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
}

/**
 * صفحهٔ اصلی تلویزیون: ناوبری عمودی (خانه/ویدیوها/تنظیمات)، ردیف
 * «ادامهٔ تماشا» با کارت‌های بزرگ و گرید ویدیوها. همهٔ عناصر با
 * D-pad فوکوس‌پذیرند؛ فوکوس با حلقهٔ خردلی و بزرگ‌شدن ملایم دیده
 * می‌شود (زیر سوییچ انیمیشن‌ها). رنگ‌ها از پالت انتخابی کاربر در
 * گونهٔ تیره می‌آیند تا روی تلویزیون خوانا بماند (کنتراست ≥۴٫۵:۱).
 */
class TvActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var spec: PaletteSpec
    private lateinit var contentBox: LinearLayout
    private lateinit var scroll: ScrollView
    private var videos: List<VideoItem> = emptyList()
    private var loaded = false
    private var section = SECTION_HOME
    private val io = Executors.newSingleThreadExecutor()
    private val navViews = mutableListOf<Pair<Int, TextView>>()

    companion object {
        private const val SECTION_HOME = 0
        private const val SECTION_VIDEOS = 1
        private const val SECTION_SETTINGS = 2
    }

    // رنگ‌های تیرهٔ پالت جاری (مستقل از شب/روز گوشی)
    private val bg get() = spec.deep
    private val surface get() = spec.surface
    private val accent get() = spec.accent
    private val inkOnAccent get() = Contrast.ensure(0xFF101010.toInt(), accent)
    private val textMain get() = Contrast.ensure(0xFFFFFFFF.toInt(), bg)
    private val textDim get() = Contrast.ensure(blend(0xFFFFFFFF.toInt(), bg, 0.35f), bg)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Motion.applyActivityAnimations(this)
        AppLog.init(this)
        prefs = Prefs(this)
        L10n.init(this, prefs)
        AppTheme.apply(this, prefs)
        spec = Palettes.byId(prefs.paletteId)
        AppLog.i("TV", "حالت تلویزیون باز شد (پالت=${spec.id} زبان=${L10n.lang})")
        window.statusBarColor = bg
        window.navigationBarColor = bg
        buildUi()
        ensurePermissionAndLoad()
    }

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        // برگشت از پلیر/تنظیمات: ادامهٔ تماشا و پالت تازه شود
        val fresh = Palettes.byId(prefs.paletteId)
        if (fresh.id != spec.id) { spec = fresh; buildUi() }
        if (loaded) renderContent()
    }

    private fun buildUi() {
        navViews.clear()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = L10n.dir
            setBackgroundColor(bg)
        }
        // ناوبری عمودی
        val rail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28f), dp(36f), dp(20f), dp(28f))
            setBackgroundColor(blend(bg, 0xFF000000.toInt(), 0.25f))
        }
        rail.addView(TextView(this).apply {
            text = "Vivlume"
            textSize = 26f
            setTextColor(textMain)
            typeface = Typeface.DEFAULT_BOLD
        })
        rail.addView(TextView(this).apply {
            text = L10n.t("حالت تلویزیون")
            textSize = 15f
            setTextColor(textDim)
            setPadding(0, dp(4f), 0, dp(28f))
        })
        rail.addView(navItem(SECTION_HOME, L10n.t("خانه")))
        rail.addView(navItem(SECTION_VIDEOS, L10n.t("ویدیوها")))
        rail.addView(navItem(SECTION_SETTINGS, L10n.t("تنظیمات")))
        root.addView(rail, LinearLayout.LayoutParams(dp(250f),
            ViewGroup.LayoutParams.MATCH_PARENT))

        scroll = ScrollView(this).apply {
            isFillViewport = true
            layoutDirection = L10n.dir
        }
        contentBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(36f), dp(36f), dp(48f), dp(48f))
        }
        scroll.addView(contentBox, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        setContentView(root)
        updateNavSelection()
        renderContent()
        // فوکوس اولیه روی «خانه» تا ریموت از همان اول کار کند
        navViews.firstOrNull()?.second?.post { navViews.first().second.requestFocus() }
    }

    private fun navItem(id: Int, label: String): TextView {
        val tv = TextView(this).apply {
            text = label
            textSize = 20f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18f), dp(14f), dp(18f), dp(14f))
            isFocusable = true
            isClickable = true
            setOnClickListener { selectSection(id) }
            setOnFocusChangeListener { v, focused -> styleNav(v as TextView, id, focused) }
        }
        navViews.add(id to tv)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = dp(10f)
        tv.layoutParams = lp
        return tv
    }

    private fun styleNav(tv: TextView, id: Int, focused: Boolean) {
        val selected = section == id
        when {
            focused -> {
                tv.background = roundedBgExact(accent, 12f, this)
                tv.setTextColor(inkOnAccent)
            }
            selected -> {
                tv.background = roundedBgExact(withAlpha(accent, 0x33), 12f, this)
                tv.setTextColor(textMain)
            }
            else -> {
                tv.background = null
                tv.setTextColor(textDim)
            }
        }
        tv.typeface = if (focused || selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private fun updateNavSelection() {
        for ((id, tv) in navViews) styleNav(tv, id, tv.hasFocus())
    }

    private fun selectSection(id: Int) {
        if (id == SECTION_SETTINGS) {
            startActivity(Intent(this, SettingsActivity::class.java))
            return
        }
        section = id
        updateNavSelection()
        renderContent()
        scroll.scrollTo(0, 0)
    }

    private fun sectionTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 24f
        setTextColor(textMain)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(10f), 0, dp(16f))
    }

    private fun renderContent() {
        if (!::contentBox.isInitialized) return
        contentBox.removeAllViews()
        if (!loaded) {
            contentBox.addView(sectionTitle(L10n.t("در حال جست‌وجوی ویدیوها…")))
            return
        }
        if (section == SECTION_HOME) {
            val recents = prefs.recents()
            if (recents.isNotEmpty()) {
                contentBox.addView(sectionTitle(L10n.t("ادامهٔ تماشا")))
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                for (r in recents.take(12)) {
                    val match = videos.firstOrNull { it.uri.toString() == r.uri }
                    row.addView(videoCard(
                        uri = Uri.parse(r.uri), title = r.title,
                        durationMs = match?.durationMs ?: 0L,
                        positionMs = prefs.position(r.uri),
                        widthDp = 320f))
                }
                contentBox.addView(HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(row)
                })
            }
        }
        contentBox.addView(sectionTitle(L10n.t("همهٔ ویدیوها")))
        if (videos.isEmpty()) {
            contentBox.addView(TextView(this).apply {
                text = L10n.t("هنوز ویدیویی پیدا نشد")
                textSize = 18f
                setTextColor(textDim)
                setPadding(0, 0, 0, dp(20f))
            })
            contentBox.addView(actionButton(L10n.t("انتخاب ویدیو از فایل‌ها")) { pickVideo() })
            return
        }
        val sorted = VideoSort.sort(videos, prefs.sortMode,
            { it.title }, { it.sizeBytes }, { it.dateModified })
        val columns = 4
        var row: LinearLayout? = null
        sorted.forEachIndexed { i, v ->
            if (i % columns == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                contentBox.addView(row)
            }
            row!!.addView(videoCard(v.uri, v.title, v.durationMs,
                prefs.position(v.uri.toString()), widthDp = 270f))
        }
    }

    /** کارت ویدیو: بندانگشتی ۱۶:۹، عنوان درشت، مدت و نوار پیشرفت */
    private fun videoCard(uri: Uri, title: String, durationMs: Long,
                          positionMs: Long, widthDp: Float): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isClickable = true
            setPadding(dp(10f), dp(10f), dp(10f), dp(12f))
            background = roundedBgExact(surface, 12f, this@TvActivity,
                withAlpha(0xFFFFFFFF.toInt(), 0x22))
            setOnClickListener { play(uri, title) }
            setOnFocusChangeListener { v, focused -> styleCard(v, focused) }
        }
        val thumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(blend(surface, 0xFF000000.toInt(), 0.35f))
            roundedClip(8f)
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }
        val thumbWrap = FrameLayout(this)
        thumbWrap.addView(thumb)
        // برچسب استریم روی تامنیل ادامهٔ تماشا (0.0.34) مثل صفحهٔ اصلی گوشی
        if (RecentSource.isStreamUri(uri.toString())) {
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = L10n.dir
                background = roundedBgExact(Color.parseColor("#D903161F"), 999f, this@TvActivity,
                    withAlpha(0xFFFFFFFF.toInt(), 0x33))
                setPadding(dp(10f), dp(5f), dp(12f), dp(5f))
                layoutParams = FrameLayout.LayoutParams(-2, -2,
                    Gravity.TOP or Gravity.START).apply {
                    setMargins(dp(10f), dp(10f), dp(10f), 0)
                }
            }
            chip.addView(ImageView(this).apply {
                setImageDrawable(icon(R.drawable.ic_stream, accent))
                layoutParams = LinearLayout.LayoutParams(dp(18f), dp(18f))
                    .apply { marginEnd = dp(6f) }
            })
            chip.addView(TextView(this).apply {
                text = L10n.t("استریم"); textSize = 14f
                setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            })
            thumbWrap.addView(chip)
        }
        card.addView(thumbWrap, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(widthDp * 9f / 16f)))
        Thumbs.load(this, uri, thumb, 640, 360)
        card.addView(TextView(this).apply {
            text = title
            textSize = 17f
            setTextColor(textMain)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(10f), 0, 0)
        })
        if (durationMs > 0) {
            card.addView(TextView(this).apply {
                text = TimeFmt.format(durationMs)
                textSize = 14f
                setTextColor(textDim)
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                gravity = if (L10n.isEn) Gravity.START else Gravity.END
            })
        }
        val fraction = TvMode.progressFraction(positionMs, durationMs)
        if (fraction > 0f) {
            val track = FrameLayout(this).apply {
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                background = roundedBgExact(withAlpha(0xFFFFFFFF.toInt(), 0x33), 999f, this@TvActivity)
            }
            val fill = View(this).apply {
                background = roundedBgExact(accent, 999f, this@TvActivity)
            }
            track.addView(fill, FrameLayout.LayoutParams(0, dp(5f)))
            track.post {
                val w = (track.width * fraction).toInt().coerceAtLeast(dp(6f))
                fill.layoutParams = FrameLayout.LayoutParams(w, dp(5f))
            }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(5f))
            lp.topMargin = dp(8f)
            card.addView(track, lp)
        }
        val lp = LinearLayout.LayoutParams(dp(widthDp), ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.marginEnd = dp(18f)
        lp.bottomMargin = dp(18f)
        card.layoutParams = lp
        return card
    }

    private fun styleCard(v: View, focused: Boolean) {
        v.background = if (focused)
            roundedBgExact(blend(surface, accent, 0.18f), 12f, this, accent)
        else
            roundedBgExact(surface, 12f, this, withAlpha(0xFFFFFFFF.toInt(), 0x22))
        // حلقهٔ فوکوس خردلی ضخیم‌تر از حاشیهٔ عادی
        if (focused) (v.background as? android.graphics.drawable.GradientDrawable)
            ?.setStroke(dp(3f), accent)
        val target = if (focused) 1.05f else 1f
        if (Motion.enabled(this)) {
            v.animate().scaleX(target).scaleY(target).setDuration(160).start()
        } else {
            v.scaleX = target; v.scaleY = target
        }
        v.elevation = if (focused) dp(10f).toFloat() else 0f
        if (focused) v.requestRectangleOnScreen(
            android.graphics.Rect(0, 0, v.width, v.height), false)
    }

    private fun actionButton(label: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(dp(24f), dp(14f), dp(24f), dp(14f))
            isFocusable = true
            isClickable = true
            background = roundedBgExact(accent, 12f, this@TvActivity)
            setTextColor(inkOnAccent)
            typeface = Typeface.DEFAULT_BOLD
            setOnClickListener { onClick() }
            setOnFocusChangeListener { v, focused -> styleCard(v, focused) }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

    private fun play(uri: Uri, title: String) {
        prefs.addRecent(uri.toString(), title)
        AppLog.i("TV", "پخش از حالت تلویزیون")
        startActivity(Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_URI, uri.toString())
            putExtra(PlayerActivity.EXTRA_TITLE, title)
            putExtra(InternalPlayerLaunch.EXTRA_TOKEN,
                InternalPlayerLaunch.register(uri.toString()))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
    }

    private fun pickVideo() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try { startActivityForResult(intent, 20) }
        catch (e: Exception) {
            Toast.makeText(this, L10n.t("انتخاب‌گر فایل روی این دستگاه نیست"),
                Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("legacy")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 20 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {}
            var name = L10n.t("ویدیو")
            try {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME),
                    null, null, null)?.use {
                    if (it.moveToFirst()) name = it.getString(0) ?: name
                }
            } catch (e: Exception) {}
            play(uri, name)
        }
    }

    private fun ensurePermissionAndLoad() {
        val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO
                   else Manifest.permission.READ_EXTERNAL_STORAGE
        if (checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) loadVideos()
        else requestPermissions(arrayOf(perm), 10)
    }

    override fun onRequestPermissionsResult(requestCode: Int,
        permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 10 &&
            grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) loadVideos()
        else {
            loaded = true
            videos = emptyList()
            renderContent()
            Toast.makeText(this, L10n.t("دسترسی به ویدیوها داده نشد"),
                Toast.LENGTH_LONG).show()
        }
    }

    private fun loadVideos() {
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
                        val uri = ContentUris.withAppendedId(
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(idI))
                        val folder = if (bucketI >= 0) c.getString(bucketI) ?: "" else ""
                        items.add(VideoItem(uri, c.getString(nameI) ?: "ویدیو",
                            c.getLong(durI), c.getLong(sizeI), c.getLong(dateI), folder))
                    }
                }
            } catch (e: Exception) {
                AppLog.w("TV", "خواندن ویدیوهای دستگاه ناموفق: ${e.message}")
            }
            runOnUiThread {
                videos = items
                loaded = true
                AppLog.i("TV", "ویدیوهای حالت تلویزیون: ${items.size}")
                renderContent()
            }
        }
    }
}
