package com.hmx.pdf.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM tests for the dedupe/merge rules behind [RecentFilesManager.addRecent]. */
class RecentFilesMergeTest {

    private fun entry(
        uri: String,
        timestamp: Long,
        name: String = uri.substringAfterLast('/'),
        pinned: Boolean = false,
        currentPage: Int = 0,
        mime: String? = null
    ) = RecentFile(
        name = name,
        uriString = uri,
        timestamp = timestamp,
        currentPage = currentPage,
        pinned = pinned,
        mimeType = mime
    )

    @Test fun reopeningTheSameUriReplacesInsteadOfAppending() {
        val existing = entry("content://p/1", timestamp = 10L, currentPage = 4)
        val merged = mergeRecentList(
            listOf(existing),
            entry("content://p/1", timestamp = 99L),
            maxEntries = 20
        )
        assertEquals(1, merged.size)
        assertEquals(99L, merged.single().timestamp)
    }

    @Test fun reopeningCarriesPinPositionAndKnownTypeForward() {
        val existing = entry(
            "content://p/1",
            timestamp = 10L,
            pinned = true,
            currentPage = 7,
            mime = "application/pdf"
        )
        val merged = mergeRecentList(
            listOf(existing),
            entry("content://p/1", timestamp = 99L),
            maxEntries = 20
        ).single()
        assertTrue(merged.pinned)
        assertEquals(7, merged.currentPage)
        assertEquals("application/pdf", merged.mimeType)
    }

    @Test fun aNewTypeDoesNotEraseTheOlderOneOnAReopen() {
        val existing = entry("content://p/1", timestamp = 10L, mime = "image/png")
        val merged = mergeRecentList(
            listOf(existing),
            entry("content://p/1", timestamp = 99L, mime = null),
            maxEntries = 20
        ).single()
        assertEquals("image/png", merged.mimeType)
    }

    @Test fun newestEntryComesFirstAndTheListIsTrimmed() {
        val first = entry("content://p/1", timestamp = 30L)
        val second = entry("content://p/2", timestamp = 20L)
        val incoming = entry("content://p/3", timestamp = 40L)
        val merged = mergeRecentList(listOf(first, second), incoming, maxEntries = 2)
        assertEquals(listOf("content://p/3", "content://p/1"), merged.map { it.uriString })
    }

    @Test fun pinnedEntriesSurviveTheTrim() {
        val pinnedA = entry("content://p/a", timestamp = 1L, pinned = true)
        val pinnedB = entry("content://p/b", timestamp = 2L, pinned = true)
        val old = entry("content://p/c", timestamp = 3L)
        val incoming = entry("content://p/d", timestamp = 4L)
        val merged = mergeRecentList(listOf(pinnedA, pinnedB, old), incoming, maxEntries = 3)
        val uris = merged.map { it.uriString }
        assertEquals(3, merged.size)
        assertTrue("content://p/a" in uris)
        assertTrue("content://p/b" in uris)
        assertTrue("content://p/d" in uris)
        assertFalse("content://p/c" in uris)
        // Pins still sort to the top.
        assertTrue(merged[0].pinned && merged[1].pinned)
    }
}
