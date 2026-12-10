package com.example.ui.screens

import com.example.data.preferences.UpdateCheckInterval
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateIntervalDropdownHelperTest {

    @Test
    fun allFiveIntervalsFormatCleanlyWithDefaultSuffixOnTwentyFourHours() {
        val defaultSuffix = "(Default)"
        val labels = UpdateCheckInterval.entries.map {
            formatUpdateCheckIntervalLabel(it, defaultSuffix)
        }
        assertEquals(
            listOf(
                "12 hours",
                "24 hours (Default)",
                "2 days",
                "5 days",
                "15 days"
            ),
            labels
        )
    }
}
