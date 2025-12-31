package com.my.tripsenz.ui.home

import android.annotation.SuppressLint
import android.app.Application
import android.location.Location
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.location.*
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.*
import kotlin.math.*

/**
 * NavigationViewModel – Navigation core engine
 */
class NavigationViewModel(application: Application) : AndroidViewModel(application) {
    private val ctx = application.applicationContext
    private val client = OkHttpClient()

    // location
    private val fused = LocationServices.getFusedLocationProviderClient(ctx)
    private var locationCallback: LocationCallback? = null

    // TTS
    private var tts: TextToSpeech? = null

    // UI state flows
    private val _currentLocation = MutableStateFlow<LatLng?>(null); val currentLocation = _currentLocation
    private val _destination = MutableStateFlow<LatLng?>(null);   val destination = _destination
    private val _routePoints = MutableStateFlow<List<LatLng>>(emptyList()); val routePoints = _routePoints
    private val _alternativeRoutes = MutableStateFlow<List<List<LatLng>>>(emptyList()); val alternativeRoutes = _alternativeRoutes

    private val _animatedPos = MutableStateFlow<LatLng?>(null); val animatedPos = _animatedPos
    private val _animatedBearing = MutableStateFlow(0f); val animatedBearing = _animatedBearing

    private val _goMode = MutableStateFlow(false); val goMode = _goMode
    private val _cameraFollow = MutableStateFlow(false); val cameraFollow = _cameraFollow

    private val _steps = MutableStateFlow<List<JSONObject>>(emptyList()); val steps = _steps
    private val _currentStepIndex = MutableStateFlow(0); val currentStepIndex = _currentStepIndex

    private val _bannerInstruction = MutableStateFlow(""); val bannerInstruction = _bannerInstruction
    private val _bannerDistance = MutableStateFlow(""); val bannerDistance = _bannerDistance
    private val _bannerRoad = MutableStateFlow(""); val bannerRoad = _bannerRoad
    private val _etaText = MutableStateFlow(""); val etaText = _etaText

    /** ➕ NEW – UI mini step preview list (for bottom sheet list) */
    data class StepPreview(val icon: String, val title: String, val distance: String)
    private val _stepsListUI = MutableStateFlow<List<StepPreview>>(emptyList()); val stepsListUI = _stepsListUI

    /** ➕ NEW – Next turn icon (for banner display) */
    private val _nextTurnIcon = MutableStateFlow<String>("straight"); val nextTurnIcon = _nextTurnIcon

    /** ➕ NEW – Map tilt + zoom while navigating */
    private val _mapTilt = MutableStateFlow(0f); val mapTilt = _mapTilt
    private val _mapZoom = MutableStateFlow(17f); val mapZoom = _mapZoom

    // internals
    private var fetchRouteJob: Job? = null
    private var animationJob: Job? = null
    private var lastVoice = ""
    private var rerouteCooldown = 0L

    // tuning
    private val OFF_ROUTE_THRESHOLD = 40f
    private val REROUTE_COOLDOWN_MS = 6500L
    private val PREPARE_METERS = 180f
    private val ANNOUNCE_METERS = 100f
    private val FINAL_ANNOUNCE_METERS = 40f
    private val COMPLETE_STEP_METERS = 20f

    init {
        tts = TextToSpeech(ctx) {}
    }

    override fun onCleared() {
        stopLocationUpdates()
        tts?.shutdown()
    }

    // region: Location
    @SuppressLint("MissingPermission")
    fun startLocationUpdates() {
        if (locationCallback != null) return
        val req = LocationRequest.Builder(1000L)
            .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            .build()
        locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                val p = LatLng(loc.latitude, loc.longitude)
                _currentLocation.value = p
                animateCar(p, loc.bearing)
                evaluateWithLocation(p)
            }
        }
        fused.requestLocationUpdates(req, locationCallback!!, ctx.mainLooper)
    }

    fun stopLocationUpdates() {
        locationCallback?.let { fused.removeLocationUpdates(it) }
        locationCallback = null
    }
    // endregion

    fun setDestination(lat: Double, lng: Double) {
        _destination.value = LatLng(lat, lng)
        fetchRoute()
    }

    fun startNavigation() {
        if (_destination.value != null) fetchRoute()
    }

    fun clearNavigation() {
        _goMode.value = false
        _routePoints.value = emptyList()
        _steps.value = emptyList()
        _stepsListUI.value = emptyList()
        _destination.value = null
    }

    // region: Car animation (ease-in/out)
    private fun animateCar(target: LatLng, bearing: Float) {
        animationJob?.cancel()
        val start = _animatedPos.value ?: target
        val startBear = _animatedBearing.value
        animationJob = viewModelScope.launch {
            val duration = 750L
            val startTime = System.currentTimeMillis()
            while (true) {
                val t = (System.currentTimeMillis() - startTime).toFloat() / duration
                if (t >= 1f) break
                val eased = (1 - cos(t * Math.PI)).toFloat() / 2f // smooth curve
                val lat = start.latitude + (target.latitude - start.latitude) * eased
                val lng = start.longitude + (target.longitude - start.longitude) * eased
                val diff = ((bearing - startBear + 540f) % 360f) - 180f
                val br = (startBear + diff * eased + 360f) % 360f
                _animatedPos.value = LatLng(lat, lng)
                _animatedBearing.value = br
                delay(16)
            }
            _animatedPos.value = target
            _animatedBearing.value = bearing
        }
    }
    // endregion

    // region: Navigation logic per location
    private fun evaluateWithLocation(pos: LatLng) {
        if (!_goMode.value || _steps.value.isEmpty()) return
        val step = _steps.value.getOrNull(_currentStepIndex.value) ?: return

        val stepPoly = decode(step.getJSONObject("polyline").getString("points"))
        val stepEnd = stepPoly.last()
        val dist = distance(pos, stepEnd)
        _bannerDistance.value = formatDist(dist)
        _bannerInstruction.value = stripHtml(step.getString("html_instructions"))
        _bannerRoad.value = extractRoad(step.getString("html_instructions"))
        _nextTurnIcon.value = detectIcon(step.getString("html_instructions"))

        // Map tilt + zoom (on road only)
        _mapTilt.value = if (_goMode.value) 55f else 0f
        _mapZoom.value = if (_goMode.value) 18f else 16f

        // TTS announcements
        if (dist <= PREPARE_METERS && dist > ANNOUNCE_METERS) speakOnce("Prepare to ${_bannerInstruction.value}")
        if (dist <= ANNOUNCE_METERS && dist > FINAL_ANNOUNCE_METERS) speakOnce("In ${ANNOUNCE_METERS.toInt()} meters, ${_bannerInstruction.value}")
        if (dist <= FINAL_ANNOUNCE_METERS) speakOnce(_bannerInstruction.value)

        // Step completion
        if (dist <= COMPLETE_STEP_METERS && _currentStepIndex.value < _steps.value.size - 1) {
            _currentStepIndex.value += 1
        }

        // Off-route detection
        val closest = closestDist(pos, _routePoints.value)
        val now = System.currentTimeMillis()
        if (closest > OFF_ROUTE_THRESHOLD && now - rerouteCooldown > REROUTE_COOLDOWN_MS) {
            rerouteCooldown = now
            speak("Recalculating route.")
            fetchRoute()
        }
    }
    // endregion

    // region: Directions API
    private fun fetchRoute() {
        fetchRouteJob?.cancel()
        fetchRouteJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val origin = _currentLocation.value ?: return@launch
                val dest = _destination.value ?: return@launch
                val key = ctx.getString(com.my.tripsenz.R.string.maps_api_key)

                val url = buildUrl(origin, dest, key)
                val resp = client.newCall(Request.Builder().url(url).build()).execute()
                val json = JSONObject(resp.body?.string() ?: "{}")
                val routes = json.optJSONArray("routes") ?: return@launch
                if (routes.length() == 0) return@launch

                val best = routes.getJSONObject(0)
                val leg = best.getJSONArray("legs").getJSONObject(0)

                val overview = best.getJSONObject("overview_polyline").getString("points")
                val decoded = decode(overview)
                val stepsJson = leg.getJSONArray("steps")

                val tmp = mutableListOf<JSONObject>()
                for (i in 0 until stepsJson.length()) tmp.add(stepsJson.getJSONObject(i))

                val uiList = tmp.map {
                    StepPreview(
                        icon = detectIcon(it.getString("html_instructions")),
                        title = stripHtml(it.getString("html_instructions")),
                        distance = it.getJSONObject("distance").getString("text")
                    )
                }

                withContext(Dispatchers.Main) {
                    _routePoints.value = decoded
                    _steps.value = tmp
                    _stepsListUI.value = uiList
                    _currentStepIndex.value = 0
                    _goMode.value = true
                    _cameraFollow.value = true
                    speak("Route updated")
                }

            } catch (e: Exception) {
                Log.e("NavVM", "route error: $e")
            }
        }
    }
    // endregion

    // region: Helpers
    private fun buildUrl(o: LatLng, d: LatLng, key: String) =
        "https://maps.googleapis.com/maps/api/directions/json?" +
                "origin=${o.latitude},${o.longitude}&destination=${d.latitude},${d.longitude}" +
                "&mode=driving&alternatives=true&departure_time=now&key=${URLEncoder.encode(key,"utf-8")}"

    private fun speakOnce(txt: String) {
        if (lastVoice != txt) {
            speak(txt)
            lastVoice = txt
        }
    }

    private fun speak(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
    }

    private fun formatDist(m: Float) =
        if (m >= 1000f) String.format(Locale.getDefault(), "%.1f km", m / 1000f) else "${m.toInt()} m"

    private fun distance(a: LatLng, b: LatLng): Float {
        val arr = FloatArray(1)
        Location.distanceBetween(a.latitude, a.longitude, b.latitude, b.longitude, arr)
        return arr[0]
    }

    private fun closestDist(pt: LatLng, poly: List<LatLng>): Float {
        var min = Float.MAX_VALUE
        val tmp = FloatArray(1)
        for (p in poly) {
            Location.distanceBetween(pt.latitude, pt.longitude, p.latitude, p.longitude, tmp)
            if (tmp[0] < min) min = tmp[0]
        }
        return min
    }

    private fun stripHtml(html: String) = html.replace(Regex("<.*?>"), "")
    private fun extractRoad(html: String): String {
        val cleaned = stripHtml(html)
        return cleaned.substringAfter(" on ", cleaned).substringBefore(",").trim()
    }

    /** 🔥 icon detection logic */
    private fun detectIcon(html: String): String {
        val t = html.lowercase()
        return when {
            "left" in t -> "turn_left"
            "right" in t -> "turn_right"
            "roundabout" in t -> "roundabout"
            "u-turn" in t || "u turn" in t -> "u_turn"
            "merge" in t -> "merge"
            else -> "straight"
        }
    }

    /** Polyline decoder */
    fun decode(encoded: String): List<LatLng> {
        val poly = ArrayList<LatLng>()
        var index = 0
        var lat = 0
        var lng = 0
        while (index < encoded.length) {
            var b: Int
            var shift = 0
            var result = 0
            do {
                b = encoded[index++].code - 63
                result = result or (b and 0x1f shl shift)
                shift += 5
            } while (b >= 0x20)
            lat += if (result and 1 != 0) (result shr 1).inv() else (result shr 1)
            shift = 0
            result = 0
            do {
                b = encoded[index++].code - 63
                result = result or (b and 0x1f shl shift)
                shift += 5
            } while (b >= 0x20)
            lng += if (result and 1 != 0) (result shr 1).inv() else (result shr 1)
            poly.add(LatLng(lat / 1E5, lng / 1E5))
        }
        return poly
    }
    // endregion
}
