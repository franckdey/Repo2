package fr.fdscan.data

import android.graphics.PointF
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Ce qu'il faut pour rouvrir un document des Récents et en reprendre le cadrage :
 * la photo d'origine de chaque page (déjà orientée) et les réglages de la page.
 * Rangé dans le sous-dossier « source » du document, purgé avec lui.
 */
data class SourcePage(
    /** Nom du fichier image dans le dossier « source ». */
    val file: String,
    val width: Int,
    val height: Int,
    val quad: Quad,
    val autoRotation: Int,
    val userRotation: Int,
    val filter: PageFilter,
)

object SourcePages {
    const val DIR = "source"
    private const val INDEX = "pages.json"

    fun dir(doc: File) = File(doc, DIR)

    fun exists(doc: File) = File(dir(doc), INDEX).exists()

    fun toJson(pages: List<SourcePage>): String = JSONArray(
        pages.map { p ->
            JSONObject()
                .put("file", p.file)
                .put("w", p.width)
                .put("h", p.height)
                .put("quad", JSONArray(p.quad.points().flatMap { listOf(it.x.toDouble(), it.y.toDouble()) }))
                .put("autoRotation", p.autoRotation)
                .put("userRotation", p.userRotation)
                .put("filter", p.filter.name)
        },
    ).toString()

    /** Null si le contenu est illisible. */
    fun fromJson(json: String): List<SourcePage>? = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val q = o.getJSONArray("quad")
            require(q.length() == 8)
            val pts = (0 until 4).map { k -> PointF(q.getDouble(2 * k).toFloat(), q.getDouble(2 * k + 1).toFloat()) }
            val file = o.getString("file")
            require(!file.contains('/') && !file.contains(".."))
            SourcePage(
                file = file,
                width = o.getInt("w"),
                height = o.getInt("h"),
                quad = Quad.fromList(pts),
                autoRotation = o.optInt("autoRotation"),
                userRotation = o.optInt("userRotation"),
                filter = runCatching { PageFilter.valueOf(o.getString("filter")) }.getOrDefault(PageFilter.ENHANCED),
            )
        }
    }.getOrNull()

    fun write(doc: File, pages: List<SourcePage>) {
        dir(doc).mkdirs()
        File(dir(doc), INDEX).writeText(toJson(pages))
    }

    fun read(doc: File): List<SourcePage>? =
        runCatching { File(dir(doc), INDEX).readText() }.getOrNull()?.let(::fromJson)
            ?.takeIf { list -> list.isNotEmpty() && list.all { File(dir(doc), it.file).exists() } }
}
