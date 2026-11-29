package fr.fdscan.ui

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import fr.fdscan.data.Quad
import fr.fdscan.imaging.DocumentDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Manual adjustment of the four corners, in case the automatic outline is not perfect. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropScreen(vm: ScanViewModel, pageId: String, onDone: () -> Unit) {
    val page = vm.pages.firstOrNull { it.id == pageId }
    if (page == null) { LaunchedEffect(Unit) { onDone() }; return }
    val scope = rememberCoroutineScope()
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    // Corners normalised 0..1 of the original photo.
    val corners = remember {
        mutableStateListOf(*page.quad.points().map { Offset(it.x / page.originalWidth, it.y / page.originalHeight) }.toTypedArray())
    }
    LaunchedEffect(pageId) { bmp = vm.originalPreview(page, 1600) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Recadrer") },
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Annuler") } },
            )
        },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = {
                    corners.clear(); corners.addAll(listOf(Offset(0f, 0f), Offset(1f, 0f), Offset(1f, 1f), Offset(0f, 1f)))
                }, Modifier.weight(1f)) { Text("Tout") }
                OutlinedButton(onClick = {
                    val b = bmp ?: return@OutlinedButton
                    scope.launch {
                        val q = withContext(Dispatchers.Default) { DocumentDetector.detect(b) }
                        if (q != null) {
                            corners.clear(); corners.addAll(q.points().map { Offset(it.x / b.width, it.y / b.height) })
                        }
                    }
                }, Modifier.weight(1f)) { Text("Auto") }
                Button(onClick = {
                    val pts = corners.map { PointF(it.x * page.originalWidth, it.y * page.originalHeight) }
                    vm.setQuad(page.id, Quad.fromList(orderOffsets(pts)))
                    onDone()
                }, Modifier.weight(1f)) { Text("Valider") }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).background(Color(0xFF202020)).padding(20.dp), contentAlignment = Alignment.Center) {
            val b = bmp
            if (b == null) { CircularProgressIndicator(); return@Box }
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val density = LocalDensity.current
                val maxW = with(density) { maxWidth.toPx() }
                val maxH = with(density) { maxHeight.toPx() }
                val s = minOf(maxW / b.width, maxH / b.height)
                val w = b.width * s; val h = b.height * s
                val wDp = with(density) { w.toDp() }; val hDp = with(density) { h.toDp() }
                Box(Modifier.size(wDp, hDp)) {
                    Image(b.asImageBitmap(), null, Modifier.fillMaxSize())
                    Canvas(
                        Modifier.fillMaxSize().pointerInput(Unit) {
                            var active = -1
                            detectDragGestures(
                                onDragStart = { pos ->
                                    active = corners.indices.minByOrNull { (Offset(corners[it].x * w, corners[it].y * h) - pos).getDistance() } ?: -1
                                    if (active >= 0 && (Offset(corners[active].x * w, corners[active].y * h) - pos).getDistance() > 80.dp.toPx()) active = -1
                                },
                                onDragEnd = { active = -1 },
                            ) { change, drag ->
                                change.consume()
                                if (active >= 0) {
                                    val c = corners[active]
                                    corners[active] = Offset((c.x + drag.x / w).coerceIn(0f, 1f), (c.y + drag.y / h).coerceIn(0f, 1f))
                                }
                            }
                        },
                    ) {
                        val pts = corners.map { Offset(it.x * size.width, it.y * size.height) }
                        val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }
                        drawPath(path, Accent.copy(alpha = 0.15f))
                        drawPath(path, Accent, style = Stroke(3.dp.toPx()))
                        pts.forEach {
                            drawCircle(Color.White, 14.dp.toPx(), it)
                            drawCircle(Accent, 10.dp.toPx(), it)
                        }
                    }
                }
            }
        }
    }
}

private fun orderOffsets(p: List<PointF>): List<PointF> {
    val tl = p.minBy { it.x + it.y }; val br = p.maxBy { it.x + it.y }
    val tr = p.minBy { it.y - it.x }; val bl = p.maxBy { it.y - it.x }
    return if (setOf(tl, tr, br, bl).size == 4) listOf(tl, tr, br, bl) else p
}
