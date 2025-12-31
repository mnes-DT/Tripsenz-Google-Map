package com.my.tripsenz.ui.home

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.android.gms.location.*
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.*
import com.google.maps.android.compose.*
import com.google.android.libraries.places.api.Places
import com.google.android.libraries.places.api.model.AutocompletePrediction
import com.google.android.libraries.places.api.model.Place
import com.google.android.libraries.places.api.net.FetchPlaceRequest
import com.google.android.libraries.places.api.net.FindAutocompletePredictionsRequest
import com.my.tripsenz.R
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.URL
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.res.painterResource
import com.google.android.gms.maps.model.LatLng
import androidx.compose.ui.draw.rotate
import kotlin.math.roundToInt
import com.my.tripsenz.utils.logging.AppLogger
import android.net.Uri
import android.widget.Toast
import android.graphics.Canvas
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.platform.LocalFocusManager
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import com.google.maps.android.PolyUtil
import androidx.compose.foundation.border
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.TextFieldDefaults



// Data class for stops
data class RouteStop(
    val id: String = java.util.UUID.randomUUID().toString(),
    val name: String,
    val location: LatLng,
    val isCompleted: Boolean = false
)

data class RoutePoint(
    val name: String,
    val latLng: LatLng
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalAnimationApi::class)
@SuppressLint("MissingPermission")
@Composable
fun HomeScreen(permissionGranted: Boolean, requestPermission: () -> Unit) {
    val ctx = LocalContext.current

    AppLogger.log(ctx, "HomeScreen mounted")
    val fusedClient = remember { LocationServices.getFusedLocationProviderClient(ctx) }
    val coroutineScope = rememberCoroutineScope()

    val cameraState = rememberCameraPositionState()

    var currentLocation by remember { mutableStateOf<LatLng?>(null) }
    var destinationLocation by remember { mutableStateOf<LatLng?>(null) }

    var routeStops by remember { mutableStateOf<List<RouteStop>>(emptyList()) }
    var currentStopIndex by remember { mutableStateOf(0) }

    // NEW: Track which field is being edited
    var editingFieldIndex by remember { mutableStateOf(-1) } // -1 = none, 0+ = stop index, 999 = destination

    var bestRoutePoints by remember { mutableStateOf<List<LatLng>>(emptyList()) }
    var alternativeRoutes by remember { mutableStateOf<List<List<LatLng>>>(emptyList()) }

    var goMode by remember { mutableStateOf(false) }
    var cameraFollowEnabled by remember { mutableStateOf(false) }

    var navInstruction by remember { mutableStateOf("") }
    var etaText by remember { mutableStateOf("") }
    var locBearing by remember { mutableStateOf(0f) }
    var currentStepIndex by remember { mutableStateOf(0) }
    var stepsList by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var firstLocationFix by remember { mutableStateOf(true) }
    var animatedCarPosition by remember { mutableStateOf<LatLng?>(null) }

    var currentLatLng by remember { mutableStateOf(LatLng(0.0, 0.0)) }
    var isRerouting by remember { mutableStateOf(false) }
    var lastOffRouteCheck by remember { mutableStateOf(0L) }

    var lastVoiceInstruction by remember { mutableStateOf("") }
    var lastVoiceDistance by remember { mutableStateOf(Float.MAX_VALUE) }

    var bannerArrow by remember { mutableStateOf("⬆") }
    var bannerRoadName by remember { mutableStateOf("") }
    var bannerRemainingDistance by remember { mutableStateOf("") }
    var expectedArrivalTime by remember { mutableStateOf("") }
    var upcomingManeuver by remember { mutableStateOf<JSONObject?>(null) }
    var distanceToNextManeuver by remember { mutableStateOf(0f) }

    var currentSpeed by remember { mutableStateOf(0f) }
    var roadType by remember { mutableStateOf("default") }

    var carMarkerPosition by remember { mutableStateOf<LatLng?>(null) }
    var animationJob by remember { mutableStateOf<Job?>(null) }
    var previousLatLng by remember { mutableStateOf<LatLng?>(null) }

    var offRoutePolyline by remember { mutableStateOf<List<LatLng>>(emptyList()) }
    var gpxUri by remember { mutableStateOf<Uri?>(null) }

    val tts = remember { TextToSpeech(ctx) {} }

    var carIcon by remember { mutableStateOf<BitmapDescriptor?>(null) }
    LaunchedEffect(Unit) {
        carIcon = bitmapDescriptorFromVector(ctx, R.drawable.navarrow, 172, 172)
    }

    var currentToDestPolyline by remember { mutableStateOf<List<LatLng>>(emptyList()) }
    var arrowZIndex by remember { mutableStateOf(10f) }

    LaunchedEffect(Unit) {
        if (!Places.isInitialized()) Places.initialize(ctx, ctx.getString(R.string.maps_api_key))
    }
    val placesClient = remember { Places.createClient(ctx) }

    var searchQuery by remember { mutableStateOf(TextFieldValue("")) }
    var predictions by remember { mutableStateOf<List<AutocompletePrediction>>(emptyList()) }
    var fetchJob by remember { mutableStateOf<Job?>(null) }


    var startLocation by remember { mutableStateOf<RoutePoint?>(null) }

    var editingField by remember { mutableStateOf("DESTINATION") }
    // START, DESTINATION, STOP_0, STOP_ADD
    var showAddStop by remember { mutableStateOf(false) }
    var destinationName by remember { mutableStateOf<String?>(null) }





    fun fetchPredictions(query: String) {
        coroutineScope.launch {
            try {
                val request = FindAutocompletePredictionsRequest.builder().setQuery(query).build()
                placesClient.findAutocompletePredictions(request)
                    .addOnSuccessListener { response -> predictions = response.autocompletePredictions }
                    .addOnFailureListener { e ->
                        Log.e("HomeScreen", "Prediction Error: ${e.message}")
                        AppLogger.log(ctx, "Prediction Error: ${e.message}")
                    }
            } catch (e: Exception) {
                Log.e("HomeScreen", "Prediction Error (catch): ${e.message}")
                AppLogger.log(ctx, "Prediction Error (catch): ${e.message}\n${e.stackTraceToString()}")
            }
        }
    }

    fun decodePolyline(encoded: String): List<LatLng> {
        val poly = mutableListOf<LatLng>()
        var idx = 0
        var lat = 0
        var lng = 0
        while (idx < encoded.length) {
            var b: Int
            var shift = 0
            var result = 0
            do {
                b = encoded[idx++].code - 63
                result = result or (b and 0x1f shl shift)
                shift += 5
            } while (b >= 0x20)
            val dlat = if (result and 1 != 0) (result shr 1).inv() else result shr 1
            lat += dlat
            shift = 0
            result = 0
            do {
                b = encoded[idx++].code - 63
                result = result or (b and 0x1f shl shift)
                shift += 5
            } while (b >= 0x20)
            val dlng = if (result and 1 != 0) (result shr 1).inv() else result shr 1
            lng += dlng
            poly.add(LatLng(lat / 1E5, lng / 1E5))
        }
        return poly
    }

    fun getArrowForInstruction(text: String): String {
        return when {
            text.contains("right", ignoreCase = true) -> "↱"
            text.contains("left", ignoreCase = true) -> "↰"
            text.contains("merge", ignoreCase = true) -> "⤴"
            text.contains("roundabout", ignoreCase = true) -> "⟳"
            text.contains("straight", ignoreCase = true) || text.contains("continue", ignoreCase = true) -> "⬆"
            text.contains("uturn", ignoreCase = true) || text.contains("u-turn", ignoreCase = true) -> "↷"
            else -> "⬆"
        }
    }

    fun formatDistanceMetres(meters: Float): String {
        return if (meters >= 1000f) String.format("%.1f km", meters / 1000f) else "${meters.roundToInt()} m"
    }

    fun extractRoadNameFromInstruction(instr: String?): String {
        if (instr == null) return ""
        val cleaned = instr.replace(Regex("<.*?>"), "")
        val onIndex = cleaned.indexOf(" on ", ignoreCase = true)
        if (onIndex >= 0) return cleaned.substring(onIndex + 4).split(",")[0].trim()
        val towardIndex = cleaned.indexOf(" toward ", ignoreCase = true)
        if (towardIndex >= 0) return cleaned.substring(towardIndex + 8).split(",")[0].trim()
        val ontoIndex = cleaned.indexOf("onto ", ignoreCase = true)
        if (ontoIndex >= 0) return cleaned.substring(ontoIndex + 5).split(",")[0].trim()
        return cleaned.take(30)
    }

    fun computeDistanceMeters(from: LatLng?, to: LatLng?): Float {
        if (from == null || to == null) return 0f
        val d = FloatArray(1)
        Location.distanceBetween(from.latitude, from.longitude, to.latitude, to.longitude, d)
        return d[0]
    }

    fun updateExpectedArrival() {
        try {
            val remainingSeconds = stepsList.drop(currentStepIndex).sumOf { step ->
                step.optJSONObject("duration")?.optInt("value") ?: 0
            }
            val etaMillis = System.currentTimeMillis() + remainingSeconds * 1000L
            val sdf = java.text.SimpleDateFormat("hh:mm a", java.util.Locale.getDefault())
            expectedArrivalTime = sdf.format(java.util.Date(etaMillis))
            AppLogger.log(ctx, "ETA updated → $expectedArrivalTime")
        } catch (ex: Exception) {
            expectedArrivalTime = ""
            AppLogger.log(ctx, "ETA update failed: ${ex.message}")
        }
    }

    fun interpolate(fraction: Float, start: LatLng, end: LatLng): LatLng {
        val lat = (end.latitude - start.latitude) * fraction + start.latitude
        val lng = (end.longitude - start.longitude) * fraction + start.longitude
        return LatLng(lat, lng)
    }

    fun distanceToSegment(point: LatLng, segStart: LatLng, segEnd: LatLng): Float {
        val d = FloatArray(1)
        val dx = segEnd.longitude - segStart.longitude
        val dy = segEnd.latitude - segStart.latitude
        val lengthSq = dx * dx + dy * dy

        if (lengthSq == 0.0) {
            Location.distanceBetween(point.latitude, point.longitude, segStart.latitude, segStart.longitude, d)
            return d[0]
        }

        val px = point.longitude - segStart.longitude
        val py = point.latitude - segStart.latitude
        val t = ((px * dx + py * dy) / lengthSq).coerceIn(0.0, 1.0)

        val projLat = segStart.latitude + t * dy
        val projLng = segStart.longitude + t * dx

        Location.distanceBetween(point.latitude, point.longitude, projLat, projLng, d)
        return d[0]
    }

    fun distanceToPolyline(point: LatLng, polyline: List<LatLng>): Float {
        if (polyline.isEmpty()) return Float.MAX_VALUE
        var minDist = Float.MAX_VALUE
        for (i in 0 until polyline.size - 1) {
            val dist = distanceToSegment(point, polyline[i], polyline[i + 1])
            if (dist < minDist) minDist = dist
        }
        return minDist
    }

    fun hasPassedPoint(userPos: LatLng, point: LatLng, bearing: Float): Boolean {
        val d = FloatArray(2)
        Location.distanceBetween(point.latitude, point.longitude, userPos.latitude, userPos.longitude, d)
        val bearingToUser = d[1]
        val bearingDiff = ((bearingToUser - bearing + 180 + 360) % 360) - 180
        return kotlin.math.abs(bearingDiff) < 90
    }

    fun calculateRemainingDistance(currentPos: LatLng, routePoints: List<LatLng>, currentIndex: Int): Float {
        if (routePoints.isEmpty() || currentIndex >= routePoints.size) return 0f
        var totalDist = 0f
        if (currentIndex < routePoints.size - 1) {
            totalDist += computeDistanceMeters(currentPos, routePoints[currentIndex + 1])
        }
        for (i in currentIndex + 1 until routePoints.size - 1) {
            totalDist += computeDistanceMeters(routePoints[i], routePoints[i + 1])
        }
        return totalDist
    }

    fun getManeuverInstruction(step: JSONObject): String {
        return step.optString("html_instructions", "").replace(Regex("<.*?>"), "")
    }

    fun determineRoadType(step: JSONObject): String {
        val instruction = step.optString("html_instructions", "").lowercase()
        val maneuver = step.optString("maneuver", "").lowercase()
        return when {
            instruction.contains("highway") || instruction.contains("expressway") -> "highway"
            instruction.contains("freeway") || maneuver.contains("ramp") -> "highway"
            instruction.contains("main") || instruction.contains("avenue") -> "arterial"
            instruction.contains("street") || instruction.contains("road") -> "residential"
            else -> "default"
        }
    }

    fun calculateBannerTiming(speed: Float, roadType: String, distance: Float): Boolean {
        val effectiveSpeed = if (speed > 1f) speed else when (roadType) {
            "highway" -> 27.78f
            "arterial" -> 13.89f
            "residential" -> 8.33f
            else -> 11.11f
        }
        val timeToManeuver = if (effectiveSpeed > 0) distance / effectiveSpeed else Float.MAX_VALUE
        val threshold = when (roadType) {
            "highway" -> when {
                effectiveSpeed > 25f -> 15f
                effectiveSpeed > 20f -> 12f
                else -> 10f
            }
            "arterial" -> when {
                effectiveSpeed > 15f -> 10f
                effectiveSpeed > 10f -> 8f
                else -> 6f
            }
            "residential" -> when {
                effectiveSpeed > 10f -> 6f
                effectiveSpeed > 5f -> 5f
                else -> 4f
            }
            else -> 8f
        }
        return timeToManeuver <= threshold
    }

    fun isTurning(step: JSONObject): Boolean {
        val maneuver = step.optString("maneuver", "")
        return maneuver.contains("turn") || maneuver.contains("roundabout") || maneuver.contains("uturn")
    }

    fun updateNavigationBanner(userPos: LatLng) {
        if (stepsList.isEmpty() || currentStepIndex >= stepsList.size) return
        val currentStep = stepsList[currentStepIndex]
        val currentStepPoly = try {
            decodePolyline(currentStep.getJSONObject("polyline").getString("points"))
        } catch (e: Exception) {
            return
        }
        if (currentStepPoly.isEmpty()) return
        val distToCurrentStepEnd = computeDistanceMeters(userPos, currentStepPoly.lastOrNull() ?: userPos)
        roadType = determineRoadType(currentStep)
        val shouldShowNext = calculateBannerTiming(currentSpeed, roadType, distToCurrentStepEnd)
        val turning = isTurning(currentStep)

        if (shouldShowNext && !turning && currentStepIndex < stepsList.size - 1) {
            val nextStep = stepsList[currentStepIndex + 1]
            upcomingManeuver = nextStep
            val nextInstr = getManeuverInstruction(nextStep)
            bannerArrow = getArrowForInstruction(nextInstr)
            bannerRoadName = extractRoadNameFromInstruction(nextStep.getString("html_instructions"))
            bannerRemainingDistance = formatDistanceMetres(distToCurrentStepEnd)
            navInstruction = "Then $nextInstr"
        } else {
            upcomingManeuver = currentStep
            distanceToNextManeuver = distToCurrentStepEnd
            val currentInstr = getManeuverInstruction(currentStep)
            bannerArrow = getArrowForInstruction(currentInstr)
            bannerRoadName = extractRoadNameFromInstruction(currentStep.getString("html_instructions"))
            bannerRemainingDistance = formatDistanceMetres(distToCurrentStepEnd)
            navInstruction = currentInstr
        }
    }

    fun logRouteForGPX(
        origin: LatLng,
        stops: List<LatLng>,
        destination: LatLng,
        routePoints: List<LatLng>
    ) {
        Log.d("GPX_ROUTE", "===== GPX ROUTE START =====")

        // ORIGIN
        Log.d("GPX_WPT", "ORIGIN,${origin.latitude},${origin.longitude}")

        // STOPS
        stops.forEachIndexed { index, stop ->
            Log.d("GPX_WPT", "STOP_${index + 1},${stop.latitude},${stop.longitude}")
        }

        // DESTINATION
        Log.d("GPX_WPT", "DESTINATION,${destination.latitude},${destination.longitude}")

        // TRACK POINTS
        routePoints.forEachIndexed { index, point ->
            Log.d(
                "GPX_TRKPT",
                "PT_$index,${point.latitude},${point.longitude}"
            )
        }

        Log.d("GPX_ROUTE", "===== GPX ROUTE END =====")
    }

    fun fetchRouteWithStops() {
        fetchJob?.cancel()
        fetchJob = coroutineScope.launch {
            val org = currentLatLng
            val dest = destinationLocation ?: return@launch
            val activeStops = routeStops.filter { !it.isCompleted }
            val waypointsParam = if (activeStops.isNotEmpty()) {
                val waypoints = activeStops.joinToString("|") { "via:${it.location.latitude},${it.location.longitude}" }
                "&waypoints=optimize:false|$waypoints"
            } else ""

            val key = ctx.getString(R.string.maps_api_key)
            val url = "https://maps.googleapis.com/maps/api/directions/json" +
                    "?origin=${org.latitude},${org.longitude}" +
                    "&destination=${dest.latitude},${dest.longitude}" +
                    waypointsParam +
                    "&mode=driving&alternatives=false&departure_time=now&key=$key"

            try {
                val json = withContext(Dispatchers.IO) { JSONObject(URL(url).readText()) }
                val routesArray = json.getJSONArray("routes")
                if (routesArray.length() == 0) return@launch

                val route = routesArray.getJSONObject(0)
                val legs = route.getJSONArray("legs")
                val allSteps = mutableListOf<JSONObject>()
                val decodedPoints = mutableListOf<LatLng>()

                for (legIndex in 0 until legs.length()) {
                    val leg = legs.getJSONObject(legIndex)
                    val steps = leg.getJSONArray("steps")
                    for (i in 0 until steps.length()) {
                        val step = steps.getJSONObject(i)
                        allSteps.add(step)
                        val pts = decodePolyline(step.getJSONObject("polyline").getString("points"))
                        decodedPoints.addAll(pts)
                    }
                }

                bestRoutePoints = decodedPoints
                val stopLatLngs = activeStops.map { it.location }

                logRouteForGPX(
                    origin = org,
                    stops = stopLatLngs,
                    destination = dest,
                    routePoints = decodedPoints
                )
                stepsList = allSteps
                currentStepIndex = 0
                updateNavigationBanner(currentLatLng)
                isRerouting = false
                lastVoiceInstruction = ""
                lastVoiceDistance = Float.MAX_VALUE
                offRoutePolyline = emptyList()

                var totalDuration = 0
                var totalDistance = 0f
                for (legIndex in 0 until legs.length()) {
                    val leg = legs.getJSONObject(legIndex)
                    totalDuration += leg.optJSONObject("duration_in_traffic")?.getInt("value")
                        ?: leg.optJSONObject("duration")?.getInt("value") ?: 0
                    totalDistance += leg.optJSONObject("distance")?.getInt("value")?.toFloat() ?: 0f
                }

                val hours = totalDuration / 3600
                val minutes = (totalDuration % 3600) / 60
                val durationText = when {
                    hours > 0 -> "$hours hr $minutes min"
                    minutes > 0 -> "$minutes min"
                    else -> "< 1 min"
                }
                val distanceText = if (totalDistance >= 1000f) {
                    String.format("%.1f km", totalDistance / 1000f)
                } else "${totalDistance.roundToInt()} m"

                etaText = "$durationText • $distanceText"
                updateExpectedArrival()

                if (!cameraFollowEnabled && decodedPoints.isNotEmpty()) {
                    val bounds = LatLngBounds.Builder().apply {
                        decodedPoints.forEach { include(it) }
                        routeStops.forEach { include(it.location) }
                        destinationLocation?.let { include(it) }
                    }.build()
                    cameraState.animate(CameraUpdateFactory.newLatLngBounds(bounds, 120))
                }

                val stopsCount = routeStops.filter { !it.isCompleted }.size
                val announcement = if (stopsCount > 0) {
                    "Route updated with $stopsCount stop${if (stopsCount > 1) "s" else ""}"
                } else "Route updated"
                tts.speak(announcement, TextToSpeech.QUEUE_FLUSH, null, null)

            } catch (e: Exception) {
                Log.e("ROUTING", "fetchRoute ERROR → ${e.message}")
            } finally {
                fetchJob = null
            }
        }
    }

    fun fetchRoute() {
        if (routeStops.isNotEmpty()) {
            fetchRouteWithStops()
            return
        }

        fetchJob?.cancel()
        fetchJob = coroutineScope.launch {
            val org = currentLatLng
            val dest = destinationLocation ?: return@launch
            val key = ctx.getString(R.string.maps_api_key)
            val url = "https://maps.googleapis.com/maps/api/directions/json" +
                    "?origin=${org.latitude},${org.longitude}" +
                    "&destination=${dest.latitude},${dest.longitude}" +
                    "&mode=driving&alternatives=true&departure_time=now&key=$key"

            try {
                val json = withContext(Dispatchers.IO) { JSONObject(URL(url).readText()) }
                val routesArray = json.getJSONArray("routes")
                if (routesArray.length() == 0) return@launch

                val best = routesArray.getJSONObject(0)
                val bestLeg = best.getJSONArray("legs").getJSONObject(0)
                val steps = bestLeg.getJSONArray("steps")
                val decodedPoints = mutableListOf<LatLng>()
                val tmpSteps = mutableListOf<JSONObject>()

                for (i in 0 until steps.length()) {
                    val step = steps.getJSONObject(i)
                    tmpSteps.add(step)
                    val pts = decodePolyline(step.getJSONObject("polyline").getString("points"))
                    decodedPoints.addAll(pts)
                }

                bestRoutePoints = decodedPoints
                stepsList = tmpSteps
                currentStepIndex = 0
                updateNavigationBanner(currentLatLng)
                isRerouting = false
                lastVoiceInstruction = ""
                lastVoiceDistance = Float.MAX_VALUE

                val durationText = bestLeg.optJSONObject("duration_in_traffic")?.getString("text")
                    ?: bestLeg.optJSONObject("duration")?.getString("text") ?: ""
                val distanceText = bestLeg.optJSONObject("distance")?.getString("text") ?: ""
                etaText = if (durationText.isNotEmpty() && distanceText.isNotEmpty())
                    "$durationText • $distanceText" else durationText

                updateExpectedArrival()

                if (!cameraFollowEnabled && decodedPoints.isNotEmpty()) {
                    val bounds = LatLngBounds.Builder().apply { decodedPoints.forEach { include(it) } }.build()
                    cameraState.animate(CameraUpdateFactory.newLatLngBounds(bounds, 120))
                }
                tts.speak("Route updated", TextToSpeech.QUEUE_FLUSH, null, null)
            } catch (e: Exception) {
                Log.e("ROUTING", "fetchRoute ERROR → ${e.message}")
            } finally {
                fetchJob = null
            }
        }
    }




    fun updateRemainingETA() {
        try {
            if (stepsList.isEmpty() || currentStepIndex >= stepsList.size) {
                etaText = ""
                expectedArrivalTime = ""
                return
            }
            val remainingDist = calculateRemainingDistance(currentLatLng, bestRoutePoints, 0)
            val remainingSeconds = stepsList.drop(currentStepIndex).sumOf { step ->
                step.optJSONObject("duration")?.optInt("value") ?: 0
            }
            val distanceText = if (remainingDist >= 1000f) {
                String.format("%.1f km", remainingDist / 1000f)
            } else "${remainingDist.roundToInt()} m"
            val hours = remainingSeconds / 3600
            val minutes = (remainingSeconds % 3600) / 60
            val durationText = when {
                hours > 0 -> "$hours hr ${minutes} min"
                minutes > 0 -> "$minutes min"
                else -> "< 1 min"
            }
            etaText = "$durationText • $distanceText"
            val etaMillis = System.currentTimeMillis() + remainingSeconds * 1000L
            val sdf = java.text.SimpleDateFormat("hh:mm a", java.util.Locale.getDefault())
            expectedArrivalTime = sdf.format(java.util.Date(etaMillis))
        } catch (ex: Exception) {
            AppLogger.log(ctx, "ETA update failed: ${ex.message}")
        }
    }

    fun calculateBearing(from: LatLng, to: LatLng): Float {
        val lat1 = Math.toRadians(from.latitude)
        val lat2 = Math.toRadians(to.latitude)
        val dLon = Math.toRadians(to.longitude - from.longitude)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        val bearing = Math.toDegrees(atan2(y, x))
        return ((bearing + 360) % 360).toFloat()
    }

    fun checkStopArrival(userPos: LatLng) {
        if (routeStops.isEmpty()) return
        val currentStop = routeStops.getOrNull(currentStopIndex) ?: return
        if (currentStop.isCompleted) return
        val distanceToStop = computeDistanceMeters(userPos, currentStop.location)
        if (distanceToStop < 30f) {
            tts.speak("Arrived at ${currentStop.name}", TextToSpeech.QUEUE_FLUSH, null, null)
            routeStops = routeStops.toMutableList().apply {
                this[currentStopIndex] = currentStop.copy(isCompleted = true)
            }
            if (currentStopIndex < routeStops.size - 1) {
                currentStopIndex++
                coroutineScope.launch {
                    delay(2000)
                    fetchRouteWithStops()
                }
            }
        }
    }

    fun selectPlace(placeId: String, forStopIndex: Int) {
        val placeFields = listOf(Place.Field.LAT_LNG, Place.Field.NAME)
        val request = FetchPlaceRequest.builder(placeId, placeFields).build()
        placesClient.fetchPlace(request).addOnSuccessListener { response ->
            val location = response.place.latLng ?: return@addOnSuccessListener
            val name = response.place.name ?: "Unknown"
            AppLogger.log(
                ctx,
                "Place selected → name=$name, lat=${location.latitude}, lng=${location.longitude}, index=$forStopIndex"
            )

            if (forStopIndex == 999) {
                // Destination
                destinationLocation = location
                destinationName = name
                editingField = ""
                editingFieldIndex = -1
                searchQuery = TextFieldValue("")
                predictions = emptyList()
                fetchRoute()
            } else {
                // Stop
                if (forStopIndex < routeStops.size) {
                    // Edit existing stop
                    routeStops = routeStops.toMutableList().apply {
                        this[forStopIndex] = RouteStop(name = name, location = location)
                    }
                } else {
                    // Add new stop
                    routeStops = routeStops + RouteStop(name = name, location = location)
                }

                editingFieldIndex = -1
                searchQuery = TextFieldValue("")
                predictions = emptyList()
                if (destinationLocation != null) fetchRoute()
            }

        }
        placesClient.fetchPlace(request)
            .addOnFailureListener { e ->
                AppLogger.log(ctx, "FetchPlace failed: ${e.message}")
            }

    }

    val locCallback = remember {
        object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                AppLogger.log(
                    ctx,
                    "Location update → lat=${loc.latitude}, lng=${loc.longitude}, speed=${loc.speed}"
                )

                val pos = LatLng(loc.latitude, loc.longitude)
                currentLocation = pos
                currentLatLng = pos
                if (loc.hasSpeed()) currentSpeed = loc.speed
                if (loc.hasBearing() && loc.bearing != 0f) {
                    locBearing = loc.bearing
                } else if (previousLatLng != null) {
                    locBearing = calculateBearing(previousLatLng!!, pos)
                }

                if (goMode && routeStops.isNotEmpty()) checkStopArrival(pos)

                animationJob?.cancel()
                val startPos = previousLatLng ?: pos
                if (goMode && destinationLocation != null && bestRoutePoints.isNotEmpty()) {
                    animationJob = coroutineScope.launch {
                        val duration = 800L
                        val startTime = System.currentTimeMillis()
                        val frames = 60
                        val frameDelay = duration / frames
                        for (frame in 0..frames) {
                            val elapsed = System.currentTimeMillis() - startTime
                            val t = (elapsed.toFloat() / duration).coerceIn(0f, 1f)
                            val easedT = 1f - (1f - t) * (1f - t) * (1f - t)
                            val interpolatedPos = interpolate(easedT, startPos, pos)
                            animatedCarPosition = interpolatedPos
                            var closestIndex = 0
                            var minDist = Float.MAX_VALUE
                            for (i in bestRoutePoints.indices) {
                                val dist = computeDistanceMeters(interpolatedPos, bestRoutePoints[i])
                                if (dist < minDist) {
                                    minDist = dist
                                    closestIndex = i
                                }
                            }
                            val remainingPoints = bestRoutePoints.drop(closestIndex)
                            currentToDestPolyline = if (remainingPoints.isNotEmpty()) {
                                listOf(interpolatedPos) + remainingPoints
                            } else listOf(interpolatedPos, destinationLocation!!)
                            if (frame < frames) delay(frameDelay)
                        }
                        animatedCarPosition = pos
                    }
                } else {
                    animationJob = coroutineScope.launch {
                        val duration = 800L
                        val startTime = System.currentTimeMillis()
                        while (System.currentTimeMillis() - startTime < duration) {
                            val elapsed = System.currentTimeMillis() - startTime
                            val t = elapsed.toFloat() / duration
                            val easedT = 1f - (1f - t) * (1f - t) * (1f - t)
                            animatedCarPosition = interpolate(easedT, startPos, pos)
                            delay(16)
                        }
                        animatedCarPosition = pos
                    }
                }
                previousLatLng = pos

                if (goMode && destinationLocation != null && stepsList.isNotEmpty() && !isRerouting) {
                    val now = System.currentTimeMillis()
                    if (now - lastOffRouteCheck > 3000) {
                        lastOffRouteCheck = now
                        val distToRoute = distanceToPolyline(pos, bestRoutePoints)
                        if (distToRoute > 40f) {
                            AppLogger.log(ctx, "Off route detected → distance=$distToRoute, rerouting")
                            isRerouting = true
                            tts.speak("Recalculating route", TextToSpeech.QUEUE_FLUSH, null, null)
                            fetchRoute()
                        }
                    }
                }

                if (goMode && stepsList.isNotEmpty()) {
                    val currentStep = stepsList.getOrNull(currentStepIndex)
                    if (currentStep != null) {
                        try {
                            val stepPoly = decodePolyline(currentStep.getJSONObject("polyline").getString("points"))
                            if (stepPoly.isNotEmpty()) {
                                val stepEndPoint = stepPoly.last()
                                val distToStepEnd = computeDistanceMeters(pos, stepEndPoint)
                                if (distToStepEnd < 20f && currentStepIndex < stepsList.size - 1) {
                                    if (hasPassedPoint(pos, stepEndPoint, locBearing)) {
                                        currentStepIndex++
                                        lastVoiceInstruction = ""
                                        lastVoiceDistance = Float.MAX_VALUE
                                        updateNavigationBanner(pos)
                                    }
                                }
                                val instrText = getManeuverInstruction(stepsList[currentStepIndex])
                                val timeToManeuver = if (currentSpeed > 1f) distToStepEnd / currentSpeed else Float.MAX_VALUE
                                if (timeToManeuver <= 15f && timeToManeuver > 10f && lastVoiceDistance > 15f) {
                                    lastVoiceDistance = timeToManeuver
                                    tts.speak("In ${formatDistanceMetres(distToStepEnd)}, $instrText", TextToSpeech.QUEUE_FLUSH, null, null)
                                }
                                if (currentStepIndex == stepsList.size - 1 && distToStepEnd < 30f) {
                                    tts.speak("You have arrived", TextToSpeech.QUEUE_FLUSH, null, null)
                                    goMode = false
                                }
                            }
                        } catch (e: Exception) {}
                    }
                    updateNavigationBanner(pos)
                }

                updateRemainingETA()
                if (cameraFollowEnabled) {
                    coroutineScope.launch {
                        cameraState.animate(CameraUpdateFactory.newCameraPosition(
                            CameraPosition(pos, cameraState.position.zoom, cameraState.position.tilt, locBearing)
                        ))
                    }
                }
                if (firstLocationFix) {
                    firstLocationFix = false
                    coroutineScope.launch { cameraState.animate(CameraUpdateFactory.newLatLngZoom(pos, 19f)) }
                }
            }
        }
    }

    LaunchedEffect(permissionGranted) {
        if (!permissionGranted){
            AppLogger.log(ctx, "Location permission NOT granted")
            requestPermission()
        }
        else {
            AppLogger.log(ctx, "Location permission granted")
            fusedClient.requestLocationUpdates(
                LocationRequest.Builder(1000).setPriority(Priority.PRIORITY_HIGH_ACCURACY).build(),
                locCallback,
                ctx.mainLooper
            )
        }
    }

    Box(Modifier.fillMaxSize()) {
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            cameraPositionState = cameraState,
            properties = MapProperties(isMyLocationEnabled = permissionGranted && !goMode, isTrafficEnabled = false),
            uiSettings = MapUiSettings(zoomControlsEnabled = false),
            onMapClick = { cameraFollowEnabled = false }
        ) {
            destinationLocation?.let {
                Marker(
                    state = MarkerState(it),
                    icon = bitmapDescriptorFromVector(ctx, R.drawable.ic_flag_end, 120, 120),
                    title = "Destination"
                )
            }

            routeStops.forEachIndexed { index, stop ->
                val markerColor = if (stop.isCompleted)
                    BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN)
                else
                    BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)
                Marker(
                    state = MarkerState(stop.location),
                    icon = markerColor,
                    title = "${index + 1}. ${stop.name}",
                    snippet = if (stop.isCompleted) "✓ Completed" else "Stop ${index + 1}"
                )
            }

            if (currentToDestPolyline.isNotEmpty()) {
                Polyline(points = currentToDestPolyline, width = 28f, color = Color.White, zIndex = 2f)
                Polyline(points = currentToDestPolyline, width = 22f, color = Color(0xFF1565C0), zIndex = 3f)
            }

            animatedCarPosition?.let { carPos ->
                Marker(
                    state = MarkerState(position = carPos),
                    icon = carIcon,
                    rotation = locBearing,
                    anchor = Offset(0.5f, 0.5f),
                    flat = true,
                    zIndex = 10f,
                    title = "You"
                )
            }
        }

        // Navigation Banner
        if (goMode) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).align(Alignment.TopCenter),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0B6B47)),
                elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
            ) {
                Column {
                    Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(44.dp).background(Color.White.copy(alpha = 0.12f), shape = CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(text = bannerArrow, color = Color.White, style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = navInstruction.ifEmpty { "Proceed" },
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 2
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (bannerRemainingDistance.isNotEmpty()) {
                                    Text(
                                        text = bannerRemainingDistance,
                                        color = Color.White.copy(alpha = 0.9f),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                                if (bannerRoadName.isNotEmpty()) {
                                    Text(
                                        text = bannerRoadName,
                                        color = Color.White.copy(alpha = 0.8f),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }
                    if (routeStops.isNotEmpty()) {
                        Divider(color = Color.White.copy(alpha = 0.2f), thickness = 1.dp)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(imageVector = Icons.Default.Place, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Stop ${currentStopIndex + 1} of ${routeStops.size}",
                                color = Color.White.copy(alpha = 0.9f),
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (currentStopIndex < routeStops.size) {
                                Text(
                                    text = " • ${routeStops[currentStopIndex].name}",
                                    color = Color.White.copy(alpha = 0.8f),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
        else{
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .align(Alignment.TopCenter),
                shape = RoundedCornerShape(14.dp),
                elevation = CardDefaults.cardElevation(8.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    /* ---------------- HEADER ---------------- */
//                    Row(
//                        verticalAlignment = Alignment.CenterVertically,
//                        horizontalArrangement = Arrangement.SpaceBetween,
//                        modifier = Modifier.fillMaxWidth()
//                    ) {
//                        Icon(Icons.Default.ArrowBack, null)
//                        Text("Directions", fontWeight = FontWeight.Bold)
//                        Icon(Icons.Default.Close, null, Modifier.clickable {
//                            startLocation = null
//                            destinationLocation = null
//                            routeStops = emptyList()
//                            predictions = emptyList()
//                        })
//                    }
                    Spacer(Modifier.height(12.dp))

                    /* ---------------- START LOCATION ---------------- */
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Circle, null, tint = Color.Blue)
                        Spacer(Modifier.width(12.dp))

                        if (editingField == "START") {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = {
                                    searchQuery = it
                                    if (it.text.length >= 2) fetchPredictions(it.text)
                                },
                                placeholder = { Text("Choose start location") },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                        } else {
                            Text(
                                text = startLocation?.name ?: "Your location",
                                modifier = Modifier
                                    .weight(1f)

//                                    .clickable {
//                                        editingField = "START"
//                                        searchQuery = TextFieldValue("")
//                                    }
                            )
                        }

                        /* 3 DOT MENU */
                        IconButton(onClick = { showAddStop = !showAddStop }) {
                            Icon(Icons.Default.MoreVert, null)
                        }
                    }
                    Divider()
                    /* ---------------- ADD STOP (INLINE) ---------------- */
                    if (showAddStop) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Add, null)
                            Spacer(Modifier.width(12.dp))

                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = {
                                    searchQuery = it
                                    if (it.text.length >= 2) fetchPredictions(it.text)
                                },
                                placeholder = { Text("Add stop") },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                        }
                        Divider()
                    }
                    /* ---------------- STOPS LIST ---------------- */
                    routeStops.forEachIndexed { index, stop ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${index + 1}", fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(12.dp))
                            Text(stop.name, modifier = Modifier.weight(1f))
                            IconButton(onClick = {
                                routeStops = routeStops.filterIndexed { i, _ -> i != index }
                                fetchRoute()
                            }) {
                                Icon(Icons.Default.Close, null)
                            }
                        }
                        Divider()
                    }
                    /* ---------------- DESTINATION ---------------- */
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Place, null, tint = Color.Red)
//                        Spacer(Modifier.width(12.dp))
                        Log.d("editingField",editingField)
                        if (editingField == "DESTINATION") {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = {
                                    searchQuery = it
                                    if (it.text.length >= 2) fetchPredictions(it.text)
                                },
                                placeholder = { Text("Choose destination") },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                // Use this in HomeScreen.kt around line 1082
                                colors = TextFieldDefaults.colors(
                                    // Background color replacements
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    disabledContainerColor = Color.Transparent,

                                    // Text color replacements
                                    focusedTextColor = Color.Black,
                                    unfocusedTextColor = Color.Black,

                                    // Cursor
                                    cursorColor = Color.Blue,

                                    // Indicator (underline) replacements
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                )

                            )
                        } else {

                            Text(
//                                "Choose destination",
                                destinationName?: "Choose destination",

                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        editingField = "DESTINATION"
                                        searchQuery = TextFieldValue("")
                                    },
                                        color = if (destinationName != null) Color.Black else Color.Gray,
                                fontWeight = if (destinationName != null) FontWeight.Medium else FontWeight.Normal
                            )
                            Log.d("destinationName", destinationName ?: "null")

                        }

                        /* ---------------- ETA ---------------- */
//                        if (destinationLocation != null && etaText.isNotEmpty()) {
//                            Spacer(Modifier.height(12.dp))
//                            Text("Total trip: $etaText", fontWeight = FontWeight.Medium)
//                        }
                    }
                    Divider()
                }
            }
            if (predictions.isNotEmpty() && searchQuery.text.isNotEmpty()) {

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 220.dp) // adjust if needed
                        .align(Alignment.TopCenter)
                    ,
                    shape = RoundedCornerShape(12.dp),
                    elevation = CardDefaults.cardElevation(6.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {

                    LazyColumn(
                        modifier = Modifier.heightIn(max = 500.dp)
                    ) {
                        itemsIndexed(predictions) { index, prediction ->

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        // decide target based on editing field
                                        val targetIndex = when {
                                            editingField == "DESTINATION" -> 999
                                            editingField == "START" -> -1
                                            showAddStop -> routeStops.size
                                            else -> -1
                                        }
                                        selectPlace(prediction.placeId, targetIndex)

//                                        empty predcition
                                        predictions = emptyList()
                                        searchQuery = TextFieldValue("")
                                        editingField = ""
                                    }
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {

                                Icon(
                                    imageVector = Icons.Default.Place,
                                    contentDescription = null,
                                    tint = Color.Gray,
                                    modifier = Modifier.size(20.dp)
                                )

                                Spacer(Modifier.width(12.dp))

                                Column {
                                    Text(
                                        text = prediction.getPrimaryText(null).toString(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = prediction.getSecondaryText(null)?.toString() ?: "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.Gray
                                    )
                                }
                            }

                            if (index != predictions.lastIndex) {
                                Divider(
                                    modifier = Modifier.padding(start = 46.dp),
                                    thickness = 0.5.dp
                                )
                            }
                        }
                    }
                }
            }


        }
//        Start navigate button
        if (destinationLocation != null && !goMode) {
            ExtendedFloatingActionButton(
                onClick = {
                    AppLogger.log(ctx, "Navigation started")
                    goMode = true
                    cameraFollowEnabled = true
                    fetchRoute()
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 80.dp),
                containerColor = Color(0xFF1B5E20)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Navigation, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text("Start Navigation", color = Color.White)
                }
            }
        }

        // Bottom ETA card during navigation
        if (goMode) {
            Card(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
                    .widthIn(min = 200.dp, max = 360.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        AppLogger.log(ctx, "Navigation stopped by user")

                        goMode = false
                        bestRoutePoints = emptyList()
                        stepsList = emptyList()
                        currentToDestPolyline = emptyList()
                        destinationLocation = null
                        routeStops = emptyList()

                        currentStopIndex = -1
                        destinationLocation = null
                    }) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.Black)
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = etaText.ifEmpty { "—" },
                            style = MaterialTheme.typography.titleLarge,
                            color = Color(0xFFFFA000)
                        )
                        if (expectedArrivalTime.isNotEmpty()) {
                            Text(
                                text = "Arrive by $expectedArrivalTime",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.Gray
                            )
                        }
                    }
                }
            }
        }

        // Floating action buttons
        FloatingActionButton(
            onClick = {
                cameraFollowEnabled = true
                currentLocation?.let { pos ->
                    coroutineScope.launch {
                        cameraState.animate(CameraUpdateFactory.newLatLngZoom(pos, 19f))
                    }
                }
            },
            containerColor = Color.White,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 12.dp, bottom = 116.dp)
        ) {
            Icon(Icons.Default.MyLocation, contentDescription = null, tint = Color.Black)
        }

        val cameraBearing by remember { derivedStateOf { cameraState.position.bearing } }
        FloatingActionButton(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 12.dp, bottom = 116.dp),
            containerColor = Color.White,
            contentColor = Color.Black,
            shape = CircleShape,
            onClick = {
                coroutineScope.launch {
                    val currentZoom = cameraState.position.zoom
                    val targetLatLng = animatedCarPosition ?: currentLatLng
                    cameraState.animate(CameraUpdateFactory.newCameraPosition(
                        CameraPosition(targetLatLng, currentZoom, 0f, 0f)
                    ))
                }
            }
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_compass),
                contentDescription = "Compass",
                modifier = Modifier.size(40.dp).rotate(-cameraBearing)
            )
        }
    }
}

fun bitmapDescriptorFromVector(
    context: Context,
    @DrawableRes id: Int,
    width: Int = 90,
    height: Int = 90
): BitmapDescriptor? = try {
    val drawable = ContextCompat.getDrawable(context, id) ?: return null
    val bmp = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    BitmapDescriptorFactory.fromBitmap(bmp)
} catch (e: Exception) {
    null
}