package com.jamonete.coquus.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Dónde se guarda la sesión. */
interface Vault {
    fun read(): String?

    /** Al volver, ya está en el disco. */
    fun write(value: String?)
}

/**
 * La sesión, cifrada con AES-GCM y una clave del Android Keystore que no sale del dispositivo. Va en
 * unas preferencias privadas que no entran en las copias de seguridad.
 */
class SecureStore(context: Context) : Vault {
    private val prefs = context.getSharedPreferences("secure", Context.MODE_PRIVATE)

    override fun write(value: String?) {
        val packed = value?.let {
            val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
            Base64.encodeToString(cipher.iv + cipher.doFinal(it.encodeToByteArray()), Base64.NO_WRAP)
        }
        prefs.edit(commit = true) { putString(NAME, packed) }
    }

    /** Lo que no se pueda descifrar (la clave se pierde al restablecer el Keystore) es como no tener sesión. */
    override fun read(): String? = prefs.getString(NAME, null)?.let { saved ->
        runCatching {
            val packed = Base64.decode(saved, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, packed, 0, IV_SIZE))
            cipher.doFinal(packed, IV_SIZE, packed.size - IV_SIZE).decodeToString()
        }.getOrNull()
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply { init(spec) }.generateKey()
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "recetas-session"
        const val NAME = "session"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}
