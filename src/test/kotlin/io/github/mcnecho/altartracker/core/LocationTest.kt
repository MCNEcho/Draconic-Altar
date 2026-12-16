package io.github.mcnecho.altartracker.core

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LocationTest {
    @Test
    fun `The End is recognised by island id or name, only on SkyBlock`() {
        assertTrue(Location(serverType = "SKYBLOCK", mode = "combat_3").inTheEnd)
        assertTrue(Location(serverType = "SKYBLOCK", map = "The End").inTheEnd)
        assertFalse(Location(serverType = "SKYBLOCK", mode = "hub", map = "Hub").inTheEnd)
        assertFalse(Location(serverType = "BEDWARS", mode = "combat_3").inTheEnd)
        assertFalse(Location().onSkyBlock)
    }

    @Test
    fun `altar area covers the platform plus a small margin, and nothing far away`() {
        assertTrue(AltarArea.contains(-593.5, 5.0, -275.5)) // middle of SkyHanni's box
        assertTrue(AltarArea.contains(-602.5, 6.0, -283.5)) // just outside the box, inside the margin
        assertFalse(AltarArea.contains(-610.0, 6.0, -275.0))
        assertFalse(AltarArea.contains(-593.5, 30.0, -275.5))
        assertFalse(AltarArea.contains(0.0, 70.0, 0.0))
    }
}
