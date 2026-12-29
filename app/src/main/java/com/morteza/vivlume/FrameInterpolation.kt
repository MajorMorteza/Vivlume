package com.morteza.vivlume

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.view.Choreographer
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * فریم‌سازی واقعی با Optical Flow — فاز ۱ آزمایشی (۸ دی ۱۴۰۵، درخواست مرتضی).
 *
 * چرا خارج از زنجیرهٔ افکت Media3: آن زنجیره هر فریم را دقیقاً یک‌بار
 * پردازش می‌کند و نمی‌تواند فریم اضافه بسازد. این‌جا خروجی دیکدر (بعد
 * از همهٔ افکت‌های رنگ/LUT/CAS) به SurfaceTexture خودمان می‌رود، دو فریم
 * پشت‌سرهم نگه داشته می‌شوند، میدان حرکت دوطرفه روی GPU برآورد می‌شود
 * و با هر vsync نمایشگر یک فریم میانی واقعی روی TextureView پلیر کشیده
 * می‌شود. چون ExoPlayer فریم‌ها را تا ~۵۰ms زودتر از زمان نمایششان با
 * مُهر زمانی تحویل می‌دهد، معمولاً فریم بعدی از قبل در دست است و تأخیر
 * اضافه‌ای به تصویر (و ناهمگامی صدا) اضافه نمی‌شود.
 */

/** منطق خالص واجد شرایط بودن ویدیو (قابل تست واحد) */
object FrameInterpolation {
    /** سقف فاز ۱: تا 1080p (کمی جا برای 1920×1088) */
    const val MAX_PIXELS = 1920L * 1088L

    /**
     * اندازهٔ نامعلوم واجد شرایط نیست (0.0.6): Media3 برای سطح بدون اندازه
     * خطای 7001 «width -1» می‌داد؛ مسیر با رسیدن اندازه دوباره بررسی می‌شود
     */
    fun eligible(width: Int, height: Int, hdr: Boolean): Boolean {
        if (hdr) return false
        if (width <= 0 || height <= 0) return false
        return width.toLong() * height.toLong() <= MAX_PIXELS
    }

    /** تأخیر نمایش = یک دورهٔ فریم منبع (پیش‌فرض ۲۴ فریم: ۴۲ms)، بین ۱۷ و ۵۰ms */
    fun presentationDelayMs(frameRate: Float): Int {
        val fps = if (frameRate in 10f..120f) frameRate else 24f
        return (1000f / fps).roundToInt().coerceIn(17, 50)
    }

    /** اندازهٔ ذخیرهٔ فریم داخلی؛ زوج و حداکثر MAX_PIXELS با حفظ نسبت */
    fun storageSize(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 1280 to 720
        var w = width.toDouble(); var h = height.toDouble()
        val px = w * h
        if (px > MAX_PIXELS) {
            val s = sqrt(MAX_PIXELS / px)
            w *= s; h *= s
        }
        val ew = (w.roundToInt() / 2 * 2).coerceAtLeast(16)
        val eh = (h.roundToInt() / 2 * 2).coerceAtLeast(16)
        return ew to eh
    }
}

/** انتخاب حالت نمایشگر برای حالت دو برابر (منطق خالص، قابل تست واحد) */
object InterpDisplayModes {
    /** کمترین نرخی که مضرب صحیح target است (±۱٪)؛ null اگر نباشد */
    fun pick(modes: List<Pair<Int, Float>>, target: Float): Pair<Int, Float>? {
        if (target <= 0f) return null
        return modes.filter { (_, hz) ->
            val k = Math.round(hz / target)
            k >= 1 && kotlin.math.abs(hz - k * target) <= target * k * 0.01f
        }.minByOrNull { it.second }
    }
}

/** فریم در صف با مُهر زمانی نمایش (نانوثانیه، ساعت System.nanoTime) */
data class PacedFrame(val id: Int, val tsNs: Long)

/** تصمیم نمایش: فقط a (b=-1) یا ترکیب a→b با alpha */
data class PaceDecision(val a: Int, val b: Int, val alpha: Float)

/** انتخاب فریم‌های دو طرف زمان هدف (منطق خالص، قابل تست واحد) */
object FramePacer {
    /**
     * حالت دو برابر (0.0.10): فقط فریم اصلی و فریم دقیقاً وسط (alpha=0.5)؛
     * میدان حرکت متقارن دقیقاً برای وسط برآورد شده، پس خطا کمتر است
     */
    fun quantizeDouble(d: PaceDecision?): PaceDecision? {
        if (d == null || d.b < 0) return d
        return when {
            d.alpha < 0.25f -> PaceDecision(d.a, -1, 0f)
            d.alpha < 0.75f -> PaceDecision(d.a, d.b, 0.5f)
            else -> PaceDecision(d.b, -1, 0f)
        }
    }

    /** نرخ منبع نزدیک نرخ نمایشگر (کمتر از ۱٫۲۵ برابر vsync) = بدون فریم‌سازی */
    const val NEAR_DISPLAY_RATE = 1.25
    /** فاصلهٔ بیش از این (کمتر از ۱۰ فریم بر ثانیه / وقفه) = بدون فریم‌سازی */
    const val MAX_PERIOD_NS = 100_000_000L
    const val SNAP = 0.02f

    fun pick(frames: List<PacedFrame>, targetNs: Long, vsyncNs: Long): PaceDecision? {
        if (frames.isEmpty()) return null
        var ai = -1
        for (i in frames.indices) if (frames[i].tsNs <= targetNs) ai = i
        if (ai == -1) return PaceDecision(frames[0].id, -1, 0f)
        if (ai == frames.lastIndex) return PaceDecision(frames[ai].id, -1, 0f)
        val a = frames[ai]; val b = frames[ai + 1]
        val period = b.tsNs - a.tsNs
        if (period <= 0) return PaceDecision(b.id, -1, 0f)
        if (period < vsyncNs * NEAR_DISPLAY_RATE || period > MAX_PERIOD_NS)
            return PaceDecision(a.id, -1, 0f)
        val alpha = ((targetNs - a.tsNs).toDouble() / period).toFloat().coerceIn(0f, 1f)
        if (alpha < SNAP) return PaceDecision(a.id, -1, 0f)
        if (alpha > 1f - SNAP) return PaceDecision(b.id, -1, 0f)
        return PaceDecision(a.id, b.id, alpha)
    }
}

/**
 * نگاشت مُهر زمانی SurfaceTexture به زمان نمایش. دیکدر سخت‌افزاری مُهر
 * ساعت System.nanoTime می‌دهد (همان زمان نمایش مدنظر ExoPlayer)؛ برای
 * مسیرهایی که مُهر معتبر نمی‌دهند (مثلاً بعضی دیکدرهای نرم‌افزاری) زمان
 * رسیدن + یک دورهٔ فریم با هموارسازی روی شبکهٔ منظم استفاده می‌شود.
 */
class FrameClock {
    private var lastEffective = 0L
    private var lastArrival = 0L
    var periodNs = 41_666_667L
        private set
    var usingArrival = false
        private set

    fun reset() { lastEffective = 0L; lastArrival = 0L }

    fun effective(rawTsNs: Long, arrivalNs: Long): Long {
        if (lastArrival > 0) {
            val d = arrivalNs - lastArrival
            if (d in 4_000_000L..100_000_000L) periodNs = (periodNs * 7 + d) / 8
        }
        lastArrival = arrivalNs
        val eff = if (rawTsNs > 0 && abs(rawTsNs - arrivalNs) < 1_000_000_000L) {
            usingArrival = false
            rawTsNs
        } else {
            usingArrival = true
            val candidate = arrivalNs + periodNs
            val predicted = lastEffective + periodNs
            if (lastEffective > 0 && abs(candidate - predicted) < periodNs / 2)
                (predicted * 0.8 + candidate * 0.2).toLong()
            else candidate
        }
        lastEffective = eff
        return eff
    }
}

/**
 * رندرکنندهٔ فریم‌ساز روی نخ GL اختصاصی. ورودی: [inputSurface] (خروجی
 * ExoPlayer)؛ خروجی: SurfaceTexture همان TextureView پلیر از [setOutput].
 * هر خطای GL به [onError] (روی نخ اصلی) می‌رسد تا پلیر به مسیر عادی برگردد.
 */
class FrameInterpolator(
    initialRefreshHz: Float,
    private val onError: (String, Throwable?) -> Unit
) {
    private val thread = HandlerThread("VivlumeFrameInterp", Process.THREAD_PRIORITY_DISPLAY)
    private lateinit var gl: Handler
    private val mainHandler = Handler(android.os.Looper.getMainLooper())

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var config: EGLConfig? = null
    private var pbuffer: EGLSurface = EGL14.EGL_NO_SURFACE
    private var window: EGLSurface = EGL14.EGL_NO_SURFACE
    private var outputTarget: SurfaceTexture? = null
    private var outputGeneration = 0

    private var oesTex = 0
    private var inputTexture: SurfaceTexture? = null
    @Volatile var inputSurface: Surface? = null
        private set
    private val stMatrix = FloatArray(16)

    private var progCopy = 0; private var progLuma4 = 0; private var progDown2 = 0
    private var progCoarse = 0; private var progRefine = 0; private var progSmooth = 0; private var progOcc = 0; private var progCensus = 0
    private var progInterp = 0
    private var fbo = 0
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder())
        .asFloatBuffer().apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    private class Slot {
        var tex = 0; var l4 = 0; var l8 = 0; var l16 = 0; var flow = 0; var occ = 0
        var c4 = 0; var c8 = 0; var c16 = 0
        var id = -1; var ts = 0L; var used = false
        var prevId = -1; var hasFlow = false; var hasOcc = false; var hasCensus = false
    }
    private val slots = Array(4) { Slot() }
    private var coarseTex = 0; private var midTex = 0; private var refineTex = 0
    private var fwdC = 0; private var fwdM = 0; private var bwdC = 0; private var bwdM = 0
    private var storeW = 0; private var storeH = 0
    private var l4W = 0; private var l4H = 0; private var l8W = 0; private var l8H = 0
    private var l16W = 0; private var l16H = 0
    private var wantW = 0; private var wantH = 0
    private var nextId = 0
    private val clock = FrameClock()
    private var lastFrameId = -1

    private var choreographer: Choreographer? = null
    private var callbackPosted = false
    @Volatile private var nominalVsyncNs = (1_000_000_000.0 / initialRefreshHz.coerceIn(24f, 240f)).toLong()
    /** حالت دو برابر: ۲۴→۴۸، ۳۰→۶۰ */
    @Volatile var doubleRate = false

    /** نرخ نمایشگر عوض شد (مثلاً با انتخاب حالت ۹۶/۱۲۰ هرتز) */
    fun setRefreshHz(hz: Float) {
        val ns = (1_000_000_000.0 / hz.coerceIn(24f, 240f)).toLong()
        nominalVsyncNs = ns
        if (!released) gl.post { vsyncNs = ns }
    }
    private var vsyncNs = nominalVsyncNs
    /**
     * تأخیر نمایش (0.0.7): تصویر به اندازهٔ یک دورهٔ فریم منبع عقب‌تر
     * نمایش داده می‌شود تا فریم بعدی همیشه در دست باشد؛ صدا هم در پلیر
     * به همین اندازه عقب می‌رود تا همگام بماند
     */
    @Volatile var presentationDelayNs: Long = 0L
    private var lastVsync = 0L
    private var lastDrawn: PaceDecision? = null
    private var forceDraw = true
    @Volatile private var failed = false
    @Volatile private var released = false

    // آمار برای لاگ
    private var statFrames = 0; private var statInterp = 0; private var statDraws = 0
    private var statSince = 0L
    private var firstFrameLogged = false

    /** شروع نخ GL و ساخت سطح ورودی؛ همگام (حداکثر ۳ ثانیه) */
    fun start(): Surface {
        thread.start()
        gl = Handler(thread.looper)
        val latch = CountDownLatch(1)
        var error: Throwable? = null
        gl.post {
            try { initGl() } catch (t: Throwable) { error = t }
            latch.countDown()
        }
        if (!latch.await(3, TimeUnit.SECONDS)) throw IllegalStateException("راه‌اندازی GL فریم‌ساز طول کشید")
        error?.let { throw it }
        return inputSurface ?: throw IllegalStateException("سطح ورودی فریم‌ساز ساخته نشد")
    }

    fun setVideoSize(width: Int, height: Int) {
        if (released) return
        gl.post { wantW = width; wantH = height; if (!failed) ensureStorage() }
    }

    /** پاک‌کردن صف فریم‌ها (پلیر تازه/seek) */
    fun reset() {
        if (released) return
        gl.post { clearFrames(); clock.reset() }
    }

    /** اتصال/قطع خروجی؛ قطع همگام است تا سطح برای ExoPlayer آزاد شود */
    fun setOutput(target: SurfaceTexture?) {
        if (released) return
        val latch = CountDownLatch(1)
        gl.post {
            try {
                outputGeneration++
                destroyWindow()
                outputTarget = target
                if (target != null && !failed) tryCreateWindow(outputGeneration, 0)
            } catch (t: Throwable) { fail("اتصال خروجی", t) }
            latch.countDown()
        }
        latch.await(1500, TimeUnit.MILLISECONDS)
    }

    fun release() {
        if (released) return
        released = true
        val latch = CountDownLatch(1)
        gl.post {
            try { releaseGl() } catch (_: Throwable) { }
            latch.countDown()
        }
        latch.await(1500, TimeUnit.MILLISECONDS)
        thread.quitSafely()
    }

    // ---------------- نخ GL ----------------

    private fun initGl() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val ver = IntArray(2)
        if (!EGL14.eglInitialize(display, ver, 0, ver, 1)) throw IllegalStateException("eglInitialize")
        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE)
        val configs = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, n, 0) || n[0] == 0)
            throw IllegalStateException("پیکربندی OpenGL ES 3 پیدا نشد")
        config = configs[0]
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        if (context == EGL14.EGL_NO_CONTEXT) throw IllegalStateException("ساخت کانتکست GLES3 ناموفق بود")
        pbuffer = EGL14.eglCreatePbufferSurface(display, config,
            intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        makeCurrent(pbuffer)

        progCopy = program(VS_100_ST, FS_COPY_OES)
        progLuma4 = program(VS_300, FS_LUMA4)
        progDown2 = program(VS_300, FS_DOWN2)
        progCoarse = program(VS_300, FS_COARSE)
        progRefine = program(VS_300, FS_REFINE)
        progSmooth = program(VS_300, FS_SMOOTH)
        progOcc = program(VS_300, FS_OCC)
        progCensus = program(VS_300, FS_CENSUS)
        progInterp = program(VS_300, FS_INTERP)
        val ids = IntArray(1)
        GLES20.glGenFramebuffers(1, ids, 0); fbo = ids[0]

        GLES20.glGenTextures(1, ids, 0); oesTex = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTex)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val st = SurfaceTexture(oesTex)
        st.setOnFrameAvailableListener({ onFrameAvailable() }, gl)
        inputTexture = st
        inputSurface = Surface(st)
        choreographer = Choreographer.getInstance()
        ensureStorage()
        statSince = System.nanoTime()
    }

    private fun makeCurrent(s: EGLSurface) {
        if (!EGL14.eglMakeCurrent(display, s, s, context)) throw IllegalStateException("eglMakeCurrent")
    }

    private fun tryCreateWindow(generation: Int, attempt: Int) {
        if (released || failed || generation != outputGeneration) return
        val target = outputTarget ?: return
        applyOutputBufferSize()
        val s = try {
            EGL14.eglCreateWindowSurface(display, config, target, intArrayOf(EGL14.EGL_NONE), 0)
        } catch (t: Throwable) { EGL14.EGL_NO_SURFACE }
        if (s == null || s == EGL14.EGL_NO_SURFACE) {
            // ExoPlayer ممکن است هنوز به این سطح وصل باشد؛ کمی بعد دوباره
            if (attempt < 30) gl.postDelayed({ tryCreateWindow(generation, attempt + 1) }, 50)
            else fail("ساخت سطح خروجی", IllegalStateException("eglCreateWindowSurface: 0x" +
                Integer.toHexString(EGL14.eglGetError())))
            return
        }
        window = s
        makeCurrent(window)
        AppLog.i("Interp", "سطح خروجی فریم‌ساز وصل شد (تلاش ${attempt + 1})")
        forceDraw = true
        schedule()
    }

    /**
     * بافر خروجی هم‌اندازهٔ ویدیو (0.0.8): قبلاً با اندازهٔ صفحه (مثلاً
     * 2262×1080) رسم می‌شد و GPU ضعیف (Adreno 610) با ۶۰ بار در ثانیه
     * فریم‌سازی در این اندازه از نفس می‌افتاد و فریم‌های ورودی هم دور
     * ریخته می‌شد. TextureView خودش تصویر را تا اندازهٔ قاب بزرگ می‌کند.
     */
    private fun applyOutputBufferSize() {
        val target = outputTarget ?: return
        if (storeW > 0 && storeH > 0) target.setDefaultBufferSize(storeW, storeH)
    }

    /** TextureView در تغییر اندازه بافر را به اندازهٔ قاب برمی‌گرداند؛ دوباره هم‌اندازهٔ ویدیو شود */
    fun refreshOutputSize() {
        if (released) return
        gl.post { if (!failed) { applyOutputBufferSize(); forceDraw = true; schedule() } }
    }

    private fun destroyWindow() {
        if (window != EGL14.EGL_NO_SURFACE) {
            makeCurrent(pbuffer)
            EGL14.eglDestroySurface(display, window)
            window = EGL14.EGL_NO_SURFACE
        }
    }

    private fun ensureStorage() {
        val (w, h) = FrameInterpolation.storageSize(wantW, wantH)
        if (w == storeW && h == storeH && slots[0].tex != 0) return
        deleteStorage()
        storeW = w; storeH = h
        // اندازهٔ بافر سطح ورودی؛ پیش‌فرض SurfaceTexture یک‌در‌یک است و
        // خط لولهٔ افکت Media3 با همین اندازه رندر می‌کند
        inputTexture?.setDefaultBufferSize(w, h)
        applyOutputBufferSize()
        l4W = (w + 3) / 4; l4H = (h + 3) / 4
        l8W = (l4W + 1) / 2; l8H = (l4H + 1) / 2
        l16W = (l8W + 1) / 2; l16H = (l8H + 1) / 2
        for (s in slots) {
            s.tex = tex(storeW, storeH, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_LINEAR)
            s.l4 = tex(l4W, l4H, GLES30.GL_R8, GLES30.GL_RED, GLES20.GL_LINEAR)
            s.l8 = tex(l8W, l8H, GLES30.GL_R8, GLES30.GL_RED, GLES20.GL_LINEAR)
            s.l16 = tex(l16W, l16H, GLES30.GL_R8, GLES30.GL_RED, GLES20.GL_LINEAR)
            s.flow = tex(l4W, l4H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_NEAREST)
            s.occ = tex(l8W, l8H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_LINEAR)
            s.c4 = tex(l4W, l4H, GLES30.GL_R8, GLES30.GL_RED, GLES20.GL_NEAREST)
            s.c8 = tex(l8W, l8H, GLES30.GL_R8, GLES30.GL_RED, GLES20.GL_NEAREST)
            s.c16 = tex(l16W, l16H, GLES30.GL_R8, GLES30.GL_RED, GLES20.GL_NEAREST)
        }
        coarseTex = tex(l16W, l16H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_NEAREST)
        midTex = tex(l8W, l8H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_NEAREST)
        fwdC = tex(l16W, l16H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_NEAREST)
        fwdM = tex(l8W, l8H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_NEAREST)
        bwdC = tex(l16W, l16H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_NEAREST)
        bwdM = tex(l8W, l8H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_NEAREST)
        refineTex = tex(l4W, l4H, GLES30.GL_RGBA8, GLES20.GL_RGBA, GLES20.GL_NEAREST)
        clearFrames()
        AppLog.i("Interp", "حافظهٔ فریم‌ساز: ${storeW}×$storeH (ویدیو ${wantW}×$wantH) " +
            "میدان حرکت ${l4W}×$l4H")
    }

    private fun deleteStorage() {
        val list = mutableListOf<Int>()
        for (s in slots) { list += listOf(s.tex, s.l4, s.l8, s.l16, s.flow, s.occ, s.c4, s.c8, s.c16); s.tex = 0; s.l4 = 0; s.l8 = 0; s.l16 = 0; s.flow = 0; s.occ = 0; s.c4 = 0; s.c8 = 0; s.c16 = 0 }
        list += listOf(coarseTex, midTex, refineTex, fwdC, fwdM, bwdC, bwdM); coarseTex = 0; midTex = 0; refineTex = 0; fwdC = 0; fwdM = 0; bwdC = 0; bwdM = 0
        val ids = list.filter { it != 0 }.toIntArray()
        if (ids.isNotEmpty()) GLES20.glDeleteTextures(ids.size, ids, 0)
    }

    private fun clearFrames() {
        for (s in slots) { s.used = false; s.id = -1; s.hasFlow = false; s.hasOcc = false; s.prevId = -1 }
        lastFrameId = -1
        lastDrawn = null
        forceDraw = true
    }

    private fun tex(w: Int, h: Int, internal: Int, format: Int, filter: Int): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, internal, w, h, 0, format, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, filter)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, filter)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    private fun onFrameAvailable() {
        if (released || failed) return
        try {
            val st = inputTexture ?: return
            st.updateTexImage()
            st.getTransformMatrix(stMatrix)
            val arrival = System.nanoTime()
            val ts = clock.effective(st.timestamp, arrival)
            val prev = slots.filter { it.used && it.id == lastFrameId }.firstOrNull()
            // seek یا وقفه: پرش زمانی بزرگ یا عقب‌گرد = صف تازه
            if (prev != null && (ts < prev.ts - 1_000_000L || ts - prev.ts > 300_000_000L)) {
                clearFrames()
            }
            val prevAfter = if (lastFrameId >= 0) slots.firstOrNull { it.used && it.id == lastFrameId } else null
            val slot = slots.firstOrNull { !it.used } ?: slots.filter { it.used }.minByOrNull { it.ts }!!
            slot.used = true; slot.id = nextId++; slot.ts = ts; slot.hasFlow = false; slot.hasOcc = false; slot.hasCensus = false
            slot.prevId = prevAfter?.id ?: -1
            copyInput(slot)
            buildPyramid(slot)
            if (prevAfter != null && prevAfter !== slot) {
                computeFlow(prevAfter, slot)
                slot.hasFlow = true
            }
            lastFrameId = slot.id
            if (!firstFrameLogged) {
                firstFrameLogged = true
                AppLog.i("Interp", "اولین فریم به فریم‌ساز رسید: مُهر=${if (clock.usingArrival) "زمان‌رسیدن" else "دیکدر"} " +
                    "خروجی=${if (window == EGL14.EGL_NO_SURFACE) "هنوز وصل نیست" else "وصل"}")
            }
            statFrames++
            schedule()
        } catch (t: Throwable) { fail("دریافت فریم", t) }
    }

    private fun bindTarget(texId: Int, w: Int, h: Int) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D, texId, 0)
        GLES20.glViewport(0, 0, w, h)
    }

    private fun drawQuad(prog: Int) {
        val loc = GLES20.glGetAttribLocation(prog, "aPos")
        GLES20.glEnableVertexAttribArray(loc)
        GLES20.glVertexAttribPointer(loc, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(loc)
    }

    private fun sampler(prog: Int, name: String, unit: Int, texId: Int, target: Int = GLES20.GL_TEXTURE_2D) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(target, texId)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, name), unit)
    }

    private fun copyInput(slot: Slot) {
        bindTarget(slot.tex, storeW, storeH)
        GLES20.glUseProgram(progCopy)
        sampler(progCopy, "uTex", 0, oesTex, GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(progCopy, "uSt"), 1, false, stMatrix, 0)
        drawQuad(progCopy)
    }

    private fun buildPyramid(slot: Slot) {
        bindTarget(slot.l4, l4W, l4H)
        GLES20.glUseProgram(progLuma4)
        sampler(progLuma4, "uTex", 0, slot.tex)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(progLuma4, "uSrcTexel"), 1f / storeW, 1f / storeH)
        drawQuad(progLuma4)
        bindTarget(slot.l8, l8W, l8H)
        GLES20.glUseProgram(progDown2)
        sampler(progDown2, "uTex", 0, slot.l4)
        drawQuad(progDown2)
        bindTarget(slot.l16, l16W, l16H)
        sampler(progDown2, "uTex", 0, slot.l8)
        drawQuad(progDown2)
        if (doubleRate) {
            // 0.0.14: کد Census هر سطح (۸ بیت: همسایه روشن‌تر از مرکز؟)
            GLES20.glUseProgram(progCensus)
            bindTarget(slot.c4, l4W, l4H); sampler(progCensus, "uTex", 0, slot.l4); drawQuad(progCensus)
            bindTarget(slot.c8, l8W, l8H); sampler(progCensus, "uTex", 0, slot.l8); drawQuad(progCensus)
            bindTarget(slot.c16, l16W, l16H); sampler(progCensus, "uTex", 0, slot.l16); drawQuad(progCensus)
            slot.hasCensus = true
        }
    }

    /**
     * میدان حرکت سه‌سطحی (0.0.9، برای GPU ضعیف حدود ۴ برابر سبک‌تر):
     * جست‌وجوی درشت ±۴ در یک‌شانزدهم رزولوشن (~±۶۴ پیکسل اصلی)، پالایش
     * ±۱ و نیم‌پیکسل در یک‌هشتم و یک‌چهارم، سپس میانهٔ ۳×۳
     */
    private fun computeFlow(a: Slot, b: Slot) {
        val timed = gpuTimingDue()
        val t0 = if (timed) { GLES20.glFinish(); System.nanoTime() } else 0L
        coarsePass(a, b, coarseTex, -0.5f, 0.5f)
        // 0.0.12: میدان جفت قبلی (در a.flow) نامزد زمانی هر دو پالایش است
        val prevFlow = if (a.hasFlow) a.flow else 0
        val cen = a.hasCensus && b.hasCensus
        val midCen = cen && censusTier < 3
        refinePass(a.l8, b.l8, coarseTex, midTex, l8W, l8H, 0.5f, prevFlow, -0.5f, 0.5f,
            if (midCen) a.c8 else 0, if (midCen) b.c8 else 0)
        // 0.0.15: سطح Census در یک‌چهارم رزولوشن به بودجهٔ GPU بستگی دارد
        val fineCen = cen && censusTier < 2
        refinePass(a.l4, b.l4, midTex, refineTex, l4W, l4H, 1f, prevFlow, -0.5f, 0.5f,
            if (fineCen) a.c4 else 0, if (fineCen) b.c4 else 0, if (censusTier == 0) 5 else 1)
        bindTarget(b.flow, l4W, l4H)
        GLES20.glUseProgram(progSmooth)
        sampler(progSmooth, "uFlow", 0, refineTex)
        drawQuad(progSmooth)
        // 0.0.13: تشخیص پنهان‌شدگی (فقط حالت دو برابر که بودجهٔ GPU دارد):
        // میدان رفت A→B و برگشت B→A در یک‌هشتم رزولوشن و چک هماهنگی‌شان
        if (doubleRate && OCCLUSION_ENABLED) {
            coarsePass(a, b, fwdC, 0f, 1f)
            refinePass(a.l8, b.l8, fwdC, fwdM, l8W, l8H, 0.5f, 0, 0f, 1f)
            coarsePass(a, b, bwdC, 1f, 0f)
            refinePass(a.l8, b.l8, bwdC, bwdM, l8W, l8H, 0.5f, 0, 1f, 0f)
            bindTarget(b.occ, l8W, l8H)
            GLES20.glUseProgram(progOcc)
            sampler(progOcc, "uF", 0, fwdM); sampler(progOcc, "uG", 1, bwdM)
            GLES20.glUniform2f(GLES20.glGetUniformLocation(progOcc, "uTexel"), 1f / l8W, 1f / l8H)
            drawQuad(progOcc)
            b.hasOcc = true
        }
        if (timed) {
            GLES20.glFinish()
            flowMs = (System.nanoTime() - t0) / 1e6
            adaptTier()
        }
    }

    private fun coarsePass(a: Slot, b: Slot, out: Int, wa: Float, wb: Float) {
        bindTarget(out, l16W, l16H)
        GLES20.glUseProgram(progCoarse)
        sampler(progCoarse, "uA", 0, a.l16); sampler(progCoarse, "uB", 1, b.l16)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(progCoarse, "uTexel"), 1f / l16W, 1f / l16H)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(progCoarse, "uWa"), wa)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(progCoarse, "uWb"), wb)
        val cen = a.hasCensus && b.hasCensus
        sampler(progCoarse, "uCA", 2, if (cen) a.c16 else a.l16)
        sampler(progCoarse, "uCB", 3, if (cen) b.c16 else b.l16)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(progCoarse, "uCensus"), if (cen) CENSUS_WEIGHT else 0f)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(progCoarse, "uCensusFull"), 1f)
        drawQuad(progCoarse)
    }

    private fun refinePass(la: Int, lb: Int, prevFlow: Int, out: Int, w: Int, h: Int, scale: Float, temporal: Int,
                           wa: Float, wb: Float, ca: Int = 0, cb: Int = 0, taps: Int = 5) {
        bindTarget(out, w, h)
        GLES20.glUseProgram(progRefine)
        sampler(progRefine, "uA", 0, la); sampler(progRefine, "uB", 1, lb)
        sampler(progRefine, "uCoarse", 2, prevFlow)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(progRefine, "uTexel"), 1f / w, 1f / h)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(progRefine, "uScale"), scale)
        sampler(progRefine, "uPrevT", 3, if (temporal != 0) temporal else prevFlow)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(progRefine, "uHasPrevT"), if (temporal != 0) 1f else 0f)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(progRefine, "uWa"), wa)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(progRefine, "uWb"), wb)
        val cen = ca != 0 && cb != 0
        sampler(progRefine, "uCA", 4, if (cen) ca else la)
        sampler(progRefine, "uCB", 5, if (cen) cb else lb)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(progRefine, "uCensus"), if (cen) CENSUS_WEIGHT else 0f)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(progRefine, "uCensusFull"), if (taps >= 5) 1f else 0f)
        drawQuad(progRefine)
    }

    private var flowTimingCounter = 0
    private var flowMs = -1.0
    private var drawMs = -1.0

    /**
     * سطح کیفیت تطبیقی Census (0.0.15): ۰ = کامل در همهٔ سطوح، ۱ = در
     * یک‌چهارم رزولوشن فقط نقطهٔ مرکز، ۲ = بدون Census در یک‌چهارم.
     * سطوح درشت که خطاهای اصلی را تعیین می‌کنند همیشه Census کامل دارند.
     * با زمان اندازه‌گیری‌شدهٔ GPU جابه‌جا می‌شود تا همهٔ فریم‌های میانی
     * ساخته شوند
     */
    @Volatile var censusTier = 1
        private set

    private var adaptSamples = 0
    private fun adaptTier() {
        if (!doubleRate || flowMs < 0 || drawMs < 0) return
        // چند اندازه‌گیری اول (کامپایل شیدر، گرم‌شدن GPU) نادیده گرفته می‌شود
        if (++adaptSamples <= 3) return
        // بقیهٔ کار GPU (کپی ورودی، هرم، خط لولهٔ Media3، ترکیب صفحه) هم سهم دارد
        val budget = clock.periodNs / 1e6 * 0.7
        val total = flowMs + drawMs
        val old = censusTier
        if (total > budget && censusTier < 3) censusTier++
        else if (total < budget * 0.65 && censusTier > 0) censusTier--
        if (old != censusTier) AppLog.i("Interp", "سطح Census: $old → $censusTier " +
            "(GPU ${"%.1f".format(total)}ms از بودجهٔ ${"%.1f".format(budget)}ms)")
    }
    private fun gpuTimingDue(): Boolean = (flowTimingCounter++ % 48) == 0

    private fun schedule() {
        if (callbackPosted || released || failed) return
        val c = choreographer ?: return
        callbackPosted = true
        c.postFrameCallback(frameCallback)
    }

    private val frameCallback = Choreographer.FrameCallback { frameTimeNanos ->
        callbackPosted = false
        try { onVsync(frameTimeNanos) } catch (t: Throwable) { fail("رسم فریم", t) }
    }

    private fun onVsync(frameTimeNanos: Long) {
        if (released || failed) return
        if (lastVsync > 0) {
            val d = frameTimeNanos - lastVsync
            // فقط فاصله‌های نزدیک دورهٔ اسمی (vsyncهای جاافتاده تخمین را خراب
            // می‌کردند و در 0.0.6 به ۲۴ هرتز می‌رسید)
            if (d in (nominalVsyncNs * 85 / 100)..(nominalVsyncNs * 115 / 100))
                vsyncNs = (vsyncNs * 15 + d) / 16
        }
        lastVsync = frameTimeNanos
        if (window == EGL14.EGL_NO_SURFACE) return
        val frames = slots.filter { it.used }.sortedBy { it.ts }.map { PacedFrame(it.id, it.ts) }
        val target = frameTimeNanos + vsyncNs - presentationDelayNs
        val picked = FramePacer.pick(frames, target, vsyncNs)
        val decision = (if (doubleRate) FramePacer.quantizeDouble(picked) else picked) ?: return
        val a = slots.first { it.used && it.id == decision.a }
        var b = if (decision.b >= 0) slots.first { it.used && it.id == decision.b } else null
        if (b != null && !(b.hasFlow && b.prevId == a.id)) b = null
        val effective = if (b == null) PaceDecision(a.id, -1, 0f) else decision
        if (forceDraw || effective != lastDrawn) {
            drawOutput(a, b, effective.alpha)
            lastDrawn = effective
            forceDraw = false
            statDraws++
            if (b != null) statInterp++
        }
        // فریم‌های قدیمی‌تر از a دیگر لازم نیستند
        for (s in slots) if (s.used && s.ts < a.ts) s.used = false
        val newest = frames.last().id
        val settled = effective.b == -1 && effective.a == newest
        if (!settled) schedule()
        logStats(frameTimeNanos)
    }

    private var drawTimingCounter = 0
    private fun drawOutput(a: Slot, b: Slot?, alpha: Float) {
        makeCurrent(window)
        val timed = b != null && (drawTimingCounter++ % 120) == 0
        val t0 = if (timed) { GLES20.glFinish(); System.nanoTime() } else 0L
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        val w = IntArray(1); val h = IntArray(1)
        EGL14.eglQuerySurface(display, window, EGL14.EGL_WIDTH, w, 0)
        EGL14.eglQuerySurface(display, window, EGL14.EGL_HEIGHT, h, 0)
        GLES20.glViewport(0, 0, w[0], h[0])
        GLES20.glUseProgram(progInterp)
        sampler(progInterp, "uA", 0, a.tex)
        sampler(progInterp, "uB", 1, (b ?: a).tex)
        sampler(progInterp, "uFlow", 2, (b ?: a).flow)
        sampler(progInterp, "uLA", 3, a.l4)
        sampler(progInterp, "uLB", 4, (b ?: a).l4)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(progInterp, "uAlpha"), if (b == null) 0f else alpha)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(progInterp, "uFlowSize"), l4W.toFloat(), l4H.toFloat())
        drawQuad(progInterp)
        if (timed) { GLES20.glFinish(); drawMs = (System.nanoTime() - t0) / 1e6 }
        EGL14.eglSwapBuffers(display, window)
    }

    private fun logStats(now: Long) {
        if (now - statSince < 10_000_000_000L) return
        val secs = (now - statSince) / 1e9
        AppLog.i("Interp", "فریم‌ساز: ورودی=${"%.1f".format(statFrames / secs)}fps " +
            "خروجی=${"%.1f".format(statDraws / secs)}fps میانی=${"%.1f".format(statInterp / secs)}fps " +
            "GPU‌حرکت=${"%.1f".format(flowMs)}ms GPU‌رسم=${"%.1f".format(drawMs)}ms " +
            "Census=${if (doubleRate) censusTier.toString() else "خاموش"} " +
            "vsync=${"%.1f".format(1e9 / vsyncNs)}Hz مُهرزمان=${if (clock.usingArrival) "زمان‌رسیدن" else "دیکدر"}")
        statFrames = 0; statInterp = 0; statDraws = 0; statSince = now
    }

    private fun fail(where: String, t: Throwable) {
        if (failed) return
        failed = true
        AppLog.e("Interp", "خطای فریم‌ساز ($where)", t)
        mainHandler.post { onError(where, t) }
    }

    private fun releaseGl() {
        choreographer?.removeFrameCallback(frameCallback)
        callbackPosted = false
        try {
            if (display != EGL14.EGL_NO_DISPLAY) {
                destroyWindow()
                makeCurrent(pbuffer)
                deleteStorage()
                for (p in listOf(progCopy, progLuma4, progDown2, progCoarse, progRefine, progSmooth, progOcc, progCensus, progInterp))
                    if (p != 0) GLES20.glDeleteProgram(p)
                if (fbo != 0) GLES20.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
                if (oesTex != 0) GLES20.glDeleteTextures(1, intArrayOf(oesTex), 0)
            }
        } finally {
            inputSurface?.release(); inputSurface = null
            inputTexture?.release(); inputTexture = null
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (pbuffer != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, pbuffer)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglReleaseThread()
                // eglTerminate صدا زده نمی‌شود: نمایشگر پیش‌فرض EGL بین Media3 و ما مشترک است
            }
            display = EGL14.EGL_NO_DISPLAY
        }
    }

    private fun program(vs: String, fs: String): Int {
        fun shader(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src.trimIndent())
            GLES20.glCompileShader(s)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) {
                val log = GLES20.glGetShaderInfoLog(s)
                GLES20.glDeleteShader(s)
                throw IllegalStateException("کامپایل شیدر فریم‌ساز ناموفق: $log")
            }
            return s
        }
        val v = shader(GLES20.GL_VERTEX_SHADER, vs)
        val f = shader(GLES20.GL_FRAGMENT_SHADER, fs)
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, v); GLES20.glAttachShader(p, f)
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        GLES20.glDeleteShader(v); GLES20.glDeleteShader(f)
        if (ok[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(p)
            GLES20.glDeleteProgram(p)
            throw IllegalStateException("لینک شیدر فریم‌ساز ناموفق: $log")
        }
        return p
    }

    companion object {
        private const val VS_100_ST = """
            #version 100
            attribute vec2 aPos;
            uniform mat4 uSt;
            varying vec2 vUv;
            void main() {
              vUv = (uSt * vec4(aPos * 0.5 + 0.5, 0.0, 1.0)).xy;
              gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """

        private const val FS_COPY_OES = """
            #version 100
            #extension GL_OES_EGL_image_external : require
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform samplerExternalOES uTex;
            varying vec2 vUv;
            void main() { gl_FragColor = texture2D(uTex, vUv); }
        """

        private const val VS_300 = """
            #version 300 es
            in vec2 aPos;
            out vec2 vUv;
            void main() {
              vUv = aPos * 0.5 + 0.5;
              gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """

        // کدگذاری میدان حرکت در RGBA8 (دو بایت برای هر مؤلفه، بازهٔ ±۶۴
        // پیکسل یک‌چهارم رزولوشن) تا به افزونهٔ رندر float نیاز نباشد
        /**
         * تشخیص پنهان‌شدگی (0.0.13) روی Adreno 610 از بودجه بیرون زد (رسم
         * ۲۰ تا ۲۴ms، نصف فریم‌های میانی جا افتاد)؛ در 0.0.14 خاموش است
         */
        const val OCCLUSION_ENABLED = false
        /** وزن هزینهٔ Census کنار اختلاف روشنایی (0.0.14، فقط حالت دو برابر) */
        const val CENSUS_WEIGHT = 0.25f

        private const val FLOW_CODEC = """
            const float FR = 64.0;
            vec2 encC(float v) {
              float u = clamp((v + FR) / (2.0 * FR), 0.0, 0.99998);
              float x = u * 255.0;
              return vec2(floor(x) / 255.0, fract(x));
            }
            vec4 encFlow(vec2 f) { return vec4(encC(f.x), encC(f.y)); }
            float decC(vec2 e) { return ((floor(e.x * 255.0 + 0.5) + e.y) / 255.0) * 2.0 * FR - FR; }
            vec2 decFlow(vec4 e) { return vec2(decC(e.rg), decC(e.ba)); }
        """

        private const val FS_LUMA4 = """
            #version 300 es
            precision highp float;
            uniform sampler2D uTex;
            uniform vec2 uSrcTexel;
            in vec2 vUv;
            out vec4 o;
            float l(vec2 p) { return dot(texture(uTex, p).rgb, vec3(0.2126, 0.7152, 0.0722)); }
            void main() {
              vec2 d = uSrcTexel;
              float v = 0.25 * (l(vUv + vec2(-d.x, -d.y)) + l(vUv + vec2(d.x, -d.y)) +
                                l(vUv + vec2(-d.x, d.y)) + l(vUv + vec2(d.x, d.y)));
              o = vec4(v, 0.0, 0.0, 1.0);
            }
        """

        private const val FS_DOWN2 = """
            #version 300 es
            precision highp float;
            uniform sampler2D uTex;
            in vec2 vUv;
            out vec4 o;
            void main() { o = vec4(texture(uTex, vUv).r, 0.0, 0.0, 1.0); }
        """

        // جست‌وجوی متقارن (A در p-v/2 با B در p+v/2) در بازهٔ ±۴ پیکسل
        // یک‌شانزدهم رزولوشن (~±۶۴ پیکسل اصلی) با وصلهٔ ۵ نقطه‌ای
        private const val FS_COARSE = """
            #version 300 es
            precision highp float;
            uniform sampler2D uA;
            uniform sampler2D uB;
            uniform vec2 uTexel;
            uniform float uWa;
            uniform float uWb;
            uniform sampler2D uCA;
            uniform sampler2D uCB;
            uniform float uCensus;
            uniform float uCensusFull;
            in vec2 vUv;
            out vec4 o;
            $FLOW_CODEC
            int code(sampler2D s, vec2 uv) { return int(texture(s, uv).r * 255.0 + 0.5); }
            float ham(vec2 pa, vec2 pb) {
              int x = code(uCA, pa) ^ code(uCB, pb);
              x = x - ((x >> 1) & 0x55);
              x = (x & 0x33) + ((x >> 2) & 0x33);
              x = (x + (x >> 4)) & 0x0F;
              return float(x) / 8.0;
            }
            float cost(vec2 uv, vec2 v) {
              vec2 pa = uv + uWa * v * uTexel; vec2 pb = uv + uWb * v * uTexel;
              vec2 dx = vec2(uTexel.x, uTexel.y);
              vec2 dy = vec2(-uTexel.x, uTexel.y);
              float c = abs(texture(uA, pa).r - texture(uB, pb).r) * 2.0;
              c += abs(texture(uA, pa + dx).r - texture(uB, pb + dx).r);
              c += abs(texture(uA, pa - dx).r - texture(uB, pb - dx).r);
              c += abs(texture(uA, pa + dy).r - texture(uB, pb + dy).r);
              c += abs(texture(uA, pa - dy).r - texture(uB, pb - dy).r);
              if (uCensus > 0.0) {
                float h;
                if (uCensusFull > 0.5) {
                  h = ham(pa, pb) * 2.0;
                  h += ham(pa + dx, pb + dx) + ham(pa - dx, pb - dx);
                  h += ham(pa + dy, pb + dy) + ham(pa - dy, pb - dy);
                } else {
                  h = ham(pa, pb) * 6.0;
                }
                c += uCensus * h;
              }
              return c;
            }
            void main() {
              vec2 best = vec2(0.0);
              float bc = cost(vUv, best) - 0.01;
              for (int y = -4; y <= 4; y++) {
                for (int x = -4; x <= 4; x++) {
                  vec2 v = vec2(float(x), float(y));
                  float c = cost(vUv, v) + 0.006 * length(v);
                  if (c < bc) { bc = c; best = v; }
                }
              }
              o = encFlow(best * 4.0);
            }
        """

        // pass refine generic: uCoarse holds flow in L4 units; uScale = level px per L4 unit
        private const val FS_REFINE = """
            #version 300 es
            precision highp float;
            uniform sampler2D uA;
            uniform sampler2D uB;
            uniform sampler2D uCoarse;
            uniform vec2 uTexel;
            uniform float uScale;
            uniform sampler2D uPrevT;
            uniform float uHasPrevT;
            uniform float uWa;
            uniform float uWb;
            uniform sampler2D uCA;
            uniform sampler2D uCB;
            uniform float uCensus;
            uniform float uCensusFull;
            in vec2 vUv;
            out vec4 o;
            $FLOW_CODEC
            int code(sampler2D s, vec2 uv) { return int(texture(s, uv).r * 255.0 + 0.5); }
            float ham(vec2 pa, vec2 pb) {
              int x = code(uCA, pa) ^ code(uCB, pb);
              x = x - ((x >> 1) & 0x55);
              x = (x & 0x33) + ((x >> 2) & 0x33);
              x = (x + (x >> 4)) & 0x0F;
              return float(x) / 8.0;
            }
            float cost(vec2 uv, vec2 v) {
              vec2 pa = uv + uWa * v * uTexel; vec2 pb = uv + uWb * v * uTexel;
              vec2 dx = vec2(uTexel.x, uTexel.y);
              vec2 dy = vec2(-uTexel.x, uTexel.y);
              float c = abs(texture(uA, pa).r - texture(uB, pb).r) * 2.0;
              c += abs(texture(uA, pa + dx).r - texture(uB, pb + dx).r);
              c += abs(texture(uA, pa - dx).r - texture(uB, pb - dx).r);
              c += abs(texture(uA, pa + dy).r - texture(uB, pb + dy).r);
              c += abs(texture(uA, pa - dy).r - texture(uB, pb - dy).r);
              if (uCensus > 0.0) {
                float h;
                if (uCensusFull > 0.5) {
                  h = ham(pa, pb) * 2.0;
                  h += ham(pa + dx, pb + dx) + ham(pa - dx, pb - dx);
                  h += ham(pa + dy, pb + dy) + ham(pa - dy, pb - dy);
                } else {
                  h = ham(pa, pb) * 6.0;
                }
                c += uCensus * h;
              }
              return c;
            }
            void main() {
              vec2 cands[5];
              cands[0] = decFlow(texture(uCoarse, vUv)) * uScale;
              cands[1] = decFlow(texture(uCoarse, vUv + vec2(2.0 * uTexel.x, 0.0))) * uScale;
              cands[2] = decFlow(texture(uCoarse, vUv - vec2(2.0 * uTexel.x, 0.0))) * uScale;
              cands[3] = decFlow(texture(uCoarse, vUv + vec2(0.0, 2.0 * uTexel.y))) * uScale;
              cands[4] = decFlow(texture(uCoarse, vUv - vec2(0.0, 2.0 * uTexel.y))) * uScale;
              vec2 best = vec2(0.0);
              float bc = cost(vUv, best) - 0.01;
              for (int k = 0; k < 5; k++) {
                float c = cost(vUv, cands[k]) + 0.004 * length(cands[k]);
                if (c < bc) { bc = c; best = cands[k]; }
              }
              if (uHasPrevT > 0.5) {
                vec2 t = decFlow(texture(uPrevT, vUv)) * uScale;
                float c = cost(vUv, t) + 0.004 * length(t) - 0.02;
                if (c < bc) { bc = c; best = t; }
              }
              vec2 center = best;
              for (int y = -1; y <= 1; y++) {
                for (int x = -1; x <= 1; x++) {
                  if (x == 0 && y == 0) continue;
                  vec2 v = center + vec2(float(x), float(y));
                  float c = cost(vUv, v) + 0.004 * length(v) + 0.01 * length(v - cands[0]);
                  if (c < bc) { bc = c; best = v; }
                }
              }
              center = best;
              vec2 hs[4];
              hs[0] = vec2(0.5, 0.0); hs[1] = vec2(-0.5, 0.0); hs[2] = vec2(0.0, 0.5); hs[3] = vec2(0.0, -0.5);
              for (int k = 0; k < 4; k++) {
                vec2 v = center + hs[k];
                float c = cost(vUv, v) + 0.004 * length(v) + 0.01 * length(v - cands[0]);
                if (c < bc) { bc = c; best = v; }
              }
              o = encFlow(best / uScale);
            }
        """

        // census transform: 8 bits, neighbour brighter than centre (+eps)
        private const val FS_CENSUS = """
            #version 300 es
            precision highp float;
            uniform sampler2D uTex;
            out vec4 o;
            void main() {
              ivec2 p = ivec2(gl_FragCoord.xy);
              ivec2 mx = textureSize(uTex, 0) - 1;
              float c = texelFetch(uTex, p, 0).r;
              int code = 0;
              int bit = 1;
              for (int j = -1; j <= 1; j++) {
                for (int i = -1; i <= 1; i++) {
                  if (i == 0 && j == 0) continue;
                  float n = texelFetch(uTex, clamp(p + ivec2(i, j), ivec2(0), mx), 0).r;
                  if (n > c + 0.012) code |= bit;
                  bit <<= 1;
                }
              }
              o = vec4(float(code) / 255.0, 0.0, 0.0, 1.0);
            }
        """

        // occlusion: F = A->B at A pixel, G = B->A at B pixel (L4 units).
        // r = A pixel not visible in B, g = B pixel not visible in A
        private const val FS_OCC = """
            #version 300 es
            precision highp float;
            uniform sampler2D uF;
            uniform sampler2D uG;
            uniform vec2 uTexel;
            in vec2 vUv;
            out vec4 o;
            $FLOW_CODEC
            void main() {
              vec2 f = decFlow(texture(uF, vUv));
              vec2 g2 = decFlow(texture(uG, vUv + 0.5 * f * uTexel));
              float ea = length(f + g2);
              vec2 g = decFlow(texture(uG, vUv));
              vec2 f2 = decFlow(texture(uF, vUv + 0.5 * g * uTexel));
              float eb = length(g + f2);
              o = vec4(smoothstep(1.5, 4.0, ea), smoothstep(1.5, 4.0, eb), 0.0, 1.0);
            }
        """

        // میانهٔ مؤلفه‌ای ۳×۳ (0.0.7): بردارهای پرت لبه‌ها را بدون مات‌کردن
        // مرز حرکت حذف می‌کند
        private const val FS_SMOOTH = """
            #version 300 es
            precision highp float;
            uniform sampler2D uFlow;
            in vec2 vUv;
            out vec4 o;
            $FLOW_CODEC
            float med9(float a[9]) {
              for (int i = 0; i < 5; i++) {
                for (int j = i + 1; j < 9; j++) {
                  if (a[j] < a[i]) { float t = a[i]; a[i] = a[j]; a[j] = t; }
                }
              }
              return a[4];
            }
            void main() {
              ivec2 p = ivec2(gl_FragCoord.xy);
              ivec2 mx = textureSize(uFlow, 0) - 1;
              float xs[9]; float ys[9];
              int k = 0;
              for (int j = -1; j <= 1; j++) {
                for (int i = -1; i <= 1; i++) {
                  vec2 v = decFlow(texelFetch(uFlow, clamp(p + ivec2(i, j), ivec2(0), mx), 0));
                  xs[k] = v.x; ys[k] = v.y;
                  k++;
                }
              }
              o = encFlow(vec2(med9(xs), med9(ys)));
            }
        """

        // ساخت فریم میانی (0.0.7): برای هر پیکسل چند بردار نامزد (خود پیکسل،
        // چهار همسایه و صفر) امتحان می‌شود و برداری که دو نمونهٔ A و B با آن
        // بیشترین هم‌خوانی را دارند انتخاب می‌شود؛ این هالهٔ لبه‌ها (مو، شانه)
        // را که از بردار پیش‌زمینه روی پس‌زمینه می‌آمد کم می‌کند. جایی که
        // هیچ نامزدی نمی‌خواند، فریم نزدیک‌تر با همان بردار یک‌طرفه نمایش
        // داده می‌شود
        private const val FS_INTERP = """
            #version 300 es
            precision highp float;
            uniform sampler2D uA;
            uniform sampler2D uB;
            uniform sampler2D uFlow;
            uniform sampler2D uLA;
            uniform sampler2D uLB;
            uniform vec2 uFlowSize;
            uniform float uAlpha;
            in vec2 vUv;
            out vec4 o;
            $FLOW_CODEC
            // edge-aware (joint bilateral) upsampling: corners whose luma
            // differs from this pixel get little weight, so a background pixel
            // does not inherit the foreground vector across an edge
            vec2 flowAt(vec2 uv, float g) {
              vec2 p = uv * uFlowSize - 0.5;
              vec2 f = floor(p); vec2 t = p - f;
              ivec2 i0 = ivec2(f);
              ivec2 mx = ivec2(uFlowSize) - 1;
              vec2 acc = vec2(0.0); float ws = 0.0;
              for (int j = 0; j < 2; j++) {
                for (int i = 0; i < 2; i++) {
                  ivec2 q = clamp(i0 + ivec2(i, j), ivec2(0), mx);
                  float w = (i == 0 ? 1.0 - t.x : t.x) * (j == 0 ? 1.0 - t.y : t.y);
                  float gc = mix(texelFetch(uLA, q, 0).r, texelFetch(uLB, q, 0).r, uAlpha);
                  float d = (g - gc) * 12.0;
                  w *= exp(-d * d) + 0.001;
                  acc += decFlow(texelFetch(uFlow, q, 0)) * w;
                  ws += w;
                }
              }
              return acc / ws;
            }
            void main() {
              if (uAlpha <= 0.0) { o = vec4(texture(uA, vUv).rgb, 1.0); return; }
              vec2 cand[6];
              ivec2 q = ivec2(vUv * uFlowSize);
              ivec2 mx = ivec2(uFlowSize) - 1;
              vec3 ga = texture(uA, vUv).rgb; vec3 gb = texture(uB, vUv).rgb;
              float g = dot(mix(ga, gb, uAlpha), vec3(0.2126, 0.7152, 0.0722));
              cand[0] = flowAt(vUv, g);
              cand[1] = decFlow(texelFetch(uFlow, clamp(q + ivec2(2, 0), ivec2(0), mx), 0));
              cand[2] = decFlow(texelFetch(uFlow, clamp(q - ivec2(2, 0), ivec2(0), mx), 0));
              cand[3] = decFlow(texelFetch(uFlow, clamp(q + ivec2(0, 2), ivec2(0), mx), 0));
              cand[4] = decFlow(texelFetch(uFlow, clamp(q - ivec2(0, 2), ivec2(0), mx), 0));
              cand[5] = vec2(0.0);
              vec3 bestC = vec3(0.0);
              float bestErr = 1e9;
              for (int k = 0; k < 6; k++) {
                vec2 f = cand[k] / uFlowSize;
                vec3 ca = texture(uA, vUv - uAlpha * f).rgb;
                vec3 cb = texture(uB, vUv + (1.0 - uAlpha) * f).rgb;
                vec3 dd = abs(ca - cb);
                float err = dd.r + dd.g + dd.b + (k == 0 ? 0.0 : 0.01);
                if (err < bestErr) { bestErr = err; bestC = mix(ca, cb, uAlpha); }
              }
              vec3 warped = bestC;
              float conf = 1.0 - smoothstep(0.06, 0.20, bestErr);
              vec3 nearest = uAlpha < 0.5 ? ga : gb;
              o = vec4(mix(nearest, warped, conf), 1.0);
            }
        """
    }
}

/**
 * SurfaceHolder ساختگی برای سطح ورودی فریم‌ساز (0.0.6). ExoPlayer با
 * setVideoSurface اندازهٔ سطح را نمی‌داند و خط لولهٔ افکت Media3 خطای
 * 7001 «width -1 must be positive» می‌داد؛ با setVideoSurfaceHolder اندازه
 * از getSurfaceFrame خوانده و با surfaceChanged به‌روز می‌شود.
 */
class InterpSurfaceHolder(private val surface: Surface, width: Int, height: Int) : android.view.SurfaceHolder {
    private val callbacks = java.util.concurrent.CopyOnWriteArrayList<android.view.SurfaceHolder.Callback>()
    private val frame = android.graphics.Rect(0, 0, width, height)

    fun updateSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        if (frame.width() == width && frame.height() == height) return
        frame.set(0, 0, width, height)
        for (c in callbacks) c.surfaceChanged(this, android.graphics.PixelFormat.RGBA_8888, width, height)
    }

    override fun addCallback(callback: android.view.SurfaceHolder.Callback) { callbacks.addIfAbsent(callback) }
    override fun removeCallback(callback: android.view.SurfaceHolder.Callback) { callbacks.remove(callback) }
    override fun isCreating(): Boolean = false
    @Deprecated("Deprecated in Java")
    override fun setType(type: Int) {}
    override fun setFixedSize(width: Int, height: Int) {}
    override fun setSizeFromLayout() {}
    override fun setFormat(format: Int) {}
    override fun setKeepScreenOn(screenOn: Boolean) {}
    override fun lockCanvas(): android.graphics.Canvas? = null
    override fun lockCanvas(dirty: android.graphics.Rect?): android.graphics.Canvas? = null
    override fun unlockCanvasAndPost(canvas: android.graphics.Canvas) {}
    override fun getSurfaceFrame(): android.graphics.Rect = android.graphics.Rect(frame)
    override fun getSurface(): Surface = surface
}
