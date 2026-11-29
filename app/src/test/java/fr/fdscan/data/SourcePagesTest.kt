package fr.fdscan.data

import android.content.Context
import android.graphics.PointF
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Réglages des pages gardés avec un document des Récents, pour reprendre le cadrage plus tard. */
@RunWith(RobolectricTestRunner::class)
class SourcePagesTest {

    private val quad = Quad(PointF(10f, 12.5f), PointF(90f, 8f), PointF(95f, 130f), PointF(5f, 125f))
    private val pages = listOf(
        SourcePage("p1.jpg", 100, 140, quad, 90, 270, PageFilter.GRAY),
        SourcePage("p2.jpg", 3000, 4000, Quad.full(3000, 4000), 0, 0, PageFilter.ORIGINAL),
    )

    @Test fun allerRetour() {
        val relu = SourcePages.fromJson(SourcePages.toJson(pages))!!
        assertEquals(pages.size, relu.size)
        for ((a, b) in pages.zip(relu)) {
            assertEquals(a.file, b.file); assertEquals(a.width, b.width); assertEquals(a.height, b.height)
            assertEquals(a.autoRotation, b.autoRotation); assertEquals(a.userRotation, b.userRotation)
            assertEquals(a.filter, b.filter)
            for ((p, q) in a.quad.points().zip(b.quad.points())) {
                assertEquals(p.x, q.x, 1e-4f); assertEquals(p.y, q.y, 1e-4f)
            }
        }
    }

    @Test fun contenuInvalide() {
        assertNull(SourcePages.fromJson("pas du json"))
        assertNull(SourcePages.fromJson("""[{"file":"p1.jpg","w":1,"h":1,"quad":[0,0,1,1]}]"""))
        assertNull(SourcePages.fromJson("""[{"file":"../x.jpg","w":1,"h":1,"quad":[0,0,1,0,1,1,0,1]}]"""))
    }

    @Test fun filtreInconnuRemplaceParDefaut() {
        val j = """[{"file":"p1.jpg","w":1,"h":1,"quad":[0,0,1,0,1,1,0,1],"filter":"NOUVEAU"}]"""
        assertEquals(PageFilter.ENHANCED, SourcePages.fromJson(j)!![0].filter)
    }

    @Test fun lectureExigeLesImages() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val doc = File(ctx.filesDir, "doc-test").apply { deleteRecursively(); mkdirs() }
        SourcePages.write(doc, pages)
        assertNull("photos manquantes", SourcePages.read(doc))
        pages.forEach { File(SourcePages.dir(doc), it.file).writeText("x") }
        assertEquals(2, SourcePages.read(doc)!!.size)
    }
}
