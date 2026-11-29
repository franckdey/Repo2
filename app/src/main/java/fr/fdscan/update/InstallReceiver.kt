package fr.fdscan.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast

/** Résultat de l'installation : affiche la confirmation Android, ou l'erreur. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val statut = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmer = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                confirmer?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // l'appli vient d'être remplacée par la nouvelle version
            else -> {
                val msg = if (statut == PackageInstaller.STATUS_FAILURE_ABORTED) "installation annulée"
                else intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "erreur $statut"
                Toast.makeText(context, "Mise à jour non installée : $msg", Toast.LENGTH_LONG).show()
            }
        }
    }
}
