package ro.fermapp.app.platform

import android.graphics.Point
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import com.google.maps.android.compose.CameraPositionState
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.graphics.Color
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polygon
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import ro.fermapp.domain.Position

private fun Position.latLng() = LatLng(lat, lng)

/** Between a tap (opens the parcel sheet) and a map pan. */
private const val LONG_PRESS_MS = 550L

/** Finger travel, in dp, allowed before the press counts as a pan instead. */
private const val LONG_PRESS_SLOP_DP = 12f

/**
 * Watches touches before the map sees them. A still press of [LONG_PRESS_MS] starts the handler;
 * from then on the gesture is consumed, so the map receives a cancel and neither pans nor taps.
 */
private suspend fun PointerInputScope.detectLongPress(density: Float, camera: CameraPositionState, handler: () -> MapPressHandler?) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (handler() == null) return@awaitEachGesture
        val slop = LONG_PRESS_SLOP_DP * density
        // Waits for the delay; a move beyond the slop, a second finger or a release means it was not a long press.
        val interrupted = withTimeoutOrNull(LONG_PRESS_MS) {
            var ended = false
            while (!ended) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id }
                ended = change == null || !change.pressed || event.changes.size > 1 || (change.position - down.position).getDistance() > slop
            }
            true
        }
        if (interrupted != null) return@awaitEachGesture
        val target = handler() ?: return@awaitEachGesture
        val latLng = camera.projection?.fromScreenLocation(Point(down.position.x.toInt(), down.position.y.toInt())) ?: return@awaitEachGesture
        target.onLongPress(Position(latLng.longitude, latLng.latitude), down.position.x / density, down.position.y / density)
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id }
            event.changes.forEach { it.consume() }
            if (change == null || !change.pressed) break
            target.onDrag(change.position.x / density, change.position.y / density)
        }
        target.onRelease()
    }
}

/** Hue (0-360) of an ARGB colour, for the default marker icon. */
private fun hueOf(argb: Long): Float {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    if (max == min) return 0f
    val h = when (max) {
        r -> (g - b) / (max - min)
        g -> 2f + (b - r) / (max - min)
        else -> 4f + (r - g) / (max - min)
    }
    return ((h * 60f) + 360f) % 360f
}

@Composable
actual fun FieldMap(
    modifier: Modifier,
    camera: MapCamera,
    polygons: List<MapPolygon>,
    markers: List<MapMarker>,
    lines: List<MapLine>,
    onTap: ((Position) -> Unit)?,
    onPolygonTap: ((String) -> Unit)?,
    fitTo: List<Position>?,
    pressHandler: MapPressHandler?,
    gesturesEnabled: Boolean,
) {
    val cameraState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(camera.center.latLng(), camera.zoom)
    }
    LaunchedEffect(fitTo) {
        val points = fitTo ?: return@LaunchedEffect
        if (points.isEmpty()) return@LaunchedEffect
        val bounds = LatLngBounds.builder().apply { points.forEach { include(it.latLng()) } }.build()
        runCatching { cameraState.animate(CameraUpdateFactory.newLatLngBounds(bounds, 120)) }
    }
    val properties = remember { MapProperties(mapType = MapType.HYBRID, isMyLocationEnabled = false) }
    val settings = remember(gesturesEnabled) {
        MapUiSettings(
            zoomControlsEnabled = false,
            mapToolbarEnabled = false,
            compassEnabled = true,
            scrollGesturesEnabled = gesturesEnabled,
            zoomGesturesEnabled = gesturesEnabled,
            rotationGesturesEnabled = gesturesEnabled,
            tiltGesturesEnabled = gesturesEnabled,
        )
    }
    val handler by rememberUpdatedState(pressHandler)
    val density = LocalDensity.current.density
    GoogleMap(
        modifier = modifier.pointerInput(Unit) { detectLongPress(density, cameraState) { handler } },
        cameraPositionState = cameraState,
        properties = properties,
        uiSettings = settings,
        onMapClick = { onTap?.invoke(Position(it.longitude, it.latitude)) },
    ) {
        polygons.forEach { polygon ->
            val outer = polygon.rings.firstOrNull() ?: return@forEach
            Polygon(
                points = outer.map { it.latLng() },
                holes = polygon.rings.drop(1).map { ring -> ring.map { it.latLng() } },
                fillColor = Color(polygon.fill.toInt()),
                strokeColor = Color(polygon.stroke.toInt()),
                strokeWidth = 4f,
                clickable = onPolygonTap != null,
                onClick = { onPolygonTap?.invoke(polygon.id) },
            )
        }
        lines.forEach { line ->
            Polyline(points = line.points.map { it.latLng() }, color = Color(line.color.toInt()), width = line.widthPx)
        }
        markers.forEach { marker ->
            Marker(
                state = MarkerState(marker.position.latLng()),
                title = marker.title,
                rotation = marker.rotationDeg,
                icon = BitmapDescriptorFactory.defaultMarker(hueOf(marker.color)),
            )
        }
    }
}
