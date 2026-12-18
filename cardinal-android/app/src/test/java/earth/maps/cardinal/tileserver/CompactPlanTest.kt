// SPDX-License-Identifier: GPL-3.0-or-later
package earth.maps.cardinal.tileserver

import earth.maps.cardinal.data.EuropeanCountryDownloads
import org.junit.Assert.*
import org.junit.Test

class CompactPlanTest {
    @Test fun reducedDisplayCoverageKeepsLocalRoads() {
        val boxes = listOf(EuropeanCountryDownloads.regions().first { it.countryCode == "PL" }.boundingBox)
        assertEquals(4350, (5..11).sumOf { CompactPlan.mapKeys(boxes + boxes, it).size })
        val graph = CompactPlan.graphKeys(boxes + boxes)
        assertEquals(1062, graph.size)
        assertEquals(setOf(0,1,2), graph.map { it.first }.toSet())
        assertTrue((2 to 820147) in graph)
        assertTrue(CompactPlan.validGraphHeader(byteArrayOf(-102,29,100,0),2,820147))
        assertFalse(CompactPlan.validGraphHeader(byteArrayOf(-102,29,100,0),1,820147))
    }
}
