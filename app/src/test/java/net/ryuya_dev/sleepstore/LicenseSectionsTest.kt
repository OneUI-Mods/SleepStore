package net.ryuya_dev.sleepstore

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LicenseSectionsTest {
    @Test
    fun preservesEveryCharacterAndExtractsRuntimeIds() {
        val original = File("src/main/assets/LICENSES.txt").readText()
        val sections = LicenseSections.split(original)
        assertEquals(9, sections.size)
        assertEquals(original, sections.values.joinToString(""))
        val ids = LicenseSections.coordinates(sections.getValue("runtime"))
        assertTrue(ids.any { it.startsWith("com.google.android.material:material:") })
        assertEquals(ids.distinct(), ids)
        assertEquals(File("../DEPENDENCIES.txt").readLines(), ids)
        assertEquals(ids, LicenseSections.coordinates(File("../THIRD_PARTY_NOTICES.md").readText()))
        assertTrue(ids.contains("dev.ryuya.xposedkit:xposed-runtime-kit:0.2.2"))
        assertFalse(ids.any { it.startsWith("io.github.libxposed:api:") })
        for (id in ids) assertTrue(sections.containsKey(LicenseSections.licenseFor(id).second))
    }

    @Test
    fun projectAndRuntimeKitShareTheSingleMitSection() {
        val assets = File("src/main/assets")
        val original = File(assets, "LICENSES.txt").readText()
        val project = File("../LICENSE").readText().trim()
        val sections = LicenseSections.split(original)
        assertEquals(project, sections.getValue("project").trim())
        assertEquals(original.indexOf(project), original.lastIndexOf(project))
        assertFalse(File(assets, "ui-licenses/project.txt").exists())
        assertEquals("MIT" to "project", LicenseSections.licenseFor("dev.ryuya.xposedkit:xposed-runtime-kit:0.2.2"))
        assertTrue(sections.getValue("dexkit").contains("GNU LESSER GENERAL PUBLIC LICENSE"))
    }

    @Test
    fun incompleteDocumentUsesFallback() {
        assertTrue(LicenseSections.split("short").isEmpty())
    }
}
