package com.morteza.vivlume

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.text.SubtitleDecoderFactory
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.text.TextRenderer
import androidx.media3.extractor.text.SubtitleDecoder
import androidx.media3.extractor.text.SubtitleInputBuffer
import androidx.media3.extractor.text.SubtitleOutputBuffer
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * تأخیر واقعی صدا در سطح PCM (داخل زنجیرهٔ AudioSink، بعد از دیکدر —
 * پس با همهٔ کدک‌ها از جمله FFmpeg کار می‌کند).
 *
 * تأخیر مثبت: سکوت به ابتدای جریان تزریق می‌شود تا صدا دیرتر برسد.
 * تأخیر منفی: به همان اندازه از ابتدای جریان حذف می‌شود تا صدا جلو بیفتد
 * (همان رفتار MX Player). تغییر مقدار وسط پخش هم با تزریق/حذف
 * اختلاف اعمال می‌شود و نیازی به شروع دوبارهٔ پخش نیست.
 */
@androidx.media3.common.util.UnstableApi
class DelayAudioProcessor : BaseAudioProcessor() {
    @Volatile var delayMs: Int = 0
        set(value) {
            val old = field
            field = value.coerceIn(-MAX_DELAY_MS, MAX_DELAY_MS)
            val diffMs = field - old
            if (diffMs != 0 && formatReady) {
                // اختلاف را روی جریان جاری اعمال کن
                synchronized(lock) {
                    if (diffMs > 0) silenceBytes += msToBytes(diffMs)
                    else dropBytes += msToBytes(-diffMs)
                }
            }
        }

    private val lock = Any()
    @Volatile private var formatReady = false
    private var bytesPerFrame = 4
    private var sampleRate = 48000
    private val queue = ArrayDeque<ByteArray>()
    private var queueHeadOffset = 0
    private var silenceBytes = 0L
    private var dropBytes = 0L
    private var inputEnded = false
    private var outputBuffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER

    private fun msToBytes(ms: Int): Long {
        val frames = sampleRate.toLong() * ms / 1000
        return frames * bytesPerFrame
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        sampleRate = inputAudioFormat.sampleRate
        bytesPerFrame = inputAudioFormat.bytesPerFrame
        formatReady = true
        synchronized(lock) {
            queue.clear(); queueHeadOffset = 0
            silenceBytes = if (delayMs > 0) msToBytes(delayMs) else 0
            dropBytes = if (delayMs < 0) msToBytes(-delayMs) else 0
            inputEnded = false
        }
        return inputAudioFormat
    }

    // همیشه فعال تا تغییر تأخیر وسط پخش ممکن باشد
    override fun isActive(): Boolean = true

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val bytes = ByteArray(inputBuffer.remaining())
        inputBuffer.get(bytes)
        synchronized(lock) { queue.addLast(bytes) }
    }

    override fun onQueueEndOfStream() {
        synchronized(lock) { inputEnded = true }
    }

    override fun getOutput(): ByteBuffer {
        synchronized(lock) {
            // حذف برای تأخیر منفی
            while (dropBytes > 0 && queue.isNotEmpty()) {
                val head = queue.first()
                val available = head.size - queueHeadOffset
                val drop = minOf(dropBytes, available.toLong()).toInt()
                queueHeadOffset += drop
                dropBytes -= drop
                if (queueHeadOffset >= head.size) { queue.removeFirst(); queueHeadOffset = 0 }
            }
            // سکوت برای تأخیر مثبت (قبل از صدای واقعی)
            if (silenceBytes > 0) {
                val chunk = minOf(silenceBytes, CHUNK_BYTES.toLong()).toInt()
                    .let { it - it % bytesPerFrame }
                if (chunk > 0) {
                    silenceBytes -= chunk
                    outputBuffer = ByteBuffer.allocateDirect(chunk).order(ByteOrder.nativeOrder())
                    // بایت‌های صفر = سکوت PCM16
                    outputBuffer.position(chunk)
                    outputBuffer.flip()
                    return outputBuffer
                }
                silenceBytes = 0
            }
            val head = queue.firstOrNull() ?: return AudioProcessor.EMPTY_BUFFER
            val available = head.size - queueHeadOffset
            val out = ByteBuffer.allocateDirect(available).order(ByteOrder.nativeOrder())
            out.put(head, queueHeadOffset, available)
            out.flip()
            queue.removeFirst(); queueHeadOffset = 0
            outputBuffer = out
            return out
        }
    }

    override fun isEnded(): Boolean = synchronized(lock) {
        inputEnded && queue.isEmpty() && silenceBytes <= 0
    }

    override fun onFlush() {
        synchronized(lock) {
            queue.clear(); queueHeadOffset = 0
            silenceBytes = if (delayMs > 0 && formatReady) msToBytes(delayMs) else 0
            dropBytes = if (delayMs < 0 && formatReady) msToBytes(-delayMs) else 0
            inputEnded = false
        }
    }

    override fun onReset() {
        synchronized(lock) {
            queue.clear(); queueHeadOffset = 0
            silenceBytes = 0; dropBytes = 0; inputEnded = false
        }
        formatReady = false
    }

    companion object {
        const val MAX_DELAY_MS = 5000
        private const val CHUNK_BYTES = 16384
    }
}

/**
 * تأخیر زیرنویس با شیفت زمان‌بندی در سطح دیکدر زیرنویس:
 * خروجی دیکدر اصلی در بافری پیچیده می‌شود که همهٔ زمان‌های رویداد را
 * به اندازهٔ تأخیر جابه‌جا می‌کند؛ مقدار تأخیر زنده خوانده می‌شود و
 * تغییر آن وسط پخش روی زیرنویس جاری هم اثر می‌گذارد.
 * مثبت = زیرنویس دیرتر، منفی = زودتر.
 */
@androidx.media3.common.util.UnstableApi
class ShiftingSubtitleDecoderFactory(
    @Volatile var delayMs: Int = 0
) : SubtitleDecoderFactory {

    override fun supportsFormat(format: Format): Boolean =
        SubtitleDecoderFactory.DEFAULT.supportsFormat(format)

    override fun createDecoder(format: Format): SubtitleDecoder =
        ShiftingDecoder(SubtitleDecoderFactory.DEFAULT.createDecoder(format)) { delayMs * 1000L }

    private class ShiftingDecoder(
        private val delegate: SubtitleDecoder,
        private val delayUs: () -> Long
    ) : SubtitleDecoder {
        override fun getName(): String = delegate.name
        override fun setOutputStartTimeUs(outputStartTimeUs: Long) =
            delegate.setOutputStartTimeUs(outputStartTimeUs)

        override fun dequeueInputBuffer(): SubtitleInputBuffer? = delegate.dequeueInputBuffer()
        override fun queueInputBuffer(inputBuffer: SubtitleInputBuffer) =
            delegate.queueInputBuffer(inputBuffer)

        override fun dequeueOutputBuffer(): SubtitleOutputBuffer? {
            val out = delegate.dequeueOutputBuffer() ?: return null
            if (out.isEndOfStream) return out
            return ShiftedBuffer(out, delayUs)
        }

        override fun flush() = delegate.flush()
        override fun release() = delegate.release()
        override fun setPositionUs(positionUs: Long) = delegate.setPositionUs(positionUs)
    }

    private class ShiftedBuffer(
        private val orig: SubtitleOutputBuffer,
        private val delayUs: () -> Long
    ) : SubtitleOutputBuffer() {
        init {
            timeUs = orig.timeUs + delayUs()
            if (orig.isFirstSample) addFlag(C.BUFFER_FLAG_FIRST_SAMPLE)
            if (orig.isKeyFrame) addFlag(C.BUFFER_FLAG_KEY_FRAME)
            if (orig.isLastSample) addFlag(C.BUFFER_FLAG_LAST_SAMPLE)
            skippedOutputBufferCount = orig.skippedOutputBufferCount
            shouldBeSkipped = orig.shouldBeSkipped
        }

        override fun getEventTimeCount(): Int = orig.eventTimeCount
        override fun getEventTime(index: Int): Long = orig.getEventTime(index) + delayUs()
        override fun getNextEventTimeIndex(timeUs: Long): Int =
            orig.getNextEventTimeIndex(timeUs - delayUs())

        override fun getCues(timeUs: Long): List<androidx.media3.common.text.Cue> =
            orig.getCues(timeUs - delayUs())

        override fun release() {
            orig.release()
        }
    }
}

/**
 * فکتوری رندررهای پلیر: دیکدرهای FFmpeg (NextLib) + تأخیر صدا + تأخیر زیرنویس.
 */
@androidx.media3.common.util.UnstableApi
class PlayerRenderersFactory(context: Context) :
    io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory(context) {

    val audioDelay = DelayAudioProcessor()
    val subtitleDelay = ShiftingSubtitleDecoderFactory()

    override fun buildAudioSink(
        context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean
    ): AudioSink = DefaultAudioSink.Builder(context)
        // PCM16 لازم است تا پردازشگر تأخیر روی همهٔ خروجی‌ها کار کند
        .setEnableFloatOutput(false)
        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
        .setAudioProcessors(arrayOf(audioDelay))
        .build()

    override fun buildTextRenderers(
        context: Context, output: TextOutput, outputLooper: Looper,
        extensionRendererMode: Int, out: ArrayList<androidx.media3.exoplayer.Renderer>
    ) {
        // مسیر legacy دیکدر زیرنویس تا شیفت زمانی روی همهٔ قالب‌ها اعمال شود
        val renderer = TextRenderer(output, outputLooper, subtitleDelay)
        renderer.experimentalSetLegacyDecodingEnabled(true)
        out.add(renderer)
    }
}
