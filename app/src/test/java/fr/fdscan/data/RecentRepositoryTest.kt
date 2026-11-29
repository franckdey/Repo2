package fr.fdscan.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Les documents « Récents » restent 24 h puis sont purgés. */
@RunWith(RobolectricTestRunner::class)
class RecentRepositoryTest {

    private lateinit var context: Context
    private lateinit var repo: RecentRepository
    private val heure = 60L * 60 * 1000

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "recent").deleteRecursively()
        repo = RecentRepository(context)
    }

    private fun doc(name: String, createdAt: Long, vararg files: String, savedTo: String? = null): RecentDoc {
        val dir = File(File(context.filesDir, "recent"), createdAt.toString()).apply { mkdirs() }
        val list = files.map { File(dir, it).apply { writeText("x") } }
        return RecentDoc(dir, name, createdAt, 2, list, savedTo, emailed = true, printed = false).also { repo.write(it) }
    }

    @Test fun ecritureEtRelecture() {
        val now = System.currentTimeMillis()
        val d = doc("Facture", now, "Facture.pdf", "Facture.docx", savedTo = "Documents")
        val r = repo.read(d.dir)!!
        assertEquals("Facture", r.name)
        assertEquals(now, r.createdAt)
        assertEquals(2, r.pageCount)
        assertEquals(listOf("Facture.pdf", "Facture.docx"), r.files.map { it.name })
        assertEquals("Documents", r.savedTo)
        assertTrue(r.emailed)
        assertFalse(r.printed)
        assertEquals("Facture.pdf", r.pdf?.name)
        assertEquals(now + 10 * 24 * heure, r.expiresAt)
    }

    @Test fun fichiersAOuvrirParType() {
        val d = repo.read(doc("Relevé", System.currentTimeMillis(), "Relevé.pdf", "Relevé.docx", "Relevé.xlsx").dir)!!
        assertEquals("Relevé.pdf", d.pdf?.name)
        assertEquals("Relevé.docx", d.word?.name)
        assertEquals("Relevé.xlsx", d.excel?.name)
        val seul = repo.read(doc("Note", System.currentTimeMillis() - 1, "Note.pdf").dir)!!
        assertNull(seul.word)
        assertNull(seul.excel)
    }

    @Test fun pasDeDossierEnregistre() {
        val d = doc("A", System.currentTimeMillis(), "A.pdf")
        assertNull(repo.read(d.dir)!!.savedTo)
    }

    @Test fun fichierSupprimeIgnore() {
        val d = doc("A", System.currentTimeMillis(), "A.pdf", "A.xlsx")
        File(d.dir, "A.xlsx").delete()
        assertEquals(listOf("A.pdf"), repo.read(d.dir)!!.files.map { it.name })
    }

    @Test fun metaIllisibleDonneNull() {
        val dir = File(File(context.filesDir, "recent"), "123").apply { mkdirs() }
        File(dir, "meta.json").writeText("{pas du json")
        assertNull(repo.read(dir))
    }

    @Test fun listeDuPlusRecentAuPlusAncien() {
        val now = System.currentTimeMillis()
        doc("Ancien", now - 3 * heure)
        doc("Récent", now - 1 * heure)
        doc("Milieu", now - 2 * heure)
        assertEquals(listOf("Récent", "Milieu", "Ancien"), repo.list().map { it.name })
    }

    @Test fun purgeApres10Jours() {
        val now = System.currentTimeMillis()
        val garde = doc("Garde", now - 9 * 24 * heure)
        val supprime = doc("Supprimé", now - 11 * 24 * heure)
        assertEquals(1, repo.purge(now))
        assertTrue(garde.dir.exists())
        assertFalse(supprime.dir.exists())
    }

    @Test fun purgeDesRestesSansMeta() {
        val now = System.currentTimeMillis()
        val vieux = File(File(context.filesDir, "recent"), (now - 11 * 24 * heure).toString()).apply { mkdirs() }
        val neuf = File(File(context.filesDir, "recent"), (now - heure).toString()).apply { mkdirs() }
        assertEquals(1, repo.purge(now))
        assertFalse(vieux.exists())
        assertTrue("un dossier en cours d'écriture n'est pas supprimé", neuf.exists())
    }

    @Test fun suppression() {
        val d = doc("A", System.currentTimeMillis(), "A.pdf")
        repo.delete(d)
        assertFalse(d.dir.exists())
        assertTrue(repo.list().isEmpty())
    }

    @Test fun modifiableSeulementAvecLesPhotosDorigine() {
        val d = doc("A", System.currentTimeMillis(), "A.pdf")
        assertFalse(repo.read(d.dir)!!.editable)
        SourcePages.dir(d.dir).mkdirs()
        File(SourcePages.dir(d.dir), "p1.jpg").writeText("x")
        SourcePages.write(d.dir, listOf(SourcePage("p1.jpg", 100, 200, Quad.full(100, 200), 90, 0, PageFilter.BW)))
        val r = repo.read(d.dir)!!
        assertTrue(r.editable)
        assertEquals(listOf("A.pdf"), r.files.map { it.name }) // les photos d'origine ne sont ni envoyées ni partagées
        assertEquals(1, SourcePages.read(d.dir)!!.size)
        repo.delete(r)
        assertFalse(SourcePages.dir(d.dir).exists())
    }
}
