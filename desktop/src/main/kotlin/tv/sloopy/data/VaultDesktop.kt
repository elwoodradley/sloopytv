package tv.sloopy.data

import android.content.Context
import tv.sloopy.SloopyApp
import tv.sloopy.TLog
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Secret storage for the desktop.
 *
 * One AES-256-GCM key encrypts every value (fresh random IV each time) into files under the
 * app's private data folder, the same file format as the Android vault. The key itself lives in
 * the desktop keyring (Secret Service: GNOME Keyring, KWallet) through `secret-tool`, so it is
 * locked with the user's login. Without a keyring the key goes in a 0600 file beside the vault,
 * which is as strong as the user's home folder and no stronger.
 *
 * If the key was put in the keyring and the keyring is unavailable later (locked, not running),
 * the vault reads as empty and refuses writes; it never makes a new key over the old one, which
 * would orphan every stored login.
 */
class Vault(context: Context) {
    private val dir = File(context.filesDir, "vault").apply { mkdirs(); SloopyApp.private(this) }
    private val keyFile = File(dir, "key")
    private val inKeyring = File(dir, "key-in-keyring")

    @Volatile private var cached: SecretKey? = null

    @Synchronized
    private fun key(): SecretKey? {
        cached?.let { return it }
        val k = loadKey() ?: return null
        cached = k
        return k
    }

    private fun loadKey(): SecretKey? {
        // Isolated debug profiles must never access the user's production Keychain entry.
        val isolated = tv.sloopy.BuildConfig.DEBUG && !System.getenv("XDG_DATA_HOME").isNullOrBlank()
        if (com.sun.jna.Platform.isMac() && !isolated && !keyFile.exists()) {
            val candidate = if (inKeyring.exists()) null else ByteArray(32).also { SecureRandom().nextBytes(it) }
            val raw = MacKeychain.loadOrCreate(candidate) ?: return null
            if (!inKeyring.exists()) inKeyring.writeText("macOS Keychain · tv.sloopy.desktop")
            return SecretKeySpec(raw, "AES")
        }
        if (inKeyring.exists()) {
            val b64 = Keyring.lookup() ?: run { TLog.w { "vault key is in the keyring and the keyring did not answer" }; return null }
            return SecretKeySpec(java.util.Base64.getDecoder().decode(b64.trim()), "AES")
        }
        if (keyFile.exists()) return SecretKeySpec(java.util.Base64.getDecoder().decode(keyFile.readText().trim()), "AES")
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val b64 = java.util.Base64.getEncoder().encodeToString(raw)
        if (!isolated && Keyring.store(b64) && Keyring.lookup()?.trim() == b64) {
            inKeyring.writeText("SloopyTV's vault key is in the desktop keyring (service tv.sloopy, key vault.v1).\n")
        } else {
            keyFile.writeText(b64); SloopyApp.private(keyFile)
        }
        return SecretKeySpec(raw, "AES")
    }

    @Synchronized
    fun put(name: String, plain: ByteArray) {
        val key = key() ?: throw java.io.IOException("The desktop keyring is locked; unlock it and try again")
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ct = cipher.doFinal(plain)
        val tmp = File(dir, "$name.tmp")
        tmp.outputStream().use { it.write(iv.size); it.write(iv); it.write(ct) }
        SloopyApp.private(tmp)
        java.nio.file.Files.move(tmp.toPath(), File(dir, "$name.bin").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    }

    @Synchronized
    fun get(name: String): ByteArray? {
        val f = File(dir, "$name.bin")
        if (!f.exists()) return null
        val key = key() ?: return null
        return try {
            val bytes = f.readBytes()
            val ivLen = bytes[0].toInt()
            val iv = bytes.copyOfRange(1, 1 + ivLen)
            val ct = bytes.copyOfRange(1 + ivLen, bytes.size)
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            cipher.doFinal(ct)
        } catch (e: AEADBadTagException) {
            // Keep the file intact in case the original key becomes available again.
            null
        } catch (e: Exception) {
            null
        }
    }

    @Synchronized
    fun remove(name: String) { File(dir, "$name.bin").delete() }

    fun putString(name: String, value: String) = put(name, value.toByteArray(Charsets.UTF_8))
    fun getString(name: String): String? = get(name)?.toString(Charsets.UTF_8)

    companion object {
        private const val TRANSFORM = "AES/GCM/NoPadding"

        /** Salted, iterated hash for the parental PIN (same as Android). */
        fun hashPin(pin: String, salt: ByteArray): ByteArray {
            val md = MessageDigest.getInstance("SHA-256")
            var h = md.digest(salt + pin.toByteArray())
            repeat(20_000) { md.reset(); h = md.digest(h + salt) }
            return h
        }

        fun newSalt(): ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }
    }
}

/** The desktop keyring through libsecret's `secret-tool`. The secret goes over stdin, never argv. */
private object Keyring {
    private val attrs = arrayOf("service", "tv.sloopy", "key", "vault.v1")

    private fun tool(): String? = listOf("/usr/bin/secret-tool", "/bin/secret-tool", "/usr/local/bin/secret-tool").firstOrNull { File(it).canExecute() }

    fun lookup(): String? {
        val t = tool() ?: return null
        return runCatching {
            val p = ProcessBuilder(t, "lookup", *attrs).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            p.outputStream.close()
            val out = p.inputStream.bufferedReader().readText()
            if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); return null }
            out.takeIf { p.exitValue() == 0 && it.isNotBlank() }
        }.getOrNull()
    }

    fun store(secret: String): Boolean {
        val t = tool() ?: return false
        return runCatching {
            val p = ProcessBuilder(t, "store", "--label=SloopyTV vault key", *attrs).redirectError(ProcessBuilder.Redirect.DISCARD).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            p.outputStream.use { it.write(secret.toByteArray()) }
            if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); return false }
            p.exitValue() == 0
        }.getOrDefault(false)
    }
}
