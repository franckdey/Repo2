package fr.fdscan.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import fr.fdscan.BuildConfig
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Version publiée dans la Release GitHub la plus récente (fichier version.json). */
data class VersionPubliee(val versionCode: Int, val versionName: String, val apk: String)

/**
 * Mise à jour intégrée : compare la version installée à version.json de la dernière Release GitHub,
 * puis télécharge et installe le nouvel APK. Android demande toujours confirmation (« Mettre à jour »).
 */
object MiseAJour {
    const val RELEASE = "https://github.com/franckdey/Repo2/releases/latest/download/"

    /** Lit version.json ; null si le contenu est invalide. */
    fun lireVersion(json: String): VersionPubliee? = runCatching {
        val j = JSONObject(json)
        val code = j.getInt("versionCode")
        val name = j.optString("versionName").ifBlank { code.toString() }
        val apk = j.getString("apk")
        // Seulement un nom de fichier de la Release, jamais une autre adresse.
        require(apk.endsWith(".apk") && !apk.contains('/') && !apk.contains(".."))
        VersionPubliee(code, name, apk)
    }.getOrNull()

    /** Plus récente que la version installée ? */
    fun estPlusRecente(v: VersionPubliee, installee: Int = BuildConfig.VERSION_CODE) = v.versionCode > installee

    /** À appeler hors du fil principal. Null s'il n'y a rien de nouveau ou pas de réseau. */
    fun verifier(): VersionPubliee? = runCatching {
        lireVersion(String(lire(RELEASE + "version.json", 64 * 1024), Charsets.UTF_8))
    }.getOrNull()?.takeIf { estPlusRecente(it) }

    /** Android 8+ : l'utilisateur doit autoriser FD Scan à installer des applis. */
    fun installationAutorisee(context: Context) = context.packageManager.canRequestPackageInstalls()

    fun ouvrirAutorisation(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** Télécharge puis lance l'installation (à appeler hors du fil principal). */
    fun telechargerEtInstaller(context: Context, v: VersionPubliee) {
        val apk = File(context.cacheDir, "maj.apk")
        val c = ouvrir(RELEASE + v.apk)
        try {
            c.inputStream.use { input -> apk.outputStream().use { input.copyTo(it, 65536) } }
        } finally {
            c.disconnect()
        }
        val pi = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        val id = pi.createSession(params)
        pi.openSession(id).use { session ->
            session.openWrite("fdscan.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out, 65536) }
                session.fsync(out)
            }
            val retour = Intent(context, InstallReceiver::class.java).setPackage(context.packageName)
            val pending = PendingIntent.getBroadcast(
                context, id, retour, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(pending.intentSender)
        }
    }

    private fun ouvrir(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 30_000
        c.useCaches = false
        c.instanceFollowRedirects = true // GitHub redirige vers son stockage de fichiers
        if (c.responseCode != 200) { c.disconnect(); error("HTTP ${c.responseCode}") }
        return c
    }

    private fun lire(url: String, max: Int): ByteArray {
        val c = ouvrir(url)
        try {
            val bytes = c.inputStream.use { it.readBytes() }
            require(bytes.size <= max) { "fichier trop gros" }
            return bytes
        } finally {
            c.disconnect()
        }
    }
}
