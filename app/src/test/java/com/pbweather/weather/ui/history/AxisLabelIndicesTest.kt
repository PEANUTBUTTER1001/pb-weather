package com.pbweather.weather.ui.history

import org.junit.Assert.assertEquals
import org.junit.Test

class AxisLabelIndicesTest {
    @Test fun `ten days never draws the label beside the last one`() {
        assertEquals(setOf(0, 2, 4, 6, 9), axisLabelIndices(10))
    }

    @Test fun `odd counts keep every other label ending on the last`() {
        assertEquals(setOf(0, 2, 4, 6), axisLabelIndices(7))
    }

    @Test fun `tiny and empty ranges`() {
        assertEquals(emptySet<Int>(), axisLabelIndices(0))
        assertEquals(setOf(0), axisLabelIndices(1))
        assertEquals(setOf(1), axisLabelIndices(2))
        assertEquals(setOf(0, 2), axisLabelIndices(3))
    }
}
