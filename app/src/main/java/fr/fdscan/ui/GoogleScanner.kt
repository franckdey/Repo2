package fr.fdscan.ui

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult

/**
 * Scanner de documents de Google (ML Kit, services Google Play) : détection de la feuille par
 * apprentissage automatique, sur l'appareil. Renvoie les pages déjà recadrées et redressées (JPEG).
 * La première utilisation télécharge le module via Google Play.
 */
@Composable
fun rememberGoogleScanner(onPages: (List<Uri>) -> Unit, onError: (String) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val pages = GmsDocumentScanningResult.fromActivityResultIntent(res.data)?.pages.orEmpty().map { it.imageUri }
        if (pages.isNotEmpty()) onPages(pages)
    }
    return {
        val activity = ctx.findActivity()
        if (activity == null) {
            onError("Scanner Google indisponible")
        } else {
            val options = GmsDocumentScannerOptions.Builder()
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                .setGalleryImportAllowed(true)
                .setPageLimit(30)
                .build()
            GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
                .addOnSuccessListener { launcher.launch(IntentSenderRequest.Builder(it).build()) }
                .addOnFailureListener {
                    onError("Scanner Google indisponible (services Google Play à jour et connexion internet nécessaires la première fois) : ${it.message}")
                }
        }
    }
}
