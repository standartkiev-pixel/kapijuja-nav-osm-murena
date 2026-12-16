package earth.maps.cardinal.routing

import earth.maps.cardinal.tileserver.ValhallaTileUtils
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HybridValhallaRequestTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun `offline truck request preserves height and weight and requires real graph tiles`() {
        val request = """
            {
              "locations": [{"lat":52.52,"lon":13.4},{"lat":52.65,"lon":13.7}],
              "costing":"truck_traffic_premium",
              "costing_options":{"truck":{"height":4.0,"weight":40.0,"ignore_restrictions":false}},
              "format":"osrm"
            }
        """.trimIndent()
        val local = Json.parseToJsonElement(prepareLocalValhallaRequest(request)).jsonObject
        val options = local.getValue("costing_options").jsonObject.getValue("truck").jsonObject
        assertEquals("truck", local.getValue("costing").jsonPrimitive.content)
        assertEquals("4.0", options.getValue("height").jsonPrimitive.content)
        assertEquals("40.0", options.getValue("weight").jsonPrimitive.content)
        assertEquals("false", options.getValue("ignore_restrictions").jsonPrimitive.content)
        assertEquals("osrm", local.getValue("format").jsonPrimitive.content)
        val points = routeRequestCoordinates(request)
        val tileDir = temp.newFolder("valhalla_tiles")
        assertFalse(hasValhallaTilesAt(tileDir, points))
        points.forEach { point ->
            val index = ValhallaTileUtils.getTileIndexFromLatLon(2, point.lat, point.lng)
            File(tileDir, ValhallaTileUtils.getTileDirectoryPath(2, index)).apply {
                parentFile?.mkdirs()
                writeBytes(byteArrayOf(1))
            }
        }
        assertTrue(hasValhallaTilesAt(tileDir, points))
    }
}
