package com.mapstrix.navigation.ui

import com.mapstrix.navigation.ui.formatter.DistanceFormatter
import com.mapstrix.navigation.ui.formatter.DistanceFormatter.IMPERIAL
import com.mapstrix.navigation.ui.formatter.DistanceFormatter.METRIC
import org.junit.Assert.assertEquals
import org.junit.Test

class DistanceFormatterTest {
    @Test
    fun imperialUsesYardsThenMiles() {
        assertEquals("10 yd", DistanceFormatter.format(3.0, IMPERIAL).toString())
        assertEquals("80 yd", DistanceFormatter.format(75.0, IMPERIAL).toString())
        assertEquals("350 yd", DistanceFormatter.format(320.0, IMPERIAL).toString())
        assertEquals("0.3 mi", DistanceFormatter.format(450.0, IMPERIAL).toString())
        assertEquals("1 mi", DistanceFormatter.format(1609.0, IMPERIAL).toString())
        assertEquals("4.2 mi", DistanceFormatter.format(6_800.0, IMPERIAL).toString())
        assertEquals("219 mi", DistanceFormatter.format(352_400.0, IMPERIAL).toString())
    }

    @Test
    fun metricUsesMetresThenKilometres() {
        assertEquals("40 m", DistanceFormatter.format(42.0, METRIC).toString())
        assertEquals("850 m", DistanceFormatter.format(840.0, METRIC).toString())
        assertEquals("1.5 km", DistanceFormatter.format(1_520.0, METRIC).toString())
        assertEquals("12 km", DistanceFormatter.format(12_300.0, METRIC).toString())
    }

    @Test
    fun durations() {
        assertEquals("< 1 min", DistanceFormatter.formatDuration(20.0))
        assertEquals("47 min", DistanceFormatter.formatDuration(2_820.0))
        assertEquals("1 hr", DistanceFormatter.formatDuration(3_600.0))
        assertEquals("4 hr 13 min", DistanceFormatter.formatDuration(15_180.0))
    }
}
