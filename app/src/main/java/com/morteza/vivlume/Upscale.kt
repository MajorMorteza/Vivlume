package com.morteza.vivlume

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import kotlin.math.roundToInt

/**
 * حالت تیزی/بزرگ‌نمایی (0.0.18، درخواست مرتضی): CAS (فقط شارپنینگ)،
 * FSR 1 (بزرگ‌نمایی لبه‌آگاه EASU + شارپنینگ RCAS، بدون هوش مصنوعی) و
 * بزرگ‌نمایی هوش مصنوعی (فعلاً در دسترس نیست؛ FSR 4 فقط روی کارت‌های
 * RDNA 4 دسکتاپ است و نسخهٔ اندرویدی ندارد).
 */
object SharpenMode {
    const val CAS = 0
    const val FSR1 = 1
    const val AI = 2

    /** حالت مؤثر: هوش مصنوعی تا وقتی پیاده نشده به CAS برمی‌گردد */
    fun effective(mode: Int): Int = if (mode == FSR1) FSR1 else CAS
}

/** اندازهٔ خروجی EASU (منطق خالص، قابل تست واحد) */
object UpscaleSize {
    /** بیشینهٔ ضریب بزرگ‌نمایی EASU (طراحی FSR 1 تا ۲ برابر) */
    const val MAX_SCALE = 2f
    /** کمتر از این ضریب بزرگ‌نمایی ارزش هزینه‌اش را ندارد */
    const val MIN_SCALE = 1.1f

    /**
     * ویدیو [inW]×[inH] داخل صفحهٔ [screenW]×[screenH] (هم‌جهت با ویدیو)
     * جا می‌گیرد؛ null یعنی بزرگ‌نمایی لازم نیست.
     */
    fun target(inW: Int, inH: Int, screenW: Int, screenH: Int): Pair<Int, Int>? {
        if (inW <= 0 || inH <= 0 || screenW <= 0 || screenH <= 0) return null
        val long = maxOf(screenW, screenH); val short = minOf(screenW, screenH)
        val (bw, bh) = if (inW >= inH) long to short else short to long
        val scale = minOf(bw.toFloat() / inW, bh.toFloat() / inH, MAX_SCALE)
        if (scale < MIN_SCALE) return null
        val w = ((inW * scale).roundToInt() / 2) * 2
        val h = ((inH * scale).roundToInt() / 2) * 2
        return w to h
    }
}

private const val MEDIA3_VS = """
    #version 100
    attribute vec4 aFramePosition;
    uniform mat4 uTransformationMatrix;
    uniform mat4 uTexTransformationMatrix;
    varying vec2 vTexSamplingCoord;
    void main() {
      gl_Position = uTransformationMatrix * aFramePosition;
      vec4 texturePosition = vec4(aFramePosition.x * 0.5 + 0.5,
                                  aFramePosition.y * 0.5 + 0.5, 0.0, 1.0);
      vTexSamplingCoord = (uTexTransformationMatrix * texturePosition).xy;
    }
"""

/**
 * EASU از AMD FidelityFX FSR 1: بزرگ‌نمایی ۱۲ نقطه‌ای که جهت و طول لبه
 * را از گرادیان روشنایی برآورد می‌کند و هستهٔ شبه‌لانچوس را در امتداد
 * لبه می‌کشد، بعد برای جلوگیری از هاله بین کمینه/بیشینهٔ ۴ نقطهٔ نزدیک
 * محدود می‌کند. فقط وقتی ویدیو بزرگ‌تر از اندازهٔ خودش نمایش داده
 * می‌شود در زنجیره است.
 */
@androidx.media3.common.util.UnstableApi
class MutableEasu : GlEffect {
    /** اندازهٔ صفحه (هر جهت)؛ اکتیویتی قبل از نصب زنجیره تنظیم می‌کند */
    @Volatile var screenW = 0
    @Volatile var screenH = 0

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean =
        UpscaleSize.target(inputWidth, inputHeight, screenW, screenH) == null

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        if (useHdr) throw VideoFrameProcessingException("FSR از HDR پشتیبانی نمی‌کند")
        return EasuProgram(this)
    }

    private class EasuProgram(private val easu: MutableEasu) :
        BaseGlShaderProgram(false, 1) {
        private val glProgram: GlProgram = try {
            GlProgram(MEDIA3_VS, FS_EASU)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException("ساخت شیدر EASU ناموفق بود", e)
        }

        init {
            glProgram.setBufferAttribute("aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
            val identity = GlUtil.create4x4IdentityMatrix()
            glProgram.setFloatsUniform("uTransformationMatrix", identity)
            glProgram.setFloatsUniform("uTexTransformationMatrix", identity)
            glProgram.setFloatsUniform("uInSize", floatArrayOf(1920f, 1080f))
        }

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            glProgram.setFloatsUniform("uInSize", floatArrayOf(inputWidth.toFloat(), inputHeight.toFloat()))
            val t = UpscaleSize.target(inputWidth, inputHeight, easu.screenW, easu.screenH)
                ?: (inputWidth to inputHeight)
            AppLog.i("Effects", "FSR EASU: ${inputWidth}×$inputHeight → ${t.first}×${t.second}")
            return Size(t.first, t.second)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            try {
                glProgram.use()
                glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
                glProgram.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e, presentationTimeUs)
            }
        }

        override fun release() {
            super.release()
            try { glProgram.delete() } catch (e: GlUtil.GlException) { throw VideoFrameProcessingException(e) }
        }
    }

    companion object {
        // port of FsrEasuF (FidelityFX FSR 1.0) to GLSL ES 1.00
        private const val FS_EASU = """
            #version 100
            precision highp float;
            uniform sampler2D uTexSampler;
            uniform vec2 uInSize;
            varying vec2 vTexSamplingCoord;
            vec3 tap(vec2 p) { return texture2D(uTexSampler, (p + 0.5) / uInSize).rgb; }
            float lum(vec3 c) { return c.b * 0.5 + (c.r * 0.5 + c.g); }
            void easuSet(inout vec2 dir, inout float len, float w,
                         float lA, float lB, float lC, float lD, float lE) {
              float dc = lD - lC; float cb = lC - lB;
              float lenX = max(abs(dc), abs(cb));
              lenX = 1.0 / max(lenX, 1e-5);
              float dirX = lD - lB;
              lenX = clamp(abs(dirX) * lenX, 0.0, 1.0);
              lenX *= lenX;
              float ec = lE - lC; float ca = lC - lA;
              float lenY = max(abs(ec), abs(ca));
              lenY = 1.0 / max(lenY, 1e-5);
              float dirY = lE - lA;
              lenY = clamp(abs(dirY) * lenY, 0.0, 1.0);
              lenY *= lenY;
              dir += vec2(dirX, dirY) * w;
              len += (lenX + lenY) * w;
            }
            void easuTap(inout vec3 aC, inout float aW, vec2 off, vec2 dir,
                         vec2 len2, float lob, float clp, vec3 c) {
              vec2 v = vec2(dot(off, dir), dot(off, vec2(-dir.y, dir.x)));
              v *= len2;
              float d2 = min(dot(v, v), clp);
              float wB = 0.4 * d2 - 1.0;
              float wA = lob * d2 - 1.0;
              wB *= wB; wA *= wA;
              wB = 1.5625 * wB - 0.5625;
              float w = wB * wA;
              aC += c * w; aW += w;
            }
            void main() {
              vec2 pp = vTexSamplingCoord * uInSize - 0.5;
              vec2 fp = floor(pp);
              pp -= fp;
              vec3 b = tap(fp + vec2(0.0, -1.0));
              vec3 c = tap(fp + vec2(1.0, -1.0));
              vec3 e = tap(fp + vec2(-1.0, 0.0));
              vec3 f = tap(fp);
              vec3 g = tap(fp + vec2(1.0, 0.0));
              vec3 h = tap(fp + vec2(2.0, 0.0));
              vec3 i = tap(fp + vec2(-1.0, 1.0));
              vec3 j = tap(fp + vec2(0.0, 1.0));
              vec3 k = tap(fp + vec2(1.0, 1.0));
              vec3 l = tap(fp + vec2(2.0, 1.0));
              vec3 n = tap(fp + vec2(0.0, 2.0));
              vec3 o = tap(fp + vec2(1.0, 2.0));
              float bL = lum(b); float cL = lum(c); float eL = lum(e); float fL = lum(f);
              float gL = lum(g); float hL = lum(h); float iL = lum(i); float jL = lum(j);
              float kL = lum(k); float lL = lum(l); float nL = lum(n); float oL = lum(o);
              vec2 dir = vec2(0.0); float len = 0.0;
              easuSet(dir, len, (1.0 - pp.x) * (1.0 - pp.y), bL, eL, fL, gL, jL);
              easuSet(dir, len, pp.x * (1.0 - pp.y), cL, fL, gL, hL, kL);
              easuSet(dir, len, (1.0 - pp.x) * pp.y, fL, iL, jL, kL, nL);
              easuSet(dir, len, pp.x * pp.y, gL, jL, kL, lL, oL);
              float dirR = dot(dir, dir);
              bool zro = dirR < (1.0 / 32768.0);
              dirR = zro ? 1.0 : inversesqrt(dirR);
              dir.x = zro ? 1.0 : dir.x;
              dir *= dirR;
              len = len * 0.5; len *= len;
              float stretch = dot(dir, dir) / max(abs(dir.x), abs(dir.y));
              vec2 len2 = vec2(1.0 + (stretch - 1.0) * len, 1.0 - 0.5 * len);
              float lob = 0.5 + ((1.0 / 4.0 - 0.04) - 0.5) * len;
              float clp = 1.0 / lob;
              vec3 aC = vec3(0.0); float aW = 0.0;
              easuTap(aC, aW, vec2(0.0, -1.0) - pp, dir, len2, lob, clp, b);
              easuTap(aC, aW, vec2(1.0, -1.0) - pp, dir, len2, lob, clp, c);
              easuTap(aC, aW, vec2(-1.0, 1.0) - pp, dir, len2, lob, clp, i);
              easuTap(aC, aW, vec2(0.0, 1.0) - pp, dir, len2, lob, clp, j);
              easuTap(aC, aW, vec2(0.0, 0.0) - pp, dir, len2, lob, clp, f);
              easuTap(aC, aW, vec2(-1.0, 0.0) - pp, dir, len2, lob, clp, e);
              easuTap(aC, aW, vec2(1.0, 1.0) - pp, dir, len2, lob, clp, k);
              easuTap(aC, aW, vec2(2.0, 1.0) - pp, dir, len2, lob, clp, l);
              easuTap(aC, aW, vec2(2.0, 0.0) - pp, dir, len2, lob, clp, h);
              easuTap(aC, aW, vec2(1.0, 0.0) - pp, dir, len2, lob, clp, g);
              easuTap(aC, aW, vec2(1.0, 2.0) - pp, dir, len2, lob, clp, o);
              easuTap(aC, aW, vec2(0.0, 2.0) - pp, dir, len2, lob, clp, n);
              vec3 mn = min(min(f, g), min(j, k));
              vec3 mx = max(max(f, g), max(j, k));
              vec3 pix = clamp(aC / max(aW, 1e-5), mn, mx);
              gl_FragColor = vec4(pix, 1.0);
            }
        """
    }
}

/**
 * RCAS از FSR 1: شارپنینگ ۵ نقطه‌ای با محدودکردن وزن به‌گونه‌ای که
 * هیچ کانالی از کمینه/بیشینهٔ همسایه‌ها بیرون نزند، به‌اضافهٔ کاهش
 * شارپنینگ روی نویز (برای ویدیوی فشرده مهم است).
 */
@androidx.media3.common.util.UnstableApi
class MutableRcas : GlEffect {
    @Volatile var strength: Float = 0.5f
        set(value) { field = value.coerceIn(0f, 1f) }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        if (useHdr) throw VideoFrameProcessingException("FSR از HDR پشتیبانی نمی‌کند")
        return RcasProgram(this)
    }

    private class RcasProgram(private val rcas: MutableRcas) : BaseGlShaderProgram(false, 1) {
        private val glProgram: GlProgram = try {
            GlProgram(MEDIA3_VS, FS_RCAS)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException("ساخت شیدر RCAS ناموفق بود", e)
        }

        init {
            glProgram.setBufferAttribute("aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
            val identity = GlUtil.create4x4IdentityMatrix()
            glProgram.setFloatsUniform("uTransformationMatrix", identity)
            glProgram.setFloatsUniform("uTexTransformationMatrix", identity)
            glProgram.setFloatsUniform("uTexelSize", floatArrayOf(1f / 1920f, 1f / 1080f))
            glProgram.setFloatUniform("uSharp", 0.25f)
        }

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            if (inputWidth > 0 && inputHeight > 0)
                glProgram.setFloatsUniform("uTexelSize", floatArrayOf(1f / inputWidth, 1f / inputHeight))
            return Size(inputWidth, inputHeight)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            try {
                glProgram.use()
                glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
                // اسلایدر ۰..۱ ← ۲ تا ۰ «stop» در FSR (۰ = بیشترین تیزی)
                val stops = (1f - rcas.strength) * 2f
                glProgram.setFloatUniform("uSharp", Math.pow(2.0, -stops.toDouble()).toFloat())
                glProgram.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e, presentationTimeUs)
            }
        }

        override fun release() {
            super.release()
            try { glProgram.delete() } catch (e: GlUtil.GlException) { throw VideoFrameProcessingException(e) }
        }
    }

    companion object {
        // port of FsrRcasF (FidelityFX FSR 1.0) with noise removal, GLSL ES 1.00
        private const val FS_RCAS = """
            #version 100
            precision highp float;
            uniform sampler2D uTexSampler;
            uniform vec2 uTexelSize;
            uniform float uSharp;
            varying vec2 vTexSamplingCoord;
            void main() {
              vec2 uv = vTexSamplingCoord;
              vec3 b = texture2D(uTexSampler, uv + vec2(0.0, -uTexelSize.y)).rgb;
              vec3 d = texture2D(uTexSampler, uv + vec2(-uTexelSize.x, 0.0)).rgb;
              vec4 e4 = texture2D(uTexSampler, uv);
              vec3 e = e4.rgb;
              vec3 f = texture2D(uTexSampler, uv + vec2(uTexelSize.x, 0.0)).rgb;
              vec3 h = texture2D(uTexSampler, uv + vec2(0.0, uTexelSize.y)).rgb;
              float bL = b.b * 0.5 + (b.r * 0.5 + b.g);
              float dL = d.b * 0.5 + (d.r * 0.5 + d.g);
              float eL = e.b * 0.5 + (e.r * 0.5 + e.g);
              float fL = f.b * 0.5 + (f.r * 0.5 + f.g);
              float hL = h.b * 0.5 + (h.r * 0.5 + h.g);
              float nz = 0.25 * (bL + dL + fL + hL) - eL;
              float rng = max(max(max(bL, dL), max(eL, fL)), hL) - min(min(min(bL, dL), min(eL, fL)), hL);
              nz = clamp(abs(nz) / max(rng, 1e-4), 0.0, 1.0);
              nz = -0.5 * nz + 1.0;
              vec3 mn4 = min(min(b, d), min(f, h));
              vec3 mx4 = max(max(b, d), max(f, h));
              vec3 hitMin = mn4 / max(4.0 * mx4, vec3(1e-4));
              vec3 hitMax = (vec3(1.0) - mx4) / min(4.0 * mn4 - 4.0, vec3(-1e-4));
              vec3 lobeRGB = max(-hitMin, hitMax);
              float lobe = max(-0.1875, min(max(lobeRGB.r, max(lobeRGB.g, lobeRGB.b)), 0.0)) * uSharp;
              lobe *= nz;
              float rcpL = 1.0 / (4.0 * lobe + 1.0);
              vec3 pix = (lobe * (b + d + h + f) + e) * rcpL;
              gl_FragColor = vec4(clamp(pix, 0.0, 1.0), e4.a);
            }
        """
    }
}
