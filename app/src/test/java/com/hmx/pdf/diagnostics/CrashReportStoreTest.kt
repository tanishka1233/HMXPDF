package com.hmx.pdf.diagnostics

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The local crash-report store and sanitizer, exercised as real JVM tests. These cover the Phase 4
 * R7 guarantees that do not need an Android device: bounded retention, de-duplication, atomic
 * writes, corrupt-file handling and the redaction of document paths, URIs, e-mail addresses,
 * token-like values and long identifiers.
 */
class CrashReportStoreTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var root: File

    @Before
    fun setUp() {
        root = temporaryFolder.newFolder("crash-reports")
    }

    private fun store(
        maxReports: Int = CrashReportStore.DEFAULT_MAX_REPORTS,
        retentionMs: Long = CrashReportStore.DEFAULT_RETENTION_MS,
        clock: () -> Long = { 1_000_000L }
    ): CrashReportStore = CrashReportStore(root, maxReports, retentionMs, clock)

    private fun report(
        fingerprint: String = "a".repeat(64),
        kind: String = CrashReport.KIND_FATAL
    ): CrashReport = CrashReport(
        fingerprint = fingerprint,
        kind = kind,
        createdAt = 1_000L,
        lastSeenAt = 1_000L,
        summary = "java.lang.IllegalStateException",
        message = "boom",
        stackTrace = "java.lang.IllegalStateException: boom\n\tat com.hmx.pdf.Foo.bar(Foo.kt:12)",
        context = "quick_preview"
    )

    // ── sanitizer ─────────────────────────────────────────────────────────────

    @Test
    fun sanitizerRemovesDocumentUrisPathsEmailsSecretsAndLongIds() {
        val raw = "open content://com.example.provider/doc.pdf?token=abc123 " +
            "at /data/user/0/com.hmx.pdf/files/report.pdf " +
            "mail person@example.com key deadbeefdeadbeefdeadbeefdeadbeef " +
            "id 123e4567-e89b-12d3-a456-426614174000"

        val clean = CrashSanitizer.sanitizeText(raw, 2_000)

        assertFalse(clean.contains("com.example.provider"))
        assertFalse(clean.contains("/data/user"))
        assertFalse(clean.contains("person@example.com"))
        assertFalse(clean.contains("abc123"))
        assertFalse(clean.contains("deadbeefdeadbeef"))
        assertFalse(clean.contains("123e4567-e89b-12d3"))
        assertTrue(clean.contains("content://…"))
    }

    @Test
    fun sanitizerRemovesBareDocumentNamesButKeepsClassNames() {
        val raw = "Could not open Secret Merged Report.pdf at com.hmx.pdf.Foo.bar(Foo.kt:12)"

        val clean = CrashSanitizer.sanitizeText(raw, 2_000)

        assertFalse("A bare document name must not be stored", clean.contains("Secret Merged Report"))
        assertTrue(clean.contains("com.hmx.pdf.Foo.bar(Foo.kt:12)"))
    }

    @Test
    fun sanitizerKeepsClassAndFrameInformation() {
        val trace = "java.lang.IllegalStateException: boom\n" +
            "\tat com.hmx.pdf.Foo.bar(Foo.kt:12)\n" +
            "\tat android.app.Activity.performCreate(Activity.java:8000)"

        val clean = CrashSanitizer.sanitizeText(trace, 2_000)

        assertTrue(clean.contains("java.lang.IllegalStateException"))
        assertTrue(clean.contains("com.hmx.pdf.Foo.bar(Foo.kt:12)"))
        assertTrue(clean.contains("android.app.Activity.performCreate"))
    }

    @Test
    fun sanitizerBoundsVeryLongText() {
        assertEquals(50, CrashSanitizer.sanitizeText("x".repeat(10_000), 50).length)
    }

    @Test
    fun fingerprintIsStableAndDistinguishesDifferentFailures() {
        val stack = "java.lang.IllegalStateException: boom\n\tat com.hmx.pdf.Foo.bar(Foo.kt:12)"
        val first = CrashSanitizer.fingerprint("fatal", "java.lang.IllegalStateException", "boom", stack)
        val same = CrashSanitizer.fingerprint("fatal", "java.lang.IllegalStateException", "boom", stack)
        val different = CrashSanitizer.fingerprint("fatal", "java.lang.IllegalStateException", "other", stack)

        assertEquals(first, same)
        assertNotEquals(first, different)
        assertEquals(64, first.length)
    }

    // ── store ─────────────────────────────────────────────────────────────────

    @Test
    fun savingTheSameFailureUpdatesOneReport() {
        val store = store()
        val first = store.save(report())
        val second = store.save(report())

        assertEquals(1, store.all().size)
        assertEquals(2, second.occurrences)
        assertEquals(first.createdAt, second.createdAt)
        assertEquals(1, store.pending().size)
    }

    @Test
    fun acknowledgingKeepsTheReportAndDeletingRemovesIt() {
        val store = store()
        val saved = store.save(report())

        assertTrue(store.acknowledge(saved.fingerprint))
        assertEquals(0, store.pending().size)
        assertEquals(1, store.all().size)

        assertTrue(store.delete(saved.fingerprint))
        assertEquals(0, store.all().size)
    }

    @Test
    fun cancellingThePromptKeepsTheReportAvailableLocally() {
        val store = store()
        val saved = store.save(report())

        // Cancel in the prompt now acknowledges the report instead of deleting it.
        assertTrue(store.acknowledge(saved.fingerprint))

        assertEquals(1, store.all().size)
        assertTrue(store.all().single().acknowledged)
        assertEquals(0, store.pending().size)
        assertTrue("Only an explicit delete may remove the local copy", store.delete(saved.fingerprint))
    }

    @Test
    fun corruptFilesAreRemovedInsteadOfBreakingTheStore() {
        val corrupt = File(root, "crash-bad.json").apply { writeText("{not json") }

        assertEquals(0, store().all().size)
        assertFalse(corrupt.exists())
    }

    @Test
    fun capacityIsBounded() {
        val store = store(maxReports = 3)
        (1..10).forEach { index ->
            store.save(report(fingerprint = index.toString().padStart(64, '0')))
        }
        assertEquals(3, store.all().size)
    }

    @Test
    fun retentionRemovesOldReports() {
        var now = 1_000_000L
        val store = store(retentionMs = 1_000L, clock = { now })
        store.save(report())
        val file = File(root, "crash-${"a".repeat(64)}.json")
        assertTrue(file.exists())
        file.setLastModified(now - 5_000L)
        now += 10_000L

        store.prune()

        assertEquals(0, store.all().size)
    }

    @Test
    fun writesAreAtomicAndLeaveNoTemporaryFile() {
        store().save(report())
        assertTrue(root.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun reportFieldsAreSanitizedBeforeTheyReachDisk() {
        val dirty = report().copy(
            message = "failed at /data/user/0/com.hmx.pdf/files/report.pdf content://p/doc.pdf",
            deviceModel = "Pixel 9"
        )

        val saved = store().save(dirty)

        assertFalse(saved.message.orEmpty().contains("/data/user"))
        assertFalse(saved.message.orEmpty().contains("content://p"))
        assertEquals("Pixel 9", saved.deviceModel)
    }
}
