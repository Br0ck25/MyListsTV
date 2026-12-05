package tv.myliststv.launcher.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.content.Context
import android.util.Base64
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Wraps secrets (addon links that carry debrid keys, the backup recovery code) with a key that lives in the
 * Android Keystore and never leaves it, so a copy of the app's files cannot be read elsewhere.
 * A stored value starts with "enc1:" when wrapped. A plain value (from before this existed, or on a box whose Keystore
 * does not work) still reads fine and is wrapped the next time it is saved.
 */
object Secure {
    private const val ALIAS = "myliststv_secrets"
    private const val PREFIX = "enc1:"

    /** Where the key comes from. Replaced in tests, because there is no Keystore off a device. */
    internal var keyProvider: () -> SecretKey? = { keystoreKey() }
        set(v) { field = v; opened.evictAll() }

    /**
     * Values already opened, by their stored text. The Keystore is slow on a cheap box and some secrets (the account link) are read
     * many times, some on the main thread. A stored text never changes meaning (a new value is wrapped with a fresh iv), so nothing goes stale.
     */
    private val opened = object : android.util.LruCache<String, String>(256 * 1024) {
        override fun sizeOf(key: String, value: String) = (key.length + value.length) * 2   // bytes, roughly
    }

    private fun keystoreKey(): SecretKey? = try {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    } catch (_: Throwable) { null }

    /** Encrypts [plain]. If anything about the Keystore misbehaves (some cheap boxes have broken ones), returns it unchanged rather than risk losing it. */
    fun wrap(plain: String): String {
        if (plain.isEmpty()) return plain
        return try {
            val key = keyProvider() ?: return plain
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
            val stored = PREFIX + Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray()), Base64.NO_WRAP)
            if (unwrap(stored) == plain) stored else plain       // only keep it wrapped if it demonstrably reads back
        } catch (_: Throwable) { plain }
    }

    /** True for a stored value that should be wrapped but is not yet. Lets start-up skip the Keystore when everything is already wrapped. */
    fun needsWrap(stored: String?) = !stored.isNullOrEmpty() && !stored.startsWith(PREFIX)

    private fun open(stored: String): String? {
        return try {
            val b = Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, keyProvider() ?: return null, GCMParameterSpec(128, b.copyOfRange(0, 12))) }
            String(c.doFinal(b, 12, b.size - 12))
        } catch (_: Throwable) { null }
    }

    /** The original text, or null if a wrapped value cannot be opened (key lost). */
    fun unwrap(stored: String): String? {
        if (!stored.startsWith(PREFIX)) return stored
        return opened.get(stored) ?: open(stored)?.also { opened.put(stored, it) }
    }

    // ---- Files

    /*
     * A big file that holds secrets (a downloaded IPTV playlist: every channel link in it carries the login) is too big to wrap through the Keystore, so it is
     * encrypted with an AES key of its own, and that key is kept wrapped like any other secret. AES-CTR streams both ways, so a file of many megabytes is never
     * held in memory twice (GCM decryption on Android keeps the whole file until its end). A file is "ML1", 8 bytes naming its key, a 16-byte iv, then the data.
     */
    private val FILE_MAGIC = "ML1".toByteArray()
    @Volatile private var fileKey: SecretKey? = null

    @Synchronized private fun fileKey(): SecretKey = fileKey ?: run {
        val sp = tv.myliststv.launcher.App.instance.getSharedPreferences("secure", Context.MODE_PRIVATE)
        sp.getString("fileKey", null)?.let { unwrap(it) }?.let { SecretKeySpec(Base64.decode(it, Base64.NO_WRAP), "AES") }
            ?: SecretKeySpec(ByteArray(32).also { SecureRandom().nextBytes(it) }, "AES").also { sp.edit().putString("fileKey", wrap(Base64.encodeToString(it.encoded, Base64.NO_WRAP))).apply() }
    }.also { fileKey = it }

    /** Forgets the file key held in memory (tests; it is read again, or made new if the Keystore can no longer open it). */
    internal fun forgetFileKey() { fileKey = null }

    private fun keyId(k: SecretKey) = MessageDigest.getInstance("SHA-256").digest(k.encoded).copyOf(8)
    private fun fileCipher(mode: Int, k: SecretKey, iv: ByteArray) = Cipher.getInstance("AES/CTR/NoPadding").apply { init(mode, k, IvParameterSpec(iv)) }

    /** Writes [to] encrypted: what [write] puts in the stream never reaches the disk as it is. */
    fun writeFile(to: File, write: (OutputStream) -> Unit) {
        val k = fileKey(); val iv = ByteArray(16).also { SecureRandom().nextBytes(it) }
        to.outputStream().buffered().use { o ->
            o.write(FILE_MAGIC); o.write(keyId(k)); o.write(iv)
            CipherOutputStream(o, fileCipher(Cipher.ENCRYPT_MODE, k, iv)).use(write)
        }
    }

    /** Opens a file made by [writeFile]. Null when it is not one (an older plain copy); IOException when its key is gone (fetch it again). */
    fun readFile(f: File): InputStream? {
        val i = java.io.DataInputStream(f.inputStream().buffered())
        try {
            val head = ByteArray(FILE_MAGIC.size + 8 + 16)
            if (f.length() < head.size) { i.close(); return null }
            i.readFully(head)
            if (!head.copyOf(FILE_MAGIC.size).contentEquals(FILE_MAGIC)) { i.close(); return null }
            val k = fileKey()
            if (!head.copyOfRange(FILE_MAGIC.size, FILE_MAGIC.size + 8).contentEquals(keyId(k))) throw IOException("written with a key this box no longer has")
            return CipherInputStream(i, fileCipher(Cipher.DECRYPT_MODE, k, head.copyOfRange(FILE_MAGIC.size + 8, head.size)))
        } catch (e: Exception) { i.close(); throw e as? IOException ?: IOException(e) }
    }
}
