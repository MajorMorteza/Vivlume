package com.vivlume.media

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

/**
 * صفحهٔ اصلی با RecyclerView (نسخهٔ ۱٫۸٫۹).
 *
 * قبلاً کل صفحهٔ اصلی یک ScrollView بود و کارت همهٔ ویدیوها یکجا ساخته
 * می‌شد؛ با صدها ویدیو شروع برنامه و اسکرول کند و پرمصرف بود. حالا
 * سربرگ‌ها (hero، زبانه‌ها، ادامهٔ تماشا، نوار ابزار کتابخانه) و
 * ویدیوها/پوشه‌ها آیتم‌های یک RecyclerView با DiffUtil هستند و فقط
 * کارت‌های روی صفحه ساخته و بازیافت می‌شوند. چینش دو ستونه با
 * GridLayoutManager دو ستونی است و بقیهٔ آیتم‌ها هر دو ستون را می‌گیرند.
 */
sealed interface HomeItem {
    val stableId: String

    data object Hero : HomeItem { override val stableId = "hero" }
    data class Tabs(val selected: Int, val musicEnabled: Boolean = false) : HomeItem { override val stableId = "tabs" }
    data class Recents(val items: List<RecentItem>, val positions: List<Long>) : HomeItem {
        override val stableId = "recents"
    }
    data class LibraryHeader(
        val status: String,
        val browseMode: Int,
        val layoutMode: Int,
        val openFolderName: String?,
        val openFolderCount: Int
    ) : HomeItem { override val stableId = "library-header" }
    data class FolderRow(val name: String, val count: Int, val totalSize: Long) : HomeItem {
        override val stableId = "folder:$name"
    }
    data class VideoRow(
        val item: VideoItem, val layoutMode: Int,
        // نسخهٔ ۱٫۹٫۰: انتخاب چندتایی مدیریت ویدیوها
        val selected: Boolean = false, val selectionMode: Boolean = false
    ) : HomeItem {
        override val stableId = "video:${item.uri}"
    }
    data class EmptyState(val title: String, val body: String) : HomeItem {
        override val stableId = "empty"
    }
}

class HomeCallbacks(
    val onTab: (Int) -> Unit,
    val onMusicTab: () -> Unit = {},
    val onBrowseMode: (Int) -> Unit,
    val onLayoutToggle: () -> Unit,
    val onSort: () -> Unit,
    val onFolder: (String) -> Unit,
    val onBackFolder: () -> Unit,
    val onPlay: (VideoItem) -> Unit,
    // نسخهٔ ۱٫۹٫۰: سه‌نقطه کنار عنوان و نگه‌داشتن برای انتخاب چندتایی
    val onVideoMenu: (VideoItem) -> Unit = {},
    val onVideoLongPress: (VideoItem) -> Unit = {},
    val onRecent: (RecentItem) -> Unit,
    val onPickVideo: () -> Unit
)

private object HomeDiff : DiffUtil.ItemCallback<HomeItem>() {
    override fun areItemsTheSame(oldItem: HomeItem, newItem: HomeItem): Boolean =
        oldItem.stableId == newItem.stableId && oldItem::class == newItem::class
    override fun areContentsTheSame(oldItem: HomeItem, newItem: HomeItem): Boolean =
        oldItem == newItem
}

class HomeAdapter(private val callbacks: HomeCallbacks) :
    ListAdapter<HomeItem, RecyclerView.ViewHolder>(HomeDiff) {

    companion object {
        const val TYPE_HERO = 0
        const val TYPE_TABS = 1
        const val TYPE_RECENTS = 2
        const val TYPE_LIBRARY_HEADER = 3
        const val TYPE_FOLDER = 4
        const val TYPE_VIDEO_GRID = 5
        const val TYPE_VIDEO_LIST = 6
        const val TYPE_EMPTY = 7
    }

    /** آیتم‌های گریدی یک ستون، بقیه هر دو ستون (GridLayoutManager دو ستونی) */
    fun spanSize(position: Int): Int =
        if (getItemViewType(position) == TYPE_VIDEO_GRID) 1 else 2

    override fun getItemViewType(position: Int): Int = when (val item = getItem(position)) {
        is HomeItem.Hero -> TYPE_HERO
        is HomeItem.Tabs -> TYPE_TABS
        is HomeItem.Recents -> TYPE_RECENTS
        is HomeItem.LibraryHeader -> TYPE_LIBRARY_HEADER
        is HomeItem.FolderRow -> TYPE_FOLDER
        is HomeItem.VideoRow ->
            if (item.layoutMode == LibraryBrowse.LAYOUT_LIST) TYPE_VIDEO_LIST else TYPE_VIDEO_GRID
        is HomeItem.EmptyState -> TYPE_EMPTY
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val ctx = parent.context
        fun lp() = RecyclerView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        return when (viewType) {
            TYPE_HERO -> SimpleHolder(ctx.heroCardView().apply { layoutParams = lp() })
            TYPE_TABS -> TabsHolder(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL; layoutParams = lp()
            }, callbacks)
            TYPE_RECENTS -> RecentsHolder(ctx, callbacks).apply { itemView.layoutParams = lp() }
            TYPE_LIBRARY_HEADER -> LibraryHeaderHolder(ctx, callbacks).apply {
                itemView.layoutParams = lp()
            }
            TYPE_FOLDER -> FolderHolder(ctx, callbacks).apply { itemView.layoutParams = lp() }
            TYPE_VIDEO_GRID -> VideoGridHolder(ctx, callbacks).apply { itemView.layoutParams = lp() }
            TYPE_VIDEO_LIST -> VideoListHolder(ctx, callbacks).apply { itemView.layoutParams = lp() }
            else -> EmptyHolder(ctx, callbacks).apply { itemView.layoutParams = lp() }
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is HomeItem.Hero -> Unit
            is HomeItem.Tabs -> (holder as TabsHolder).bind(item)
            is HomeItem.Recents -> (holder as RecentsHolder).bind(item)
            is HomeItem.LibraryHeader -> (holder as LibraryHeaderHolder).bind(item)
            is HomeItem.FolderRow -> (holder as FolderHolder).bind(item)
            is HomeItem.VideoRow -> when (holder) {
                is VideoGridHolder -> holder.bind(item)
                is VideoListHolder -> holder.bind(item)
                else -> Unit
            }
            is HomeItem.EmptyState -> (holder as EmptyHolder).bind(item)
        }
    }

    private class SimpleHolder(view: View) : RecyclerView.ViewHolder(view)

    private class TabsHolder(
        private val container: LinearLayout,
        private val callbacks: HomeCallbacks
    ) : RecyclerView.ViewHolder(container) {
        fun bind(item: HomeItem.Tabs) {
            container.removeAllViews()
            container.addView(container.context.tabBarView(item.selected, callbacks.onTab, item.musicEnabled, callbacks.onMusicTab))
        }
    }

    private class RecentsHolder(
        ctx: Context,
        private val callbacks: HomeCallbacks
    ) : RecyclerView.ViewHolder(LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }) {
        private val row: LinearLayout
        private var lastSignature: String? = null

        init {
            val root = itemView as LinearLayout
            root.addView(ctx.sectionHeaderView(R.drawable.ic_history, "ادامهٔ تماشا"))
            val scroll = HorizontalScrollView(ctx).apply {
                isHorizontalScrollBarEnabled = false
                clipToPadding = false
            }
            row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = L10n.dir
            }
            scroll.addView(row)
            root.addView(scroll)
        }

        fun bind(item: HomeItem.Recents) {
            val ctx = itemView.context
            val signature = item.items.indices.joinToString("|") {
                "${item.items[it].uri}:${item.items[it].title}:${item.items[it].isStream}:${item.positions.getOrElse(it) { 0L }}"
            } + "#" + Palette.petrol + "#" + L10n.lang
            if (signature == lastSignature) return
            lastSignature = signature
            row.removeAllViews()
            for ((index, recent) in item.items.withIndex()) {
                val uri = Uri.parse(recent.uri)
                val card = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    background = ripple(ctx, glassBg(ctx, 20f), 20f)
                    setPadding(ctx.dp(10f), ctx.dp(10f), ctx.dp(10f), ctx.dp(12f))
                    isClickable = true; isFocusable = true
                    Motion.pressable(this, 0.97f)
                    setOnClickListener { callbacks.onRecent(recent) }
                }
                val thumbWrap = FrameLayout(ctx).apply {
                    background = gradientBg(intArrayOf(Palette.teal, Palette.petrol), 14f, ctx)
                    clipToOutline = true
                    outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(104f))
                }
                val thumb = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    layoutParams = FrameLayout.LayoutParams(-1, -1)
                }
                thumbWrap.addView(thumb)
                Thumbs.load(ctx, uri, thumb)
                val playBadge = FrameLayout(ctx).apply {
                    background = roundedBg(Color.parseColor("#9903161F"), 999f, ctx, Palette.glassBorder)
                    layoutParams = FrameLayout.LayoutParams(ctx.dp(44f), ctx.dp(44f), Gravity.CENTER)
                }
                playBadge.addView(ImageView(ctx).apply {
                    setImageDrawable(ctx.icon(R.drawable.ic_play, Palette.mustardBright))
                    layoutParams = FrameLayout.LayoutParams(ctx.dp(24f), ctx.dp(24f), Gravity.CENTER)
                })
                thumbWrap.addView(playBadge)
                // برچسب استریم روی تامنیل ادامهٔ تماشا (0.0.34، درخواست
                // مرتضی): چیپ تیرهٔ شیشه‌ای گوشهٔ بالا-شروع تا با دکمهٔ
                // پخش وسط و نوار پیشرفت زیر تامنیل تداخل نکند؛ متن سفید
                // روی زمینهٔ تیره در هر ۷ پالت و روشن/تیره خواناست
                if (recent.isStream) {
                    val chip = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutDirection = L10n.dir
                        background = roundedBg(Color.parseColor("#D903161F"), 999f, ctx,
                            Palette.glassBorder)
                        setPadding(ctx.dp(8f), ctx.dp(4f), ctx.dp(10f), ctx.dp(4f))
                        layoutParams = FrameLayout.LayoutParams(-2, -2,
                            Gravity.TOP or Gravity.START).apply {
                            setMargins(ctx.dp(8f), ctx.dp(8f), ctx.dp(8f), 0)
                        }
                        contentDescription = L10n.t("استریم")
                    }
                    chip.addView(ImageView(ctx).apply {
                        setImageDrawable(ctx.icon(R.drawable.ic_stream, Palette.mustardBright))
                        layoutParams = LinearLayout.LayoutParams(ctx.dp(15f), ctx.dp(15f))
                            .apply { marginEnd = ctx.dp(5f) }
                    })
                    chip.addView(ctx.label("استریم", 11.5f, Color.WHITE, bold = true))
                    thumbWrap.addView(chip)
                }
                card.addView(thumbWrap)
                val pos = item.positions.getOrElse(index) { 0L }
                if (pos > 0) {
                    val track = FrameLayout(ctx).apply {
                        background = roundedBg(withAlpha(Palette.text, 0x33), 999f, ctx)
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(4f))
                            .apply { topMargin = ctx.dp(10f) }
                    }
                    track.addView(View(ctx).apply {
                        background = roundedBg(Palette.mustard, 999f, ctx)
                        layoutParams = FrameLayout.LayoutParams(ctx.dp(70f), -1)
                    })
                    card.addView(track)
                }
                card.addView(ctx.label(recent.title, 14f, Palette.text, bold = true, translate = false).apply {
                    maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, ctx.dp(10f), 0, 0)
                })
                if (pos > 0) card.addView(
                    ctx.label("از ${TimeFmt.format(pos)} ادامه بده", 12f, Palette.tealGlow).apply {
                        setPadding(0, ctx.dp(3f), 0, 0)
                    })
                val lp = LinearLayout.LayoutParams(ctx.dp(196f), ViewGroup.LayoutParams.WRAP_CONTENT)
                lp.marginEnd = ctx.dp(14f)
                row.addView(card, lp)
            }
        }
    }

    private class LibraryHeaderHolder(
        ctx: Context,
        private val callbacks: HomeCallbacks
    ) : RecyclerView.ViewHolder(LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }) {
        private val statusLabel: TextView
        private val browseBar: LinearLayout
        private val backRowContainer: LinearLayout

        init {
            val root = itemView as LinearLayout
            // نسخهٔ ۱٫۶٫۳: آیکون پوشه از سربرگ حذف شد؛ انتخاب فایل فقط در
            // حالت خالی/بدون اجازه در دسترس است
            root.addView(ctx.sectionHeaderView(R.drawable.ic_grid, "ویدیوهای گوشی"))
            statusLabel = ctx.label("", 13f, Palette.textDim).apply {
                setPadding(0, 0, 0, ctx.dp(12f))
            }
            root.addView(statusLabel)
            browseBar = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            root.addView(browseBar)
            backRowContainer = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            root.addView(backRowContainer)
        }

        fun bind(item: HomeItem.LibraryHeader) {
            val ctx = itemView.context
            statusLabel.text = item.status
            statusLabel.visibility = if (item.status.isEmpty()) View.GONE else View.VISIBLE
            browseBar.removeAllViews()
            browseBar.addView(ctx.browseBarView(item, callbacks))
            backRowContainer.removeAllViews()
            if (item.openFolderName != null) {
                backRowContainer.addView(
                    ctx.folderBackRowView(item.openFolderName, callbacks.onBackFolder))
            }
        }
    }

    private class FolderHolder(
        ctx: Context,
        private val callbacks: HomeCallbacks
    ) : RecyclerView.ViewHolder(LinearLayout(ctx)) {
        private val title: TextView
        private val subtitle: TextView
        private val chevron: ImageView

        init {
            val row = itemView as LinearLayout
            row.apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = L10n.dir
                background = ripple(ctx, glassBg(ctx, 20f), 20f)
                setPadding(ctx.dp(16f), ctx.dp(14f), ctx.dp(16f), ctx.dp(14f))
                isClickable = true; isFocusable = true
            }
            val badge = FrameLayout(ctx).apply {
                background = roundedBg(withAlpha(Palette.tealBright, 0x26), 14f, ctx)
                layoutParams = LinearLayout.LayoutParams(ctx.dp(52f), ctx.dp(52f))
                    .apply { marginEnd = ctx.dp(14f) }
            }
            badge.addView(ImageView(ctx).apply {
                setImageDrawable(ctx.icon(R.drawable.ic_folder, Palette.tealGlow))
                layoutParams = FrameLayout.LayoutParams(ctx.dp(28f), ctx.dp(28f), Gravity.CENTER)
            })
            row.addView(badge)
            val texts = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            title = ctx.label("", 16f, Palette.text, bold = true, translate = false).apply {
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            }
            subtitle = ctx.label("", 12.5f, Palette.textDim, translate = false)
                .apply { setPadding(0, ctx.dp(3f), 0, 0) }
            texts.addView(title)
            texts.addView(subtitle)
            row.addView(texts)
            chevron = ImageView(ctx).apply {
                setImageDrawable(ctx.icon(R.drawable.ic_chevron, Palette.textFaint))
                layoutParams = LinearLayout.LayoutParams(ctx.dp(24f), ctx.dp(24f))
            }
            row.addView(chevron)
        }

        fun bind(item: HomeItem.FolderRow) {
            title.text = item.name.ifBlank { L10n.t("حافظهٔ داخلی") }
            subtitle.text = L10n.t("${item.count} ویدیو روی گوشی") +
                if (item.totalSize > 0) " • ${LibraryBrowse.formatSize(item.totalSize)}" else ""
            chevron.scaleX = if (L10n.isEn) -1f else 1f
            Motion.pressable(itemView, 0.98f)
            itemView.setOnClickListener { callbacks.onFolder(item.name) }
        }
    }

    private class VideoGridHolder(
        ctx: Context,
        private val callbacks: HomeCallbacks
    ) : RecyclerView.ViewHolder(LinearLayout(ctx)) {
        private val thumb: ImageView
        private val badge: TextView
        private val title: TextView
        private val size: TextView
        private val menuBtn: ImageView
        private val checkBadge: ImageView

        init {
            val card = itemView as LinearLayout
            card.apply {
                orientation = LinearLayout.VERTICAL
                background = ripple(ctx, glassBg(ctx, 20f), 20f)
                setPadding(ctx.dp(8f), ctx.dp(8f), ctx.dp(8f), ctx.dp(12f))
                isClickable = true; isFocusable = true
            }
            val thumbWrap = FrameLayout(ctx).apply {
                background = gradientBg(intArrayOf(Palette.petrolLight, Palette.teal), 14f, ctx)
                clipToOutline = true
                outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(96f))
            }
            thumb = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = FrameLayout.LayoutParams(-1, -1)
            }
            thumbWrap.addView(thumb)
            thumbWrap.addView(ImageView(ctx).apply {
                setImageDrawable(ctx.icon(R.drawable.ic_play, Color.WHITE))
                background = roundedBg(Color.parseColor("#6603161F"), 999f, ctx)
                val p = ctx.dp(7f); setPadding(p, p, p, p)
                layoutParams = FrameLayout.LayoutParams(ctx.dp(34f), ctx.dp(34f), Gravity.CENTER)
            })
            badge = ctx.durationBadge("").apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.END).apply {
                    bottomMargin = ctx.dp(7f); marginEnd = ctx.dp(7f)
                }
            }
            thumbWrap.addView(badge)
            // تیک انتخاب چندتایی (۱٫۹٫۰)
            checkBadge = ImageView(ctx).apply {
                setImageDrawable(ctx.icon(R.drawable.ic_check, Color.parseColor("#14202A")))
                background = roundedBg(Palette.mustard, 999f, ctx)
                val p = ctx.dp(5f); setPadding(p, p, p, p)
                visibility = View.GONE
                layoutParams = FrameLayout.LayoutParams(ctx.dp(28f), ctx.dp(28f),
                    Gravity.TOP or Gravity.START).apply {
                    topMargin = ctx.dp(7f); marginStart = ctx.dp(7f)
                }
            }
            thumbWrap.addView(checkBadge)
            card.addView(thumbWrap)
            title = ctx.label("", 13.5f, Palette.text, bold = true, translate = false).apply {
                maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                minLines = 2
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            // سه‌نقطه کنار عنوان فایل (۱٫۹٫۰؛ کانسپت تأییدشدهٔ مرتضی)
            menuBtn = ImageView(ctx).apply {
                setImageDrawable(ctx.icon(R.drawable.ic_more, Palette.textDim))
                background = ripple(ctx, roundedBg(Color.TRANSPARENT, 999f, ctx), 999f)
                val p = ctx.dp(6f); setPadding(p, p, p, p)
                isClickable = true; isFocusable = true
                contentDescription = L10n.t("مدیریت ویدیو")
                layoutParams = LinearLayout.LayoutParams(ctx.dp(36f), ctx.dp(36f))
            }
            val titleRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = L10n.dir
                setPadding(ctx.dp(2f), ctx.dp(6f), ctx.dp(2f), 0)
            }
            titleRow.addView(title)
            titleRow.addView(menuBtn)
            card.addView(titleRow)
            size = ctx.label("", 11.5f, Palette.textFaint, translate = false).apply {
                setPadding(ctx.dp(4f), ctx.dp(2f), ctx.dp(4f), 0)
            }
            card.addView(size)
        }

        fun bind(row: HomeItem.VideoRow) {
            val item = row.item
            val ctx = itemView.context
            Thumbs.load(ctx, item.uri, thumb)
            badge.visibility = if (item.durationMs > 0) View.VISIBLE else View.GONE
            if (item.durationMs > 0) badge.text = TimeFmt.format(item.durationMs)
            title.text = item.title
            val sizeText = LibraryBrowse.formatSize(item.sizeBytes)
            size.text = sizeText
            size.visibility = if (sizeText.isEmpty()) View.GONE else View.VISIBLE
            // حاشیهٔ طلایی + تیک در حالت انتخاب (۱٫۹٫۰)
            checkBadge.visibility = if (row.selected) View.VISIBLE else View.GONE
            menuBtn.visibility = if (row.selectionMode) View.GONE else View.VISIBLE
            (itemView as LinearLayout).background = ripple(ctx,
                glassBg(ctx, 20f).apply {
                    if (row.selected) setStroke(ctx.dp(2f), Palette.mustard)
                }, 20f)
            Motion.pressable(itemView, 0.98f)
            itemView.setOnClickListener { callbacks.onPlay(item) }
            itemView.setOnLongClickListener { callbacks.onVideoLongPress(item); true }
            menuBtn.setOnClickListener { Motion.pop(menuBtn, 1.18f); callbacks.onVideoMenu(item) }
        }
    }

    private class VideoListHolder(
        ctx: Context,
        private val callbacks: HomeCallbacks
    ) : RecyclerView.ViewHolder(LinearLayout(ctx)) {
        private val thumb: ImageView
        private val badge: TextView
        private val title: TextView
        private val meta: TextView
        private val menuBtn: ImageView
        private val checkBadge: ImageView

        init {
            val row = itemView as LinearLayout
            row.apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutDirection = L10n.dir
                background = ripple(ctx, glassBg(ctx, 18f), 18f)
                setPadding(ctx.dp(10f), ctx.dp(10f), ctx.dp(14f), ctx.dp(10f))
                isClickable = true; isFocusable = true
            }
            val thumbWrap = FrameLayout(ctx).apply {
                background = gradientBg(intArrayOf(Palette.petrolLight, Palette.teal), 12f, ctx)
                clipToOutline = true
                outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                layoutParams = LinearLayout.LayoutParams(ctx.dp(112f), ctx.dp(64f))
                    .apply { marginEnd = ctx.dp(14f) }
            }
            thumb = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = FrameLayout.LayoutParams(-1, -1)
            }
            thumbWrap.addView(thumb)
            badge = ctx.durationBadge("").apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.END).apply {
                    bottomMargin = ctx.dp(5f); marginEnd = ctx.dp(5f)
                }
            }
            thumbWrap.addView(badge)
            checkBadge = ImageView(ctx).apply {
                setImageDrawable(ctx.icon(R.drawable.ic_check, Color.parseColor("#14202A")))
                background = roundedBg(Palette.mustard, 999f, ctx)
                val p = ctx.dp(4f); setPadding(p, p, p, p)
                visibility = View.GONE
                layoutParams = FrameLayout.LayoutParams(ctx.dp(24f), ctx.dp(24f),
                    Gravity.TOP or Gravity.START).apply {
                    topMargin = ctx.dp(5f); marginStart = ctx.dp(5f)
                }
            }
            thumbWrap.addView(checkBadge)
            row.addView(thumbWrap)
            val texts = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            title = ctx.label("", 14.5f, Palette.text, bold = true, translate = false).apply {
                maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            }
            meta = ctx.label("", 12f, Palette.textDim, translate = false).apply {
                setPadding(0, ctx.dp(4f), 0, 0)
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            }
            texts.addView(title)
            texts.addView(meta)
            row.addView(texts)
            // سه‌نقطه کنار عنوان فایل در حالت لیستی هم (۱٫۹٫۰)
            menuBtn = ImageView(ctx).apply {
                setImageDrawable(ctx.icon(R.drawable.ic_more, Palette.textDim))
                background = ripple(ctx, roundedBg(Color.TRANSPARENT, 999f, ctx), 999f)
                val p = ctx.dp(8f); setPadding(p, p, p, p)
                isClickable = true; isFocusable = true
                contentDescription = L10n.t("مدیریت ویدیو")
                layoutParams = LinearLayout.LayoutParams(ctx.dp(40f), ctx.dp(40f))
                    .apply { marginStart = ctx.dp(4f) }
            }
            row.addView(menuBtn)
        }

        fun bind(rowItem: HomeItem.VideoRow) {
            val item = rowItem.item
            val ctx = itemView.context
            Thumbs.load(ctx, item.uri, thumb)
            badge.visibility = if (item.durationMs > 0) View.VISIBLE else View.GONE
            if (item.durationMs > 0) badge.text = TimeFmt.format(item.durationMs)
            title.text = item.title
            val metaText = listOf(
                LibraryBrowse.formatSize(item.sizeBytes),
                if (item.durationMs > 0) TimeFmt.format(item.durationMs) else "",
                LibraryBrowse.formatDate(item.dateModified)
            ).filter { it.isNotEmpty() }.joinToString(" • ")
            meta.text = metaText
            meta.visibility = if (metaText.isEmpty()) View.GONE else View.VISIBLE
            checkBadge.visibility = if (rowItem.selected) View.VISIBLE else View.GONE
            menuBtn.visibility = if (rowItem.selectionMode) View.GONE else View.VISIBLE
            (itemView as LinearLayout).background = ripple(ctx,
                glassBg(ctx, 18f).apply {
                    if (rowItem.selected) setStroke(ctx.dp(2f), Palette.mustard)
                }, 18f)
            Motion.pressable(itemView, 0.98f)
            itemView.setOnClickListener { callbacks.onPlay(item) }
            itemView.setOnLongClickListener { callbacks.onVideoLongPress(item); true }
            menuBtn.setOnClickListener { Motion.pop(menuBtn, 1.18f); callbacks.onVideoMenu(item) }
        }
    }

    private class EmptyHolder(
        ctx: Context,
        callbacks: HomeCallbacks
    ) : RecyclerView.ViewHolder(LinearLayout(ctx)) {
        private val title: TextView
        private val body: TextView

        init {
            val box = itemView as LinearLayout
            box.apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = glassBg(ctx, 24f)
                setPadding(ctx.dp(28f), ctx.dp(36f), ctx.dp(28f), ctx.dp(36f))
            }
            val badge = FrameLayout(ctx).apply {
                background = roundedBg(withAlpha(Palette.tealBright, 0x26), 999f, ctx)
                layoutParams = LinearLayout.LayoutParams(ctx.dp(76f), ctx.dp(76f))
            }
            badge.addView(ImageView(ctx).apply {
                setImageDrawable(ctx.icon(R.drawable.ic_movie, Palette.tealGlow))
                layoutParams = FrameLayout.LayoutParams(ctx.dp(40f), ctx.dp(40f), Gravity.CENTER)
            })
            box.addView(badge)
            title = ctx.label("", 17f, Palette.text, bold = true).apply {
                gravity = Gravity.CENTER; setPadding(0, ctx.dp(18f), 0, ctx.dp(6f))
            }
            box.addView(title)
            body = ctx.label("", 13.5f, Palette.textDim).apply {
                gravity = Gravity.CENTER; setLineSpacing(0f, 1.4f)
            }
            box.addView(body)
            val btn = ctx.pillButton("انتخاب ویدیو از فایل‌ها", R.drawable.ic_folder) {
                callbacks.onPickVideo()
            }
            btn.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = ctx.dp(22f) }
            box.addView(btn)
        }

        fun bind(item: HomeItem.EmptyState) {
            title.text = L10n.t(item.title)
            body.text = L10n.t(item.body)
        }
    }
}

/** فاصلهٔ بین کارت‌ها: گرید دو ستونه با گاتر وسط، بقیه فاصلهٔ عمودی ثابت */
class HomeSpacingDecoration(private val ctx: Context) : RecyclerView.ItemDecoration() {
    override fun getItemOffsets(
        outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State
    ) {
        val position = parent.getChildAdapterPosition(view)
        if (position == RecyclerView.NO_POSITION) return
        val adapter = parent.adapter as? HomeAdapter ?: return
        when (adapter.getItemViewType(position)) {
            HomeAdapter.TYPE_VIDEO_GRID -> {
                val spanIndex = (view.layoutParams as? GridLayoutManager.LayoutParams)
                    ?.spanIndex ?: 0
                val gutter = ctx.dp(7f)
                val rtl = parent.layoutDirection == View.LAYOUT_DIRECTION_RTL
                // حاشیه فقط سمت وسط (بین دو ستون)؛ لبه‌های بیرونی هم‌تراز سربرگ‌ها
                if ((spanIndex == 0) == rtl) outRect.left = gutter else outRect.right = gutter
                outRect.bottom = ctx.dp(14f)
            }
            HomeAdapter.TYPE_VIDEO_LIST -> outRect.bottom = ctx.dp(10f)
            HomeAdapter.TYPE_FOLDER -> outRect.bottom = ctx.dp(12f)
        }
    }
}

/** کارت hero صفحهٔ اصلی (بدون دکمه؛ نسخهٔ ۱٫۶٫۳) */
internal fun Context.heroCardView(): LinearLayout {
    val hero = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = heroBg(this@heroCardView)
        setPadding(dp(20f), dp(18f), dp(20f), dp(18f))
        elevation = dp(2f).toFloat()
    }
    val chip = label("پخش حرفه‌ای • کدک‌های کامل • LUT", 12f,
        if (Palette.isDark) Palette.mustardBright else Palette.text, bold = true).apply {
        background = roundedBg(Color.parseColor("#33000000"), WinUi.CONTROL_RADIUS,
            this@heroCardView, Palette.glassBorder)
        setPadding(dp(12f), dp(5f), dp(12f), dp(5f))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
    hero.addView(chip)
    hero.addView(label("هر فیلمی، با رنگ\nدلخواه خودت", 26f, Palette.text, bold = true).apply {
        setLineSpacing(0f, 1.25f)
        setPadding(0, dp(14f), 0, dp(8f))
    })
    hero.addView(label("ویدیوهات رو با رنگ دلخواه خودت ببین.", 14.5f, Palette.textDim))
    return hero
}

/**
 * نوار زبانه‌های بالای صفحهٔ اصلی — تنها ناوبری برنامه (۱٫۱۰٫۱):
 * «پخش محلی» و «استریم»، و وقتی موسیقی فعال است «موسیقی» هم وسطشان.
 * ناوبری قرصی پایین حذف شد تا دو نوار تکراری نباشد (بازخورد مرتضی).
 */
internal fun Context.tabBarView(
    selected: Int, onTab: (Int) -> Unit,
    musicEnabled: Boolean = false, onMusicTab: () -> Unit = {}
): View {
    // کپسول انتخاب زیر دکمه‌ها می‌لغزد (۱٫۱۰٫۸): انیمیشن یکدست ناوبری
    // پخش محلی | موسیقی | استریم در همهٔ صفحه‌ها
    val frame = FrameLayout(this).apply {
        layoutDirection = L10n.dir
        background = glassBg(this@tabBarView, WinUi.CARD_RADIUS)
        // قاب نوار ارتفاع ثابت دارد و فرزندها داخلش بریده می‌شوند؛
        // کپسول هرگز بیرون نوار کش نمی‌آید (۱٫۱۰٫۹)
        clipChildren = true
        clipToPadding = true
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(20f) }
    }
    val indicator = View(this).apply {
        isClickable = false
        isFocusable = false
        background = gradientBg(intArrayOf(Palette.tealBright, Palette.teal),
            WinUi.CONTROL_RADIUS, this@tabBarView,
            android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT)
        // ارتفاع ثابت ۴۴dp؛ match_parent در قاب wrap باعث می‌شد در
        // صفحهٔ موسیقی کل فضای باقی‌ماندهٔ صفحه را بگیرد (نوار قرمز بزرگ)
        visibility = View.INVISIBLE
        layoutParams = FrameLayout.LayoutParams(0, dp(44f), Gravity.TOP or Gravity.LEFT)
            .apply { setMargins(dp(4f), dp(4f), 0, 0) }
    }
    frame.addView(indicator)
    val tabBar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutDirection = L10n.dir
        setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
    }
    frame.addView(tabBar, FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    val tabs = mutableListOf(
        LibraryBrowse.TAB_LOCAL to ("پخش محلی" to R.drawable.ic_movie)
    )
    if (musicEnabled) tabs.add(
        LibraryBrowse.TAB_MUSIC to ("موسیقی" to R.drawable.ic_music))
    tabs.add(LibraryBrowse.TAB_STREAM to ("استریم" to R.drawable.ic_stream))
    var switching = false
    val rtl = L10n.dir == View.LAYOUT_DIRECTION_RTL
    val selectedIndex = tabs.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    // جای دقیق و فوری کپسول روی بخش داده‌شده؛ فقط جابه‌جایی افقی داخل قاب
    fun placeIndicator(index: Int) {
        if (frame.width <= 0) return
        val (left, width) = NavCapsuleGeometry.segment(
            frame.width, dp(4f), tabs.size, index, rtl)
        val lp = indicator.layoutParams as FrameLayout.LayoutParams
        val height = (frame.height - dp(8f)).coerceAtLeast(dp(44f))
        if (lp.width != width || lp.height != height || lp.leftMargin != left || lp.topMargin != dp(4f)) {
            lp.width = width; lp.height = height
            lp.leftMargin = left; lp.topMargin = dp(4f); lp.rightMargin = 0
            lp.gravity = Gravity.TOP or Gravity.LEFT
            indicator.layoutParams = lp
        }
        indicator.translationX = 0f
        indicator.translationY = 0f
        indicator.visibility = View.VISIBLE
    }
    // اولین چیدمان، چرخش صفحه و بازسازی تم: جای کپسول درجا درست شود
    frame.addOnLayoutChangeListener { _, l, _, r, _, ol, _, orr, _ ->
        if (!switching && (r - l) != (orr - ol)) placeIndicator(selectedIndex)
        else if (!switching && indicator.visibility != View.VISIBLE) placeIndicator(selectedIndex)
    }
    val buttons = mutableListOf<Pair<Int, LinearLayout>>()
    for ((index, tabLabel) in tabs.withIndex()) {
        val (tab, labelIcon) = tabLabel
        val isSelected = selected == tab
        val btn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutDirection = L10n.dir
            background = ripple(this@tabBarView,
                roundedBg(Color.TRANSPARENT, WinUi.CONTROL_RADIUS, this@tabBarView),
                WinUi.CONTROL_RADIUS)
            minimumHeight = dp(44f)
            setPadding(dp(if (musicEnabled) 8f else 14f), dp(10f),
                dp(if (musicEnabled) 8f else 14f), dp(10f))
            isClickable = true; isFocusable = true
        }
        btn.addView(ImageView(this).apply {
            setImageDrawable(icon(labelIcon.second,
                if (isSelected) Contrast.ensure(Color.WHITE, Palette.teal)
                else Contrast.ensure(Palette.tealGlow, Palette.petrolDeep)))
            layoutParams = LinearLayout.LayoutParams(dp(21f), dp(21f)).apply { marginEnd = dp(8f) }
        })
        btn.addView(label(labelIcon.first, 15f,
            if (isSelected) Contrast.ensure(Color.WHITE, Palette.teal)
            else Contrast.ensure(Palette.textDim, Palette.petrolDeep),
            bold = true).singleLineAutoSize(15f))
        btn.setOnClickListener {
            if (switching) return@setOnClickListener
            if (isSelected) { Motion.pop(btn, 1.05f); return@setOnClickListener }
            val go = { if (tab == LibraryBrowse.TAB_MUSIC) onMusicTab() else onTab(tab) }
            if (!Motion.enabled(this@tabBarView)) { go(); return@setOnClickListener }
            // فقط لغزش افقی داخل قاب نوار؛ ارتفاع و عرض دست نمی‌خورد
            if (frame.width <= 0) { go(); return@setOnClickListener }
            switching = true
            val (targetLeft, targetWidth) = NavCapsuleGeometry.segment(
                frame.width, dp(4f), tabs.size, index, rtl)
            val lp = indicator.layoutParams as FrameLayout.LayoutParams
            if (lp.width != targetWidth) { lp.width = targetWidth; indicator.layoutParams = lp }
            // جابه‌جایی نباید گروگان پایان انیمیشن بماند (۱٫۱۵٫۲): اگر
            // انیمیشن لغو/قطع شد، مهلت پشتیبان حتماً مقصد را باز می‌کند
            // و پرچم switching هم گیر نمی‌کند
            var fired = false
            val fireOnce = {
                if (!fired) { fired = true; switching = false; go() }
            }
            indicator.postDelayed({ fireOnce() }, 380)
            indicator.animate().cancel()
            indicator.animate()
                .translationX((targetLeft - lp.leftMargin).toFloat())
                .translationY(0f)
                .setDuration(300)
                .setInterpolator(Motion.spring)
                .withEndAction { fireOnce() }.start()
        }
        buttons.add(tab to btn)
        tabBar.addView(btn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }
    frame.post { placeIndicator(selectedIndex) }
    frame.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { frame.post { placeIndicator(selectedIndex) } }
        override fun onViewDetachedFromWindow(v: View) {}
    })
    return frame
}

internal fun Context.sectionHeaderView(iconRes: Int, title: String): LinearLayout {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = L10n.dir
        setPadding(0, dp(22f), 0, dp(12f))
    }
    val badge = FrameLayout(this).apply {
        background = roundedBg(withAlpha(Palette.tealBright, 0x26), WinUi.CARD_RADIUS, this@sectionHeaderView)
        layoutParams = LinearLayout.LayoutParams(dp(34f), dp(34f))
    }
    badge.addView(ImageView(this).apply {
        setImageDrawable(icon(iconRes, Palette.tealGlow))
        layoutParams = FrameLayout.LayoutParams(dp(20f), dp(20f), Gravity.CENTER)
    })
    row.addView(badge)
    row.addView(label(title, 17f, Palette.text, bold = true).apply { setPaddingRelative(dp(10f), 0, dp(8f), 0) })
    return row
}

/**
 * نوار ابزار کتابخانه (نسخهٔ ۱٫۶٫۳): کنترل بخش‌بندی‌شدهٔ برجستهٔ
 * «همهٔ ویدیوها | پوشه‌ها» + آیکون کوچک چینش (حالت فعلی، لمس = جابه‌جایی)
 * + آیکون کوچک سورت.
 */
internal fun Context.browseBarView(
    item: HomeItem.LibraryHeader, callbacks: HomeCallbacks
): LinearLayout {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = L10n.dir
        setPadding(0, 0, 0, dp(12f))
    }
    val segmented = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutDirection = L10n.dir
        background = glassBg(this@browseBarView, WinUi.CARD_RADIUS)
        setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginEnd = dp(10f) }
    }
    for ((mode, text) in listOf(
        LibraryBrowse.BROWSE_ALL to "همهٔ ویدیوها",
        LibraryBrowse.BROWSE_FOLDERS to "پوشه‌ها")) {
        val isSel = item.browseMode == mode
        segmented.addView(label(text, 14f,
            if (isSel) Color.WHITE else Palette.textDim, bold = true).singleLineAutoSize().apply {
            gravity = Gravity.CENTER
            background = ripple(this@browseBarView,
                if (isSel) gradientBg(intArrayOf(Palette.tealBright, Palette.teal),
                    WinUi.CONTROL_RADIUS, this@browseBarView)
                else roundedBg(Color.TRANSPARENT, WinUi.CONTROL_RADIUS, this@browseBarView),
                WinUi.CONTROL_RADIUS)
            minimumHeight = dp(44f)
            setPadding(dp(10f), dp(9f), dp(10f), dp(9f))
            isClickable = true; isFocusable = true
            Motion.pressable(this, 0.96f)
            setOnClickListener {
                if (!isSel) {
                    Motion.pop(this, 1.04f)
                    if (Motion.enabled(context)) postDelayed({ callbacks.onBrowseMode(mode) }, 130)
                    else callbacks.onBrowseMode(mode)
                }
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
    }
    row.addView(segmented)
    val grid = item.layoutMode == LibraryBrowse.LAYOUT_GRID
    row.addView(iconButton(if (grid) R.drawable.ic_grid else R.drawable.ic_list, 44f, 21f) {
        callbacks.onLayoutToggle()
    }.apply { setOnClickListener {
        Motion.flip(this)
        if (Motion.enabled(context)) postDelayed({ callbacks.onLayoutToggle() }, 140)
        else callbacks.onLayoutToggle()
    } }.apply {
        layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { marginEnd = dp(8f) }
        contentDescription = L10n.t("چینش ویدیوها")
    })
    row.addView(iconButton(R.drawable.ic_sort, 44f, 21f) { callbacks.onSort() }.apply {
        setOnClickListener { Motion.pop(this, 1.15f); callbacks.onSort() }
        layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f))
        contentDescription = L10n.t("سورت ویدیوها")
    })
    return row
}

internal fun Context.folderBackRowView(folderName: String, onBack: () -> Unit): LinearLayout {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = L10n.dir
        setPadding(0, 0, 0, dp(14f))
    }
    row.addView(iconButton(R.drawable.ic_arrow_back, 44f, 22f) { onBack() }.apply {
        layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { marginEnd = dp(10f) }
        if (L10n.isEn) scaleX = -1f
    })
    val texts = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
    }
    texts.addView(label(
        folderName.ifBlank { L10n.t("حافظهٔ داخلی") },
        17f, Palette.text, bold = true, translate = folderName.isBlank()
    ).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
    texts.addView(label("بازگشت به پوشه‌ها", 12f, Palette.tealGlow))
    row.addView(texts)
    return row
}
