package dev.ytosko.smsorted

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Every language must say everything the English app says, with the same blanks to fill in. */
class TranslationsTest {
    private val res = File("src/main/res")
    private val english = read(File(res, "values/strings.xml"))
    private val languages = res.listFiles()!!.filter { it.name.startsWith("values-") && File(it, "strings.xml").exists() }
        .associate { it.name.removePrefix("values-") to read(File(it, "strings.xml")) }

    /** Plural forms besides "one" and "other" that a language needs. */
    private val extraForms = mapOf("es" to setOf("many"), "fr" to setOf("many"))

    /** Text by key. A plural has one entry per form, and a plain string has the single form "". */
    private fun read(file: File): Map<String, Map<String, String>> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        val entries = root.children().filter { it.getAttribute("translatable") != "false" }.map { e ->
            e.getAttribute("name") to
                if (e.tagName == "plurals") e.children().associate { it.getAttribute("quantity") to it.textContent } else mapOf("" to e.textContent)
        }
        val repeated = entries.groupBy { it.first }.filterValues { it.size > 1 }.keys
        assertTrue("Repeated in $file: $repeated", repeated.isEmpty())
        return entries.toMap()
    }

    private fun Element.children() = (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>()
    private fun placeholders(text: String) = Regex("%\\d+\\$[a-z]").findAll(text).map { it.value }.sorted().toList()

    private fun assertNoProblems(find: (String, Map<String, Map<String, String>>) -> List<String>) {
        assertTrue("No translations found in ${res.absolutePath}", languages.isNotEmpty())
        val problems = languages.flatMap { (language, texts) -> find(language, texts).map { "$language: $it" } }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test fun `no language misses a text or has one too many`() = assertNoProblems { _, texts ->
        (english.keys - texts.keys).map { "misses $it" } + (texts.keys - english.keys).map { "has extra $it" }
    }

    @Test fun `every language has the plural forms it needs`() = assertNoProblems { language, texts ->
        english.filterValues { "" !in it }.keys.filter { it in texts }.mapNotNull { key ->
            val needed = setOf("one", "other") + extraForms[language].orEmpty()
            if (texts.getValue(key).keys == needed) null else "$key has ${texts.getValue(key).keys}, needs $needed"
        }
    }

    /** "One" may say the number or leave it out where English does, as "one" also means zero in some languages. */
    @Test fun `placeholders are the same as in English`() = assertNoProblems { _, texts ->
        texts.filterKeys { it in english }.flatMap { (key, forms) ->
            val original = english.getValue(key)
            forms.mapNotNull { (form, text) ->
                val allowed = listOfNotNull(original[form], original["other"], original[""]).map(::placeholders)
                if (placeholders(text) in allowed) null else "$key $form has ${placeholders(text)}, English has $allowed"
            }
        }
    }

    /** Android silently drops an apostrophe without a backslash. */
    @Test fun `apostrophes are escaped`() = assertNoProblems { _, texts ->
        texts.filterValues { forms -> forms.values.any { Regex("(?<!\\\\)'").containsMatchIn(it) } }.keys.map { "$it has a bare apostrophe" }
    }

    @Test fun `the language list offers every translation`() {
        val list = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(res, "xml/languages.xml")).documentElement
        assertEquals(languages.keys + "en", list.children().map { it.getAttribute("android:name") }.toSet())
    }
}
