package com.sawaransh.lilacnotes.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class PairingStore(context: Context, private val alias: String = "LilacNotes.pairing.v1") {
    private val legacy = File(context.noBackupFilesDir,"desktop.json")
    private val file = AtomicFile(File(context.noBackupFilesDir,"pairing.enc"))
    private val store by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }
    private var cached: String? = null

    @Synchronized fun save(config: String) {
        val key = store.getKey(alias,null) as? SecretKey ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key)
        require(cipher.iv.size == 12)
        val bytes = cipher.iv + cipher.doFinal(config.toByteArray())
        val out = file.startWrite()
        try { out.write(bytes); file.finishWrite(out) }
        catch (e: Exception) { file.failWrite(out); throw e }
        cached = config
        legacy.delete()
    }

    @Synchronized fun read(): String {
        cached?.let { return it }
        if (!file.baseFile.exists()) {
            if (!legacy.exists()) return ""
            return legacy.readText().also { Pairing(it); save(it) }
        }
        val bytes = file.readFully()
        require(bytes.size >= 28)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,store.getKey(alias,null),GCMParameterSpec(128,bytes,0,12))
        return String(cipher.doFinal(bytes,12,bytes.size-12),Charsets.UTF_8).also { cached = it }
    }

    @Synchronized fun clear() {
        cached = null
        file.delete()
        legacy.delete()
        store.deleteEntry(alias)
    }
}
