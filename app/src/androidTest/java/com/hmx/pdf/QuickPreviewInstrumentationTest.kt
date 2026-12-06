package com.hmx.pdf

import android.app.Activity
import android.content.ClipData
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.hmx.pdf.data.repository.AppSettingsManager
import com.hmx.pdf.preview.PreviewFailureKind
import com.hmx.pdf.preview.PreviewState
import com.hmx.pdf.preview.QuickPreviewActivity
import com.hmx.pdf.preview.QuickPreviewViewModel
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device coverage for the Quick Preview file/lifecycle contract.
 *
 * These tests launch the real Activity with file:// and content:// sources, exercise the
 * non-seekable-provider fallback, a password-protected PDF, activity recreation, memory pressure,
 * Back-to-caller and the Open hand-off. They use generated fixtures only; no user file is read.
 */
@RunWith(AndroidJUnit4::class)
class QuickPreviewInstrumentationTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun enableQuickPreview() {
        AppSettingsManager.setQuickPreviewEnabled(context, true)
    }

    @After
    fun finishFullViewerActivities() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            Stage.values().forEach { stage ->
                monitor.getActivitiesInStage(stage)
                    .filterIsInstance<DocumentActivity>()
                    .forEach { it.finish() }
            }
        }
    }

    @Test
    fun fileUriPdfLoadsAndSurvivesActivityRecreation() {
        val file = createPdf("preview-file.pdf", pages = 3)
        val scenario = ActivityScenario.launch<QuickPreviewActivity>(
            viewIntent(Uri.fromFile(file), "application/pdf")
        )
        try {
            val first = awaitReady(scenario)
            assertEquals(3, first.pageCount ?: -1)
            assertNotNull(first.pageBitmaps[0])
            assertFalse(first.pageBitmaps.getValue(0).isRecycled)

            scenario.recreate()

            val second = awaitReady(scenario)
            assertEquals(3, second.pageCount ?: -1)
            assertTrue(second.pageBitmaps.isNotEmpty())
        } finally {
            scenario.close()
            file.delete()
        }
    }

    @Test
    fun fileProviderContentUriLoadsPdf() {
        val file = File(context.cacheDir, "shared/preview-content.pdf")
        writePdf(file, pages = 2)
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context,
            "com.hmx.pdf.provider",
            file
        )
        val intent = viewIntent(uri, "application/pdf").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri("preview-content", uri)
        }
        val scenario = ActivityScenario.launch<QuickPreviewActivity>(intent)
        try {
            val ready = awaitReady(scenario)
            assertEquals(2, ready.pageCount ?: -1)
            assertNotNull(ready.pageBitmaps[0])
        } finally {
            scenario.close()
            file.parentFile?.delete()
        }
    }

    @Test
    fun nonSeekableProviderFallsBackToPrivateCopy() {
        val uri = Uri.parse("content://com.hmx.pdf.test.nonseekable/document")
        val scenario = ActivityScenario.launch<QuickPreviewActivity>(
            viewIntent(uri, "application/pdf")
        )
        try {
            val ready = awaitReady(scenario)
            assertTrue((ready.pageCount ?: 0) >= 1)
            assertTrue(ready.pageBitmaps.isNotEmpty())
        } finally {
            scenario.close()
        }
    }

    @Test
    fun passwordProtectedPdfReportsPasswordProblem() {
        val file = createEncryptedPdf("preview-password.pdf")
        val scenario = ActivityScenario.launch<QuickPreviewActivity>(
            viewIntent(Uri.fromFile(file), "application/pdf")
        )
        try {
            val problem = awaitProblem(scenario)
            assertEquals(PreviewFailureKind.PASSWORD, problem.kind)
        } finally {
            scenario.close()
            file.delete()
        }
    }

    @Test
    fun memoryPressureDropsNonVisiblePagesButKeepsVisiblePage() {
        val file = createPdf("preview-trim.pdf", pages = 8)
        val scenario = ActivityScenario.launch<QuickPreviewActivity>(
            viewIntent(Uri.fromFile(file), "application/pdf")
        )
        try {
            awaitReady(scenario)
            scenario.onActivity { activity ->
                viewModel(activity).onViewportChanged(0, 0, 600)
            }
            awaitCachedPage(scenario, page = 1)

            scenario.onActivity { activity ->
                viewModel(activity).onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
            }

            val after = awaitReady(scenario)
            assertTrue("Visible page 0 must survive a trim", after.pageBitmaps.containsKey(0))
            assertFalse("Page 1 must be released under memory pressure", after.pageBitmaps.containsKey(1))
            assertFalse(after.pageBitmaps.getValue(0).isRecycled)
        } finally {
            scenario.close()
            file.delete()
        }
    }

    @Test
    fun backPressFinishesPreview() {
        val file = createPdf("preview-close.pdf", pages = 1)
        val scenario = ActivityScenario.launch<QuickPreviewActivity>(
            viewIntent(Uri.fromFile(file), "application/pdf")
        )
        try {
            awaitReady(scenario)
            scenario.onActivity { activity ->
                activity.onBackPressedDispatcher.onBackPressed()
            }
            awaitDestroyed(scenario)
        } finally {
            scenario.close()
            file.delete()
        }
    }

    @Test
    fun openButtonHandsOffToDocumentActivity() {
        val file = createPdf("preview-open.pdf", pages = 1)
        val scenario = ActivityScenario.launch<QuickPreviewActivity>(
            viewIntent(Uri.fromFile(file), "application/pdf")
        )
        try {
            awaitReady(scenario)
            val openLabel = context.getString(R.string.quick_preview_open)
            composeRule.waitUntil(timeoutMillis = 10_000) {
                runCatching {
                    composeRule.onAllNodesWithContentDescription(openLabel)
                        .fetchSemanticsNodes()
                        .isNotEmpty()
                }.getOrDefault(false)
            }
            composeRule.onNodeWithContentDescription(openLabel).performClick()

            assertTrue(
                "The Open action did not hand off to DocumentActivity",
                awaitResumed(DocumentActivity::class.java)
            )
        } finally {
            scenario.close()
            file.delete()
        }
    }

    // ── Fixtures ─────────────────────────────────────────────────────────────

    private fun viewIntent(uri: Uri, mimeType: String): Intent =
        Intent(context, QuickPreviewActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

    private fun createPdf(name: String, pages: Int): File {
        val file = File(context.cacheDir, name)
        writePdf(file, pages)
        return file
    }

    private fun writePdf(file: File, pages: Int) {
        file.parentFile?.mkdirs()
        if (file.exists()) file.delete()
        PDDocument().use { document ->
            repeat(pages) {
                val page = PDPage(PDRectangle(200f, 280f))
                document.addPage(page)
                PDPageContentStream(document, page).use { content ->
                    content.setNonStrokingColor(0f, 0f, 0f)
                    content.addRect(20f, 20f, 120f, 120f)
                    content.fill()
                }
            }
            document.save(file)
        }
    }

    private fun createEncryptedPdf(name: String): File {
        val file = File(context.cacheDir, name)
        if (file.exists()) file.delete()
        PDDocument().use { document ->
            val page = PDPage(PDRectangle(200f, 280f))
            document.addPage(page)
            val policy = StandardProtectionPolicy(
                "preview-owner-password",
                "preview-user-password",
                AccessPermission()
            ).apply {
                encryptionKeyLength = 128
            }
            document.protect(policy)
            document.save(file)
        }
        return file
    }

    // ── Waiting and state access ─────────────────────────────────────────────

    private fun viewModel(activity: QuickPreviewActivity): QuickPreviewViewModel =
        ViewModelProvider(activity)[QuickPreviewViewModel::class.java]

    private fun awaitReady(
        scenario: ActivityScenario<QuickPreviewActivity>,
        timeoutMs: Long = 20_000
    ): PreviewState.Ready {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var last: PreviewState? = null
        while (SystemClock.uptimeMillis() < deadline) {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity -> last = viewModel(activity).state.value }
            (last as? PreviewState.Ready)?.let { return it }
            SystemClock.sleep(100)
        }
        throw AssertionError("Preview did not become ready in ${timeoutMs}ms; last state was $last")
    }

    private fun awaitProblem(
        scenario: ActivityScenario<QuickPreviewActivity>,
        timeoutMs: Long = 20_000
    ): PreviewState.Problem {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var last: PreviewState? = null
        while (SystemClock.uptimeMillis() < deadline) {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity -> last = viewModel(activity).state.value }
            (last as? PreviewState.Problem)?.let { return it }
            SystemClock.sleep(100)
        }
        throw AssertionError("Preview did not report a problem in ${timeoutMs}ms; last state was $last")
    }

    private fun awaitCachedPage(
        scenario: ActivityScenario<QuickPreviewActivity>,
        page: Int,
        timeoutMs: Long = 10_000
    ) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            var cached = false
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                val state = viewModel(activity).state.value as? PreviewState.Ready
                cached = state?.pageBitmaps?.containsKey(page) == true
            }
            if (cached) return
            SystemClock.sleep(100)
        }
        throw AssertionError("Page $page was not cached in ${timeoutMs}ms")
    }

    private fun awaitDestroyed(
        scenario: ActivityScenario<QuickPreviewActivity>,
        timeoutMs: Long = 10_000
    ) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (scenario.state == Lifecycle.State.DESTROYED) return
            SystemClock.sleep(100)
        }
        throw AssertionError("Preview did not finish within ${timeoutMs}ms")
    }

    private fun awaitResumed(
        activityClass: Class<out Activity>,
        timeoutMs: Long = 10_000
    ): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            var found = false
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                found = ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(Stage.RESUMED)
                    .any { activityClass.isInstance(it) }
            }
            if (found) return true
            SystemClock.sleep(100)
        }
        return false
    }
}
