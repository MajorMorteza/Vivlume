package com.morteza.vivlume

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * گاوصندوق ویدیوهای پنهان: ویدیوها رمزنگاری‌شده (AES-256-GCM) داخل حافظهٔ
 * خصوصی برنامه نگه داشته می‌شوند و در گالری/MediaStore دیده نمی‌شوند.
 *
 * مدل کلید: یک «کلید اصلی» تصادفی ۳۲ بایتی همهٔ داده‌ها (تکه‌های فایل و
 * فهرست متادیتا) را رمز می‌کند؛ کلید اصلی با کلیدی که از پین کاربر با
 * PBKDF2-HMAC-SHA256 مشتق می‌شود «پیچیده» (wrap) و در vault.meta ذخیره
 * می‌شود. پس عوض‌کردن پین فقط پیچش کلید اصلی را عوض می‌کند و هیچ فایلی
 * دوباره رمز نمی‌شود. پین فراموش‌شده = دادهٔ غیرقابل بازیابی (عمدی).
 *
 * قالب فایل هر ویدیو (‎.vpv‎):
 *   سربرگ ۱۶ بایتی: magic «VPV1» ‏(۴) + chunkSize ‏(۴، big-endian) +
 *   plainSize ‏(۸، big-endian)
 *   بعد تکه‌های پشت‌سرهم، هر تکه:
 *   [طول متن رمزی ۴ بایت BE][IV تصادفی ۱۲ بایت][متن رمزی + تگ GCM ‏۱۶ بایت]
 *   همهٔ تکه‌ها به‌جز آخری دقیقاً chunkSize بایت متن ساده دارند، پس آفست
 *   هر تکه با حساب ساده به دست می‌آید و seek بدون رمزگشایی کل فایل ممکن
 *   است. AAD هر تکه «VPV1:<id>:<شمارهٔ تکه>» است تا تکه‌ها بین فایل‌ها یا
 *   جابه‌جا نشوند.
 *
 * فایل‌های داخل filesDir/vault/‎:
 *   vault.meta       JSON: نمک، تکرار PBKDF2، کلید اصلی پیچیده، verifier
 *                    (رمز ثابت شناخته‌شده با کلید اصلی)، شمارش تلاش ناموفق
 *                    و زمان پایان قفل موقت — هیچ‌کدام رازِ قابل استفاده نیستند
 *   vault.index.enc  فهرست ویدیوها (JSON) رمزنگاری‌شده با کلید اصلی؛
 *                    IV در ابتدای فایل است. نام ویدیوها فقط این‌جا و فقط
 *                    رمزنگاری‌شده هست.
 *   <id>.vpv         بدنهٔ رمزنگاری‌شدهٔ هر ویدیو
 *
 * لاگ: فقط شمارش/حجم ثبت می‌شود؛ پین، کلید و نام ویدیو هرگز لاگ نمی‌شوند.
 */

/** یک ویدیوی داخل گاوصندوق؛ فقط از فهرست رمزنگاری‌شده خوانده می‌شود */
data class VaultItem(
    val id: String,
    val name: String,
    val mime: String,
    val size: Long,
    val durationMs: Long,
    val addedAt: Long,
    val fileName: String
)

open class VaultException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** پین اشتباه؛ [failedAttempts] شمارش تجمعی و [lockUntilMs] پایان قفل موقت (۰ = بدون قفل) */
class WrongPinException(val failedAttempts: Int, val lockUntilMs: Long) :
    VaultException("پین اشتباه است (تلاش ناموفق: $failedAttempts)")

/** گاوصندوق به‌خاطر تلاش‌های ناموفق موقتاً قفل است؛ [remainingMs] میلی‌ثانیهٔ باقی‌مانده */
class VaultLockedOutException(val remainingMs: Long) :
    VaultException("گاوصندوق موقتاً قفل است؛ ${(remainingMs + 999) / 1000} ثانیه صبر کن")

/** نشست قفل است (پین وارد نشده یا قفل خودکار) و عملیات به کلید اصلی نیاز دارد */
class VaultLockedException : VaultException("گاوصندوق قفل است")

/**
 * رمزنگاری خالص (بدون API اندروید) تا با تست واحد JVM بررسی شود.
 * همهٔ رمزها AES-256-GCM با IV تصادفی ۱۲ بایتی و تگ ۱۲۸ بیتی‌اند.
 */
object VaultCrypto {
    /** تکرار PBKDF2 برای ساخت گاوصندوق جدید؛ مقدار واقعی در vault.meta ذخیره می‌شود */
    const val ITERATIONS = 300_000
    const val SALT_BYTES = 16
    const val KEY_BYTES = 32
    const val IV_BYTES = 12
    const val TAG_BITS = 128
    const val MIN_PIN_LENGTH = 6
    const val MAX_PIN_LENGTH = 16

    private val secureRandom = SecureRandom()

    /** خروجی یک رمزنگاری: IV + متن رمزی (تگ GCM انتهای متن رمزی است) */
    class Sealed(val iv: ByteArray, val ciphertext: ByteArray)

    fun randomBytes(count: Int): ByteArray = ByteArray(count).also { secureRandom.nextBytes(it) }

    /** پین فقط رقم لاتین ۰ تا ۹؛ حداقل [MIN_PIN_LENGTH] رقم */
    fun isValidPin(pin: String): Boolean =
        pin.length in MIN_PIN_LENGTH..MAX_PIN_LENGTH && pin.all { it in '0'..'9' }

    /**
     * مشتق‌کردن کلید پیچش (KEK) از پین با PBKDF2-HMAC-SHA256.
     * پین فقط رقم ASCII است، پس تبدیل کاراکتر به بایت در همهٔ پیاده‌سازی‌ها
     * یکسان می‌ماند. آرایهٔ [pin] را صدازننده پاک می‌کند.
     */
    fun deriveKey(pin: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(pin, salt, iterations, KEY_BYTES * 8)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES").also { bytes.fill(0) }
        } finally {
            spec.clearPassword()
        }
    }

    fun newMasterKey(): ByteArray = randomBytes(KEY_BYTES)

    fun masterKeySpec(masterKey: ByteArray): SecretKeySpec = SecretKeySpec(masterKey, "AES")

    /** رمزنگاری یک تکه/بلوک با IV تازهٔ تصادفی */
    fun encryptChunk(key: SecretKey, plain: ByteArray, aad: ByteArray? = null): Sealed {
        val iv = randomBytes(IV_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        if (aad != null) cipher.updateAAD(aad)
        return Sealed(iv, cipher.doFinal(plain))
    }

    /** رمزگشایی؛ در صورت دست‌کاری/کلید اشتباه [AEADBadTagException] می‌اندازد */
    fun decryptChunk(key: SecretKey, iv: ByteArray, ciphertext: ByteArray,
                     aad: ByteArray? = null): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        if (aad != null) cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    /** پیچیدن کلید اصلی با کلید مشتق از پین */
    fun wrapKey(kek: SecretKey, masterKey: ByteArray, aad: ByteArray? = null): Sealed =
        encryptChunk(kek, masterKey, aad)

    /** بازکردن پیچش کلید اصلی؛ پین اشتباه یعنی [AEADBadTagException] */
    fun unwrapKey(kek: SecretKey, iv: ByteArray, wrapped: ByteArray,
                  aad: ByteArray? = null): ByteArray = decryptChunk(kek, iv, wrapped, aad)

    /**
     * مدت قفل موقت بعد از [failedAttempts] تلاش ناموفق پیاپی:
     * تا ۲ تلاش آزاد، از تلاش سوم ۳۰ ثانیه و هر بار دوبرابر تا سقف ۱۰ دقیقه.
     */
    fun lockoutMsFor(failedAttempts: Int): Long {
        if (failedAttempts < 3) return 0L
        val doublings = (failedAttempts - 3).coerceAtMost(5)
        return minOf(30_000L shl doublings, 600_000L)
    }
}

/** قالب فایل تکه‌تکهٔ ‎.vpv‎؛ خالص و قابل تست روی JVM (فقط java.io) */
object VaultFormat {
    const val MAGIC = "VPV1"
    const val HEADER_SIZE = 16
    const val DEFAULT_CHUNK_SIZE = 1024 * 1024
    const val LENGTH_FIELD_BYTES = 4
    const val TAG_BYTES = 16

    class Header(val chunkSize: Int, val plainSize: Long)

    fun headerBytes(chunkSize: Int, plainSize: Long): ByteArray =
        ByteBuffer.allocate(HEADER_SIZE)
            .put(MAGIC.toByteArray(Charsets.US_ASCII))
            .putInt(chunkSize)
            .putLong(plainSize)
            .array()

    /** خواندن و اعتبارسنجی سربرگ از ابتدای فایل */
    fun readHeader(raf: RandomAccessFile): Header {
        if (raf.length() < HEADER_SIZE) throw IOException("فایل گاوصندوق ناقص است")
        val bytes = ByteArray(HEADER_SIZE)
        raf.seek(0)
        raf.readFully(bytes)
        val buf = ByteBuffer.wrap(bytes)
        val magic = ByteArray(4).also { buf.get(it) }
        if (!magic.contentEquals(MAGIC.toByteArray(Charsets.US_ASCII)))
            throw IOException("قالب فایل گاوصندوق شناخته نشد")
        val chunkSize = buf.int
        val plainSize = buf.long
        if (chunkSize <= 0 || chunkSize > 64 * 1024 * 1024 || plainSize < 0)
            throw IOException("سربرگ فایل گاوصندوق خراب است")
        return Header(chunkSize, plainSize)
    }

    fun chunkCount(plainSize: Long, chunkSize: Int): Long =
        if (plainSize == 0L) 0 else (plainSize + chunkSize - 1) / chunkSize

    /** طول متن سادهٔ تکهٔ [index]؛ همه به‌جز آخری [chunkSize] هستند */
    fun plainChunkLength(index: Long, chunkSize: Int, plainSize: Long): Int {
        val start = index * chunkSize
        if (start >= plainSize) return 0
        return minOf(chunkSize.toLong(), plainSize - start).toInt()
    }

    /** آفست شروع رکورد تکهٔ [index] در فایل (تکه‌های قبلی همه کامل‌اند) */
    fun storedChunkOffset(index: Long, chunkSize: Int): Long =
        HEADER_SIZE + index * (LENGTH_FIELD_BYTES + VaultCrypto.IV_BYTES + chunkSize + TAG_BYTES)

    /** دادهٔ احرازشدهٔ هر تکه: به شناسهٔ ویدیو و شمارهٔ تکه گره خورده است */
    fun chunkAad(id: String, index: Long): ByteArray =
        "VPV1:$id:$index".toByteArray(Charsets.UTF_8)

    /**
     * رمزنگاری جریانی از [input] به [out] (فقط رکورد تکه‌ها؛ سربرگ را
     * صدازننده می‌نویسد و بعد plainSize را در آن وصله می‌کند، چون حجم
     * ورودی همیشه از قبل معلوم نیست). متن ساده هیچ‌وقت روی دیسک نمی‌نشیند.
     * [onBytes] حجم متن سادهٔ پردازش‌شده تا این لحظه را می‌گیرد.
     * حجم کل متن ساده برگردانده می‌شود.
     */
    fun encryptStream(key: SecretKey, id: String, input: InputStream, out: OutputStream,
                      chunkSize: Int = DEFAULT_CHUNK_SIZE,
                      onBytes: (Long) -> Unit = {}): Long {
        val buffer = ByteArray(chunkSize)
        var index = 0L
        var total = 0L
        while (true) {
            var filled = 0
            while (filled < chunkSize) {
                val read = input.read(buffer, filled, chunkSize - filled)
                if (read < 0) break
                filled += read
            }
            if (filled == 0) break
            val plain = if (filled == chunkSize) buffer else buffer.copyOf(filled)
            val sealed = VaultCrypto.encryptChunk(key, plain, chunkAad(id, index))
            out.write(ByteBuffer.allocate(LENGTH_FIELD_BYTES).putInt(sealed.ciphertext.size).array())
            out.write(sealed.iv)
            out.write(sealed.ciphertext)
            total += filled
            index++
            onBytes(total)
            if (filled < chunkSize) break
        }
        buffer.fill(0)
        return total
    }

    /**
     * رمزگشایی یک تکه با seek مستقیم؛ فقط همان تکه در حافظه باز می‌شود.
     * هر ناهماهنگی طول یا شکست احراز هویت یعنی [IOException].
     */
    fun decryptChunkAt(key: SecretKey, id: String, raf: RandomAccessFile,
                       index: Long, chunkSize: Int, plainSize: Long): ByteArray {
        val expectedPlain = plainChunkLength(index, chunkSize, plainSize)
        if (expectedPlain <= 0) throw IOException("تکهٔ گاوصندوق بیرون از محدوده است")
        raf.seek(storedChunkOffset(index, chunkSize))
        val lengthField = ByteArray(LENGTH_FIELD_BYTES)
        raf.readFully(lengthField)
        val ciphertextLength = ByteBuffer.wrap(lengthField).int
        if (ciphertextLength != expectedPlain + TAG_BYTES)
            throw IOException("طول تکهٔ گاوصندوق ناهماهنگ است")
        val iv = ByteArray(VaultCrypto.IV_BYTES)
        raf.readFully(iv)
        val ciphertext = ByteArray(ciphertextLength)
        raf.readFully(ciphertext)
        val plain = try {
            VaultCrypto.decryptChunk(key, iv, ciphertext, chunkAad(id, index))
        } catch (e: Exception) {
            throw IOException("احراز هویت تکهٔ گاوصندوق ناموفق بود", e)
        }
        if (plain.size != expectedPlain) throw IOException("طول تکهٔ رمزگشایی‌شده ناهماهنگ است")
        return plain
    }

    /** رمزگشایی جریانی کل فایل به [out]؛ [onBytes] حجم خروجی تا این لحظه */
    fun decryptStream(key: SecretKey, id: String, raf: RandomAccessFile, header: Header,
                      out: OutputStream, onBytes: (Long) -> Unit = {}) {
        var written = 0L
        val count = chunkCount(header.plainSize, header.chunkSize)
        for (index in 0 until count) {
            val plain = decryptChunkAt(key, id, raf, index, header.chunkSize, header.plainSize)
            out.write(plain)
            written += plain.size
            plain.fill(0)
            onBytes(written)
        }
        if (written != header.plainSize) throw IOException("حجم خروجی گاوصندوق ناهماهنگ است")
    }
}

/**
 * نشست باز گاوصندوق: کلید اصلی فقط در حافظهٔ فرایند نگه داشته می‌شود.
 * [lock] نسخهٔ خام نگه‌داشته‌شده را صفر می‌کند؛ کپی داخلی SecretKeySpec
 * API پاک‌کردن ندارد و تا جمع‌آوری زباله در حافظه می‌ماند (محدودیت شناخته‌شده).
 */
object VaultSession {
    @Volatile var key: SecretKeySpec? = null
    @Volatile private var rawKey: ByteArray? = null

    val unlocked: Boolean get() = key != null

    /** نصب کلید اصلی بعد از ساخت/بازکردن موفق؛ از [masterKey] کپی گرفته می‌شود */
    internal fun install(masterKey: ByteArray) {
        rawKey?.fill(0)
        rawKey = masterKey.copyOf()
        key = VaultCrypto.masterKeySpec(masterKey)
    }

    fun lock() {
        val wasUnlocked = key != null
        rawKey?.fill(0)
        rawKey = null
        key = null
        if (wasUnlocked) AppLog.i("Vault", "گاوصندوق قفل شد")
    }
}

/**
 * دسترسی به گاوصندوق روی دیسک. ساخت نمونه ارزان است (بدون IO)؛ همهٔ
 * عملیات سنگین (PBKDF2، رمزنگاری فایل) همگام و مسدودکننده‌اند و باید از
 * نخ پس‌زمینه صدا زده شوند. نمونه‌های مختلف هم‌زمان امن‌اند (قفل مشترک).
 */
class VaultStore(ctx: Context) {
    private val appContext: Context = ctx.applicationContext
    private val dir = File(appContext.filesDir, "vault")
    private val metaFile = File(dir, "vault.meta")
    private val indexFile = File(dir, "vault.index.enc")

    companion object {
        const val SCHEME = "vault"
        private const val TAG = "Vault"
        private val LOCK = Any()
        private val VERIFIER_PLAIN = "VIBE-VAULT-VERIFIER-V1".toByteArray(Charsets.UTF_8)
        private val AAD_VERIFIER = "VPV1:verifier".toByteArray(Charsets.UTF_8)
        private val AAD_MASTER_KEY = "VPV1:master-key".toByteArray(Charsets.UTF_8)
        private val AAD_INDEX = "VPV1:index".toByteArray(Charsets.UTF_8)
    }

    private class Meta(
        val salt: ByteArray,
        val iterations: Int,
        val wrappedKeyIv: ByteArray,
        val wrappedKey: ByteArray,
        val verifierIv: ByteArray,
        val verifier: ByteArray,
        var failedAttempts: Int,
        var lockUntilMs: Long,
        val createdAt: Long
    )

    /** آیا گاوصندوق ساخته شده است؟ (وجود vault.meta نقطهٔ تعهد ساخت است) */
    fun exists(): Boolean = metaFile.isFile

    /** میلی‌ثانیهٔ باقی‌ماندهٔ قفل موقت؛ ۰ یعنی قفل موقت فعال نیست */
    fun lockRemainingMs(): Long {
        val meta = readMeta() ?: return 0L
        return (meta.lockUntilMs - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    /** شمارش تلاش‌های ناموفق پیاپی ثبت‌شده */
    fun failedAttempts(): Int = readMeta()?.failedAttempts ?: 0

    /**
     * ساخت گاوصندوق تازه با [pin] و باز گذاشتن نشست. اگر گاوصندوقی هست
     * شکست می‌خورد؛ فایل‌های یتیمِ ساخت نیمه‌کارهٔ قبلی پاک می‌شوند.
     */
    fun create(pin: String): Result<Unit> {
        if (!VaultCrypto.isValidPin(pin))
            return Result.failure(VaultException("پین باید حداقل ${VaultCrypto.MIN_PIN_LENGTH} رقم باشد"))
        return try {
            synchronized(LOCK) {
                if (exists()) throw VaultException("گاوصندوق قبلاً ساخته شده است")
                ensureDir()
                // پاک‌سازی باقی‌ماندهٔ ساخت نیمه‌کاره (بدون meta یعنی داده‌ای نیست)
                val orphans = dir.listFiles()?.filter {
                    it.name.endsWith(".vpv") || it.name.endsWith(".part") || it == indexFile
                }.orEmpty()
                orphans.forEach { it.delete() }
                if (orphans.isNotEmpty())
                    AppLog.w(TAG, "فایل یتیم ساخت نیمه‌کاره پاک شد: ${orphans.size}")
                val salt = VaultCrypto.randomBytes(VaultCrypto.SALT_BYTES)
                val masterKey = VaultCrypto.newMasterKey()
                try {
                    val kek = deriveFromPin(pin, salt, VaultCrypto.ITERATIONS)
                    val wrapped = VaultCrypto.wrapKey(kek, masterKey, AAD_MASTER_KEY)
                    val masterSpec = VaultCrypto.masterKeySpec(masterKey)
                    val verifier = VaultCrypto.encryptChunk(masterSpec, VERIFIER_PLAIN, AAD_VERIFIER)
                    // اول فهرست خالی، بعد meta به‌عنوان نقطهٔ تعهد
                    writeIndex(masterSpec, emptyList())
                    writeMeta(Meta(salt, VaultCrypto.ITERATIONS, wrapped.iv, wrapped.ciphertext,
                        verifier.iv, verifier.ciphertext, 0, 0L, System.currentTimeMillis()))
                    VaultSession.install(masterKey)
                } finally {
                    masterKey.fill(0)
                }
                AppLog.i(TAG, "گاوصندوق ساخته و باز شد")
            }
            Result.success(Unit)
        } catch (e: Exception) {
            AppLog.e(TAG, "ساخت گاوصندوق ناموفق بود", e)
            Result.failure(e)
        }
    }

    /**
     * بازکردن گاوصندوق با [pin]. پین اشتباه شمارش تلاش را بالا می‌برد و
     * قفل موقت پیش‌رونده اعمال می‌کند (از تلاش سوم: ۳۰ ثانیه، دوبرابر تا
     * ۱۰ دقیقه)؛ شمارش و قفل در vault.meta می‌مانند تا با بستن برنامه
     * دور زده نشوند. موفقیت شمارش را صفر و نشست را باز می‌کند.
     */
    fun unlock(pin: String): Result<Unit> = try {
        val masterKey = synchronized(LOCK) { verifyPinLocked(pin) }
        try {
            VaultSession.install(masterKey)
        } finally {
            masterKey.fill(0)
        }
        AppLog.i(TAG, "گاوصندوق باز شد")
        Result.success(Unit)
    } catch (e: WrongPinException) {
        AppLog.w(TAG, "تلاش ناموفق برای بازکردن گاوصندوق: شمارش=${e.failedAttempts}")
        Result.failure(e)
    } catch (e: VaultLockedOutException) {
        AppLog.w(TAG, "بازکردن گاوصندوق در قفل موقت رد شد: باقی‌مانده=${e.remainingMs}ms")
        Result.failure(e)
    } catch (e: Exception) {
        AppLog.e(TAG, "بازکردن گاوصندوق ناموفق بود", e)
        Result.failure(e)
    }

    /**
     * عوض‌کردن پین: فقط پیچش کلید اصلی با نمک تازه بازنویسی می‌شود؛
     * فایل‌ها و فهرست دست نمی‌خورند. پین فعلی اشتباه مثل تلاش ناموفق
     * بازکردن شمرده می‌شود. نشست بعد از موفقیت باز می‌ماند.
     */
    fun changePin(oldPin: String, newPin: String): Result<Unit> {
        if (!VaultCrypto.isValidPin(newPin))
            return Result.failure(VaultException("پین جدید باید حداقل ${VaultCrypto.MIN_PIN_LENGTH} رقم باشد"))
        return try {
            val masterKey = synchronized(LOCK) {
                val master = verifyPinLocked(oldPin)
                try {
                    val meta = readMeta() ?: throw VaultException("گاوصندوقی ساخته نشده است")
                    val salt = VaultCrypto.randomBytes(VaultCrypto.SALT_BYTES)
                    val kek = deriveFromPin(newPin, salt, VaultCrypto.ITERATIONS)
                    val wrapped = VaultCrypto.wrapKey(kek, master, AAD_MASTER_KEY)
                    writeMeta(Meta(salt, VaultCrypto.ITERATIONS, wrapped.iv, wrapped.ciphertext,
                        meta.verifierIv, meta.verifier, 0, 0L, meta.createdAt))
                    master
                } catch (e: Exception) {
                    master.fill(0)
                    throw e
                }
            }
            try {
                VaultSession.install(masterKey)
            } finally {
                masterKey.fill(0)
            }
            AppLog.i(TAG, "پین گاوصندوق عوض شد")
            Result.success(Unit)
        } catch (e: WrongPinException) {
            AppLog.w(TAG, "تغییر پین با پین فعلی اشتباه رد شد: شمارش=${e.failedAttempts}")
            Result.failure(e)
        } catch (e: Exception) {
            AppLog.e(TAG, "تغییر پین ناموفق بود", e)
            Result.failure(e)
        }
    }

    /** فهرست ویدیوها (جدیدترین اول)؛ نشست قفل یعنی [VaultLockedException] */
    fun list(): List<VaultItem> {
        val key = requireKey()
        return synchronized(LOCK) { readIndex(key) }
            .sortedByDescending { it.addedAt }
    }

    /** آیتم با این شناسه، یا null اگر نیست/نشست قفل است */
    fun itemById(id: String): VaultItem? =
        if (!VaultSession.unlocked) null else list().firstOrNull { it.id == id }

    /** نشانی پخش یک آیتم: vault://<id> */
    fun uriFor(item: VaultItem): Uri = Uri.parse("$SCHEME://${item.id}")

    /**
     * واردکردن ویدیو از [uri] به گاوصندوق با رمزنگاری جریانی؛ متن ساده
     * هیچ‌وقت فایل موقت نمی‌شود. [progress] کسر ۰ تا ۱ است، یا ‎-1‎ وقتی
     * حجم ورودی از قبل معلوم نیست. مسدودکننده؛ از نخ پس‌زمینه صدا زده شود.
     * فایل اصلی دست نمی‌خورد (حذف اصل با کاربر/صدازننده است).
     */
    fun import(uri: Uri, name: String, mime: String, durationMs: Long,
               progress: (Float) -> Unit): VaultItem {
        val key = requireKey()
        ensureDir()
        val id = UUID.randomUUID().toString()
        val fileName = "$id.vpv"
        val partFile = File(dir, "$id.vpv.part")
        val finalFile = File(dir, fileName)
        val total = querySize(uri)
        val input = appContext.contentResolver.openInputStream(uri)
            ?: throw IOException("فایل ورودی باز نشد")
        var plainSize = 0L
        try {
            input.use { stream ->
                FileOutputStream(partFile).use { out ->
                    // سربرگ موقت؛ plainSize بعد از پایان جریان وصله می‌شود
                    out.write(VaultFormat.headerBytes(VaultFormat.DEFAULT_CHUNK_SIZE, 0L))
                    plainSize = VaultFormat.encryptStream(key, id, stream, out) { done ->
                        progress(if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else -1f)
                    }
                    out.flush()
                    val channel = out.channel
                    channel.position(8)
                    channel.write(ByteBuffer.allocate(8).putLong(plainSize).apply { flip() })
                    channel.force(true)
                }
            }
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
            val item = VaultItem(id, name.ifBlank { "ویدیو" }, mime.ifBlank { "video/*" },
                plainSize, durationMs, System.currentTimeMillis(), fileName)
            synchronized(LOCK) {
                writeIndex(key, readIndex(key) + item)
            }
            progress(1f)
            AppLog.i(TAG, "ویدیو به گاوصندوق اضافه شد: حجم=$plainSize بایت")
            return item
        } catch (e: Exception) {
            partFile.delete()
            finalFile.delete()
            AppLog.e(TAG, "واردکردن ویدیو به گاوصندوق ناموفق بود", e)
            throw if (e is IOException || e is VaultException) e
                else IOException("واردکردن به گاوصندوق ناموفق بود", e)
        }
    }

    /** حذف آیتم از فهرست و دیسک؛ false یعنی چنین آیتمی نبود */
    fun delete(item: VaultItem): Boolean {
        val key = requireKey()
        val removed = synchronized(LOCK) {
            val items = readIndex(key)
            val kept = items.filterNot { it.id == item.id }
            if (kept.size == items.size) false
            else {
                writeIndex(key, kept)
                true
            }
        }
        if (removed) {
            val fileDeleted = fileFor(item).delete()
            AppLog.i(TAG, "ویدیو از گاوصندوق حذف شد: حجم=${item.size} بایت، فایل پاک شد=$fileDeleted")
        }
        return removed
    }

    /**
     * خروجی رمزگشایی‌شده به [dest] (مثلاً جریان MediaStore گالری).
     * [dest] بسته نمی‌شود؛ مالکیتش با صدازننده است. [progress] کسر ۰ تا ۱.
     */
    fun export(item: VaultItem, dest: OutputStream, progress: (Float) -> Unit) {
        val key = requireKey()
        RandomAccessFile(fileFor(item), "r").use { raf ->
            val header = VaultFormat.readHeader(raf)
            if (header.plainSize != item.size)
                throw IOException("حجم فایل گاوصندوق با فهرست ناهماهنگ است")
            VaultFormat.decryptStream(key, item.id, raf, header, dest) { done ->
                progress(if (item.size > 0) (done.toFloat() / item.size).coerceIn(0f, 1f) else 1f)
            }
        }
        dest.flush()
        progress(1f)
        AppLog.i(TAG, "ویدیو از گاوصندوق خروجی گرفته شد: حجم=${item.size} بایت")
    }

    /**
     * کارخانهٔ DataSource مدیا۳ برای نشانی‌های vault://<id>؛ هر DataSource
     * تکه‌تکه و با seek رمزگشایی می‌کند و متن ساده فقط در حافظه می‌ماند.
     * بازکردن وقتی نشست قفل است [IOException] می‌دهد.
     */
    fun openDataSourceFactory(): DataSource.Factory =
        DataSource.Factory { VaultDataSource(this) }

    /** فایل رمزنگاری‌شدهٔ آیتم؛ نام فایل از فهرست احرازشده می‌آید ولی باز هم محدود می‌شود */
    internal fun fileFor(item: VaultItem): File {
        require(item.fileName == File(item.fileName).name && item.fileName.isNotBlank()) {
            "نام فایل گاوصندوق نامعتبر است"
        }
        return File(dir, item.fileName)
    }

    private fun requireKey(): SecretKeySpec = VaultSession.key ?: throw VaultLockedException()

    private fun ensureDir() {
        if (!dir.exists()) dir.mkdirs()
    }

    private fun deriveFromPin(pin: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val chars = pin.toCharArray()
        try {
            return VaultCrypto.deriveKey(chars, salt, iterations)
        } finally {
            chars.fill('\u0000')
        }
    }

    /**
     * بررسی پین زیر قفل مشترک: قفل موقت، شمارش تلاش ناموفق و صفرشدن
     * شمارش در موفقیت همین‌جا مدیریت می‌شود. کلید اصلی برگردانده می‌شود
     * و پاک‌کردنش با صدازننده است.
     */
    private fun verifyPinLocked(pin: String): ByteArray {
        val meta = readMeta() ?: throw VaultException("گاوصندوقی ساخته نشده است")
        val now = System.currentTimeMillis()
        if (now < meta.lockUntilMs) throw VaultLockedOutException(meta.lockUntilMs - now)
        val kek = deriveFromPin(pin, meta.salt, meta.iterations)
        val masterKey = try {
            VaultCrypto.unwrapKey(kek, meta.wrappedKeyIv, meta.wrappedKey, AAD_MASTER_KEY)
        } catch (e: Exception) {
            registerFailureLocked(meta, now)
            throw WrongPinException(meta.failedAttempts, meta.lockUntilMs)
        }
        // verifier با کلید اصلی: ثابت شناخته‌شده باید دقیق برگردد
        val verified = try {
            val plain = VaultCrypto.decryptChunk(
                VaultCrypto.masterKeySpec(masterKey), meta.verifierIv, meta.verifier, AAD_VERIFIER)
            MessageDigest.isEqual(plain, VERIFIER_PLAIN)
        } catch (e: Exception) {
            false
        }
        if (!verified || masterKey.size != VaultCrypto.KEY_BYTES) {
            masterKey.fill(0)
            registerFailureLocked(meta, now)
            throw WrongPinException(meta.failedAttempts, meta.lockUntilMs)
        }
        if (meta.failedAttempts != 0 || meta.lockUntilMs != 0L) {
            meta.failedAttempts = 0
            meta.lockUntilMs = 0L
            writeMeta(meta)
        }
        return masterKey
    }

    private fun registerFailureLocked(meta: Meta, now: Long) {
        meta.failedAttempts += 1
        val lockout = VaultCrypto.lockoutMsFor(meta.failedAttempts)
        meta.lockUntilMs = if (lockout > 0) now + lockout else 0L
        writeMeta(meta)
    }

    private fun readMeta(): Meta? {
        if (!metaFile.isFile) return null
        return try {
            val json = JSONObject(metaFile.readText(Charsets.UTF_8))
            val decoder = Base64.getDecoder()
            Meta(
                salt = decoder.decode(json.getString("salt")),
                iterations = json.getInt("iterations"),
                wrappedKeyIv = decoder.decode(json.getString("wrappedKeyIv")),
                wrappedKey = decoder.decode(json.getString("wrappedKey")),
                verifierIv = decoder.decode(json.getString("verifierIv")),
                verifier = decoder.decode(json.getString("verifier")),
                failedAttempts = json.optInt("failedAttempts", 0),
                lockUntilMs = json.optLong("lockUntilMs", 0L),
                createdAt = json.optLong("createdAt", 0L)
            )
        } catch (e: Exception) {
            AppLog.e(TAG, "خواندن vault.meta ناموفق بود", e)
            null
        }
    }

    /** نوشتن اتمیک vault.meta: فایل موقت + fsync + rename */
    private fun writeMeta(meta: Meta) {
        ensureDir()
        val encoder = Base64.getEncoder()
        val json = JSONObject()
            .put("version", 1)
            .put("salt", encoder.encodeToString(meta.salt))
            .put("iterations", meta.iterations)
            .put("wrappedKeyIv", encoder.encodeToString(meta.wrappedKeyIv))
            .put("wrappedKey", encoder.encodeToString(meta.wrappedKey))
            .put("verifierIv", encoder.encodeToString(meta.verifierIv))
            .put("verifier", encoder.encodeToString(meta.verifier))
            .put("failedAttempts", meta.failedAttempts)
            .put("lockUntilMs", meta.lockUntilMs)
            .put("createdAt", meta.createdAt)
        writeAtomically(metaFile, json.toString().toByteArray(Charsets.UTF_8))
    }

    private fun readIndex(key: SecretKeySpec): List<VaultItem> {
        if (!indexFile.isFile) return emptyList()
        val bytes = indexFile.readBytes()
        if (bytes.size < VaultCrypto.IV_BYTES + VaultFormat.TAG_BYTES)
            throw VaultException("فهرست گاوصندوق خراب است")
        val iv = bytes.copyOfRange(0, VaultCrypto.IV_BYTES)
        val ciphertext = bytes.copyOfRange(VaultCrypto.IV_BYTES, bytes.size)
        val plain = try {
            VaultCrypto.decryptChunk(key, iv, ciphertext, AAD_INDEX)
        } catch (e: Exception) {
            throw VaultException("فهرست گاوصندوق خوانده نشد", e)
        }
        val array = JSONArray(String(plain, Charsets.UTF_8))
        plain.fill(0)
        val items = mutableListOf<VaultItem>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            items.add(VaultItem(
                id = o.optString("id"),
                name = o.optString("name"),
                mime = o.optString("mime", "video/*"),
                size = o.optLong("size"),
                durationMs = o.optLong("durationMs"),
                addedAt = o.optLong("addedAt"),
                fileName = o.optString("fileName")
            ))
        }
        return items.filter { it.id.isNotBlank() && it.fileName.isNotBlank() }
    }

    /** نوشتن اتمیک فهرست رمزنگاری‌شده: [IV ‏۱۲ بایت][متن رمزی + تگ] */
    private fun writeIndex(key: SecretKeySpec, items: List<VaultItem>) {
        ensureDir()
        val array = JSONArray()
        for (item in items) {
            array.put(JSONObject()
                .put("id", item.id)
                .put("name", item.name)
                .put("mime", item.mime)
                .put("size", item.size)
                .put("durationMs", item.durationMs)
                .put("addedAt", item.addedAt)
                .put("fileName", item.fileName))
        }
        val plain = array.toString().toByteArray(Charsets.UTF_8)
        val sealed = VaultCrypto.encryptChunk(key, plain, AAD_INDEX)
        plain.fill(0)
        writeAtomically(indexFile, sealed.iv + sealed.ciphertext)
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.flush()
            out.channel.force(true)
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    private fun querySize(uri: Uri): Long = try {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else -1L
            } ?: -1L
    } catch (e: Exception) {
        -1L
    }
}

/**
 * DataSource مدیا۳ برای vault://<id>: seek آزاد، رمزگشایی تکه‌به‌تکه و
 * کش فقط یک تکهٔ متن ساده در حافظه. کلید در لحظهٔ [open] از نشست گرفته
 * می‌شود؛ قفل‌شدن نشست وسط پخش، بازکردن‌های بعدی را می‌بندد ولی همین
 * نمونهٔ باز تا [close] با کلید گرفته‌شده ادامه می‌دهد.
 */
class VaultDataSource(private val store: VaultStore) : DataSource {
    private var uri: Uri? = null
    private var raf: RandomAccessFile? = null
    private var key: SecretKeySpec? = null
    private var item: VaultItem? = null
    private var header: VaultFormat.Header? = null
    private var position: Long = 0
    private var remaining: Long = 0
    private var cachedChunkIndex: Long = -1
    private var cachedPlain: ByteArray? = null

    override fun open(dataSpec: DataSpec): Long {
        close()
        val specUri = dataSpec.uri
        if (specUri.scheme != VaultStore.SCHEME)
            throw IOException("نشانی گاوصندوق نامعتبر است")
        val id = specUri.host?.takeIf { it.isNotBlank() }
            ?: specUri.lastPathSegment?.takeIf { it.isNotBlank() }
            ?: throw IOException("شناسهٔ ویدیوی گاوصندوق در نشانی نیست")
        val sessionKey = VaultSession.key ?: throw IOException("گاوصندوق قفل است")
        val found = store.itemById(id) ?: throw IOException("ویدیوی گاوصندوق پیدا نشد")
        val file = try {
            store.fileFor(found)
        } catch (e: Exception) {
            throw IOException("فایل گاوصندوق نامعتبر است", e)
        }
        val opened = RandomAccessFile(file, "r")
        try {
            val parsed = VaultFormat.readHeader(opened)
            if (parsed.plainSize != found.size)
                throw IOException("حجم فایل گاوصندوق با فهرست ناهماهنگ است")
            if (dataSpec.position < 0 || dataSpec.position > parsed.plainSize)
                throw IOException("موقعیت خواندن بیرون از فایل گاوصندوق است")
            uri = specUri
            raf = opened
            key = sessionKey
            item = found
            header = parsed
            position = dataSpec.position
            remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong())
                parsed.plainSize - position
            else minOf(dataSpec.length, parsed.plainSize - position)
            cachedChunkIndex = -1
            cachedPlain = null
            return remaining
        } catch (e: Exception) {
            try { opened.close() } catch (_: Exception) { /* نادیده */ }
            throw if (e is IOException) e else IOException("بازکردن ویدیوی گاوصندوق ناموفق بود", e)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining <= 0) return C.RESULT_END_OF_INPUT
        val currentHeader = header ?: throw IOException("منبع دادهٔ گاوصندوق باز نیست")
        val currentRaf = raf ?: throw IOException("منبع دادهٔ گاوصندوق باز نیست")
        val currentKey = key ?: throw IOException("گاوصندوق قفل است")
        val currentItem = item ?: throw IOException("منبع دادهٔ گاوصندوق باز نیست")
        val chunkIndex = position / currentHeader.chunkSize
        if (chunkIndex != cachedChunkIndex || cachedPlain == null) {
            cachedPlain?.fill(0)
            cachedPlain = VaultFormat.decryptChunkAt(currentKey, currentItem.id, currentRaf,
                chunkIndex, currentHeader.chunkSize, currentHeader.plainSize)
            cachedChunkIndex = chunkIndex
        }
        val plain = cachedPlain!!
        val within = (position % currentHeader.chunkSize).toInt()
        val available = plain.size - within
        if (available <= 0) return C.RESULT_END_OF_INPUT
        val toCopy = minOf(length, available,
            remaining.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        System.arraycopy(plain, within, buffer, offset, toCopy)
        position += toCopy
        remaining -= toCopy
        return toCopy
    }

    override fun getUri(): Uri? = uri

    override fun addTransferListener(transferListener: TransferListener) {
        // عمداً بدون عملیات: خواندن محلی و سریع است و رویداد انتقال لازم ندارد
    }

    override fun close() {
        cachedPlain?.fill(0)
        cachedPlain = null
        cachedChunkIndex = -1
        try { raf?.close() } catch (_: Exception) { /* نادیده */ }
        raf = null
        key = null
        item = null
        header = null
        position = 0
        remaining = 0
    }
}

/**
 * DataSource مسیریاب برای یکپارچه‌سازی پلیر: نشانی‌های vault:// به
 * گاوصندوق و بقیه به [fallback] می‌روند تا یک DefaultMediaSourceFactory
 * هم فایل/استریم معمولی و هم ویدیوی گاوصندوق را پخش کند.
 */
class VaultRoutingDataSource(
    private val fallback: DataSource,
    private val vault: DataSource
) : DataSource {
    private var active: DataSource? = null

    override fun open(dataSpec: DataSpec): Long {
        active = if (dataSpec.uri.scheme == VaultStore.SCHEME) vault else fallback
        return active!!.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        (active ?: fallback).read(buffer, offset, length)

    override fun getUri(): Uri? = (active ?: fallback).uri

    override fun addTransferListener(transferListener: TransferListener) {
        fallback.addTransferListener(transferListener)
        vault.addTransferListener(transferListener)
    }

    override fun getResponseHeaders(): Map<String, List<String>> =
        (active ?: fallback).responseHeaders

    override fun close() {
        try { fallback.close() } finally { vault.close() }
        active = null
    }
}

/** کارخانهٔ مسیریاب آماده برای PlayerActivity: vault:// ← گاوصندوق، بقیه ← [fallback] */
fun vaultRoutingDataSourceFactory(ctx: Context, fallback: DataSource.Factory): DataSource.Factory =
    DataSource.Factory {
        VaultRoutingDataSource(fallback.createDataSource(),
            VaultStore(ctx).openDataSourceFactory().createDataSource())
    }
