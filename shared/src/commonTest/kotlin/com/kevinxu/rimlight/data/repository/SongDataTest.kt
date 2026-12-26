package com.kevinxu.rimlight.data.repository

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SongDataTest {
    @Test
    fun whatTheAppCameWithReplacesOlderDownloads() {
        assertTrue(SongRepository.isOutdated("20240411"))
        assertFalse(SongRepository.isOutdated(SongRepository.BUNDLED_VERSION))
        assertFalse(SongRepository.isOutdated("20991231"))
        // Nothing has been downloaded yet.
        assertFalse(SongRepository.isOutdated(""))
    }
}
