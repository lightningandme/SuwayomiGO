package com.suwayomi.go

import org.junit.Assert.*
import org.junit.Test

class RulesTest {
    @get:org.junit.Rule val temp = org.junit.rules.TemporaryFolder()

    @Test fun interruptedDownloadCanBeRetried() {
        val chapter = temp.root.resolve("12")
        val result = runCatching {
            OfflineRules.publish(chapter) {
                it.resolve("0").writeText("page")
                assertFalse(chapter.exists())
                throw java.io.IOException("interrupted")
            }
        }
        assertTrue(result.isFailure)
        assertFalse(chapter.exists())
        assertTrue(temp.root.listFiles()!!.isEmpty())
        OfflineRules.publish(chapter) { it.resolve("0").writeText("downloaded") }
        OfflineRules.publish(chapter) { fail("duplicate download") }
        assertEquals("downloaded", chapter.resolve("0").readText())
    }

    @Test fun routes() {
        val nas = "http://nas:4567"
        assertEquals(12, OfflineRules.manga(nas, "$nas/manga/12"))
        assertEquals(12, OfflineRules.manga(nas, "$nas/manga/12/chapter/9?x=3"))
        assertEquals(12, OfflineRules.manga(nas, "$nas/#/manga/12"))
        assertNull(OfflineRules.manga(nas, "$nas.evil/manga/12"))
        assertNull(OfflineRules.manga(nas, "$nas/?to=/manga/12"))
        assertNull(OfflineRules.manga(nas, "$nas/manga/no"))
    }

    @Test fun newerProgressWins() {
        assertTrue(OfflineRules.shouldUpload(3, 2, false, 5))
        assertFalse(OfflineRules.shouldUpload(2, 3, false, 5))
        assertFalse(OfflineRules.shouldUpload(4, 0, true, 5))
        assertFalse(OfflineRules.shouldUpload(5, 3, false, 5))
        assertTrue(OfflineRules.shouldUpload(0, 0, false, 1))
        assertTrue(OfflineRules.shouldUpload(4, 4, false, 5))
    }
}
