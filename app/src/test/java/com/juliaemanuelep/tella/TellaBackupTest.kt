package com.juliaemanuelep.tella

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TellaBackupTest {
    @Test
    fun exportsAndRestoresAllLibraryFields() {
        val original = listOf(
            TellaTitle(
                id = 42, name = "Dark", year = 2017, genre = "Mistério",
                type = "series", status = "watching", season = 3, episode = 5,
                pending = 2, watched = 28, rating = 5, posterUrl = "https://example.com/poster.jpg",
                summary = "Resumo", catalogId = 123, catalogSource = "tvmaze"
            ),
            TellaTitle(
                id = 43, name = "Interestelar", year = 2014, genre = "Ficção",
                type = "movie", status = "completed", rating = 5
            )
        )

        val restored = parseBackupJson(createBackupJson(original))

        assertEquals(original, restored)
    }

    @Test
    fun rejectsBackupFromAnotherApp() {
        val json = """{"app":"OTHER","backupVersion":1,"titles":[]}"""
        assertThrows(IllegalArgumentException::class.java) { parseBackupJson(json) }
    }

    @Test
    fun rejectsUnsupportedBackupVersion() {
        val json = """{"app":"TELLA","backupVersion":99,"titles":[]}"""
        assertThrows(IllegalArgumentException::class.java) { parseBackupJson(json) }
    }

    @Test
    fun rejectsEntriesWithoutAValidNameOrType() {
        val emptyName = """{"app":"TELLA","backupVersion":1,"titles":[{"name":"  ","type":"series"}]}"""
        val invalidType = """{"app":"TELLA","backupVersion":1,"titles":[{"name":"Filme","type":"documentary"}]}"""

        assertThrows(IllegalArgumentException::class.java) { parseBackupJson(emptyName) }
        assertThrows(IllegalArgumentException::class.java) { parseBackupJson(invalidType) }
    }

    @Test
    fun normalizesOutOfRangeProgressAndRatings() {
        val json = """{"app":"TELLA","backupVersion":1,"titles":[{"id":1,"name":"Dark","type":"series","season":0,"episode":-2,"pending":-5,"watched":-8,"rating":9}]}"""

        val restored = parseBackupJson(json).single()

        assertEquals(1, restored.season)
        assertEquals(1, restored.episode)
        assertEquals(0, restored.pending)
        assertEquals(0, restored.watched)
        assertEquals(5, restored.rating)
    }

    @Test
    fun rejectsBackupWithMoreThanTenThousandEntries() {
        val entries = (1..10001).joinToString(",") {
            """{"id":$it,"name":"Título $it","type":"movie"}"""
        }
        val json = """{"app":"TELLA","backupVersion":1,"titles":[$entries]}"""

        assertThrows(IllegalArgumentException::class.java) { parseBackupJson(json) }
    }
}
