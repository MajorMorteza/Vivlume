package com.morteza.vivlume

import android.content.Context
import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import java.util.concurrent.Executors

/**
 * بارگذاری بندانگشتی ویدیوها با کش حافظه (نسخهٔ ۱٫۸٫۹).
 *
 * قبلاً هر بازسازی صفحه (تغییر تم، سورت، جست‌وجو) همهٔ بندانگشتی‌ها را
 * دوباره از MediaStore می‌خواند و نتیجه بدون بررسی روی View ست می‌شد؛
 * با RecyclerView این یعنی عکس ویدیوی قبلی روی کارت بازیافتی می‌نشست.
 * حالا:
 * - کش LruCache با کلید «uri|ابعاد»؛ بازسازی صفحه از کش می‌خواند.
 * - روی ImageView برچسب (tag) کلید درخواست ست می‌شود و نتیجه فقط وقتی
 *   اعمال می‌شود که برچسب هنوز همان باشد (محافظ بازیافت View).
 * - هنگام bind اول عکس قبلی پاک می‌شود تا کارت بازیافتی عکس اشتباه نشان ندهد.
 */
object Thumbs {
    /** سقف کش: یک‌هشتم حافظهٔ مجاز برنامه، دست‌کم ۸ مگابایت */
    private val cache: LruCache<String, Bitmap> by lazy {
        val maxKb = (Runtime.getRuntime().maxMemory() / 1024).toInt()
        val sizeKb = maxOf(8 * 1024, maxKb / 8)
        object : LruCache<String, Bitmap>(sizeKb) {
            override fun sizeOf(key: String, value: Bitmap): Int =
                (value.byteCount / 1024).coerceAtLeast(1)
        }
    }
    private val io = Executors.newFixedThreadPool(3)

    fun cacheKey(uri: String, width: Int, height: Int): String = "$uri|${width}x$height"

    /** فقط برای تست/عیب‌یابی: شمار ورودی‌های کش */
    fun cachedCount(): Int = cache.snapshot().size

    fun load(context: Context, uri: Uri, view: ImageView, width: Int = 400, height: Int = 225) {
        val key = cacheKey(uri.toString(), width, height)
        view.tag = key
        cache.get(key)?.let {
            view.setImageBitmap(it)
            return
        }
        // کارت بازیافتی نباید عکس ویدیوی قبلی را نشان دهد
        view.setImageDrawable(null)
        val appContext = context.applicationContext
        io.execute {
            val bmp: Bitmap? = try {
                if (Build.VERSION.SDK_INT >= 29)
                    appContext.contentResolver.loadThumbnail(uri, Size(width, height), null)
                else @Suppress("DEPRECATION") ThumbnailUtils.createVideoThumbnail(
                    uri.path ?: "", MediaStore.Video.Thumbnails.MINI_KIND)
            } catch (e: Exception) { null }
            if (bmp != null) {
                cache.put(key, bmp)
                view.post {
                    // فقط اگر View هنوز برای همین ویدیو bind شده باشد
                    if (view.tag == key) view.setImageBitmap(bmp)
                }
            }
        }
    }
}
