package fr.fdscan.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.KeyboardDoubleArrowLeft
import androidx.compose.material.icons.filled.KeyboardDoubleArrowRight
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.fdscan.data.PageFilter
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(vm: ScanViewModel, onBack: () -> Unit, onAddPage: () -> Unit, onCrop: (String) -> Unit, onNext: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState { vm.pages.size }
    val err = vm.lastError
    LaunchedEffect(err) { if (err != null) { Toast.makeText(ctx, err, Toast.LENGTH_LONG).show(); vm.lastError = null } }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
                title = {
                    Text(if (vm.pages.isEmpty()) "Pages" else "Page ${pager.currentPage + 1} / ${vm.pages.size}")
                },
                actions = {
                    TextButton(onClick = onAddPage) {
                        Icon(Icons.Default.AddAPhoto, null); Spacer(Modifier.width(6.dp)); Text("Ajouter")
                    }
                },
            )
        },
        bottomBar = {
            Column(Modifier.navigationBarsPadding().padding(12.dp)) {
                val page = vm.pages.getOrNull(pager.currentPage)
                if (page != null) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PageFilter.entries.forEach { f ->
                            FilterChip(selected = page.filter == f, onClick = { vm.setFilter(page.id, f) }, label = { Text(f.label) })
                        }
                        TextButton(onClick = {
                            vm.setFilterAll(page.filter)
                            Toast.makeText(ctx, "Filtre « ${page.filter.label} » appliqué à toutes les pages", Toast.LENGTH_SHORT).show()
                        }) { Text("Appliquer à toutes") }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Tool(Icons.Default.Crop, "Recadrer") { onCrop(page.id) }
                        Tool(Icons.Default.RotateRight, "Pivoter") { vm.rotate(page.id) }
                        // Changent l'ordre des pages (pour feuilleter : glisser ou toucher une miniature).
                        val i = pager.currentPage
                        Tool(Icons.Default.KeyboardDoubleArrowLeft, "Déplacer ‹", "Déplacer la page vers le début", enabled = i > 0) {
                            vm.move(page.id, -1); scope.launch { pager.scrollToPage(i - 1) }
                        }
                        Tool(Icons.Default.KeyboardDoubleArrowRight, "Déplacer ›", "Déplacer la page vers la fin", enabled = i < vm.pages.size - 1) {
                            vm.move(page.id, 1); scope.launch { pager.scrollToPage(i + 1) }
                        }
                        Tool(Icons.Default.Delete, "Supprimer") { vm.delete(page.id) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onNext, enabled = vm.pages.isNotEmpty() && vm.pending == 0,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Text(if (vm.pending > 0) "Traitement en cours…" else "Options de sortie")
                    Spacer(Modifier.width(8.dp)); Icon(Icons.AutoMirrored.Filled.ArrowForward, null)
                }
            }
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            if (vm.pending > 0) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (vm.pages.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        if (vm.pending > 0) "Recadrage, redressement et détection de l'orientation…" else "Aucune page. Appuyez sur « Ajouter ».",
                        textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp),
                    )
                }
            } else {
                HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), key = { vm.pages.getOrNull(it)?.id ?: it }) { i ->
                    val p = vm.pages.getOrNull(i) ?: return@HorizontalPager
                    AsyncBitmap(
                        key = "${p.id}-${p.revision}-${p.filter}",
                        modifier = Modifier.fillMaxSize().padding(16.dp).shadow(6.dp),
                    ) { vm.preview(p, 1800) }
                }
                LazyRow(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                ) {
                    itemsIndexed(vm.pages, key = { _, p -> p.id }) { i, p ->
                        val selected = i == pager.currentPage
                        AsyncBitmap(
                            key = "${p.id}-${p.revision}-${p.filter}-t",
                            modifier = Modifier.size(52.dp, 68.dp).clip(RoundedCornerShape(6.dp))
                                .border(if (selected) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outline), RoundedCornerShape(6.dp))
                                .clickable { scope.launch { pager.animateScrollToPage(i) } },
                            contentScale = ContentScale.Crop,
                        ) { vm.preview(p, 240) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Tool(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    description: String = label,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f)
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, description, tint = color)
        Text(label, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
    }
}
