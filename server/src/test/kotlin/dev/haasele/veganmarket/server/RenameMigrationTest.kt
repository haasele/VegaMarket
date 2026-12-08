package dev.haasele.veganmarket.server

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RenameMigrationTest {
    private fun tmp(): File = Files.createTempDirectory("vmdb").toFile().also { it.deleteOnExit() }

    @Test fun legacyDatabaseFileIsRenamedOnFirstStartAndKeepsItsData() {
        val d = tmp(); File(d, "prospekt-kompass.db").writeText("DATEN")
        val url = defaultDbUrl(d)
        assertTrue(url.endsWith("veganmarket.db"))
        assertFalse(File(d, "prospekt-kompass.db").exists())
        assertEquals("DATEN", File(d, "veganmarket.db").readText())
    }

    @Test fun existingNewDatabaseIsNeverOverwrittenByTheLegacyOne() {
        val d = tmp(); File(d, "prospekt-kompass.db").writeText("ALT"); File(d, "veganmarket.db").writeText("NEU")
        defaultDbUrl(d)
        assertEquals("NEU", File(d, "veganmarket.db").readText())
        assertTrue(File(d, "prospekt-kompass.db").exists(), "die alte Datei bleibt unangetastet")
    }

    @Test fun freshInstallJustUsesTheNewName() {
        val d = tmp()
        assertTrue(defaultDbUrl(d).endsWith("veganmarket.db")); assertFalse(File(d, "prospekt-kompass.db").exists())
    }
}
