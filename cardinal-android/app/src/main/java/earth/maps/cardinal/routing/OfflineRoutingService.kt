/*
 *     Cardinal Maps
 *     Copyright (C) 2025 Cardinal Maps Authors
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package earth.maps.cardinal.routing

import ValhallaConfigBuilder
import android.content.Context
import com.google.gson.FieldNamingPolicy
import com.google.gson.GsonBuilder
import com.valhalla.valhalla.ValhallaActor
import earth.maps.cardinal.tileserver.ValhallaTileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import uniffi.ferrostar.GeographicCoordinate
import java.io.File

class OfflineRoutingService(context: Context) : RoutingService {

    private val valhallaConfigPath =
        "${context.filesDir}/valhalla.json"
    private val tileDir = File(context.filesDir, "valhalla_tiles")
    private val valhallaActor by lazy { ValhallaActor(valhallaConfigPath) }
    private val routeMutex = Mutex()

    init {
        File(valhallaConfigPath).writeText(
            GsonBuilder().setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
                .create().toJson(
                    ValhallaConfigBuilder().withTileDir(tileDir.absolutePath).build()
                )
        )
    }

    suspend fun hasLocalTilesForRequest(request: String): Boolean = withContext(Dispatchers.IO) {
        hasValhallaTilesAt(tileDir, routeRequestCoordinates(request))
    }

    override suspend fun getRoute(request: String): String = withContext(Dispatchers.IO) {
        // Offline Valhalla supports the ordinary costing profiles, not Stadia's
        // hosted traffic aliases. Preserve the vehicle options and waypoint semantics.
        val localRequest = prepareLocalValhallaRequest(request)
        routeMutex.withLock {
            valhallaActor.route(localRequest)
        }
    }

    companion object {
        const val TAG = "OfflineRoutingService"
    }
}

/** Cheap check for actual graph files at each waypoint, not just a downloaded map image.
 *  This is a candidate for offline routing, not proof of continuous graph coverage.
 */
internal fun hasValhallaTilesAt(tileDir: File, locations: List<GeographicCoordinate>): Boolean =
    locations.isNotEmpty() && locations.all { point ->
        if (!point.lat.isFinite() || !point.lng.isFinite() ||
            point.lat < -90.0 || point.lat >= 90.0 ||
            point.lng < -180.0 || point.lng >= 180.0
        ) {
            false
        } else {
            val index = ValhallaTileUtils.getTileIndexFromLatLon(2, point.lat, point.lng)
            val file = File(tileDir, ValhallaTileUtils.getTileDirectoryPath(2, index))
            file.isFile && file.length() > 0
        }
    }

internal fun routeRequestCoordinates(request: String): List<GeographicCoordinate> {
    return try {
        val locations = Json.parseToJsonElement(request).jsonObject["locations"]?.jsonArray
        locations.orEmpty().map { element ->
            val location = element.jsonObject
            val lat = location["lat"]?.jsonPrimitive?.doubleOrNull
            val lon = location["lon"]?.jsonPrimitive?.doubleOrNull
            if (lat == null || lon == null) return emptyList()
            GeographicCoordinate(lat, lon)
        }
    } catch (_: IllegalArgumentException) {
        emptyList()
    }
}

internal fun prepareLocalValhallaRequest(request: String): String {
    val root = Json.parseToJsonElement(request).jsonObject
    val costing = root["costing"]?.jsonPrimitive?.content ?: return request
    val profile = ValhallaCostingProfile.fromRouteProviderProfile(costing)
    val localRoot = if (profile.usesTraffic) {
        val options = root["costing_options"] as? JsonObject
        JsonObject(root.toMutableMap().apply {
            put("costing", JsonPrimitive(profile.costingOptionsKey))
            if (options != null && costing in options) {
                // Some route adapters key options by the alias rather than standard costing.
                // Merge without losing either set of physical vehicle restrictions.
                val standard = options[profile.costingOptionsKey] as? JsonObject
                val alias = options[costing] as? JsonObject
                if (alias != null) {
                    put("costing_options", JsonObject(options.toMutableMap().apply {
                        remove(costing)
                        put(profile.costingOptionsKey, JsonObject(alias + standard.orEmpty()))
                    }))
                }
            }
        })
    } else root
    return prepareVehicleRouteRequest(localRoot.toString())
}
