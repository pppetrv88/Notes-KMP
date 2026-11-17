package com.google.notes.presentation.geo

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.notes.utils.FileLogger
import com.google.notes.utils.MapStorage
import com.google.notes.utils.MapStyleUtils
import com.google.notes.utils.OfflineMapManager
import com.google.notes.utils.RegionsProvider
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

private const val MARKER_SOURCE = "geo-marker-source"
private const val MARKER_LAYER = "geo-marker-layer"
private const val ONLINE_STYLE = "https://tiles.openfreemap.org/styles/liberty"

@Composable
internal fun GeoMapView(
    latitude: Double?,
    longitude: Double?,
    cameraRequest: Int = 0,
    onClick: ((Double, Double) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val latestClick by rememberUpdatedState(onClick)
    val latestLat by rememberUpdatedState(latitude)
    val latestLon by rememberUpdatedState(longitude)

    val regions = remember { RegionsProvider.loadRegions(context) }

    val region = remember(latitude, longitude, regions) {
        if (latitude != null && longitude != null) {
            RegionsProvider.findRegionForPoint(regions, latitude, longitude)
        } else {
            regions.firstOrNull { MapStorage.hasMap(it.id) }
        }
    }

    val isOffline = region != null && MapStorage.hasMap(region.id)

    val styleJson = remember(isOffline, region?.id) {
        if (isOffline && region != null) {
            val url = OfflineMapManager.getTileSource(context, region.id)
            if (url.isBlank()) null
            else MapStyleUtils.buildOfflineStyle(url, OfflineMapManager.readMetadata(context, region.id))
        } else null
    }

    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).apply { onCreate(Bundle()) }
    }

    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReady by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        var destroyed = false

        val observer = LifecycleEventObserver { _, event ->
            if (destroyed) return@LifecycleEventObserver
            runCatching {
                when (event) {
                    Lifecycle.Event.ON_START -> mapView.onStart()
                    Lifecycle.Event.ON_RESUME -> mapView.onResume()
                    Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                    Lifecycle.Event.ON_STOP -> mapView.onStop()
                    else -> Unit
                }
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)
        mapView.onStart()
        mapView.onResume()

        onDispose {
            destroyed = true
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { mapView.onPause(); mapView.onStop(); mapView.onDestroy() }
            region?.let { OfflineMapManager.stopServer(it.id) }
        }
    }

    LaunchedEffect(Unit) {
        mapView.getMapAsync { readyMap ->
            map = readyMap

            readyMap.uiSettings.isCompassEnabled = true
            readyMap.uiSettings.isAttributionEnabled = false
            readyMap.uiSettings.isLogoEnabled = false

            readyMap.addOnMapClickListener { latLng ->
                latestClick?.invoke(latLng.latitude, latLng.longitude)
                true
            }

            val startLat = latestLat ?: region?.let { (it.latNorth + it.latSouth) / 2 } ?: 55.7558
            val startLon = latestLon ?: region?.let { (it.lonEast + it.lonWest) / 2 } ?: 37.6173
            val startZoom = if (latestLat == null) 10.0 else 14.0

            val builder = if (styleJson != null) {
                Style.Builder().fromJson(styleJson)
            } else {
                Style.Builder().fromUri(ONLINE_STYLE)
            }

            readyMap.setStyle(builder) { style ->
                runCatching {
                    style.addSource(GeoJsonSource(MARKER_SOURCE, FeatureCollection.fromFeatures(emptyList())))
                    style.addLayer(
                        CircleLayer(MARKER_LAYER, MARKER_SOURCE).withProperties(
                            PropertyFactory.circleRadius(9f),
                            PropertyFactory.circleColor("#E53935"),
                            PropertyFactory.circleStrokeWidth(3f),
                            PropertyFactory.circleStrokeColor("#FFFFFF")
                        )
                    )
                }.onFailure { FileLogger.e("GeoMapView", "marker setup failed", it) }

                readyMap.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(startLat, startLon))
                    .zoom(startZoom)
                    .build()

                styleReady = true
            }
        }
    }

    LaunchedEffect(styleReady, latitude, longitude) {
        if (!styleReady) return@LaunchedEffect
        val lat = latitude ?: return@LaunchedEffect
        val lon = longitude ?: return@LaunchedEffect
        val style = map?.style ?: return@LaunchedEffect

        runCatching {
            style.getSourceAs<GeoJsonSource>(MARKER_SOURCE)?.setGeoJson(Point.fromLngLat(lon, lat))
        }
    }

    LaunchedEffect(styleReady, cameraRequest) {
        if (!styleReady || cameraRequest == 0) return@LaunchedEffect
        val lat = latestLat ?: return@LaunchedEffect
        val lon = latestLon ?: return@LaunchedEffect
        map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), 15.0), 800)
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}