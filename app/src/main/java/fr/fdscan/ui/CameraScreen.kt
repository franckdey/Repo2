package fr.fdscan.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.util.Size
import android.view.MotionEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import fr.fdscan.imaging.DocumentDetector
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

/** Detected outline, normalised to the (upright) analysis frame, plus that frame's aspect ratio. */
private data class LiveQuad(val pts: List<Offset>, val frameW: Int, val frameH: Int)

@Composable
fun CameraScreen(vm: ScanViewModel, onBack: () -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }
    if (!granted) {
        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("FD Scan a besoin de l'appareil photo pour scanner vos documents.")
            Spacer(Modifier.size(16.dp))
            Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text("Autoriser l'appareil photo") }
            Spacer(Modifier.size(8.dp))
            Button(onClick = onBack) { Text("Retour") }
        }
        return
    }
    CameraContent(vm, onBack, onDone)
}

@SuppressLint("ClickableViewAccessibility")
@Composable
private fun CameraContent(vm: ScanViewModel, onBack: () -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val settings = vm.settings

    var camera by remember { mutableStateOf<Camera?>(null) }
    var torchOn by remember { mutableStateOf(false) }
    var torchLevel by remember { mutableFloatStateOf(settings.torchLevel) }
    var autoCapture by remember { mutableStateOf(settings.autoCapture) }
    var liveQuad by remember { mutableStateOf<LiveQuad?>(null) }
    var stableFrames by remember { mutableStateOf(0) }
    var capturing by remember { mutableStateOf(false) }
    var shutterFlash by remember { mutableStateOf(false) }
    var lastCaptureAt by remember { mutableStateOf(0L) }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember {
        PreviewView(ctx).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setJpegQuality(100)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(ResolutionStrategy(Size(4000, 3000), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                    .build(),
            )
            .build()
    }

    // Torch strength: real dimming on phones that support it (Android 15+), otherwise exposure compensation.
    val maxStrength = camera?.cameraInfo?.maxTorchStrengthLevel ?: 0
    val dimmable = maxStrength > 1
    fun applyTorch() {
        val cam = camera ?: return
        cam.cameraControl.enableTorch(torchOn)
        if (!torchOn) {
            cam.cameraControl.setExposureCompensationIndex(0)
            return
        }
        if (dimmable) {
            val level = (1 + torchLevel * (maxStrength - 1)).roundToInt().coerceIn(1, maxStrength)
            runCatching { cam.cameraControl.setTorchStrengthLevel(level) }
        } else {
            val st = cam.cameraInfo.exposureState
            if (st.isExposureCompensationSupported) {
                val lower = st.exposureCompensationRange.lower / 2
                cam.cameraControl.setExposureCompensationIndex((lower * (1f - torchLevel)).roundToInt())
            }
        }
    }
    LaunchedEffect(torchOn, torchLevel, camera) { applyTorch() }

    fun capture() {
        if (capturing) return
        capturing = true
        lastCaptureAt = System.currentTimeMillis()
        val file = vm.newCaptureFile()
        imageCapture.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(ctx),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    capturing = false
                    vm.addCapture(file)
                }
                override fun onError(exception: ImageCaptureException) {
                    capturing = false
                    vm.lastError = "Photo impossible : ${exception.message}"
                }
            },
        )
        scope.launch { shutterFlash = true; delay(120); shutterFlash = false }
    }

    DisposableEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            val provider = future.get()
            val ratio = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()
            val preview = Preview.Builder().setResolutionSelector(ratio).build()
                .also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                        .build(),
                )
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(analysisExecutor) { image ->
                val q = runCatching { detectLive(image) }.getOrNull()
                image.close()
                ContextCompat.getMainExecutor(ctx).execute {
                    val prev = liveQuad
                    stableFrames = if (q != null && prev != null && moved(prev, q) < 0.015f) stableFrames + 1 else 0
                    liveQuad = q
                }
            }
            runCatching {
                provider.unbindAll()
                camera = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture, analysis)
            }.onFailure { vm.lastError = "Caméra indisponible : ${it.message}" }
        }, ContextCompat.getMainExecutor(ctx))

        previewView.setOnTouchListener { v, ev ->
            if (ev.action == MotionEvent.ACTION_UP) {
                val point = previewView.meteringPointFactory.createPoint(ev.x, ev.y)
                camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
                v.performClick()
            }
            true
        }
        onDispose {
            runCatching { future.get().unbindAll() }
            analysisExecutor.shutdown()
        }
    }

    // Auto-capture: shoot once the outline has been steady for about a second.
    LaunchedEffect(stableFrames, autoCapture) {
        if (autoCapture && stableFrames >= 12 && !capturing && System.currentTimeMillis() - lastCaptureAt > 2500) {
            stableFrames = 0
            capture()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ previewView }, Modifier.fillMaxSize())

        // Live document outline.
        Canvas(Modifier.fillMaxSize()) {
            val q = liveQuad ?: return@Canvas
            val s = minOf(size.width / q.frameW, size.height / q.frameH)
            val dx = (size.width - q.frameW * s) / 2; val dy = (size.height - q.frameH * s) / 2
            val pts = q.pts.map { Offset(dx + it.x * q.frameW * s, dy + it.y * q.frameH * s) }
            val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }
            val color = if (stableFrames > 6) Color(0xFF4CD964) else Accent
            drawPath(path, color.copy(alpha = 0.18f))
            drawPath(path, color, style = Stroke(width = 4.dp.toPx()))
            pts.forEach { drawCircle(color, 7.dp.toPx(), it) }
        }
        if (shutterFlash) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.6f)))

        // Top bar.
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = Color.White) }
                Spacer(Modifier.weight(1f))
                RoundIcon(onClick = {
                    autoCapture = !autoCapture; settings.autoCapture = autoCapture
                }, active = autoCapture) { Icon(Icons.Default.Autorenew, "Capture automatique", tint = if (autoCapture) Color.Black else Color.White) }
                Spacer(Modifier.width(8.dp))
                RoundIcon(onClick = { torchOn = !torchOn }, active = torchOn) {
                    Icon(if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff, "Lampe", tint = if (torchOn) Color.Black else Color.White)
                }
            }
            AnimatedVisibility(torchOn) {
                Column(
                    Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        "Intensité de la lumière : ${(torchLevel * 100).roundToInt()} %",
                        color = Color.White, style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                    )
                    Slider(
                        value = torchLevel,
                        onValueChange = { torchLevel = it },
                        onValueChangeFinished = { settings.torchLevel = torchLevel },
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                    )
                    if (camera != null && !dimmable) {
                        Text(
                            "Ce téléphone ne permet pas de doser la lampe : le réglage atténue l'exposition pour éviter les reflets.",
                            color = Color.White.copy(alpha = 0.75f), style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            if (autoCapture) {
                Text(
                    "Capture automatique : tenez le téléphone immobile au-dessus de la page",
                    color = Color.White, modifier = Modifier.padding(top = 8.dp).clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.5f)).padding(8.dp),
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                )
            }
        }

        // Bottom bar.
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.45f))
                .navigationBarsPadding().padding(horizontal = 24.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                val last = vm.pages.lastOrNull()
                if (last != null) {
                    BadgedBox(badge = { Badge { Text("${vm.pages.size}") } }) {
                        AsyncBitmap(
                            key = "${last.id}-${last.revision}-${last.filter}",
                            modifier = Modifier.size(48.dp, 56.dp).clip(RoundedCornerShape(6.dp))
                                .border(2.dp, Color.White, RoundedCornerShape(6.dp)).clickable(onClick = onDone),
                            contentScale = ContentScale.Crop,
                        ) { vm.preview(last, 300) }
                    }
                } else if (vm.pending > 0) {
                    CircularProgressIndicator(color = Color.White)
                }
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(78.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape).padding(7.dp)
                    .clip(CircleShape).background(if (capturing) Color.LightGray else Color.White)
                    .clickable(enabled = !capturing) { capture() },
            )
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                if (vm.pages.isNotEmpty() || vm.pending > 0) {
                    IconButton(
                        onClick = onDone,
                        colors = IconButtonDefaults.iconButtonColors(containerColor = Accent),
                        modifier = Modifier.size(56.dp),
                    ) { Icon(Icons.Default.Check, "Terminer", tint = Color.Black) }
                }
            }
        }
        if (vm.pending > 0) {
            Text(
                "Traitement de ${vm.pending} page(s)…",
                color = Color.White, fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 124.dp)
                    .clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun RoundIcon(onClick: () -> Unit, active: Boolean = false, content: @Composable () -> Unit) {
    IconButton(
        onClick = onClick,
        colors = IconButtonDefaults.iconButtonColors(containerColor = if (active) Accent else Color.Black.copy(alpha = 0.45f)),
    ) { content() }
}

private fun moved(a: LiveQuad, b: LiveQuad): Float =
    a.pts.zip(b.pts).maxOf { (p, q) -> maxOf(abs(p.x - q.x), abs(p.y - q.y)) }

/** Runs document detection on the luminance plane of a preview frame. */
private fun detectLive(image: ImageProxy): LiveQuad? {
    val plane = image.planes[0]
    val w = image.width; val h = image.height
    val buf = plane.buffer
    val rowStride = plane.rowStride
    val bytes = ByteArray(w * h)
    if (rowStride == w) {
        buf.rewind(); buf.get(bytes, 0, w * h)
    } else {
        for (r in 0 until h) { buf.position(r * rowStride); buf.get(bytes, r * w, w) }
    }
    val mat = Mat(h, w, CvType.CV_8UC1)
    mat.put(0, 0, bytes)
    val rot = image.imageInfo.rotationDegrees
    when (rot) {
        90 -> Core.rotate(mat, mat, Core.ROTATE_90_CLOCKWISE)
        180 -> Core.rotate(mat, mat, Core.ROTATE_180)
        270 -> Core.rotate(mat, mat, Core.ROTATE_90_COUNTERCLOCKWISE)
    }
    val fw = mat.cols(); val fh = mat.rows()
    val pts = DocumentDetector.detectGray(mat)
    mat.release()
    return pts?.let { LiveQuad(it.map { p -> Offset(p.x.toFloat(), p.y.toFloat()) }, fw, fh) }
}
