package de.networkxxiii.fernseher

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * German (values/) is the default language, English (values-en/) the second. Every translatable
 * string, in the app and in core:ui, exists in both, and nothing is translated that is marked
 * untranslatable.
 */
class StringResourcesTest {
    private val resDirs = listOf(File("src/main/res"), File("../core/ui/src/main/res"))

    private data class Strings(val translatable: Set<String>, val fixed: Set<String>)

    private fun read(dir: String): Strings {
        val files = resDirs.flatMap { res ->
            File(res, dir).listFiles { f -> f.name.startsWith("strings") && f.extension == "xml" }.orEmpty().toList()
        }
        val translatable = mutableSetOf<String>()
        val fixed = mutableSetOf<String>()
        for (file in files) {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            for (tag in listOf("string", "plurals", "string-array")) {
                val nodes = doc.getElementsByTagName(tag)
                for (i in 0 until nodes.length) {
                    val e = nodes.item(i) as Element
                    if (e.getAttribute("translatable") == "false") fixed += e.getAttribute("name")
                    else translatable += e.getAttribute("name")
                }
            }
        }
        return Strings(translatable, fixed)
    }

    @Test
    fun everyTranslatableStringExistsInGermanAndEnglish() {
        val de = read("values")
        val en = read("values-en")
        assertTrue("no German strings found", de.translatable.isNotEmpty())
        assertEquals("missing in English", emptySet<String>(), de.translatable - en.translatable)
        assertEquals("English only, missing in German", emptySet<String>(), en.translatable - de.translatable)
    }

    @Test
    fun untranslatableStringsAreNotTranslated() {
        val de = read("values")
        val en = read("values-en")
        assertEquals(emptySet<String>(), en.translatable intersect de.fixed)
        assertEquals("untranslatable strings belong in values/ only", emptySet<String>(), en.fixed)
    }
}
