package fr.fdscan.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
class SettingsTest {

    private lateinit var context: Context
    private lateinit var settings: Settings

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("fdscan", Context.MODE_PRIVATE).edit().clear().commit()
        settings = Settings(context)
    }

    /** 5 mars 2026, 14 h 07, heure locale. */
    private val date = Calendar.getInstance().apply { clear(); set(2026, Calendar.MARCH, 5, 14, 7) }.time

    @Test fun valeursParDefaut() {
        assertEquals(PageFilter.ENHANCED, settings.defaultFilter)
        assertEquals(PdfQuality.HIGH, settings.quality)
        assertEquals(PageSize.A4, settings.pageSize)
        assertTrue(settings.searchablePdf)
        assertFalse(settings.autoCapture)
        assertFalse(settings.askFolderEachTime)
        assertEquals(null, settings.folderUri)
        assertEquals("Scan {date} {heure}", settings.nameTemplate)
        assertTrue(settings.emailSubject.contains("{nom}"))
    }

    @Test fun reglagesConservesEntreDeuxLancements() {
        settings.defaultFilter = PageFilter.BW
        settings.quality = PdfQuality.MAX
        settings.pageSize = PageSize.LETTER
        settings.searchablePdf = false
        settings.emailTo = "a@exemple.fr"
        settings.torchLevel = 0.8f
        val relu = Settings(context)
        assertEquals(PageFilter.BW, relu.defaultFilter)
        assertEquals(PdfQuality.MAX, relu.quality)
        assertEquals(PageSize.LETTER, relu.pageSize)
        assertFalse(relu.searchablePdf)
        assertEquals("a@exemple.fr", relu.emailTo)
        assertEquals(0.8f, relu.torchLevel, 0.0001f)
    }

    @Test fun valeurInconnueRevientAuDefaut() {
        // Par exemple après la suppression d'un filtre dans une future version.
        context.getSharedPreferences("fdscan", Context.MODE_PRIVATE).edit()
            .putString("filter", "SEPIA").putString("quality", "?").putString("pageSize", "A3").commit()
        assertEquals(PageFilter.ENHANCED, settings.defaultFilter)
        assertEquals(PdfQuality.HIGH, settings.quality)
        assertEquals(PageSize.A4, settings.pageSize)
    }

    @Test fun nomParDefaut() {
        assertEquals("Scan 2026-03-05 14h07", settings.formatName(now = date))
    }

    @Test fun nomAvecNombreDePages() {
        assertEquals("Devis 3 pages", settings.formatName("Devis {pages} pages", pages = 3, now = date))
    }

    @Test fun nomSansCaracteresInterdits() {
        assertEquals("Facture 2026_03 _client_", settings.formatName("Facture 2026/03 <client>", now = date))
    }

    @Test fun nomVideRemplace() {
        assertEquals("Scan 2026-03-05 14h07", settings.formatName("   ", now = date))
    }

    @Test fun nettoyageDesNomsDeFichier() {
        assertEquals("a_b_c_d_e_f_g_h_i_j", Settings.sanitizeFileName("a\\b/c:d*e?f\"g<h>i|j"))
        assertEquals("deux_lignes", Settings.sanitizeFileName("deux\nlignes"))
        assertEquals("espaces", Settings.sanitizeFileName("  espaces  "))
        assertEquals(120, Settings.sanitizeFileName("x".repeat(300)).length)
    }

    @Test fun destinatairesMemorises() {
        assertTrue(settings.emailHistory.isEmpty())
        settings.rememberRecipient("  paul@exemple.fr ")
        settings.rememberRecipient("marie@exemple.fr, ")
        settings.rememberRecipient("PAUL@exemple.fr")
        settings.rememberRecipient("pas une adresse")
        val relu = Settings(context)
        assertEquals("PAUL@exemple.fr", relu.emailTo)
        assertEquals(listOf("PAUL@exemple.fr", "marie@exemple.fr"), relu.emailHistory)
    }

    @Test fun historiqueLimite() {
        (1..10).forEach { settings.rememberRecipient("a$it@exemple.fr") }
        assertEquals(Settings.MAX_HISTORY, settings.emailHistory.size)
        assertEquals("a10@exemple.fr", settings.emailHistory.first())
    }
}
