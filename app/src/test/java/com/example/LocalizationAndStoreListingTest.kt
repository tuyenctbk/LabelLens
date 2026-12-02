package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class LocalizationAndStoreListingTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "settings.gradle.kts").exists()) cwd else cwd.parentFile
    }

    private fun parseStringsXml(file: File): Map<String, String> {
        val dbFactory = DocumentBuilderFactory.newInstance()
        val dBuilder = dbFactory.newDocumentBuilder()
        val doc = dBuilder.parse(file)
        doc.documentElement.normalize()
        val nodes = doc.getElementsByTagName("string")
        val map = LinkedHashMap<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            val name = el.getAttribute("name")
            map[name] = el.textContent
        }
        return map
    }

    private fun extractPlaceholders(text: String): List<String> {
        val regex = Regex("%\\d+\\$[sd]")
        return regex.findAll(text).map { it.value }.sorted().toList()
    }

    @Test
    fun all20LocalesHaveExactKeyAndPlaceholderParity() {
        val root = projectRoot()
        val resDir = File(root, "app/src/main/res")
        val defaultFile = File(resDir, "values/strings.xml")
        assertTrue("Default strings.xml must exist", defaultFile.exists())

        val baseStrings = parseStringsXml(defaultFile)
        assertTrue("Default strings.xml should have > 200 keys", baseStrings.size > 200)
        assertEquals("LabelLens", baseStrings["app_name"])

        val expectedDirs = listOf(
            "values",
            "values-es",
            "values-fr",
            "values-de",
            "values-it",
            "values-pt-rBR",
            "values-ja",
            "values-ko",
            "values-zh-rCN",
            "values-zh-rTW",
            "values-vi",
            "values-th",
            "values-in",
            "values-ar",
            "values-hi",
            "values-tr",
            "values-ru",
            "values-pl",
            "values-nl",
            "values-ms",
        )
        assertEquals(20, expectedDirs.size)

        for (dirName in expectedDirs) {
            val file = File(resDir, "$dirName/strings.xml")
            assertTrue("Missing $dirName/strings.xml", file.exists())
            val localized = parseStringsXml(file)

            val missing = baseStrings.keys - localized.keys
            val extra = localized.keys - baseStrings.keys
            assertTrue("$dirName missing keys: $missing", missing.isEmpty())
            assertTrue("$dirName extra keys: $extra", extra.isEmpty())

            for ((key, baseVal) in baseStrings) {
                val locVal = localized[key] ?: ""
                assertTrue("$dirName/$key must not be blank", locVal.isNotBlank())
                val basePh = extractPlaceholders(baseVal)
                val locPh = extractPlaceholders(locVal)
                assertEquals(
                    "Placeholder mismatch in $dirName/$key: expected $basePh but got $locPh",
                    basePh,
                    locPh,
                )
            }
        }
    }

    @Test
    fun localesConfigLists20Locales() {
        val root = projectRoot()
        val configFile = File(root, "app/src/main/res/xml/locales_config.xml")
        assertTrue("locales_config.xml must exist", configFile.exists())
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(configFile)
        val locales = doc.getElementsByTagName("locale")
        assertEquals(20, locales.length)
    }

    @Test
    fun privacyPolicyHtmlExistsAndContainsRequiredDisclosures() {
        val root = projectRoot()
        val policyFile = File(root, "privacy_policy.html")
        assertTrue("privacy_policy.html must exist", policyFile.exists())
        val html = policyFile.readText()
        assertTrue(html.contains("LabelLens"))
        assertTrue(html.contains("com.soloprono.labellens"))
        assertTrue(html.contains("tuyenctbk@gmail.com"))
        assertTrue(html.contains("Firestore"))
        assertTrue(html.contains("BYOK"))
    }

    @Test
    fun storeListingCsvCompliesWithGooglePlayPoliciesForAll20Languages() {
        val root = projectRoot()
        val csvFile = File(root, "store_listing.csv")
        assertTrue("store_listing.csv must exist", csvFile.exists())

        val rows = parseCsv(csvFile.readText())
        assertEquals("Expected header + 20 language rows", 21, rows.size)

        val header = rows.first()
        assertEquals(
            listOf("language_code", "language_name", "app_name", "short_description", "full_description"),
            header,
        )

        val prohibitedTokens = listOf("free", "best", "#1", "top ", "download", "100%", " pro")
        val seenCodes = mutableSetOf<String>()

        for (i in 1 until rows.size) {
            val row = rows[i]
            assertEquals("Row $i column count", 5, row.size)
            val code = row[0]
            val appName = row[2]
            val shortDesc = row[3]
            val fullDesc = row[4]

            assertTrue("Duplicate language_code: $code", seenCodes.add(code))
            assertTrue("$code app_name empty", appName.isNotBlank())
            assertTrue(
                "$code app_name exceeds 30 chars (${appName.length}): '$appName'",
                appName.length <= 30,
            )
            assertTrue("$code short_description empty", shortDesc.isNotBlank())
            assertTrue(
                "$code short_description exceeds 80 chars (${shortDesc.length}): '$shortDesc'",
                shortDesc.length <= 80,
            )
            assertTrue("$code full_description empty", fullDesc.isNotBlank())
            assertTrue(
                "$code full_description exceeds 4000 chars (${fullDesc.length})",
                fullDesc.length <= 4000,
            )

            // No emojis / surrogate pairs in app_name or short_description
            assertFalse("$code app_name contains emoji/surrogate", appName.any { it.isSurrogate() })
            assertFalse(
                "$code short_description contains emoji/surrogate",
                shortDesc.any { it.isSurrogate() },
            )

            // No ALL CAPS app_name
            val letters = appName.filter { it.isLetter() }
            if (letters.any { it.isLowerCase() || it.isUpperCase() }) {
                assertFalse(
                    "$code app_name must not be ALL CAPS: '$appName'",
                    letters.isNotEmpty() && letters.all { it.isUpperCase() },
                )
            }

            // No prohibited promotional buzzwords in app_name
            val lowerName = appName.lowercase()
            for (token in prohibitedTokens) {
                assertFalse(
                    "$code app_name contains prohibited token '$token': '$appName'",
                    lowerName.contains(token),
                )
            }
        }
    }

    private fun parseCsv(input: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < input.length && input[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                    }
                    '\r' -> Unit
                    '\n' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        if (currentRow.any { it.isNotEmpty() }) {
                            rows.add(currentRow.toList())
                        }
                        currentRow.clear()
                    }
                    else -> field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            if (currentRow.any { it.isNotEmpty() }) {
                rows.add(currentRow.toList())
            }
        }
        return rows
    }
}
