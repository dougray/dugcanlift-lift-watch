package com.dugcanlift.liftwear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The Spanish table has every English word, with the same placeholders, and says it is unreviewed.
 *
 * Lint's MissingTranslation (an error in build.gradle.kts) catches a missing key too, but only when
 * lint runs; this catches it in the unit tests, and catches what lint does not: a `%1$s` lost in
 * translation, which would crash or drop a number at runtime rather than show English.
 */
class SpanishTableTest {
    private val english = File("src/main/res/values/strings.xml")
    private val spanish = File("src/main/res/values-es/strings.xml")

    /** name -> every text it can show (a plural's items, or the one string). */
    private fun table(file: File): Map<String, List<String>> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val out = linkedMapOf<String, List<String>>()
        val nodes = doc.documentElement.childNodes
        for (i in 0 until nodes.length) {
            val e = nodes.item(i) as? Element ?: continue
            if (e.getAttribute("translatable") == "false") continue
            when (e.tagName) {
                "string" -> out[e.getAttribute("name")] = listOf(e.textContent)
                "plurals" -> {
                    val items = e.getElementsByTagName("item")
                    out["plurals/" + e.getAttribute("name")] = (0 until items.length).map { items.item(it).textContent }
                }
            }
        }
        return out
    }

    private fun placeholders(text: String): Set<String> =
        Regex("%(\\d+\\$)?[sd]").findAll(text).map { it.value }.toSet()

    @Test fun `every English entry has a Spanish one, and nothing extra`() {
        assertEquals(table(english).keys.sorted(), table(spanish).keys.sorted())
    }

    @Test fun `every Spanish entry keeps the English placeholders`() {
        val es = table(spanish)
        table(english).forEach { (name, texts) ->
            val want = texts.flatMap(::placeholders).toSet()
            es.getValue(name).forEach { text ->
                assertEquals("$name: \"$text\"", want, placeholders(text))
            }
        }
    }

    @Test fun `the Spanish table says it has not been reviewed`() {
        assertTrue(spanish.readText().contains("First-pass Spanish, needs review by LIFT's testers (2026-12-05)"))
    }
}
