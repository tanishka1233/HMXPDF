package com.hmx.pdf.security

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element

/**
 * Configuration regression tests for the Phase 1 security hardening. They read the checked-in
 * resource XML, manifest and Gradle files directly, so a future edit cannot silently re-open the
 * app-specific external files tree through FileProvider, drop a sensitive backup exclusion, or
 * disable WebView Safe Browsing globally.
 *
 * These are plain JVM tests: the files are configuration, and their meaning is defined by the
 * platform, not by a running device.
 */
class SecurityConfigTest {

    private val androidNs = "http://schemas.android.com/apk/res/android"

    private val sensitiveExcludes = setOf(
        "external/Documents/",
        "external/Downloads/",
        "file/signatures/",
        "file/office-home/",
        "sharedpref/clearpdf_recents.xml",
        "sharedpref/clearpdf_doc_mirror.xml",
        "sharedpref/clearpdf_page_bookmarks.xml"
    )

    /** Finds a file relative to either the module directory or the repository root. */
    private fun resourceFile(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            for (candidate in listOf(File(dir, relative), File(dir, "app/$relative"))) {
                if (candidate.isFile) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("Could not find $relative from ${System.getProperty("user.dir")}")
    }

    /** Finds a repository-level file by walking up from the test working directory. */
    private fun findUp(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("Could not find $relative from ${System.getProperty("user.dir")}")
    }

    private fun parse(relative: String): Document =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(resourceFile(relative))

    private fun Document.elements(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun Element.androidAttr(name: String): String = getAttributeNS(androidNs, name)

    private fun excludes(root: Element): Set<String> {
        val nodes = root.getElementsByTagName("exclude")
        return (0 until nodes.length).map {
            val element = nodes.item(it) as Element
            "${element.getAttribute("domain")}/${element.getAttribute("path")}"
        }.toSet()
    }

    // ── R2: FileProvider ─────────────────────────────────────────────────────

    @Test fun fileProviderUsesPurposeSpecificPaths() {
        val declared = parse("src/main/res/xml/file_paths.xml")
            .elements("*")
            .filter { it.tagName.endsWith("-path") }

        assertTrue("file_paths.xml must declare at least one path", declared.isNotEmpty())
        assertTrue(
            "file_paths.xml must not expose path=\".\"",
            declared.none { it.getAttribute("path") == "." }
        )
        assertEquals(
            "FileProvider paths changed; keep only the directories features actually use",
            setOf(
                "cache-path:scan_images/",
                "cache-path:shared/",
                "cache-path:edited_images/",
                "external-files-path:Documents/",
                "external-files-path:Downloads/"
            ),
            declared.map { "${it.tagName}:${it.getAttribute("path")}" }.toSet()
        )
    }

    @Test fun fileProviderAuthorityAndExposureAreUnchanged() {
        val provider = parse("src/main/AndroidManifest.xml")
            .elements("provider")
            .singleOrNull { it.androidAttr("name") == "androidx.core.content.FileProvider" }
            ?: throw AssertionError("FileProvider declaration is missing")

        assertEquals("\${applicationId}.provider", provider.androidAttr("authorities"))
        assertEquals("false", provider.androidAttr("exported"))
        assertEquals("true", provider.androidAttr("grantUriPermissions"))
    }

    // ── R2: backup rules ─────────────────────────────────────────────────────

    @Test fun legacyBackupRulesExcludeSensitiveData() {
        val actual = excludes(parse("src/main/res/xml/backup_rules.xml").documentElement)
        sensitiveExcludes.forEach {
            assertTrue("backup_rules.xml must exclude $it", it in actual)
        }
    }

    @Test fun modernBackupRulesExcludeSensitiveDataForCloudAndDeviceTransfer() {
        val document = parse("src/main/res/xml/data_extraction_rules.xml")
        val cloud = document.elements("cloud-backup").singleOrNull()
            ?: throw AssertionError("data_extraction_rules.xml is missing <cloud-backup>")
        val transfer = document.elements("device-transfer").singleOrNull()
            ?: throw AssertionError("data_extraction_rules.xml is missing <device-transfer>")

        val cloudExcludes = excludes(cloud)
        val transferExcludes = excludes(transfer)

        sensitiveExcludes.forEach {
            assertTrue("cloud backup must exclude $it", it in cloudExcludes)
            assertTrue("device transfer must exclude $it", it in transferExcludes)
        }
        assertEquals(
            "cloud and device-transfer rules must stay consistent",
            cloudExcludes,
            transferExcludes
        )
    }

    // ── R4: WebView Safe Browsing ────────────────────────────────────────────

    @Test fun safeBrowsingIsNotGloballyDisabled() {
        val metadata = parse("src/main/AndroidManifest.xml").elements("meta-data")
        val safeBrowsing = metadata.firstOrNull {
            it.androidAttr("name") == "android.webkit.WebView.EnableSafeBrowsing"
        }
        assertTrue(
            "Safe Browsing must not be globally disabled",
            safeBrowsing == null || safeBrowsing.androidAttr("value") != "false"
        )

        val metrics = metadata.firstOrNull {
            it.androidAttr("name") == "android.webkit.WebView.MetricsOptOut"
        }
        assertNotNull("WebView metrics must stay opted out", metrics)
        assertEquals("true", metrics!!.androidAttr("value"))
    }

    @Test fun urlToPdfExplicitlyEnablesSafeBrowsing() {
        val source = resourceFile(
            "src/main/java/com/hmx/pdf/util/HtmlToPdfConverter.kt"
        ).readText()
        assertTrue(
            "URL-to-PDF must explicitly enable Safe Browsing on supported API levels",
            source.contains("safeBrowsingEnabled = true")
        )
    }

    // ── R3: release integrity pins ───────────────────────────────────────────

    @Test fun releaseCertificatePinIsAWellFormedSha256() {
        val text = findUp("gradle.properties").readText()
        val match = Regex("(?m)^hmxpdf\\.releaseCertSha256=([0-9a-fA-F]{64})\\s*$").find(text)
        assertNotNull(
            "gradle.properties must pin a 64-hex release certificate SHA-256",
            match
        )
    }

    @Test fun gradleWrapperDistributionChecksumIsPinned() {
        val text = findUp("gradle/wrapper/gradle-wrapper.properties").readText()
        val match = Regex("(?m)^distributionSha256Sum=([0-9a-fA-F]{64})\\s*$").find(text)
        assertNotNull(
            "gradle-wrapper.properties must pin distributionSha256Sum",
            match
        )
    }
}
