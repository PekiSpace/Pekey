package cz.pekey

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Šifrovaná záloha Pekey: heslo zálohy → PBKDF2-SHA256 → AES-256-GCM. Heslo se nikam neukládá. */
object BackupCrypto {
    private val MAGIC = "PEKEYBAK1\n".toByteArray(Charsets.US_ASCII)
    private const val SALT = 16
    private const val IV = 12
    private const val ROUNDS = 210_000

    fun isEncrypted(data: ByteArray): Boolean =
        data.size > MAGIC.size + SALT + IV && MAGIC.indices.all { data[it] == MAGIC[it] }

    fun encrypt(plain: ByteArray, password: String): ByteArray {
        val salt = ByteArray(SALT).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(password, salt))
        return MAGIC + salt + c.iv + c.doFinal(plain)
    }

    /** Špatné heslo nebo poškozený soubor = výjimka. */
    fun decrypt(data: ByteArray, password: String): ByteArray {
        val s = MAGIC.size
        val salt = data.copyOfRange(s, s + SALT)
        val iv = data.copyOfRange(s + SALT, s + SALT + IV)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
        val start = s + SALT + IV
        return c.doFinal(data, start, data.size - start)
    }

    private fun key(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, ROUNDS, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
