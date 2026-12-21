package cn.xjtu.launcher.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.security.KeyStore
import java.security.MessageDigest
import java.time.LocalDate
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

data class Course(val title: String, val room: String, val date: LocalDate, val start: Int, val end: Int)

// No original means a local addition. A null replacement hides one school lesson.
internal data class CourseChange(val original: Course?, val replacement: Course?)

internal fun editedCourses(source: List<Course>, changes: List<CourseChange>): List<Course> {
    val hidden = changes.mapNotNull { it.original }.toSet()
    return (source.filterNot { it in hidden } + changes.mapNotNull { it.replacement })
        .distinct().sortedWith(compareBy({ it.date }, { it.start }))
}

internal fun revise(changes: List<CourseChange>, old: Course?, new: Course?): List<CourseChange> {
    val previous = old?.let { value -> changes.find { it.replacement == value } }
    val original = if (previous == null) old else previous.original
    val remaining = changes.filterNot { it == previous }
    return if (new == original) remaining else remaining + CourseChange(original, new)
}

internal fun encodeChanges(changes: List<CourseChange>): String {
    fun pack(c: Course?) = if (c == null) JSONArray() else
        JSONArray(listOf(c.title, c.room, c.date.toString(), c.start, c.end))
    val out = JSONArray()
    changes.forEach { out.put(JSONArray().put(pack(it.original)).put(pack(it.replacement))) }
    return out.toString()
}

internal fun decodeChanges(data: String): List<CourseChange> {
    fun unpack(a: JSONArray) = if (a.length() == 0) null else
        Course(a.getString(0), a.getString(1), LocalDate.parse(a.getString(2)), a.getInt(3), a.getInt(4))
    val rows = JSONArray(data)
    return List(rows.length()) { i ->
        val pair = rows.getJSONArray(i)
        CourseChange(unpack(pair.getJSONArray(0)), unpack(pair.getJSONArray(1)))
    }
}

class CourseEdits internal constructor(context: Context, account: String) {
    private val prefs = context.getSharedPreferences("course-edits", Context.MODE_PRIVATE)
    private val alias = "courses-" + Base64.encodeToString(
        MessageDigest.getInstance("SHA-256").digest(account.toByteArray()), Base64.NO_WRAP or Base64.URL_SAFE)
    internal var changes by mutableStateOf(emptyList<CourseChange>())
        private set
    internal var ready by mutableStateOf(false)
        private set
    internal var error by mutableStateOf<String?>(null)
        private set
    internal var saving by mutableStateOf(false)
        private set

    fun apply(courses: List<Course>) = editedCourses(courses, changes)

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create)
        val generator = KeyGenerator.getInstance("AES", "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return generator.generateKey()
    }

    internal suspend fun load() {
        try {
            changes = withContext(Dispatchers.IO) {
                val stored = prefs.getString(alias, null) ?: return@withContext emptyList<CourseChange>()
                val bytes = Base64.decode(stored, Base64.NO_WRAP)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes, 0, 12))
                decodeChanges(String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8))
            }
            ready = true
        } catch (_: Exception) {
            error = "本地修改无法读取，已保留原文件。"
        }
    }

    internal suspend fun save(next: List<CourseChange>): Boolean {
        if (!ready || saving) return false
        saving = true
        return try {
            withContext(Dispatchers.IO) {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, key(true))
                check(cipher.iv.size == 12)
                val encrypted = cipher.iv + cipher.doFinal(encodeChanges(next).toByteArray())
                check(prefs.edit().putString(alias, Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit())
            }
            changes = next
            error = null
            true
        } catch (_: Exception) {
            error = "未能保存本地修改，请重试。"
            false
        } finally {
            saving = false
        }
    }
}

@Composable
fun rememberCourseEdits(accountKey: String): CourseEdits {
    val context = LocalContext.current.applicationContext
    val edits = remember(accountKey) { CourseEdits(context, accountKey) }
    LaunchedEffect(edits) { if (accountKey.isNotBlank()) edits.load() }
    return edits
}
