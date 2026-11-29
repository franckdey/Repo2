package fr.fdscan.data

import android.content.Context
import android.net.Uri
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class PdfQuality(val label: String, val maxSide: Int, val jpeg: Int) {
    STANDARD("Standard (léger)", 2200, 82),
    HIGH("Haute (recommandé)", 3300, 90),
    MAX("Maximale (pleine résolution)", 6000, 96),
}

enum class PageSize(val label: String) { AUTO("Taille du document"), A4("A4"), LETTER("Lettre US") }

class Settings(context: Context) {
    private val p = context.getSharedPreferences("fdscan", Context.MODE_PRIVATE)

    var folderUri: Uri?
        get() = p.getString("folder", null)?.let(Uri::parse)
        set(v) = p.edit().putString("folder", v?.toString()).apply()

    var folderName: String
        get() = p.getString("folderName", "") ?: ""
        set(v) = p.edit().putString("folderName", v).apply()

    /** When true, the folder picker opens at every save ("à la demande"). */
    var askFolderEachTime: Boolean
        get() = p.getBoolean("askFolder", false)
        set(v) = p.edit().putBoolean("askFolder", v).apply()

    var emailTo: String
        get() = p.getString("emailTo", "") ?: ""
        set(v) = p.edit().putString("emailTo", v).apply()

    /** Destinataires déjà utilisés, du plus récent au plus ancien. */
    var emailHistory: List<String>
        get() = (p.getString("emailHistory", "") ?: "").split('\n').filter { it.isNotBlank() }
        set(v) = p.edit().putString("emailHistory", v.joinToString("\n")).apply()

    /** Mémorise un envoi : l'adresse devient celle proposée la prochaine fois et rejoint l'historique. */
    fun rememberRecipient(to: String) {
        val t = to.trim().trimEnd(',', ';').trim()
        if (!t.contains('@')) return
        emailTo = t
        emailHistory = (listOf(t) + emailHistory.filterNot { it.equals(t, ignoreCase = true) }).take(MAX_HISTORY)
    }

    var emailSubject: String
        get() = p.getString("emailSubject", "Document scanné : {nom}") ?: ""
        set(v) = p.edit().putString("emailSubject", v).apply()

    var emailBody: String
        get() = p.getString("emailBody", "Bonjour,\n\nVeuillez trouver ci-joint le document « {nom} ».\n\nCordialement") ?: ""
        set(v) = p.edit().putString("emailBody", v).apply()

    var nameTemplate: String
        get() = p.getString("nameTemplate", "Scan {date} {heure}") ?: ""
        set(v) = p.edit().putString("nameTemplate", v).apply()

    var defaultFilter: PageFilter
        get() = runCatching { PageFilter.valueOf(p.getString("filter", "ENHANCED")!!) }.getOrDefault(PageFilter.ENHANCED)
        set(v) = p.edit().putString("filter", v.name).apply()

    var quality: PdfQuality
        get() = runCatching { PdfQuality.valueOf(p.getString("quality", "HIGH")!!) }.getOrDefault(PdfQuality.HIGH)
        set(v) = p.edit().putString("quality", v.name).apply()

    var pageSize: PageSize
        get() = runCatching { PageSize.valueOf(p.getString("pageSize", "A4")!!) }.getOrDefault(PageSize.A4)
        set(v) = p.edit().putString("pageSize", v.name).apply()

    var searchablePdf: Boolean
        get() = p.getBoolean("ocrPdf", true)
        set(v) = p.edit().putBoolean("ocrPdf", v).apply()

    var autoCapture: Boolean
        get() = p.getBoolean("autoCapture", false)
        set(v) = p.edit().putBoolean("autoCapture", v).apply()

    var torchLevel: Float
        get() = p.getFloat("torchLevel", 0.35f)
        set(v) = p.edit().putFloat("torchLevel", v).apply()

    // Last export choices, so the export screen opens with the user's habits.
    var lastPrint: Boolean
        get() = p.getBoolean("lastPrint", false)
        set(v) = p.edit().putBoolean("lastPrint", v).apply()
    var lastSave: Boolean
        get() = p.getBoolean("lastSave", true)
        set(v) = p.edit().putBoolean("lastSave", v).apply()
    var lastEmail: Boolean
        get() = p.getBoolean("lastEmail", false)
        set(v) = p.edit().putBoolean("lastEmail", v).apply()

    fun formatName(template: String = nameTemplate, pages: Int = 1, now: Date = Date()): String {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE).format(now)
        val time = SimpleDateFormat("HH'h'mm", Locale.FRANCE).format(now)
        return template.replace("{date}", date).replace("{heure}", time).replace("{pages}", pages.toString())
            .let(::sanitizeFileName).ifBlank { "Scan $date $time" }
    }

    companion object {
        const val MAX_HISTORY = 6

        fun sanitizeFileName(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), "_").trim().take(120)
    }
}
