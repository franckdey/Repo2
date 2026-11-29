package fr.fdscan.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import fr.fdscan.export.Actions
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportScreen(vm: ScanViewModel, onBack: () -> Unit, onSettings: () -> Unit, onFinished: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s = vm.settings
    LaunchedEffect(Unit) { vm.analyze() }

    var name by remember { mutableStateOf(vm.editing?.name ?: s.formatName(pages = vm.pages.size)) }
    var print by remember { mutableStateOf(s.lastPrint) }
    var save by remember { mutableStateOf(s.lastSave) }
    var email by remember { mutableStateOf(s.lastEmail) }
    var share by remember { mutableStateOf(false) }
    var word by remember { mutableStateOf(false) }
    var excel by remember { mutableStateOf(false) }
    var images by remember { mutableStateOf(false) }
    var emailTo by remember { mutableStateOf(s.emailTo) }
    var askEach by remember { mutableStateOf(s.askFolderEachTime) }
    var folderName by remember { mutableStateOf(if (s.folderUri != null) s.folderName else null) }
    var suggestionApplied by remember { mutableStateOf(false) }

    val analysis = vm.analysis
    // Handwriting: suggest Word for text, Excel for tables.
    LaunchedEffect(analysis) {
        if (analysis != null && !suggestionApplied) {
            suggestionApplied = true
            if (analysis.handwritten) { if (analysis.hasTable) excel = true else word = true }
        }
    }

    // After the files are made: print, then e-mail, then share, one after the other.
    val queue = remember { mutableStateListOf<() -> Unit>() }
    var waiting by remember { mutableStateOf(false) }
    var summary by remember { mutableStateOf("") }
    fun finish() {
        Toast.makeText(ctx, summary, Toast.LENGTH_LONG).show()
        vm.clearSession()
        onFinished()
    }
    fun next() {
        if (queue.isEmpty()) { finish(); return }
        val action = queue.removeAt(0)
        waiting = true
        runCatching(action).onFailure { waiting = false; Toast.makeText(ctx, it.message, Toast.LENGTH_LONG).show(); next() }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME && waiting) { waiting = false; next() } }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    fun run(folder: Uri?) {
        s.lastPrint = print; s.lastSave = save; s.lastEmail = email
        if (email) s.rememberRecipient(emailTo)
        scope.launch {
            val r = runCatching {
                vm.export(ExportOptions(name, print, save, folder, email, share, word, excel, images))
            }.getOrElse { Toast.makeText(ctx, "Échec : ${it.message}", Toast.LENGTH_LONG).show(); return@launch }
            r.error?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
            summary = buildString {
                append(if (r.doc.savedTo != null) "Enregistré dans « ${r.doc.savedTo} »" else "Non enregistré")
                append(" · disponible 10 jours dans Récents")
            }
            val pdf = r.doc.pdf
            if (print && pdf != null) queue += {
                val act = ctx.findActivity() ?: error("Impression impossible")
                Actions.print(act, pdf, r.doc.name)
            }
            if (email) queue += {
                ctx.startActivity(Actions.emailIntent(ctx, r.toSend, emailTo, s.emailSubject.replace("{nom}", r.doc.name), s.emailBody.replace("{nom}", r.doc.name)))
            }
            if (share) queue += { ctx.startActivity(Actions.shareIntent(ctx, r.toSend, r.doc.name)) }
            next()
        }
    }

    val picker = rememberFolderPicker(vm, remember = !askEach) { uri ->
        if (!askEach) folderName = s.folderName
        run(uri)
    }
    val changeFolder = rememberFolderPicker(vm) { folderName = s.folderName }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Options de sortie") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
            )
        },
        bottomBar = {
            Column(Modifier.navigationBarsPadding().padding(12.dp)) {
                Button(
                    enabled = !vm.exporting && queue.isEmpty() && !waiting,
                    onClick = {
                        if (save && (s.folderUri == null || askEach)) picker() else run(if (save) s.folderUri else null)
                    },
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                ) {
                    if (vm.exporting) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp)); Text("Création des fichiers…")
                    } else Text("Valider (${vm.pages.size} page${if (vm.pages.size > 1) "s" else ""})")
                }
            }
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            OutlinedTextField(name, { name = it }, label = { Text("Nom du document") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            AnalysisCard(vm, ctx)
            Spacer(Modifier.height(8.dp))
            Text("Choisissez une ou plusieurs actions", style = MaterialTheme.typography.titleSmall)

            Option(Icons.Default.PictureAsPdf, "PDF haute qualité", "Toujours créé, ${if (s.searchablePdf) "avec texte cherchable (OCR)" else "sans OCR"} · ${s.quality.label}", true, enabled = false) {}
            Option(Icons.Default.Print, "Imprimer immédiatement", "Vers n'importe quelle imprimante Wi-Fi ou en PDF", print) { print = it }
            Option(
                Icons.Default.Folder, "Enregistrer dans un dossier",
                when {
                    askEach -> "Le dossier sera demandé à la validation"
                    folderName != null -> "Dossier : $folderName"
                    else -> "Le dossier sera demandé à la validation"
                },
                save,
            ) { save = it }
            if (save) {
                Row(Modifier.padding(start = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Switch(askEach, { askEach = it; s.askFolderEachTime = it })
                    Spacer(Modifier.width(8.dp)); Text("Demander à chaque fois", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    if (!askEach) TextButton(onClick = changeFolder) { Text("Changer") }
                }
            }
            Option(Icons.Default.Email, "Envoyer par e-mail", if (save) "Pièces jointes prêtes dans votre messagerie" else "Sans enregistrement : gardé 10 jours pour le renvoyer", email) { email = it }
            if (email) {
                OutlinedTextField(
                    emailTo, { emailTo = it }, label = { Text("Destinataire(s)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth().padding(start = 56.dp),
                    supportingText = { Text("Séparez plusieurs adresses par une virgule") },
                )
                RecipientSuggestions(s.emailHistory, emailTo, Modifier.padding(start = 56.dp)) { emailTo = it }
            }
            Option(Icons.Default.Share, "Partager", "WhatsApp, Drive, Teams, Bluetooth…", share) { share = it }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Versions modifiables", style = MaterialTheme.typography.titleSmall)
            Option(Icons.Default.Description, "Word (.docx)", if (analysis?.handwritten == true && !analysis.hasTable) "Conseillé : texte manuscrit détecté" else "Texte reconnu, modifiable", word) { word = it }
            Option(Icons.Default.TableChart, "Excel (.xlsx)", if (analysis?.hasTable == true) "Conseillé : tableau détecté" else "Le contenu est rangé en lignes et colonnes", excel) { excel = it }
            Option(Icons.Default.Image, "Images JPEG", "Une image par page, en plus du PDF", images) { images = it }
            TextButton(onClick = onSettings) { Text("Qualité, format de page, e-mail par défaut… (Réglages)") }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun AnalysisCard(vm: ScanViewModel, ctx: Context) {
    val a = vm.analysis
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (a == null) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp)); Text("Lecture du contenu (OCR)…")
            } else {
                Icon(Icons.Default.AutoAwesome, null)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    val title = when {
                        a.handwritten && a.hasTable -> "Manuscrit avec tableau détecté"
                        a.handwritten -> "Document manuscrit détecté"
                        a.hasTable -> "Tableau imprimé détecté"
                        a.hasText -> "Texte imprimé détecté"
                        else -> "Pas de texte détecté (image, photo…)"
                    }
                    Text(title, fontWeight = FontWeight.SemiBold)
                    val hint = when {
                        a.handwritten && a.hasTable -> "Une version Excel vous est proposée."
                        a.handwritten -> "Une version Word vous est proposée."
                        a.hasText -> "Le PDF sera cherchable et son texte copiable."
                        else -> ""
                    }
                    if (hint.isNotEmpty()) Text(hint, style = MaterialTheme.typography.bodySmall)
                }
                if (a.text.isNotBlank()) {
                    IconButton(onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Texte scanné", a.text))
                        Toast.makeText(ctx, "Texte copié", Toast.LENGTH_SHORT).show()
                    }) { Icon(Icons.Default.ContentCopy, "Copier le texte") }
                }
            }
        }
    }
}

@Composable
private fun Option(icon: ImageVector, title: String, subtitle: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(40.dp).padding(8.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Checkbox(checked, onChange, enabled = enabled)
    }
}
