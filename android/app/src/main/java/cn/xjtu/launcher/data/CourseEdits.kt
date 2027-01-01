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
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONArray

data class Course(val title: String, val room: String, val date: LocalDate, val start: Int, val end: Int)

// No original means a local addition. A null replacement hides one school lesson.
internal data class CourseChange(val original: Course?, val replacement: Course?, val seriesId: String? = null)

internal fun appendCourses(changes: List<CourseChange>, additions: List<Course>): List<CourseChange> {
    val seen = changes.mapNotNullTo(hashSetOf()) { it.replacement }
    val fresh = additions.filter { seen.add(it) }
    if (fresh.isEmpty()) return changes
    val seriesId = if (fresh.size > 1) UUID.randomUUID().toString() else null
    return changes + fresh.map { CourseChange(null, it, seriesId) }
}

internal fun editedCourses(source: List<Course>, changes: List<CourseChange>): List<Course> {
    val hidden = changes.mapNotNull { it.original }.toSet()
    return (source.filterNot { it in hidden } + changes.mapNotNull { it.replacement })
        .distinct().sortedWith(compareBy({ it.date }, { it.start }))
}

internal fun revise(changes: List<CourseChange>, old: Course?, new: Course?): List<CourseChange> {
    if (old == new || (new != null && changes.any { it.replacement == new })) return changes
    val previous = old?.let { value -> changes.find { it.replacement == value } }
    val original = if (previous == null) old else previous.original
    val remaining = changes.filterNot { it == previous }
    return if (new == original) remaining else remaining + CourseChange(original, new, previous?.seriesId)
}

private fun CourseChange.checked(): CourseChange {
    require(original != null || replacement != null)
    require(seriesId == null || (original == null && seriesId.isNotBlank() && seriesId.length <= 64))
    for (course in listOfNotNull(original, replacement)) {
        require(course.start in 1..course.end && course.end <= 16)
    }
    return this
}

internal fun encodeChanges(changes: List<CourseChange>): String {
    fun pack(c: Course?) = if (c == null) JSONArray() else
        JSONArray(listOf(c.title, c.room, c.date.toString(), c.start, c.end))
    val out = JSONArray()
    changes.forEach {
        it.checked()
        val row = JSONArray().put(pack(it.original)).put(pack(it.replacement))
        // Keep the original pair for individual edits, including hidden school lessons.
        it.seriesId?.let { id -> row.put(id) }
        out.put(row)
    }
    return out.toString()
}

internal fun decodeChanges(data: String): List<CourseChange> {
    fun unpack(a: JSONArray): Course? {
        if (a.length() == 0) return null
        require(a.length() == 5)
        return Course(a.get(0) as String, a.get(1) as String, LocalDate.parse(a.get(2) as String),
            a.get(3) as Int, a.get(4) as Int)
    }
    val rows = JSONArray(data)
    return List(rows.length()) { i ->
        val pair = rows.getJSONArray(i)
        require(pair.length() in 2..3)
        val id = if (pair.length() == 3) pair.get(2) as String else null
        CourseChange(unpack(pair.getJSONArray(0)), unpack(pair.getJSONArray(1)), id).checked()
    }
}

private class CoursePreferences(context: Context, account: String) {
    private val prefs = context.getSharedPreferences("course-edits", Context.MODE_PRIVATE)
    private val alias = "courses-" + Base64.encodeToString(
        MessageDigest.getInstance("SHA-256").digest(account.toByteArray()), Base64.NO_WRAP or Base64.URL_SAFE)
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

    fun read(): String? {
        val stored = prefs.getString(alias, null) ?: return null
        val bytes = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes, 0, 12))
        return String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }

    fun write(data: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        check(cipher.iv.size == 12)
        val encrypted = cipher.iv + cipher.doFinal(data.toByteArray())
        val previous = prefs.getString(alias, null)
        if (!prefs.edit().putString(alias, Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit()) {
            // commit() updates the in-process preference map even on a disk failure.
            prefs.edit().putString(alias, previous).commit()
            error("Could not persist course edits")
        }
    }
}

class CourseEdits internal constructor(private val read: () -> String?, private val write: (String) -> Unit) {
    private constructor(store: CoursePreferences) : this(store::read, store::write)
    internal constructor(context: Context, account: String) : this(CoursePreferences(context, account))

    internal var changes by mutableStateOf(emptyList<CourseChange>())
        private set
    internal var ready by mutableStateOf(false)
        private set
    internal var error by mutableStateOf<String?>(null)
        private set
    internal var saving by mutableStateOf(false)
        private set

    fun apply(courses: List<Course>) = editedCourses(courses, changes)

    internal suspend fun load() {
        try {
            changes = withContext(Dispatchers.IO) {
                read()?.let(::decodeChanges).orEmpty()
            }
            error = null
            ready = true
        } catch (_: Exception) {
            ready = false
            error = "本地修改无法读取，已保留原文件。"
        }
    }

    internal suspend fun save(next: List<CourseChange>): Boolean {
        if (!ready || saving) return false
        saving = true
        return try {
            val snapshot = next.toList()
            // A dismissed sheet must not cancel publication after the disk commit.
            withContext(NonCancellable) {
                withContext(Dispatchers.IO) { write(encodeChanges(snapshot)) }
                changes = snapshot
                error = null
            }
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
