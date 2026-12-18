/*
 *     Cardinal Maps
 *     Copyright (C) 2026 Cardinal Maps Authors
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

package earth.maps.cardinal.data

import android.net.Uri

data class ParsedGeoIntent(
    val name: String?,
    val latLng: LatLng,
)

object GeoIntentParser {
    private const val MIN_LATITUDE = -90.0
    private const val MAX_LATITUDE = 90.0
    private const val MIN_LONGITUDE = -180.0
    private const val MAX_LONGITUDE = 180.0

    fun parse(data: Uri): ParsedGeoIntent? {
        if (data.scheme != "geo" && data.scheme != "google.navigation") return null

        val query = data.safeQueryParameter("q")?.replace('+', ' ')?.trim()
        val fromQuery = query?.let { parseCoordinatePair(it.substringBefore('(')) }
        val coordinates = fromQuery ?: parseCoordinatePair(data.geoCoordinateText()
            .substringBefore(';').substringBefore('(')) ?: return null
        if (query != null && fromQuery == null && coordinates.isZeroCoordinate()) return null
        return ParsedGeoIntent(query.placeName(fromQuery != null), coordinates)
    }

    fun sharedPoint(text: String): ParsedGeoIntent? {
        val value = text.trim().replace('−','-')
        if (value.startsWith("geo:") || value.startsWith("google.navigation:"))
            return parse(Uri.parse(value))
        return value.lineSequence().mapNotNull { line ->
            parseCoordinatePair(line.trim().removeSurrounding("(", ")"))
        }.singleOrNull()?.let { ParsedGeoIntent(null, it) }
    }

    private fun Uri.safeQueryParameter(name: String): String? {
        if (isHierarchical) {
            return getQueryParameter(name)
        }

        val part = encodedSchemeSpecificPart ?: return null
        return (if (scheme == "google.navigation") part else part.substringAfter('?', ""))
            ?.takeIf { it.isNotBlank() }
            ?.split('&')
            ?.firstNotNullOfOrNull { parameter ->
                val separatorIndex = parameter.indexOf('=')
                val encodedName = if (separatorIndex >= 0) {
                    parameter.substring(0, separatorIndex)
                } else {
                    parameter
                }
                if (Uri.decode(encodedName) != name) {
                    null
                } else if (separatorIndex >= 0) {
                    Uri.decode(parameter.substring(separatorIndex + 1))
                } else {
                    ""
                }
            }
    }

    private fun Uri.geoCoordinateText(): String {
        return host?.takeIf { it.contains(',') }
            ?: encodedSchemeSpecificPart
                ?.substringBefore('?')
                ?.let(Uri::decode)
                ?.removePrefix("//")
                .orEmpty()
    }

    private fun parseCoordinatePair(text: String): LatLng? {
        val clean = text.trim()
        if (!Regex("""[+-]?\d{1,3}(?:\.\d+)?\s*[,;]\s*[+-]?\d{1,3}(?:\.\d+)?""").matches(clean)) return null
        val parts = clean.split(',', ';', limit = 3)
        if (parts.size != 2) return null

        val latitude = parts[0].trim().toDoubleOrNull()
        val longitude = parts[1].trim().toDoubleOrNull()
        if (
            latitude != null &&
            longitude != null &&
            latitude in MIN_LATITUDE..MAX_LATITUDE &&
            longitude in MIN_LONGITUDE..MAX_LONGITUDE
        ) {
            return LatLng(latitude, longitude)
        }
        return null
    }

    private fun String?.placeName(queryContainsCoordinates: Boolean): String? {
        if (this == null) return null

        val label = substringAfter('(', missingDelimiterValue = "")
            .substringBeforeLast(')')
            .takeIf { it.isNotBlank() }
        return label ?: takeIf { !queryContainsCoordinates && it.isNotBlank() }
    }

    private fun LatLng.isZeroCoordinate(): Boolean {
        return latitude == 0.0 && longitude == 0.0
    }
}
