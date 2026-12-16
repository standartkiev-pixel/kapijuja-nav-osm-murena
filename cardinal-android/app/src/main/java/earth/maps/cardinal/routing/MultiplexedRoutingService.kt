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

import earth.maps.cardinal.data.AppPreferenceRepository
import earth.maps.cardinal.data.ConnectivityRepository
import earth.maps.cardinal.network.HttpRequestException
import earth.maps.cardinal.network.HttpRequestFailure
import javax.inject.Inject

class MultiplexedRoutingService
@Inject constructor(
    private val appPreferenceRepository: AppPreferenceRepository,
    private val onlineRoutingService: ValhallaRoutingService,
    private val offlineRoutingService: OfflineRoutingService,
    private val connectivityRepository: ConnectivityRepository
) : RoutingService {

    override suspend fun getRoute(
        request: String,
    ): String {
        // An explicit offline/privacy setting must never send route coordinates online.
        if (appPreferenceRepository.offlineMode.value) {
            return offlineRoutingService.getRoute(request)
        }

        // Automatic mode prefers fresh online routes (including traffic). When the network
        // disappears, the downloaded graph—not the cached visual map—can handle the request.
        if (!connectivityRepository.isInternetConnected.value &&
            offlineRoutingService.hasLocalTilesForRequest(request)
        ) {
            return offlineRoutingService.getRoute(request)
        }

        return try {
            onlineRoutingService.getRoute(request)
        } catch (error: HttpRequestException) {
            // Never bypass a genuine NoRoute, access restriction, or other backend rejection.
            // Only fall back when the online routing service cannot be reached.
            if (error.failure == HttpRequestFailure.NO_INTERNET &&
                offlineRoutingService.hasLocalTilesForRequest(request)
            ) {
                offlineRoutingService.getRoute(request)
            } else {
                throw error
            }
        }
    }
}
