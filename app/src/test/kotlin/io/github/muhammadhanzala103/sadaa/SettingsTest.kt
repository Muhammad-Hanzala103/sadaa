package io.github.muhammadhanzala103.sadaa

import io.github.muhammadhanzala103.sadaa.data.AppJson
import io.github.muhammadhanzala103.sadaa.data.EncoderSetting
import io.github.muhammadhanzala103.sadaa.data.FilterSetting
import io.github.muhammadhanzala103.sadaa.data.FilterType
import io.github.muhammadhanzala103.sadaa.data.Library
import io.github.muhammadhanzala103.sadaa.data.Mode
import io.github.muhammadhanzala103.sadaa.data.RecordSettings
import io.github.muhammadhanzala103.sadaa.ui.Format
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class SettingsTest {
    @Test
    fun `size goal gives a bitrate that reaches this size`() {
        for ((hours, megabytes) in listOf(3f to 20f, 2f to 15f, 1f to 60f)) {
            val bitrate = EncoderSetting.bitrateFor(hours, megabytes, 20)
            val size = EncoderSetting(bitrate = bitrate).bytesPerHour * hours / 1e6
            assertEquals(megabytes.toDouble(), size, 0.2)
        }
        assertEquals(EncoderSetting.MIN_BITRATE, EncoderSetting.bitrateFor(10f, 5f, 20))
        assertEquals(EncoderSetting.MAX_BITRATE, EncoderSetting.bitrateFor(0.5f, 2000f, 20))
    }

    @Test
    fun `every filter appears once and keeps its saved place`() {
        val settings = RecordSettings(filters = listOf(FilterSetting("limiter", true), FilterSetting("unknown", true), FilterSetting("gate"), FilterSetting("limiter")))
        val all = settings.allFilters
        assertEquals(listOf("limiter", "gate"), all.take(2).map { it.type })
        assertEquals(FilterType.entries.map { it.id }.toSet(), all.map { it.type }.toSet())
        assertEquals(FilterType.entries.size, all.size)
    }

    @Test
    fun `engine gets the input gain first and only filters that are on`() {
        val settings = RecordSettings(inputGainDb = 6f, filters = listOf(FilterSetting("gate"), FilterSetting("limiter", true)))
        val json = AppJson.parseToJsonElement(settings.toEngineJson("Test")).jsonObject
        assertEquals(listOf("gain", "limiter"), json["filters"]!!.jsonArray.map { it.jsonObject["type"]!!.jsonPrimitive.content })
        assertEquals("Test", json["encoder"]!!.jsonObject["title"]!!.jsonPrimitive.content)
        assertEquals(false, json["auto"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun `modes use known filters within their limits and survive saving`() {
        for (mode in Mode.entries) {
            for (filter in mode.settings.filters) {
                val type = FilterType.of(filter.type)!!
                filter.params.forEach { (key, value) ->
                    val param = type.params.single { it.key == key }
                    assertTrue("${mode.id} ${filter.type} $key", value in param.min..param.max)
                }
            }
            assertEquals(mode.settings, AppJson.decodeFromString<RecordSettings>(AppJson.encodeToString(mode.settings)))
        }
    }

    @Test
    fun `file names work everywhere`() {
        assertEquals("a-b-c-.opus", Library.fileName("a/b:c?"))
        assertEquals("Lecture 1.opus", Library.fileName(" Lecture 1. "))
        assertTrue(Library.fileName("...").length > ".opus".length)
        assertTrue(Library.fileName("x".repeat(500)).length <= 110)
    }

    @Test
    fun `numbers are written plainly`() {
        assertEquals("0:07", Format.time(7_900))
        assertEquals("1:02:03", Format.time(3_723_000))
        assertEquals("3:05.4", Format.exactTime(185_420))
        assertEquals("16 kbit/s", Format.bitrate(16_000))
        assertEquals("2.5:1", Format.value(2.5f, ":1"))
        assertEquals("17.8 MB", Format.size(17_800_000))
    }

    /** Both languages must have the same texts with the same places for numbers and names. */
    @Test
    fun `both languages are complete`() {
        fun texts(folder: String): Map<String, String> {
            val file = File("src/main/res/$folder/strings.xml")
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
            return (0 until nodes.length).map { nodes.item(it) }
                .filter { it.attributes.getNamedItem("translatable")?.nodeValue != "false" }
                .associate { it.attributes.getNamedItem("name").nodeValue to it.textContent }
        }
        val english = texts("values")
        val roman = texts("values-b+ur+Latn")
        assertEquals(english.keys, roman.keys)
        val holes = Regex("%[sd]")
        english.forEach { (name, text) -> assertEquals(name, holes.findAll(text).map { it.value }.toList(), holes.findAll(roman[name]!!).map { it.value }.toList()) }
        roman.forEach { (name, text) -> assertTrue(name, text.none { it in '\u0600'..'\u06FF' || it in '\u0900'..'\u097F' }) }
    }
}
