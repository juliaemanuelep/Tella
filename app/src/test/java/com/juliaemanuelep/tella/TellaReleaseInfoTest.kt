package com.juliaemanuelep.tella

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TellaReleaseInfoTest {
    @Test
    fun formatsCountdownForFutureRelease() {
        val info = TellaReleaseInfo("2026-12-15", "Novo episódio", 2, 4)

        assertEquals(
            "A série voltará daqui a 7 dias · 15/12/2026",
            releaseCountdownText(info, LocalDate.of(2026, 12, 8))
        )
    }

    @Test
    fun formatsTomorrowAndToday() {
        val tomorrow = TellaReleaseInfo("2026-12-09", "Episódio", 1, 2)
        val today = TellaReleaseInfo("2026-12-08", "Episódio", 1, 2)

        assertEquals("A série volta amanhã · 09/12/2026", releaseCountdownText(tomorrow, LocalDate.of(2026, 12, 8)))
        assertEquals("A série volta hoje · 08/12/2026", releaseCountdownText(today, LocalDate.of(2026, 12, 8)))
    }

    @Test
    fun onlyFutureEpisodesAreUpcoming() {
        val future = TellaReleaseInfo("2026-12-10", "Futuro", 2, 4)
        val today = TellaReleaseInfo("2026-12-09", "Hoje", 2, 3)
        val past = TellaReleaseInfo("2026-12-08", "Já lançado", 2, 2)

        assertEquals(true, isUpcomingRelease(future, LocalDate.of(2026, 12, 9)))
        assertEquals(false, isUpcomingRelease(today, LocalDate.of(2026, 12, 9)))
        assertEquals(false, isUpcomingRelease(past, LocalDate.of(2026, 12, 9)))
    }

    @Test
    fun invalidReleaseDateIsNotUpcoming() {
        val info = TellaReleaseInfo("data-inválida", "Episódio", 1, 1)

        assertEquals(false, isUpcomingRelease(info, LocalDate.of(2026, 12, 9)))
    }

    @Test
    fun returnsNullForInvalidReleaseDate() {
        val info = TellaReleaseInfo("data-inválida", "Episódio", 1, 1)

        assertNull(releaseCountdownText(info, LocalDate.of(2026, 12, 8)))
    }
}
