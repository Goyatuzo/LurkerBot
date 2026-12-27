package com.lurkerbot.core.response

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TimeGraphDataTest {
    @Test
    fun `A name always gets the same colour, whatever its time`() {
        assertThat(TimeGraphData.of("In Game", 1.0).colorHex)
            .isEqualTo(TimeGraphData.of("In Game", 2.0).colorHex)
        assertThat(TimeGraphData.of("In Game", 1.0).colorHex)
            .isNotEqualTo(TimeGraphData.of("In Lobby", 1.0).colorHex)
    }

    @Test
    fun `Colours always have six hex digits`() {
        // The hash code of "a" is 0x61.
        assertThat(TimeGraphData.of("a", 1.0).colorHex).isEqualTo("#000061")
        // This hash code is longer than six digits, so only its last six are used.
        assertThat(TimeGraphData.of("In Game", 1.0).colorHex).isEqualTo("#40aa0d")
    }
}
