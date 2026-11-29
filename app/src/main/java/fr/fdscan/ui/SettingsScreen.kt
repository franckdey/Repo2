package fr.fdscan.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import fr.fdscan.BuildConfig
import fr.fdscan.data.PageFilter
import fr.fdscan.data.PageSize
import fr.fdscan.data.PdfQuality

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: ScanViewModel, onBack: () -> Unit) {
    val s = vm.settings
    var folder by remember { mutableStateOf(if (s.folderUri != null) s.folderName else "Aucun") }
    var askEach by remember { mutableStateOf(s.askFolderEachTime) }
    var emailTo by remember { mutableStateOf(s.emailTo) }
    var subject by remember { mutableStateOf(s.emailSubject) }
    var body by remember { mutableStateOf(s.emailBody) }
    var template by remember { mutableStateOf(s.nameTemplate) }
    var filter by remember { mutableStateOf(s.defaultFilter) }
    var quality by remember { mutableStateOf(s.quality) }
    var pageSize by remember { mutableStateOf(s.pageSize) }
    var ocr by remember { mutableStateOf(s.searchablePdf) }
    val pick = rememberFolderPicker(vm) { folder = s.folderName }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Réglages") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
        )
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) {
            Section("Enregistrement")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Dossier par défaut : $folder", Modifier.weight(1f))
                OutlinedButton(onClick = pick) { Text("Choisir") }
            }
            if (s.folderUri != null) TextButton(onClick = { s.folderUri = null; s.folderName = ""; folder = "Aucun" }) { Text("Oublier ce dossier") }
            SwitchRow("Demander le dossier à chaque enregistrement", askEach) { askEach = it; s.askFolderEachTime = it }
            OutlinedTextField(template, { template = it; s.nameTemplate = it }, label = { Text("Nom des fichiers") },
                supportingText = { Text("Variables : {date} {heure} {pages} → ${s.formatName(template)}") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)

            Section("E-mail")
            OutlinedTextField(emailTo, { emailTo = it; s.emailTo = it }, label = { Text("Destinataire(s) par défaut") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(subject, { subject = it; s.emailSubject = it }, label = { Text("Objet ({nom} = nom du document)") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(body, { body = it; s.emailBody = it }, label = { Text("Message") }, modifier = Modifier.fillMaxWidth(), minLines = 3)

            Section("Qualité du PDF")
            PdfQuality.entries.forEach { q ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(quality == q, { quality = q; s.quality = q })
                    Text(q.label)
                }
            }
            Text("Format des pages", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            Row {
                PageSize.entries.forEach { p ->
                    FilterChip(pageSize == p, { pageSize = p; s.pageSize = p }, label = { Text(p.label) }, modifier = Modifier.padding(end = 8.dp))
                }
            }
            SwitchRow("PDF cherchable (texte reconnu invisible, copiable)", ocr) { ocr = it; s.searchablePdf = it }

            Section("Numérisation")
            Text("Filtre par défaut", style = MaterialTheme.typography.labelLarge)
            Row {
                PageFilter.entries.forEach { f ->
                    FilterChip(filter == f, { filter = f; s.defaultFilter = f }, label = { Text(f.label) }, modifier = Modifier.padding(end = 6.dp))
                }
            }

            Section("Conservation")
            Text(
                "Chaque document créé est gardé 10 jours dans l'appli (écran d'accueil, « Récents »), qu'il ait été enregistré ou non, " +
                    "pour pouvoir le renvoyer, l'imprimer ou l'enregistrer plus tard. Il est ensuite supprimé automatiquement.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(24.dp))
            Text("FD Scan ${BuildConfig.VERSION_NAME} · reconnaissance de texte sur l'appareil, sans envoi sur Internet",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Text("FD Scan ${fr.fdscan.BuildConfig.VERSION_NAME} · les mises à jour se proposent d'elles-mêmes à l'ouverture",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(16.dp))
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    HorizontalDivider(Modifier.padding(vertical = 6.dp))
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Switch(checked, onChange)
    }
}
