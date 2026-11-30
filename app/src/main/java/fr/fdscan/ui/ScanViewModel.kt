package fr.fdscan.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.fdscan.data.ContentKind
import fr.fdscan.data.OcrPage
import fr.fdscan.data.PageFilter
import fr.fdscan.data.Quad
import fr.fdscan.data.RecentDoc
import fr.fdscan.data.RecentRepository
import fr.fdscan.data.ScanPage
import fr.fdscan.data.SourcePage
import fr.fdscan.data.SourcePages
import fr.fdscan.data.Settings
import fr.fdscan.export.DocxWriter
import fr.fdscan.export.OfficePage
import fr.fdscan.export.PdfPageInput
import fr.fdscan.export.PdfWriter
import fr.fdscan.export.XlsxWriter
import fr.fdscan.imaging.DocumentDetector
import fr.fdscan.update.MiseAJour
import fr.fdscan.update.VersionPubliee
import fr.fdscan.imaging.Filters
import fr.fdscan.imaging.ImageIo
import fr.fdscan.ocr.ContentAnalyzer
import fr.fdscan.ocr.OcrEngine
import fr.fdscan.ocr.PageAnalysis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class ExportOptions(
    val name: String,
    val print: Boolean,
    val save: Boolean,
    val folder: Uri?,
    val email: Boolean,
    val share: Boolean,
    val word: Boolean,
    val excel: Boolean,
    val images: Boolean,
)

data class ExportResult(val doc: RecentDoc, val toSend: List<File>, val error: String?)

data class Analysis(
    val pages: List<PageAnalysis>,
    val text: String,
) {
    val handwritten get() = pages.any { it.kind == ContentKind.HANDWRITTEN_TEXT || it.kind == ContentKind.HANDWRITTEN_TABLE }
    val hasTable get() = pages.any { it.kind == ContentKind.HANDWRITTEN_TABLE || it.kind == ContentKind.PRINTED_TABLE }
    val hasText get() = pages.any { it.kind != ContentKind.NO_TEXT }
}

class ScanViewModel(app: Application) : AndroidViewModel(app) {
    val settings = Settings(app)
    val recentRepo = RecentRepository(app)

    val pages = mutableStateListOf<ScanPage>()
    var pending by mutableStateOf(0)
        private set
    var lastError by mutableStateOf<String?>(null)
    var analysis by mutableStateOf<Analysis?>(null)
        private set
    var analyzing by mutableStateOf(false)
        private set
    var exporting by mutableStateOf(false)
        private set
    var recent by mutableStateOf<List<RecentDoc>>(emptyList())
        private set
    /** Document des Récents rouvert avec « Modifier » ; le prochain export le remplace. */
    var editing by mutableStateOf<RecentDoc?>(null)
        private set

    private val sessionDir = File(app.filesDir, "session").apply { mkdirs() }
    private val mutex = Mutex()
    private val previewCache = object : LruCache<String, Bitmap>(64 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Nouvelle version disponible sur GitHub (null : à jour, ou pas de réseau). */
    var update by mutableStateOf<VersionPubliee?>(null)
        private set
    var updating by mutableStateOf(false)
        private set

    init {
        refreshRecent()
        viewModelScope.launch(Dispatchers.IO) { update = MiseAJour.verifier() }
    }

    /** Télécharge et installe la mise à jour ; [onError] reçoit un message à afficher. */
    fun installUpdate(onError: (String) -> Unit) {
        val v = update ?: return
        if (updating) return
        val ctx = getApplication<Application>()
        if (!MiseAJour.installationAutorisee(ctx)) {
            onError("Autorisez FD Scan à installer des applis, puis revenez et réessayez")
            runCatching { MiseAJour.ouvrirAutorisation(ctx) }
            return
        }
        updating = true
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { MiseAJour.telechargerEtInstaller(ctx, v) }
                .onFailure { withContext(Dispatchers.Main) { onError("Mise à jour impossible : vérifiez la connexion internet") } }
            updating = false
        }
    }

    fun refreshRecent() {
        viewModelScope.launch(Dispatchers.IO) { recent = recentRepo.list() }
    }

    fun newCaptureFile(): File = File(sessionDir, "cap_${System.currentTimeMillis()}.jpg")

    // ---------- capture & processing ----------

    /** [detect] = false : page déjà recadrée (scanner Google), on garde l'image entière. */
    fun addCapture(file: File, detect: Boolean = true) {
        pending++
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val page = mutex.withLock { process(file, detect) }
                withContext(Dispatchers.Main) { pages += page }
            } catch (t: Throwable) {
                lastError = "Traitement de la page impossible : ${t.message}"
            } finally {
                withContext(Dispatchers.Main) { pending-- }
            }
        }
    }

    /** Pages rendues par le scanner Google, déjà recadrées : copiées dans la session, sans nouvelle détection. */
    fun addScannedPages(uris: List<Uri>) {
        val ctx = getApplication<Application>()
        uris.forEach { uri ->
            val f = File(sessionDir, "gms_${UUID.randomUUID()}.jpg")
            runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
                    ?: error("page illisible")
            }.onSuccess { addCapture(f, detect = false) }.onFailure { lastError = "Page du scanner illisible : ${it.message}" }
        }
    }

    fun importImages(uris: List<Uri>) {
        val ctx = getApplication<Application>()
        uris.forEach { uri ->
            val f = newCaptureFile().let { File(it.parentFile, "imp_${UUID.randomUUID()}.jpg") }
            runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
            }.onSuccess { addCapture(f) }.onFailure { lastError = "Import impossible : ${it.message}" }
        }
    }

    private suspend fun process(file: File, detect: Boolean = true): ScanPage {
        val bmp = ImageIo.decodeOriented(file, MAX_SIDE)
        val w = bmp.width; val h = bmp.height
        val quad = (if (detect) DocumentDetector.detect(bmp) else null) ?: Quad.full(w, h)
        val warped = DocumentDetector.warp(bmp, quad)
        bmp.recycle()
        val (rotation, ocr) = OcrEngine.detectOrientation(warped)
        val upright = ImageIo.rotate(warped, rotation)
        val id = UUID.randomUUID().toString()
        val out = File(sessionDir, "${id}_page.jpg")
        ImageIo.saveJpeg(upright, out, 96)
        upright.recycle()
        return ScanPage(
            id = id, original = file, originalWidth = w, originalHeight = h, quad = quad,
            autoRotation = rotation, filter = settings.defaultFilter, warped = out, ocr = ocr,
        )
    }

    private suspend fun rewarp(page: ScanPage): ScanPage = withContext(Dispatchers.Default) {
        mutex.withLock {
            renderWarped(page)
            page.copy(revision = page.revision + 1, ocr = null)
        }
    }

    /** Recadre, redresse et oriente la photo d'origine de [page] dans [ScanPage.warped]. */
    private fun renderWarped(page: ScanPage) {
        val bmp = ImageIo.decodeOriented(page.original, MAX_SIDE)
        val warped = DocumentDetector.warp(bmp, page.quad)
        bmp.recycle()
        val upright = ImageIo.rotate(warped, page.rotation)
        ImageIo.saveJpeg(upright, page.warped, 96)
        upright.recycle()
    }

    /**
     * Rouvre un document des Récents pour reprendre cadrage, rotation, filtre ou ordre des pages.
     * Remplace le scan en cours. Renvoie false si le document n'a plus ses photos d'origine.
     */
    fun editRecent(doc: RecentDoc): Boolean {
        val src = SourcePages.read(doc.dir)
        if (src == null) return false
        pages.clear()
        analysis = null
        previewCache.evictAll()
        editing = doc
        pending = src.size
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val loaded = mutex.withLock {
                    sessionDir.listFiles()?.forEach { it.delete() }
                    src.map { sp ->
                        val id = UUID.randomUUID().toString()
                        val original = File(sessionDir, "src_$id.jpg")
                        File(SourcePages.dir(doc.dir), sp.file).copyTo(original, overwrite = true)
                        val page = ScanPage(
                            id = id, original = original, originalWidth = sp.width, originalHeight = sp.height,
                            quad = sp.quad, autoRotation = sp.autoRotation, userRotation = sp.userRotation,
                            filter = sp.filter, warped = File(sessionDir, "${id}_page.jpg"),
                        )
                        renderWarped(page)
                        page
                    }
                }
                withContext(Dispatchers.Main) { pages.addAll(loaded) }
            } catch (t: Throwable) {
                lastError = "Ouverture du document impossible : ${t.message}"
                withContext(Dispatchers.Main) { editing = null }
            } finally {
                withContext(Dispatchers.Main) { pending = 0 }
            }
        }
        return true
    }

    private fun replace(id: String, transform: suspend (ScanPage) -> ScanPage) {
        val idx = pages.indexOfFirst { it.id == id }
        if (idx < 0) return
        viewModelScope.launch {
            val updated = runCatching { transform(pages[idx]) }.getOrElse { lastError = it.message; return@launch }
            val i = pages.indexOfFirst { it.id == id }
            if (i >= 0) pages[i] = updated
            analysis = null
        }
    }

    fun setQuad(id: String, quad: Quad) = replace(id) { rewarp(it.copy(quad = quad)) }

    fun rotate(id: String) = replace(id) { rewarp(it.copy(userRotation = (it.userRotation + 90) % 360)) }

    fun setFilter(id: String, filter: PageFilter) = replace(id) { it.copy(filter = filter) }

    fun setFilterAll(filter: PageFilter) {
        for (i in pages.indices) pages[i] = pages[i].copy(filter = filter)
    }

    fun delete(id: String) { pages.removeAll { it.id == id } }

    fun move(id: String, delta: Int) {
        val i = pages.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in pages.indices) return
        val p = pages.removeAt(i)
        pages.add(j, p)
    }

    fun clearSession() {
        editing = null
        pages.clear()
        analysis = null
        previewCache.evictAll()
        viewModelScope.launch(Dispatchers.IO) { sessionDir.listFiles()?.forEach { it.delete() } }
    }

    // ---------- previews ----------

    suspend fun preview(page: ScanPage, maxSide: Int, filtered: Boolean = true): Bitmap = withContext(Dispatchers.Default) {
        val key = "${page.id}-${page.revision}-${if (filtered) page.filter else "raw"}-$maxSide"
        previewCache.get(key) ?: run {
            val base = ImageIo.decodeSampled(page.warped, maxSide)
            val out = if (filtered && page.filter != PageFilter.ORIGINAL) Filters.apply(base, page.filter).also { base.recycle() } else base
            previewCache.put(key, out)
            out
        }
    }

    suspend fun originalPreview(page: ScanPage, maxSide: Int): Bitmap = withContext(Dispatchers.Default) {
        val key = "${page.id}-orig-$maxSide"
        previewCache.get(key) ?: ImageIo.decodeOriented(page.original, maxSide).also { previewCache.put(key, it) }
    }

    // ---------- analysis (OCR, handwriting, tables) ----------

    fun analyze() {
        if (analyzing || analysis != null || pages.isEmpty()) return
        analyzing = true
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val results = mutableListOf<PageAnalysis>()
                val snapshot = withContext(Dispatchers.Main) { pages.toList() }
                for (p in snapshot) {
                    val bmp = ImageIo.decodeSampled(p.warped, 2600)
                    val ocr = runCatching { OcrEngine.recognize(bmp) }.getOrNull()
                    results += ContentAnalyzer.analyze(bmp, ocr)
                    bmp.recycle()
                    if (ocr != null) withContext(Dispatchers.Main) {
                        val i = pages.indexOfFirst { it.id == p.id }
                        if (i >= 0) pages[i] = pages[i].copy(ocr = ocr)
                    }
                }
                val text = withContext(Dispatchers.Main) { pages.mapNotNull { it.ocr?.plainText }.joinToString("\n\n— — —\n\n") }
                analysis = Analysis(results, text)
            } catch (t: Throwable) {
                lastError = "Analyse impossible : ${t.message}"
            } finally {
                analyzing = false
            }
        }
    }

    // ---------- export ----------

    suspend fun export(o: ExportOptions): ExportResult = withContext(Dispatchers.Default) {
        exporting = true
        try {
            val ctx = getApplication<Application>()
            val snapshot = withContext(Dispatchers.Main) { pages.toList() }
            val dir = recentRepo.newDir()
            val base = Settings.sanitizeFileName(o.name).ifBlank { settings.formatName(pages = snapshot.size) }
            val q = settings.quality
            val files = mutableListOf<File>()

            // 1. PDF (always: it is what gets printed, mailed and kept 10 days).
            val pdf = File(dir, "$base.pdf")
            val imageFiles = mutableListOf<File>()
            PdfWriter(settings.pageSize, settings.searchablePdf).write(pdf, base, snapshot.size) { i ->
                val p = snapshot[i]
                val src = ImageIo.decodeSampled(p.warped, q.maxSide)
                val img = if (p.filter == PageFilter.ORIGINAL) src else Filters.apply(src, p.filter).also { src.recycle() }
                if (i == 0) ImageIo.saveJpeg(ImageIo.fitInside(img.copy(Bitmap.Config.ARGB_8888, false), 480), File(dir, "thumb.jpg"), 85)
                val jpeg = ImageIo.jpegBytes(img, q.jpeg)
                if (o.images) {
                    val f = File(dir, if (snapshot.size == 1) "$base.jpg" else "$base - page ${i + 1}.jpg")
                    f.writeBytes(jpeg); imageFiles += f
                }
                val input = PdfPageInput(jpeg, img.width, img.height, p.ocr, p.filter == PageFilter.BW || p.filter == PageFilter.GRAY)
                img.recycle()
                input
            }
            files += pdf

            // 2. Word / Excel rebuilt from the recognised text.
            val a = analysis
            if (o.word || o.excel) {
                val ocrs: List<OcrPage> = snapshot.map { it.ocr ?: OcrPage(emptyList()) }
                val note = if (a?.handwritten == true) "Texte reconnu à partir d'un document manuscrit : relisez-le avant usage." else null
                if (o.word) {
                    val officePages = ocrs.mapIndexed { i, ocr ->
                        val pa = a?.pages?.getOrNull(i)
                        val table = pa?.kind == ContentKind.HANDWRITTEN_TABLE || pa?.kind == ContentKind.PRINTED_TABLE
                        if (table && pa != null) OfficePage.Table(ContentAnalyzer.buildTable(ocr, pa.grid))
                        else OfficePage.Paragraphs(ocr.blocks.map { b -> b.lines.joinToString("\n") { it.text } })
                    }
                    val f = File(dir, "$base.docx"); DocxWriter.write(f, base, officePages, note); files += f
                }
                if (o.excel) {
                    val sheets = ocrs.mapIndexed { i, ocr ->
                        val grid = a?.pages?.getOrNull(i)?.grid ?: fr.fdscan.ocr.Grid(emptyList(), emptyList())
                        "Page ${i + 1}" to ContentAnalyzer.buildTable(ocr, grid)
                    }
                    val f = File(dir, "$base.xlsx"); XlsxWriter.write(f, sheets); files += f
                }
            }
            files += imageFiles

            // 3. Save to the chosen folder.
            var savedTo: String? = null
            var error: String? = null
            if (o.save && o.folder != null) {
                savedTo = runCatching { fr.fdscan.export.Actions.saveToFolder(ctx, o.folder, files) }
                    .getOrElse { error = "Enregistrement impossible : ${it.message}"; null }
            }
            // 4. Photos d'origine et réglages des pages, pour pouvoir reprendre le cadrage plus tard.
            runCatching {
                val sources = snapshot.mapIndexed { i, p ->
                    val name = "p${i + 1}.jpg"
                    val bmp = ImageIo.decodeOriented(p.original, MAX_SIDE)
                    ImageIo.saveJpeg(bmp, File(SourcePages.dir(dir), name), 90)
                    val sp = SourcePage(name, bmp.width, bmp.height, p.quad, p.autoRotation, p.userRotation, p.filter)
                    bmp.recycle()
                    sp
                }
                SourcePages.write(dir, sources)
            }.onFailure { SourcePages.dir(dir).deleteRecursively() }

            val doc = RecentDoc(dir, base, System.currentTimeMillis(), snapshot.size, files, savedTo, o.email, o.print)
            recentRepo.write(doc)
            // Un document modifié remplace l'ancien dans les Récents.
            val replaced = withContext(Dispatchers.Main) { editing }
            if (replaced != null && replaced.dir != dir) recentRepo.delete(replaced)
            refreshRecent()
            ExportResult(doc, files.filter { it.extension != "jpg" || o.images }, error)
        } finally {
            exporting = false
        }
    }

    fun saveRecent(doc: RecentDoc, folder: Uri, onDone: (String?) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val r = runCatching { fr.fdscan.export.Actions.saveToFolder(getApplication(), folder, doc.files) }
            r.onSuccess { recentRepo.write(doc.copy(savedTo = it)); refreshRecent() }
            withContext(Dispatchers.Main) { onDone(r.exceptionOrNull()?.message) }
        }
    }

    fun markRecent(doc: RecentDoc, emailed: Boolean? = null, printed: Boolean? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val cur = recentRepo.read(doc.dir) ?: return@launch
            recentRepo.write(cur.copy(emailed = emailed ?: cur.emailed, printed = printed ?: cur.printed))
            refreshRecent()
        }
    }

    fun deleteRecent(doc: RecentDoc) {
        viewModelScope.launch(Dispatchers.IO) { recentRepo.delete(doc); refreshRecent() }
    }

    companion object {
        /** Longest side kept from the camera photo: ~ 400 dpi on an A4 page. */
        const val MAX_SIDE = 4800
    }
}
