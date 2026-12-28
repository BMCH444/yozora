package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.ui.settings.GithubReleases
import com.lagradost.cloudstream4.theme.CloudStreamPrimaryColor
import com.lagradost.cloudstream4.theme.CloudStreamThemeMode
import com.lagradost.cloudstream4.theme.perfToColor
import com.lagradost.cloudstream4.theme.perfToMode
import com.lagradost.cloudstream4.viewmodels.isInstalledVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class YozoraIdentityTest {
    @Test
    fun `installs beside CloudStream`() {
        assertTrue(BuildConfig.APPLICATION_ID.startsWith("app.yozora.player"))
    }

    @Test
    fun `updates come from the Yozora repository`() {
        assertEquals("BMCH444/yozora", "${GithubReleases.APK_USERNAME}/${GithubReleases.APK_REPOSITORY}")
    }

    @Test
    fun `the release that is installed is not offered as an update`() {
        assertTrue(isInstalledVersion(tagName = "v0.1.0", versionName = "0.1.0"))
        assertFalse(isInstalledVersion(tagName = "v0.2.0", versionName = "0.1.0"))
    }

    @Test
    fun `the Yozora theme can be picked`() {
        assertEquals(CloudStreamThemeMode.Yozora, perfToMode("Yozora"))
        assertEquals(CloudStreamPrimaryColor.YOZORA, perfToColor("Yozora"))
    }

    /** The settings pair names with values by position, so a language with a missing name shows the wrong theme. */
    @Test
    fun `theme names and values line up in every language`() {
        val files = File("src/main/res").listFiles { file -> file.name.startsWith("values") }.orEmpty()
            .map { File(it, "array.xml") }
            .filter { it.exists() }
        assertTrue(files.isNotEmpty())

        files.forEach { file ->
            val arrays = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
                .getElementsByTagName("string-array")
            val itemsByName = (0 until arrays.length).map { arrays.item(it) as org.w3c.dom.Element }
                .associate { array ->
                    val items = array.getElementsByTagName("item")
                    array.getAttribute("name") to (0 until items.length).map { items.item(it).textContent }
                }
            listOf("themes_names", "themes_overlay_names").forEach { name ->
                assertEquals("$name in $file", itemsByName[name]?.size, itemsByName["${name}_values"]?.size)
                assertEquals("$name in $file", "Yozora", itemsByName["${name}_values"]?.first() ?: "Yozora")
            }
        }
    }
}
