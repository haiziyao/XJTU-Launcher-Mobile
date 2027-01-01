package cn.xjtu.launcher.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

internal val selectionActions = setOf("terms", "window", "progress", "timetable", "elective",
    "recommended", "count", "directory", "detail", "history")

internal fun selectionMessage(body: String): JSONObject? {
    if (body.length !in 2..1_501_024) return null
    val obj = runCatching { JSONObject(body) }.getOrNull() ?: return null
    if (obj.optInt("serial") <= 0) return null
    val action = obj.optString("action")
    if (action in selectionActions || action == "exit") return obj.takeIf { body.length <= 2048 }
    if (action != "read" && action != "save") return null
    val limit = when (obj.optString("key")) {
        "wishes" -> 131_072
        "roster" -> 1_500_000
        else -> return null
    }
    if (action == "save" && (obj.opt("value") !is String || obj.getString("value").length > limit)) return null
    return obj
}

// Use separate keys for each account and academic identity. Never share storage with community pages.
// The authenticated data also bind the blob to its slot, so a saved roster cannot replace someone's plan.
internal class SelectionStorage(
    private val directory: File,
    owner: String,
    private val key: (String, Boolean) -> SecretKey
) {
    constructor(context: Context, owner: String) : this(context.noBackupFilesDir, owner, ::selectionKey)

    private val alias = "selection-v1-" + MessageDigest.getInstance("SHA-256")
        .digest(owner.toByteArray()).joinToString("") { "%02x".format(it) }
    init { require(owner.isNotBlank()) }

    fun access(message: JSONObject): JSONObject = synchronized(lock) {
        val name = message.getString("key")
        require(name == "wishes" || name == "roster")
        val file = File(directory, "$alias-$name")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val result = JSONObject()
        when (message.getString("action")) {
            "read" -> {
                // An inaccessible file must not be reported as a new empty slot.
                val data = if (Files.notExists(file.toPath())) "" else {
                    require(file.length() in 28..2_000_000L)
                    val bytes = file.readBytes()
                    cipher.init(Cipher.DECRYPT_MODE, key(alias, false), GCMParameterSpec(128, bytes, 0, 12))
                    cipher.updateAAD(file.name.toByteArray())
                    cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
                }
                result.put("value", data)
            }
            "save" -> {
                val data = message.getString("value").toByteArray()
                require(data.size <= 1_900_000)
                cipher.init(Cipher.ENCRYPT_MODE, key(alias, true))
                require(cipher.iv.size == 12)
                cipher.updateAAD(file.name.toByteArray())
                val sealed = cipher.iv + cipher.doFinal(data)
                val tmp = File(directory, file.name + ".tmp")
                tmp.outputStream().use { it.write(sealed); it.fd.sync() }
                Files.move(tmp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            }
            else -> error("Unknown local selection operation")
        }
        JSONObject().put("status", "ok").put("data", result)
    }

    private companion object { val lock = Any() }
}

private fun selectionKey(alias: String, create: Boolean): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (store.getKey(alias, null) as? SecretKey)?.let { return it }
    check(create)
    val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
    generator.init(KeyGenParameterSpec.Builder(alias,
        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256).build())
    return generator.generateKey()
}
