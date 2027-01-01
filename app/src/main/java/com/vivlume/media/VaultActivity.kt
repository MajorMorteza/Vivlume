package com.vivlume.media

import android.app.Activity
import android.app.Dialog
import android.content.ContentValues
import android.content.Intent
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.MimeTypeMap
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * صفحهٔ گاوصندوق ویدیوها: ساخت پین (با هشدار بازیابی‌ناپذیری)، بازکردن با
 * پین و شمارش معکوس قفل موقت، فهرست ویدیوهای رمزنگاری‌شده با پخش/خروجی
 * به گالری/حذف، افزودن ویدیو و تغییر پین.
 *
 * قفل خودکار: در onPause نشست قفل می‌شود، مگر وقتی خودمان پلیر یا
 * انتخاب‌گر فایل را باز کرده باشیم ([keepUnlockedForChild]). رفتن برنامه
 * به پس‌زمینه از همین صفحه یعنی بازگشت به صفحهٔ پین.
 *
 * متن‌ها فارسی‌اند و از L10n.t می‌گذرند؛ [tr] تا وقتی ترجمهٔ انگلیسی
 * این متن‌ها به L10n/strings.xml اضافه شود، معادل انگلیسی محلی را در
 * حالت انگلیسی نشان می‌دهد (بعد از اضافه‌شدن ترجمه‌ها، L10n برنده است).
 */
class VaultActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var store: VaultStore
    private lateinit var root: LinearLayout
    private val io = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    /** پلیر/انتخاب‌گر فایل را خودمان باز کرده‌ایم؛ onPause نباید قفل کند */
    private var keepUnlockedForChild = false
    private var firstResume = true

    // وضعیت ورود پین (ساخت: گام ۰ ورود، گام ۱ تکرار؛ بازکردن: فقط گام ۰)
    private var pinStep = 0
    private var firstPin = ""
    private var enteredPin = ""
    private var pinError = ""
    private var busy = false
    private val keypadButtons = mutableListOf<View>()
    private var lockoutLabel: TextView? = null
    private var pinDots: LinearLayout? = null
    private var pinConfirmButton: LinearLayout? = null

    private val lockoutTicker = object : Runnable {
        override fun run() {
            val remaining = store.lockRemainingMs()
            if (remaining > 0) {
                lockoutLabel?.text = lockoutText(remaining)
                handler.postDelayed(this, 500)
            } else {
                render()
            }
        }
    }

    companion object {
        private const val REQUEST_PICK_VIDEO = 41
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Motion.applyActivityAnimations(this)
        AppLog.init(this)
        prefs = Prefs(this)
        L10n.init(this, prefs)
        AppTheme.apply(this, prefs)
        store = VaultStore(this)
        // پیش‌نمایش در فهرست برنامه‌های اخیر و اسکرین‌شات از گاوصندوق بسته است
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.statusBarColor = Palette.petrol
        window.navigationBarColor = Palette.petrolDeep
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (Palette.isDark) 0
            else (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
        val scroll = ScrollView(this).apply {
            background = screenBg(this@VaultActivity)
            isVerticalScrollBarEnabled = false
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            setPadding(dp(20f), dp(18f), dp(20f), dp(36f))
            // آخرین ردیف زیر دکمه‌های ناوبری سیستم گیر نکند (۱٫۹٫۱)
            applyNavBarBottomPadding(dp(36f))
        }
        scroll.addView(root)
        setContentView(scroll)
        render()
    }

    override fun onResume() {
        super.onResume()
        keepUnlockedForChild = false
        if (firstResume) {
            firstResume = false
        } else {
            // بازگشت از پلیر/انتخاب‌گر یا از پس‌زمینه (که قفل کرده)؛
            // صفحه همیشه وضعیت واقعی نشست را نشان می‌دهد
            render()
        }
    }

    override fun onPause() {
        handler.removeCallbacks(lockoutTicker)
        // قفل خودکار با شمارندهٔ فعالیت‌های MainActivity انجام می‌شود:
        // وقتی هیچ صفحه‌ای از برنامه در پیش‌زمینه نیست نشست قفل می‌شود.
        // این‌جا قفل نمی‌کنیم تا برگشت به صفحهٔ اصلی برای انتقال ویدیو
        // به گاوصندوق (از نوار مدیریت) بدون ورود دوبارهٔ PIN ممکن باشد.
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(lockoutTicker)
        io.shutdown()
        super.onDestroy()
    }

    /** ترجمه: اول L10n؛ اگر متن هنوز در L10n نیست و زبان انگلیسی است، معادل محلی */
    private fun tr(fa: String, en: String): String {
        val translated = L10n.t(fa)
        return if (L10n.isEn && translated == fa) en else translated
    }

    // ---------- ساخت صفحه بر اساس وضعیت ----------

    private fun render() {
        if (!::root.isInitialized) return
        handler.removeCallbacks(lockoutTicker)
        keypadButtons.clear()
        lockoutLabel = null
        pinDots = null
        pinConfirmButton = null
        root.removeAllViews()
        root.addView(header())
        when {
            !store.exists() -> createPinView()
            !VaultSession.unlocked -> unlockView()
            else -> listView()
        }
    }

    private fun header(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = L10n.dir
        setPadding(0, dp(4f), 0, dp(18f))
        addView(iconButton(R.drawable.ic_arrow_back, 44f, 23f) { finish() }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f))
                .apply { marginEnd = dp(10f) }
            contentDescription = tr("بازگشت", "Back")
        })
        addView(LinearLayout(this@VaultActivity).apply {
            gravity = Gravity.CENTER
            background = roundedBg(withAlpha(Palette.tealGlow, 0x2E),
                WinUi.CARD_RADIUS, this@VaultActivity)
            layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f))
                .apply { marginEnd = dp(12f) }
            addView(ImageView(this@VaultActivity).apply {
                setImageDrawable(icon(R.drawable.ic_lock, Palette.tealGlow))
                layoutParams = LinearLayout.LayoutParams(dp(26f), dp(26f))
            })
        })
        addView(LinearLayout(this@VaultActivity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(label(tr("گاوصندوق ویدیوها", "Video vault"), 21f, Palette.text,
                bold = true, translate = false).singleLineAutoSize(21f))
            addView(label(tr("ویدیوهای پنهان و رمزنگاری‌شده", "Hidden, encrypted videos"),
                12.5f, Palette.textDim, translate = false).apply {
                setPadding(0, dp(3f), 0, 0)
            }.singleLineAutoSize(12f))
        })
    }

    // ---------- ساخت و بازکردن با پین ----------

    private fun createPinView() {
        root.addView(label(
            if (pinStep == 0) tr("یک پین حداقل ۶ رقمی انتخاب کن", "Choose a PIN of at least 6 digits")
            else tr("پین را دوباره وارد کن", "Enter the PIN again"),
            17f, Palette.text, bold = true, translate = false))
        root.addView(warningCard())
        pinEntryViews()
    }

    private fun unlockView() {
        root.addView(label(tr("پین گاوصندوق را وارد کن", "Enter your vault PIN"),
            17f, Palette.text, bold = true, translate = false))
        pinEntryViews()
        if (store.lockRemainingMs() > 0) {
            handler.post(lockoutTicker)
        }
    }

    private fun warningCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = L10n.dir
        background = glassBg(this@VaultActivity, WinUi.CARD_RADIUS)
        setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(14f) }
        addView(label(
            tr("اگه پین رو فراموش کنی، ویدیوهای گاوصندوق برای همیشه از دست می‌رن و هیچ راه بازیابی‌ای نیست.",
                "If you forget the PIN, the vault videos are lost forever; there is no recovery."),
            14f, Palette.mustardBright, bold = true, translate = false))
        addView(label(
            tr("ویدیوها با رمزنگاری AES-256 داخل خود برنامه نگه داشته می‌شن و در گالری دیده نمی‌شن.",
                "Videos are kept encrypted (AES-256) inside the app and don't show in the gallery."),
            13f, Palette.textDim, translate = false).apply {
            setPadding(0, dp(6f), 0, 0)
        })
    }

    /** نقطه‌های پین + خطا/قفل موقت + صفحه‌کلید عددی + دکمهٔ تأیید */
    private fun pinEntryViews() {
        val dots = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(26f); bottomMargin = dp(10f) }
        }
        pinDots = dots
        root.addView(dots)
        refreshPinDots()

        val message = label("", 13.5f, Palette.mustardBright, translate = false).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14f) }
        }
        lockoutLabel = message
        val remaining = if (store.exists()) store.lockRemainingMs() else 0L
        message.text = when {
            remaining > 0 -> lockoutText(remaining)
            pinError.isNotEmpty() -> pinError
            else -> ""
        }
        root.addView(message)

        root.addView(keypad())
        val confirmText = when {
            !store.exists() && pinStep == 0 -> tr("ادامه", "Continue")
            !store.exists() -> tr("ساختن گاوصندوق", "Create vault")
            else -> tr("باز کردن گاوصندوق", "Unlock vault")
        }
        val confirm = pillButton(confirmText, R.drawable.ic_lock) { onPinConfirm() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18f) }
        }
        pinConfirmButton = confirm
        root.addView(confirm)
        refreshPinControls()
    }

    private fun lockoutText(remainingMs: Long): String {
        val seconds = (remainingMs + 999) / 1000
        return tr("گاوصندوق موقتاً قفل است؛ %d ثانیه صبر کن",
            "Vault is temporarily locked; wait %d seconds").format(seconds)
    }

    private fun keypad(): LinearLayout {
        val pad = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("", "0", "⌫")
        )
        for (rowKeys in rows) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutDirection = View.LAYOUT_DIRECTION_LTR
            }
            for (key in rowKeys) {
                if (key.isEmpty()) {
                    row.addView(View(this), LinearLayout.LayoutParams(dp(76f), dp(60f)).apply {
                        marginStart = dp(6f); marginEnd = dp(6f)
                        topMargin = dp(6f); bottomMargin = dp(6f)
                    })
                    continue
                }
                val button = label(key, 22f, Palette.text, bold = true, translate = false).apply {
                    gravity = Gravity.CENTER
                    layoutDirection = View.LAYOUT_DIRECTION_LTR
                    background = ripple(this@VaultActivity,
                        glassBg(this@VaultActivity, WinUi.CARD_RADIUS), WinUi.CARD_RADIUS)
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(dp(76f), dp(60f)).apply {
                        marginStart = dp(6f); marginEnd = dp(6f)
                        topMargin = dp(6f); bottomMargin = dp(6f)
                    }
                    setOnClickListener {
                        if (busy || store.lockRemainingMs() > 0) return@setOnClickListener
                        if (key == "⌫") {
                            if (enteredPin.isNotEmpty()) enteredPin = enteredPin.dropLast(1)
                        } else if (enteredPin.length < VaultCrypto.MAX_PIN_LENGTH) {
                            enteredPin += key
                            pinError = ""
                        }
                        refreshPinDots()
                        refreshPinControls()
                    }
                    if (key == "⌫") {
                        setOnLongClickListener {
                            enteredPin = ""
                            refreshPinDots()
                            refreshPinControls()
                            true
                        }
                    }
                }
                keypadButtons.add(button)
                row.addView(button)
            }
            pad.addView(row)
        }
        return pad
    }

    private fun refreshPinDots() {
        val dots = pinDots ?: return
        dots.removeAllViews()
        val shown = maxOf(VaultCrypto.MIN_PIN_LENGTH, enteredPin.length)
        for (i in 0 until shown) {
            dots.addView(View(this).apply {
                background = roundedBg(
                    if (i < enteredPin.length) Palette.mustardBright
                    else withAlpha(Palette.text, 0x33),
                    999f, this@VaultActivity)
                layoutParams = LinearLayout.LayoutParams(dp(13f), dp(13f)).apply {
                    marginStart = dp(6f); marginEnd = dp(6f)
                }
            })
        }
    }

    private fun refreshPinControls() {
        val lockedOut = store.exists() && store.lockRemainingMs() > 0
        val enabled = !busy && !lockedOut
        keypadButtons.forEach {
            it.isEnabled = enabled
            it.alpha = if (enabled) 1f else 0.4f
        }
        val confirmEnabled = enabled && enteredPin.length >= VaultCrypto.MIN_PIN_LENGTH
        pinConfirmButton?.apply {
            isEnabled = confirmEnabled
            alpha = if (confirmEnabled) 1f else 0.4f
        }
    }

    private fun onPinConfirm() {
        if (busy || enteredPin.length < VaultCrypto.MIN_PIN_LENGTH) return
        if (!store.exists()) {
            if (pinStep == 0) {
                firstPin = enteredPin
                enteredPin = ""
                pinStep = 1
                pinError = ""
                render()
                return
            }
            if (enteredPin != firstPin) {
                pinStep = 0
                firstPin = ""
                enteredPin = ""
                pinError = tr("پین‌ها یکی نیستن؛ از اول وارد کن", "PINs don't match; start over")
                render()
                return
            }
            val pin = enteredPin
            enteredPin = ""
            firstPin = ""
            pinStep = 0
            runBusy {
                val result = store.create(pin)
                runOnUiThread {
                    busy = false
                    result.onSuccess {
                        toast(tr("گاوصندوق ساخته شد", "Vault created"))
                        render()
                    }.onFailure { error ->
                        showCopyableError(this, tr("خطا در گاوصندوق", "Vault error"),
                            errorDetail(error))
                        render()
                    }
                }
            }
            return
        }
        val pin = enteredPin
        enteredPin = ""
        refreshPinDots()
        runBusy {
            val result = store.unlock(pin)
            runOnUiThread {
                busy = false
                result.onSuccess {
                    pinError = ""
                    render()
                }.onFailure { error ->
                    pinError = when (error) {
                        is VaultLockedOutException -> lockoutText(error.remainingMs)
                        is WrongPinException -> {
                            val attempts = tr("تلاش ناموفق", "failed attempts")
                            "${tr("پین اشتباه است", "Wrong PIN")} ($attempts: ${error.failedAttempts})"
                        }
                        else -> tr("خطا در گاوصندوق", "Vault error")
                    }
                    if (error !is WrongPinException && error !is VaultLockedOutException) {
                        showCopyableError(this, tr("خطا در گاوصندوق", "Vault error"),
                            errorDetail(error))
                    }
                    render()
                }
            }
        }
    }

    /** کار سنگین (PBKDF2) روی نخ پس‌زمینه؛ دکمه‌ها تا پایان غیرفعال‌اند */
    private fun runBusy(block: () -> Unit) {
        busy = true
        refreshPinControls()
        io.execute(block)
    }

    // ---------- فهرست ویدیوها ----------

    private fun listView() {
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = L10n.dir
            gravity = Gravity.CENTER_VERTICAL
        }
        actions.addView(pillButton(tr("افزودن ویدیو", "Add video"), R.drawable.ic_folder) {
            pickVideo()
        })
        actions.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        actions.addView(pillButton(tr("تغییر پین", "Change PIN"), R.drawable.ic_tune,
            filled = false) { changePinSheet() })
        actions.addView(pillButton(tr("قفل کردن", "Lock now"), R.drawable.ic_lock,
            filled = false) {
            VaultSession.lock()
            enteredPin = ""
            pinError = ""
            render()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8f) }
        })
        root.addView(actions)

        val items = try {
            store.list()
        } catch (e: Exception) {
            AppLog.e("Vault", "خواندن فهرست گاوصندوق ناموفق بود", e)
            showCopyableError(this, tr("خطا در گاوصندوق", "Vault error"), errorDetail(e))
            emptyList()
        }
        if (items.isEmpty()) {
            root.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutDirection = L10n.dir
                setPadding(dp(16f), dp(56f), dp(16f), dp(16f))
                addView(ImageView(this@VaultActivity).apply {
                    setImageDrawable(icon(R.drawable.ic_lock_open, Palette.textFaint))
                    layoutParams = LinearLayout.LayoutParams(dp(54f), dp(54f))
                })
                addView(label(tr("گاوصندوق خالی است", "The vault is empty"),
                    17f, Palette.text, bold = true, translate = false).apply {
                    setPadding(0, dp(16f), 0, 0)
                    gravity = Gravity.CENTER
                })
                addView(label(
                    tr("با «افزودن ویدیو» یک ویدیو انتخاب کن تا رمزنگاری‌شده اینجا نگه داشته شود.",
                        "Use “Add video” to pick a video to keep here, encrypted."),
                    13.5f, Palette.textDim, translate = false).apply {
                    setPadding(0, dp(8f), 0, 0)
                    gravity = Gravity.CENTER
                })
            })
            return
        }
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16f) }
        }
        for (item in items) list.addView(itemCard(item))
        root.addView(list)
    }

    private fun itemCard(item: VaultItem): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = L10n.dir
        background = ripple(this@VaultActivity, glassBg(this@VaultActivity, 20f), 20f)
        setPadding(dp(16f), dp(14f), dp(10f), dp(14f))
        isClickable = true
        isFocusable = true
        isLongClickable = true
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10f) }
        addView(LinearLayout(this@VaultActivity).apply {
            gravity = Gravity.CENTER
            background = roundedBg(withAlpha(Palette.mustard, 0x2E),
                WinUi.CARD_RADIUS, this@VaultActivity)
            layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f))
                .apply { marginEnd = dp(14f) }
            addView(ImageView(this@VaultActivity).apply {
                setImageDrawable(icon(R.drawable.ic_lock, Palette.mustardBright))
                layoutParams = LinearLayout.LayoutParams(dp(25f), dp(25f))
            })
        })
        addView(LinearLayout(this@VaultActivity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(label(item.name, 15.5f, Palette.text, bold = true, translate = false).apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val details = listOfNotNull(
                LibraryBrowse.formatSize(item.size).takeIf { it.isNotEmpty() },
                if (item.durationMs > 0) TimeFmt.format(item.durationMs) else null,
                LibraryBrowse.formatDate(item.addedAt / 1000).takeIf { it.isNotEmpty() }
            ).joinToString(" • ")
            addView(label(details, 12.5f, Palette.textDim, translate = false).apply {
                setPadding(0, dp(4f), 0, 0)
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                textAlignment = if (L10n.isEn) View.TEXT_ALIGNMENT_VIEW_START
                    else View.TEXT_ALIGNMENT_VIEW_END
            })
        })
        addView(iconButton(R.drawable.ic_more, 42f, 22f, Palette.textDim,
            bg = ripple(this@VaultActivity,
                roundedBg(Color.TRANSPARENT, WinUi.CARD_RADIUS, this@VaultActivity),
                WinUi.CARD_RADIUS)) { itemMenu(item) })
        setOnClickListener { play(item) }
        setOnLongClickListener { itemMenu(item); true }
    }

    private fun play(item: VaultItem) {
        keepUnlockedForChild = true
        AppLog.i("Vault", "پخش ویدیوی گاوصندوق آغاز شد: حجم=${item.size} بایت")
        startActivity(Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_URI, store.uriFor(item).toString())
            putExtra(PlayerActivity.EXTRA_TITLE, item.name)
            putExtra(InternalPlayerLaunch.EXTRA_TOKEN,
                InternalPlayerLaunch.register(store.uriFor(item).toString()))
        })
    }

    private fun itemMenu(item: VaultItem) {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: Dialog
        content.addView(playerSheetRow(R.drawable.ic_play, tr("پخش", "Play")) {
            dialog.dismiss()
            play(item)
        })
        content.addView(playerSheetRow(R.drawable.ic_send,
            tr("خروجی به گالری", "Export to gallery")) {
            dialog.dismiss()
            exportToGallery(item)
        })
        content.addView(playerSheetRow(R.drawable.ic_close,
            tr("حذف از گاوصندوق", "Delete from vault")) {
            dialog.dismiss()
            confirmDelete(item)
        })
        dialog = playerBottomSheet(item.name, content)
    }

    private fun confirmDelete(item: VaultItem) {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: Dialog
        content.addView(label(
            tr("این ویدیو برای همیشه از گاوصندوق حذف می‌شود و قابل برگشت نیست.",
                "This video will be permanently deleted from the vault and cannot be recovered."),
            14f, Palette.textDim, translate = false).apply {
            setPadding(dp(10f), dp(4f), dp(10f), dp(16f))
        })
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = L10n.dir
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10f), 0, dp(10f), 0)
        }
        buttons.addView(pillButton(tr("حذف", "Delete"), R.drawable.ic_close) {
            dialog.dismiss()
            io.execute {
                val result = runCatching { store.delete(item) }
                runOnUiThread {
                    result.onSuccess { render() }.onFailure { error ->
                        showCopyableError(this, tr("خطا در حذف", "Delete failed"),
                            errorDetail(error))
                    }
                }
            }
        })
        buttons.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        buttons.addView(pillButton(tr("انصراف", "Cancel"), null, filled = false) {
            dialog.dismiss()
        })
        content.addView(buttons)
        dialog = playerBottomSheet(tr("حذف شود؟", "Delete?"), content)
    }

    // ---------- افزودن ویدیو ----------

    private fun pickVideo() {
        keepUnlockedForChild = true
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/*"
        }
        startActivityForResult(intent, REQUEST_PICK_VIDEO)
    }

    @Deprecated("legacy")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_PICK_VIDEO) return
        keepUnlockedForChild = false
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        importVideo(uri)
    }

    private fun importVideo(uri: Uri) {
        val progress = ProgressDialog(
            tr("در حال افزودن به گاوصندوق…", "Adding to vault…"),
            tr("ویدیو رمزنگاری می‌شود؛ برنامه را نبند.", "Encrypting the video; don't close the app."))
        progress.show()
        io.execute {
            val result = runCatching {
                val name = displayName(uri)
                val mime = contentResolver.getType(uri) ?: "video/*"
                val duration = probeDurationMs(uri)
                store.import(uri, name, mime, duration) { fraction ->
                    runOnUiThread { progress.update(fraction) }
                }
            }
            runOnUiThread {
                progress.dismiss()
                result.onSuccess {
                    toast(tr("به گاوصندوق اضافه شد", "Added to vault"))
                    render()
                }.onFailure { error ->
                    showCopyableError(this,
                        tr("خطا در افزودن ویدیو", "Could not add video"), errorDetail(error))
                    render()
                }
            }
        }
    }

    private fun displayName(uri: Uri): String {
        var name = tr("ویدیو", "Video")
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) name = it.getString(0) ?: name }
        } catch (e: Exception) { /* نام پیش‌فرض می‌ماند */ }
        return name
    }

    private fun probeDurationMs(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(this, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            0L
        } finally {
            try { retriever.release() } catch (e: Exception) { /* نادیده */ }
        }
    }

    // ---------- خروجی به گالری ----------

    private fun exportToGallery(item: VaultItem) {
        val progress = ProgressDialog(
            tr("در حال خروجی گرفتن…", "Exporting…"),
            tr("ویدیو رمزگشایی و در گالری ذخیره می‌شود.",
                "Decrypting the video and saving it to the gallery."))
        progress.show()
        io.execute {
            var insertedUri: Uri? = null
            val result = runCatching {
                val displayName = exportDisplayName(item)
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Video.Media.MIME_TYPE, item.mime)
                    if (Build.VERSION.SDK_INT >= 29) {
                        put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Vivlume")
                        put(MediaStore.Video.Media.IS_PENDING, 1)
                    }
                }
                val collection = if (Build.VERSION.SDK_INT >= 29)
                    MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                val uri = contentResolver.insert(collection, values)
                    ?: throw IllegalStateException("ساختن فایل در گالری ناموفق بود")
                insertedUri = uri
                val out = contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("بازکردن فایل گالری ناموفق بود")
                out.use { stream ->
                    store.export(item, stream) { fraction ->
                        runOnUiThread { progress.update(fraction) }
                    }
                }
                if (Build.VERSION.SDK_INT >= 29) {
                    val done = ContentValues().apply {
                        put(MediaStore.Video.Media.IS_PENDING, 0)
                    }
                    contentResolver.update(uri, done, null, null)
                }
                uri
            }
            runOnUiThread {
                progress.dismiss()
                result.onSuccess {
                    toast(tr("در گالری ذخیره شد: Movies/Vivlume",
                        "Saved to gallery: Movies/Vivlume"))
                }.onFailure { error ->
                    // فایل نیمه‌کارهٔ گالری پاک شود تا ویدیوی خراب نماند
                    insertedUri?.let { uri ->
                        try { contentResolver.delete(uri, null, null) }
                        catch (e: Exception) { /* نادیده */ }
                    }
                    showCopyableError(this,
                        tr("خطا در خروجی گرفتن", "Export failed"), errorDetail(error))
                }
            }
        }
    }

    private fun exportDisplayName(item: VaultItem): String {
        if (item.name.contains('.')) return item.name
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(item.mime) ?: "mp4"
        return "${item.name}.$ext"
    }

    // ---------- تغییر پین ----------

    private fun changePinSheet() {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: Dialog
        val oldField = pinField(tr("پین فعلی", "Current PIN"))
        val newField = pinField(tr("پین جدید (حداقل ۶ رقم)", "New PIN (at least 6 digits)"))
        val repeatField = pinField(tr("تکرار پین جدید", "Repeat new PIN"))
        val errorLabel = label("", 13f, Palette.mustardBright, translate = false).apply {
            setPadding(dp(10f), dp(10f), dp(10f), 0)
        }
        content.addView(oldField)
        content.addView(newField)
        content.addView(repeatField)
        content.addView(errorLabel)
        val save = pillButton(tr("ذخیرهٔ پین جدید", "Save new PIN"), R.drawable.ic_check) {
            val oldPin = oldField.text.toString()
            val newPin = newField.text.toString()
            val repeatPin = repeatField.text.toString()
            when {
                !VaultCrypto.isValidPin(newPin) ->
                    errorLabel.text = tr("پین باید حداقل ۶ رقم باشد",
                        "PIN must be at least 6 digits")
                newPin != repeatPin ->
                    errorLabel.text = tr("پین‌ها یکی نیستن؛ از اول وارد کن",
                        "PINs don't match; start over")
                else -> {
                    errorLabel.text = ""
                    io.execute {
                        val result = store.changePin(oldPin, newPin)
                        runOnUiThread {
                            result.onSuccess {
                                dialog.dismiss()
                                toast(tr("پین عوض شد", "PIN changed"))
                            }.onFailure { error ->
                                errorLabel.text = when (error) {
                                    is VaultLockedOutException -> lockoutText(error.remainingMs)
                                    is WrongPinException ->
                                        tr("پین فعلی اشتباه است", "Current PIN is wrong")
                                    else -> tr("خطا در گاوصندوق", "Vault error")
                                }
                            }
                        }
                    }
                }
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16f) }
        }
        content.addView(save)
        dialog = playerBottomSheet(tr("تغییر پین", "Change PIN"), content)
    }

    private fun pinField(hintText: String): EditText = EditText(this).apply {
        hint = hintText
        setHintTextColor(Palette.textFaint)
        setTextColor(Palette.text)
        textSize = TypeScale.BODY
        typeface = Fonts.regular(this@VaultActivity)
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        textAlignment = View.TEXT_ALIGNMENT_CENTER
        background = glassBg(this@VaultActivity, WinUi.CARD_RADIUS)
        setPadding(dp(16f), dp(13f), dp(16f), dp(13f))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10f) }
    }

    // ---------- ابزارها ----------

    private fun toast(text: String) =
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun errorDetail(error: Throwable): String =
        "${error.javaClass.simpleName}: ${error.message ?: ""}\n" +
            AppLog.stackTrace(error).lineSequence().take(12).joinToString("\n")

    /** دیالوگ پیشرفت افزودن/خروجی؛ کسر منفی یعنی حجم نامعلوم (نوار نامعین) */
    private inner class ProgressDialog(title: String, note: String) {
        private val dialog = Dialog(this@VaultActivity,
            android.R.style.Theme_Material_Dialog_NoActionBar)
        private val bar: ProgressBar
        private val percent: TextView
        private var lastPercent = -2

        init {
            val container = LinearLayout(this@VaultActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutDirection = L10n.dir
                background = glassPanelBg(this@VaultActivity, WinUi.SHEET_RADIUS)
                setPadding(dp(22f), dp(20f), dp(22f), dp(20f))
            }
            container.addView(label(title, 17f, Palette.text, bold = true, translate = false))
            bar = ProgressBar(this@VaultActivity, null,
                android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = 0
                isIndeterminate = true
                progressTintList =
                    android.content.res.ColorStateList.valueOf(Palette.tealGlow)
                progressBackgroundTintList =
                    android.content.res.ColorStateList.valueOf(withAlpha(Palette.text, 0x33))
                indeterminateTintList =
                    android.content.res.ColorStateList.valueOf(Palette.tealGlow)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(18f) }
            }
            container.addView(bar)
            percent = label("", 13.5f, Palette.mustardBright, bold = true,
                translate = false).apply {
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                gravity = Gravity.CENTER
                setPadding(0, dp(10f), 0, 0)
            }
            container.addView(percent)
            container.addView(label(note, 12.5f, Palette.textFaint, translate = false).apply {
                setPadding(0, dp(8f), 0, 0)
            })
            dialog.setContentView(container)
            dialog.setCancelable(false)
            dialog.window?.apply {
                setBackgroundDrawable(
                    android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
                val width = (resources.displayMetrics.widthPixels * 0.88f).toInt()
                setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
                setGravity(Gravity.CENTER)
                setDimAmount(0.45f)
            }
        }

        fun show() {
            Motion.applyDialogAnimations(dialog)
            if (!isFinishing && !isDestroyed) dialog.show()
        }

        fun update(fraction: Float) {
            if (fraction < 0f) {
                if (!bar.isIndeterminate) bar.isIndeterminate = true
                percent.text = ""
                return
            }
            val value = (fraction.coerceIn(0f, 1f) * 100).toInt()
            if (value == lastPercent) return
            lastPercent = value
            if (bar.isIndeterminate) bar.isIndeterminate = false
            bar.progress = value
            percent.text = "$value%"
        }

        fun dismiss() {
            if (dialog.isShowing) dialog.dismiss()
        }
    }
}
