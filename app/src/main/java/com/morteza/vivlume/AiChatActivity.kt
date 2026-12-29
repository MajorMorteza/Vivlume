package com.morteza.vivlume

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * صفحهٔ چت دستیار هوش مصنوعی (۱٫۱۴٫۰): با کلید خود کاربر، هم‌سبک با
 * سه تم برنامه. بدون کلید، راهنمای راه‌اندازی و دکمهٔ تنظیمات نشان
 * داده می‌شود. پاسخ با نشانگر «در حال نوشتن» می‌آید.
 */
class AiChatActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var messagesBox: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private val history = mutableListOf<AiMessage>()
    private var waiting = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Motion.applyActivityAnimations(this)
        AppLog.init(this)
        prefs = Prefs(this)
        L10n.init(this, prefs)
        AppTheme.apply(this, prefs)
        window.statusBarColor = Palette.petrol
        window.navigationBarColor = Palette.petrolDeep
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (Palette.isDark) 0
            else (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = L10n.dir
            background = screenBg(this@AiChatActivity)
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
            applyNavBarBottomPadding(dp(14f))
        }
        // سربرگ: بازگشت + عنوان + پاک‌کردن چت
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            setPadding(0, dp(2f), 0, dp(12f))
        }
        header.addView(iconButton(R.drawable.ic_arrow_back, 44f, 23f) { finish() }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f))
                .apply { marginEnd = dp(10f) }
            contentDescription = L10n.t("بازگشت")
        })
        header.addView(ImageView(this).apply {
            setImageDrawable(icon(R.drawable.ic_ai, Palette.tealGlow))
            layoutParams = LinearLayout.LayoutParams(dp(28f), dp(28f))
                .apply { marginEnd = dp(10f) }
        })
        header.addView(label("دستیار هوش مصنوعی", 19f, Palette.text, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(iconButton(R.drawable.ic_trash, 44f, 22f) { clearChat() }.apply {
            contentDescription = L10n.t("پاک‌کردن چت")
        })
        root.addView(header)

        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        messagesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(messagesBox)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        if (!AiClient.hasKey(prefs)) {
            messagesBox.addView(setupCard())
        } else {
            addBubble(assistant = true,
                text = L10n.t("سلام! دربارهٔ فیلم‌ها، موسیقی یا خود برنامه از من بپرس."))
        }

        // ردیف ورودی: باکس پرسش + دکمهٔ ارسال
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = L10n.dir
            setPadding(0, dp(10f), 0, 0)
        }
        input = EditText(this).apply {
            hint = L10n.t("پیامت را بنویس…")
            setHintTextColor(Palette.textFaint)
            setTextColor(Palette.text)
            textSize = 15f
            typeface = Fonts.regular(this@AiChatActivity)
            layoutDirection = L10n.dir
            background = glassBg(this@AiChatActivity, WinUi.CARD_RADIUS)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            maxLines = 4
        }
        inputRow.addView(input, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10f) })
        inputRow.addView(iconButton(R.drawable.ic_send, 48f, 24f, Palette.mustardBright) {
            send()
        }.apply { contentDescription = L10n.t("ارسال") })
        root.addView(inputRow)
        setContentView(root)
    }

    private fun setupCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = L10n.dir
        background = glassBg(this@AiChatActivity, WinUi.CARD_RADIUS)
        setPadding(dp(16f), dp(16f), dp(16f), dp(16f))
        addView(label("اول کلید API خودت را وارد کن", 16f, Palette.text, bold = true))
        addView(label(
            "دستیار با کلید خودت کار می‌کند و کلید فقط رمزنگاری‌شده روی همین گوشی می‌ماند. " +
            "کلید رایگان Gemini را از aistudio.google.com/apikey بگیر و در تنظیمات دستیار وارد کن.",
            13.5f, Palette.textDim).apply {
            setPadding(0, dp(8f), 0, dp(12f)); setLineSpacing(0f, 1.35f)
        })
        val row = LinearLayout(this@AiChatActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = L10n.dir
        }
        row.addView(pillButton("تنظیمات دستیار", R.drawable.ic_settings) {
            startActivity(Intent(this@AiChatActivity, SettingsActivity::class.java))
        })
        val link = pillButton("گرفتن کلید رایگان", R.drawable.ic_ai, filled = false) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://aistudio.google.com/apikey")))
            } catch (e: Exception) {
                Toast.makeText(this@AiChatActivity,
                    L10n.t("مرورگر باز نشد"), Toast.LENGTH_SHORT).show()
            }
        }
        link.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(10f) }
        row.addView(link)
        addView(row)
    }

    private fun clearChat() {
        history.clear()
        messagesBox.removeAllViews()
        if (!AiClient.hasKey(prefs)) messagesBox.addView(setupCard())
        Toast.makeText(this, L10n.t("چت پاک شد"), Toast.LENGTH_SHORT).show()
    }

    private fun addBubble(assistant: Boolean, text: String): TextView {
        val bubble = label(text, 14.5f,
            if (assistant) Palette.text else 0xFF1A1405.toInt(), translate = false).apply {
            background = if (assistant) glassBg(this@AiChatActivity, WinUi.CARD_RADIUS)
                else roundedBg(Palette.mustard, WinUi.CARD_RADIUS, this@AiChatActivity)
            setPadding(dp(14f), dp(11f), dp(14f), dp(11f))
            setLineSpacing(0f, 1.4f)
            setTextIsSelectable(true)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = L10n.dir
            gravity = if (assistant) Gravity.START else Gravity.END
            setPadding(0, dp(4f), 0, dp(4f))
        }
        row.addView(bubble, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { /* حباب حداکثر بیشتر عرض را می‌گیرد */ })
        // سقف عرض حباب تا متن‌های بلند تمام‌عرض نشوند
        bubble.maxWidth = (resources.displayMetrics.widthPixels * 0.86f).toInt()
        messagesBox.addView(row)
        Motion.fadeSlideIn(row, fromYDp = 8f, dur = 180)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        return bubble
    }

    private fun send() {
        val text = input.text.toString().trim()
        if (text.isEmpty() || waiting) return
        if (!AiClient.hasKey(prefs)) {
            Toast.makeText(this, L10n.t("اول کلید API خودت را وارد کن"),
                Toast.LENGTH_LONG).show()
            return
        }
        input.setText("")
        addBubble(assistant = false, text = text)
        history.add(AiMessage("user", text))
        waiting = true
        val typing = addBubble(assistant = true, text = L10n.t("در حال نوشتن…"))
        val messages = listOf(AiMessage("system", AiPrompts.system(!L10n.isEn))) +
            history.takeLast(20)
        AiClient.chatAsync(prefs, messages) { result ->
            waiting = false
            when (result) {
                is AiClient.Result.Ok -> {
                    typing.text = result.text
                    history.add(AiMessage("assistant", result.text))
                }
                is AiClient.Result.Err -> {
                    typing.text = AiClient.errorText(result.kind, result.detail)
                    typing.setTextColor(Palette.mustardBright)
                }
            }
            scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        }
    }
}
