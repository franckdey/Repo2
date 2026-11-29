package fr.fdscan.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Every exported document is kept here for 10 days, saved to a folder or not,
 * so it can be re-sent, printed, saved or re-edited later (see [SourcePages]). Older ones are purged automatically.
 */
data class RecentDoc(
    val dir: File,
    val name: String,
    val createdAt: Long,
    val pageCount: Int,
    val files: List<File>,
    val savedTo: String?,
    val emailed: Boolean,
    val printed: Boolean,
) {
    val thumbnail: File get() = File(dir, "thumb.jpg")
    val pdf: File? get() = files.firstOrNull { it.extension.equals("pdf", ignoreCase = true) }
    val word: File? get() = files.firstOrNull { it.extension.equals("docx", ignoreCase = true) }
    val excel: File? get() = files.firstOrNull { it.extension.equals("xlsx", ignoreCase = true) }
    val expiresAt: Long get() = createdAt + RecentRepository.RETENTION_MS
    /** Photos d'origine gardées : le document peut être rouvert pour reprendre le cadrage. */
    val editable: Boolean get() = SourcePages.exists(dir)
}

class RecentRepository(context: Context) {
    private val root = File(context.filesDir, "recent").apply { mkdirs() }

    fun newDir(): File = File(root, System.currentTimeMillis().toString()).apply { mkdirs() }

    fun list(): List<RecentDoc> {
        purge()
        return root.listFiles().orEmpty().mapNotNull { read(it) }.sortedByDescending { it.createdAt }
    }

    fun read(dir: File): RecentDoc? = runCatching {
        val j = JSONObject(File(dir, "meta.json").readText())
        val files = j.getJSONArray("files").let { a -> (0 until a.length()).map { File(dir, a.getString(it)) } }.filter { it.exists() }
        RecentDoc(
            dir = dir,
            name = j.getString("name"),
            createdAt = j.getLong("createdAt"),
            pageCount = j.optInt("pages", 1),
            files = files,
            savedTo = j.optString("savedTo").ifBlank { null },
            emailed = j.optBoolean("emailed"),
            printed = j.optBoolean("printed"),
        )
    }.getOrNull()

    fun write(doc: RecentDoc) {
        val j = JSONObject()
            .put("name", doc.name)
            .put("createdAt", doc.createdAt)
            .put("pages", doc.pageCount)
            .put("files", JSONArray(doc.files.map { it.name }))
            .put("savedTo", doc.savedTo ?: "")
            .put("emailed", doc.emailed)
            .put("printed", doc.printed)
        File(doc.dir, "meta.json").writeText(j.toString())
    }

    fun delete(doc: RecentDoc) { doc.dir.deleteRecursively() }

    /** Deletes documents older than 10 days (and broken leftovers). Returns how many were removed. */
    fun purge(now: Long = System.currentTimeMillis()): Int {
        var n = 0
        root.listFiles().orEmpty().forEach { dir ->
            val doc = read(dir)
            val created = doc?.createdAt ?: dir.name.toLongOrNull() ?: dir.lastModified()
            if (now - created > RETENTION_MS) { dir.deleteRecursively(); n++ }
        }
        return n
    }

    companion object {
        const val RETENTION_DAYS = 10
        const val RETENTION_MS = RETENTION_DAYS * 24L * 60 * 60 * 1000
    }
}
