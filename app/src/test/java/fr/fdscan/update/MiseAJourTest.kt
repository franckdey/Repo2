package fr.fdscan.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Lecture de version.json (publié par build.yml) et comparaison avec la version installée. */
@RunWith(RobolectricTestRunner::class)
class MiseAJourTest {

    @Test fun lectureDuFichierPublie() {
        val v = MiseAJour.lireVersion("""{"versionCode": 3, "versionName": "1.0.3", "apk": "FD-Scan-1.0.3.apk"}""")!!
        assertEquals(VersionPubliee(3, "1.0.3", "FD-Scan-1.0.3.apk"), v)
    }

    @Test fun contenuInvalide() {
        assertNull(MiseAJour.lireVersion("pas du json"))
        assertNull(MiseAJour.lireVersion("""{"versionName": "1.0.3", "apk": "a.apk"}"""))
        assertNull(MiseAJour.lireVersion("""{"versionCode": 3, "versionName": "1.0.3"}"""))
    }

    @Test fun apkLimiteALaRelease() {
        // Seul un nom de fichier de la Release est accepté, pas une autre adresse.
        assertNull(MiseAJour.lireVersion("""{"versionCode": 3, "apk": "https://ailleurs.example/x.apk"}"""))
        assertNull(MiseAJour.lireVersion("""{"versionCode": 3, "apk": "../x.apk"}"""))
        assertNull(MiseAJour.lireVersion("""{"versionCode": 3, "apk": "FD-Scan.zip"}"""))
    }

    @Test fun nomParDefaut() {
        assertEquals("7", MiseAJour.lireVersion("""{"versionCode": 7, "apk": "a.apk"}""")!!.versionName)
    }

    @Test fun seulementSiPlusRecente() {
        val v = VersionPubliee(3, "1.0.3", "a.apk")
        assertTrue(MiseAJour.estPlusRecente(v, installee = 2))
        assertFalse(MiseAJour.estPlusRecente(v, installee = 3))
        assertFalse(MiseAJour.estPlusRecente(v, installee = 4))
    }
}
