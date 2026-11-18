package com.google.notes.presentation.geo

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsNotFixed
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.notes.data.routing.OnlineRouter
import com.google.notes.domain.model.NoteNode
import com.google.notes.domain.repository.AttachmentStore
import com.google.notes.domain.repository.NodesRepository
import com.google.notes.presentation.picker.PhotoPickerScreen
import com.google.notes.presentation.viewer.rememberAttachmentThumbnail
import com.google.notes.utils.FileLogger
import com.google.notes.utils.OfflineMapManager
import com.google.notes.utils.OfflineRouter
import com.google.notes.utils.RegionsProvider
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeoPointScreen(
    nodeId: Long,
    nodes: NodesRepository,
    attachments: AttachmentStore,
    onBack: () -> Unit,
    onOpenOfflineMaps: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val snackbarHostState = remember { SnackbarHostState() }

    var node by remember { mutableStateOf<NoteNode?>(null) }
    var currentLocation by remember { mutableStateOf<Location?>(null) }

    var routePoints by remember { mutableStateOf<List<Pair<Double, Double>>>(emptyList()) }
    var connectionStartPoints by remember { mutableStateOf<List<Pair<Double, Double>>>(emptyList()) }
    var connectionEndPoints by remember { mutableStateOf<List<Pair<Double, Double>>>(emptyList()) }

    var routeDistance by remember { mutableStateOf<Double?>(null) }
    var routeDuration by remember { mutableStateOf<Double?>(null) }
    var routeMode by remember { mutableStateOf("") }

    var isLoadingRoute by remember { mutableStateOf(false) }
    var isOfflineRouting by remember { mutableStateOf(false) }
    var isOfflineMap by remember { mutableStateOf(false) }
    var currentRegionId by remember { mutableStateOf<String?>(null) }

    var hasCenteredOnUser by remember { mutableStateOf(false) }
    var hasFitRoute by remember { mutableStateOf(false) }
    var autoCenterEnabled by remember { mutableStateOf(false) }
    var transportMode by remember { mutableStateOf("foot") }

    var isPanelExpanded by remember { mutableStateOf(false) }
    var panelHeight by remember { mutableStateOf(0.dp) }
    var routeRegenCounter by remember { mutableIntStateOf(0) }
    var routeVersion by remember { mutableIntStateOf(0) }
    var deviceAzimuth by remember { mutableFloatStateOf(0f) }

    var scaleLabel by remember { mutableStateOf("100 м") }
    var scaleBarWidth by remember { mutableStateOf(100.dp) }

    var showPhotoPicker by remember { mutableStateOf(false) }

    val currentLocationRef = remember { AtomicReference<Location?>(null) }
    val routeStartRef = remember { AtomicReference<Pair<Double, Double>?>(null) }
    val executorRef = remember { AtomicReference(Executors.newSingleThreadExecutor()) }

    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var userLayerRef by remember { mutableStateOf<SymbolLayer?>(null) }
    var styleReady by remember { mutableStateOf(false) }

    val regions = remember { RegionsProvider.loadRegions(context) }

    val arrowPx = with(density) { 34.dp.roundToPx() }
    val pinPx = with(density) { 44.dp.roundToPx() }

    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { hasLocationPermission = it.values.any { granted -> granted } }

    val photoThumb = rememberAttachmentThumbnail(node?.attachmentId, attachments, 512)

    fun updateScaleBar(zoom: Double, latitude: Double) {
        val metersPerPixel = 156543.03 * cos(latitude * PI / 180) / 2.0.pow(zoom)
        val maxWidthPx = 120.0
        val candidates = listOf(
            1.0, 2.0, 5.0, 10.0, 20.0, 25.0, 50.0, 100.0, 200.0, 500.0,
            1000.0, 2000.0, 5000.0, 10000.0, 20000.0, 50000.0, 100000.0,
            200000.0, 500000.0, 1000000.0, 2000000.0, 5000000.0
        )
        val chosen = candidates.lastOrNull { it / metersPerPixel <= maxWidthPx } ?: candidates.first()
        val widthPx = (chosen / metersPerPixel).roundToInt().coerceIn(24, 120)
        scaleBarWidth = with(density) { widthPx.toDp() }
        scaleLabel = if (chosen >= 1000.0) "${(chosen / 1000).toInt()} км" else "${chosen.toInt()} м"
    }

    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).apply { onCreate(Bundle()) }
    }

    fun fitRoute(animated: Boolean = true) {
        val map = mapRef ?: return
        val t = node

        val pts = mutableListOf<Pair<Double, Double>>()
        pts.addAll(routePoints)
        currentLocationRef.get()?.let { pts.add(Pair(it.latitude, it.longitude)) }
        if (t?.latitude != null && t.longitude != null) pts.add(Pair(t.latitude, t.longitude))
        if (pts.isEmpty()) return

        val minLat = pts.minOf { it.first }
        val maxLat = pts.maxOf { it.first }
        val minLon = pts.minOf { it.second }
        val maxLon = pts.maxOf { it.second }

        val centerLat = (minLat + maxLat) / 2.0
        val centerLon = (minLon + maxLon) / 2.0

        val fallbackW = with(density) { 360.dp.roundToPx() }
        val fallbackH = with(density) { 640.dp.roundToPx() }
        val viewW = if (mapView.width > 0) mapView.width else fallbackW
        val viewH = if (mapView.height > 0) mapView.height else fallbackH

        val padPx = with(density) { 56.dp.roundToPx() }
        val panelPx = with(density) { panelHeight.toPx() } + with(density) { 28.dp.roundToPx() }

        val usableW = (viewW - padPx * 2).coerceAtLeast(80).toDouble()
        val usableH = (viewH - padPx - panelPx).coerceAtLeast(80f).toDouble()

        val latSpan = (maxLat - minLat).coerceAtLeast(1e-5)
        val lonSpan = (maxLon - minLon).coerceAtLeast(1e-5)
        val cosLat = cos(centerLat * PI / 180).coerceAtLeast(0.01)

        val zoomLon = log2(usableW * 360.0 / (256.0 * lonSpan))
        val zoomLat = log2(usableH * 360.0 * cosLat / (256.0 * latSpan))
        val zoom = min(zoomLon, zoomLat).coerceIn(9.0, 17.0)

        val metersPerPx = 156543.03 * cosLat / 2.0.pow(zoom)
        val shiftPx = ((panelPx - padPx) / 2.0).coerceAtLeast(0.0)
        val targetLat = centerLat - (shiftPx * metersPerPx / 111_320.0)

        val update = CameraUpdateFactory.newLatLngZoom(LatLng(targetLat, centerLon), zoom)

        runCatching {
            if (animated) map.animateCamera(update, 700) else map.moveCamera(update)
        }

        FileLogger.d(
            "GeoRoute",
            "fit: zoom=${"%.2f".format(zoom)}, pts=${pts.size}, span=${"%.5f".format(latSpan)}x${"%.5f".format(lonSpan)}"
        )
    }

    fun setupRouteLayers(style: Style) {
        runCatching {
            listOf(
                "route_casing", "route_layer", "connection_start_layer", "connection_end_layer",
                "user_layer", "target_layer"
            ).forEach { id -> runCatching { style.getLayer(id)?.let { style.removeLayer(it) } } }

            listOf(
                "route_source", "connection_start_source", "connection_end_source",
                "user_source", "target_source"
            ).forEach { id -> runCatching { style.getSource(id)?.let { style.removeSource(it) } } }

            runCatching {
                style.addImage("user_arrow", createUserArrowBitmap(android.graphics.Color.BLUE, arrowPx))
            }
            runCatching { style.addImage("target_pin", createTargetPinBitmap(pinPx)) }

            val topLayerId = style.layers.lastOrNull()?.id

            val endSource = GeoJsonSource("connection_end_source")
            style.addSource(endSource)
            val endLayer = LineLayer("connection_end_layer", "connection_end_source").withProperties(
                PropertyFactory.lineColor("#7E57C2"),
                PropertyFactory.lineWidth(6f),
                PropertyFactory.lineCap("round"),
                PropertyFactory.lineJoin("round"),
                PropertyFactory.lineOpacity(0.95f),
                PropertyFactory.lineDasharray(arrayOf(1.6f, 1.4f))
            )

            val startSource = GeoJsonSource("connection_start_source")
            style.addSource(startSource)
            val startLayer = LineLayer("connection_start_layer", "connection_start_source").withProperties(
                PropertyFactory.lineColor("#7E57C2"),
                PropertyFactory.lineWidth(6f),
                PropertyFactory.lineCap("round"),
                PropertyFactory.lineJoin("round"),
                PropertyFactory.lineOpacity(0.95f),
                PropertyFactory.lineDasharray(arrayOf(1.6f, 1.4f))
            )

            val routeSource = GeoJsonSource("route_source")
            style.addSource(routeSource)

            val casing = LineLayer("route_casing", "route_source").withProperties(
                PropertyFactory.lineColor("#FFFFFF"),
                PropertyFactory.lineWidth(14f),
                PropertyFactory.lineCap("round"),
                PropertyFactory.lineJoin("round"),
                PropertyFactory.lineOpacity(0.9f)
            )

            val routeLayer = LineLayer("route_layer", "route_source").withProperties(
                PropertyFactory.lineColor("#1565C0"),
                PropertyFactory.lineWidth(9f),
                PropertyFactory.lineCap("round"),
                PropertyFactory.lineJoin("round"),
                PropertyFactory.lineOpacity(1f)
            )

            if (topLayerId != null) {
                style.addLayerAbove(endLayer, topLayerId)
                style.addLayerAbove(startLayer, "connection_end_layer")
                style.addLayerAbove(casing, "connection_start_layer")
                style.addLayerAbove(routeLayer, "route_casing")
            } else {
                style.addLayer(endLayer)
                style.addLayer(startLayer)
                style.addLayer(casing)
                style.addLayer(routeLayer)
            }

            val userSource = GeoJsonSource("user_source")
            style.addSource(userSource)
            val userLayer = SymbolLayer("user_layer", "user_source").withProperties(
                PropertyFactory.iconImage("user_arrow"),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.iconSize(1f)
            )
            style.addLayer(userLayer)
            userLayerRef = userLayer

            val targetSource = GeoJsonSource("target_source")
            val t = node
            if (t?.latitude != null && t.longitude != null) {
                targetSource.setGeoJson(pointGeoJson(t.latitude, t.longitude))
            }
            style.addSource(targetSource)
            style.addLayer(
                SymbolLayer("target_layer", "target_source").withProperties(
                    PropertyFactory.iconImage("target_pin"),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                    PropertyFactory.iconSize(1f),
                    PropertyFactory.iconAnchor("bottom")
                )
            )

            if (routePoints.isNotEmpty()) {
                routeSource.setGeoJson(pointsToLineString(simplifyRoute(routePoints)))
            }
            if (connectionStartPoints.isNotEmpty()) startSource.setGeoJson(pointsToLineString(connectionStartPoints))
            if (connectionEndPoints.isNotEmpty()) endSource.setGeoJson(pointsToLineString(connectionEndPoints))

            currentLocation?.let { userSource.setGeoJson(pointGeoJson(it.latitude, it.longitude)) }

            FileLogger.i("GeoPoint", "✅ layers ready: ${style.layers.size}")
            FileLogger.i("GeoPoint", "layer ids: ${style.layers.map { it.id }}")
            FileLogger.i(
                "GeoPoint",
                "sources: route=${style.getSource("route_source") != null} " +
                        "start=${style.getSource("connection_start_source") != null} " +
                        "end=${style.getSource("connection_end_source") != null} " +
                        "user=${style.getSource("user_source") != null} " +
                        "target=${style.getSource("target_source") != null}"
            )
        }.onFailure { FileLogger.e("GeoPoint", "setupRouteLayers failed", it) }
    }

    LaunchedEffect(nodeId) {
        node = withContext(Dispatchers.IO) { nodes.getNode(nodeId) }
        if (!hasLocationPermission) {
            permissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
        }
    }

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
            currentRegionId?.let { OfflineMapManager.stopServer(it) }
            OfflineRouter.unloadGraph()
            executorRef.get().shutdownNow()
            FileLogger.i("GeoPoint", "released")
        }
    }

    LaunchedEffect(Unit) {
        mapView.getMapAsync { map ->
            mapRef = map
            map.uiSettings.isCompassEnabled = false
            map.uiSettings.isLogoEnabled = false
            map.uiSettings.isAttributionEnabled = false

            map.addOnCameraIdleListener {
                val pos = map.cameraPosition
                updateScaleBar(pos.zoom, pos.target?.latitude ?: 0.0)
            }
        }
    }

    LaunchedEffect(mapRef, node) {
        val map = mapRef ?: return@LaunchedEffect
        val t = node ?: return@LaunchedEffect
        if (styleReady) return@LaunchedEffect

        val lat = t.latitude
        val lon = t.longitude

        val geoStyle = resolveGeoStyle(context, regions, lat, lon)
        isOfflineMap = geoStyle.isOffline
        currentRegionId = geoStyle.regionId

        FileLogger.i("GeoPoint", "style offline=${geoStyle.isOffline} region=${geoStyle.regionId}")

        map.setStyle(geoStyle.builder) { style ->
            setupRouteLayers(style)

            if (lat != null && lon != null) {
                map.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(lat, lon))
                    .zoom(16.0)
                    .build()
                updateScaleBar(map.cameraPosition.zoom, lat)
            }

            styleReady = true
        }
    }

    LaunchedEffect(styleReady, node?.latitude, node?.longitude) {
        if (!styleReady) return@LaunchedEffect
        val t = node ?: return@LaunchedEffect
        val lat = t.latitude ?: return@LaunchedEffect
        val lon = t.longitude ?: return@LaunchedEffect

        runCatching {
            mapRef?.style?.getSourceAs<GeoJsonSource>("target_source")?.setGeoJson(pointGeoJson(lat, lon))
        }
    }

    LaunchedEffect(hasLocationPermission) {
        if (!hasLocationPermission) return@LaunchedEffect

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

        @Suppress("MissingPermission")
        val last = runCatching {
            listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            ).mapNotNull { provider ->
                runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
            }.maxByOrNull { it.time }
        }.getOrNull()

        if (last != null) {
            FileLogger.i("GeoPoint", "lastKnown: ${last.latitude}, ${last.longitude}")
            if (currentLocation == null) currentLocation = last
        }

        runCatching {
            val client = LocationServices.getFusedLocationProviderClient(context)
            val cancellation = CancellationTokenSource()

            @Suppress("MissingPermission")
            val fresh = client.getCurrentLocation(
                Priority.PRIORITY_HIGH_ACCURACY,
                cancellation.token
            ).await()

            if (fresh != null) {
                FileLogger.i("GeoPoint", "fused fix: ${fresh.latitude}, ${fresh.longitude}")
                currentLocation = fresh
            }
        }.onFailure {
            FileLogger.w("GeoPoint", "fused fix unavailable: ${it.message}")
        }
    }

    LaunchedEffect(node, transportMode, routeRegenCounter) {
        val t = node ?: return@LaunchedEffect
        val tLat = t.latitude ?: return@LaunchedEffect
        val tLon = t.longitude ?: return@LaunchedEffect

        hasFitRoute = false

        val region = RegionsProvider.findRegionForPoint(regions, tLat, tLon)
            ?: currentLocationRef.get()?.let {
                RegionsProvider.findRegionForPoint(regions, it.latitude, it.longitude)
            }

        FileLogger.i(
            "GeoRoute",
            "target=$tLat,$tLon transport=$transportMode regions=${regions.size} " +
                    "region=${region?.id} graph=${region?.let { OfflineRouter.isGraphDownloaded(context, it.id) }} " +
                    "gps=${currentLocationRef.get() != null}"
        )

        if (region == null) {
            regions.forEach {
                FileLogger.d(
                    "GeoRoute",
                    "region ${it.id}: lat ${it.latSouth}..${it.latNorth}, lon ${it.lonWest}..${it.lonEast}"
                )
            }
        }

        if (region != null && OfflineRouter.isGraphDownloaded(context, region.id)) {
            val error = withContext(Dispatchers.IO) { OfflineRouter.loadGraph(context, region.id) }
            isOfflineRouting = error == null
            if (error != null) FileLogger.e("GeoRoute", "graph: $error")
        } else {
            isOfflineRouting = false
            FileLogger.i("GeoRoute", "no graph for region → online")
        }

        while (true) {
            try {
                val cur = currentLocationRef.get()

                if (cur == null) {
                    FileLogger.d("GeoRoute", "waiting for GPS fix")
                } else {
                    isLoadingRoute = true

                    var points: List<Pair<Double, Double>>? = null
                    var distance: Double? = null
                    var duration: Double? = null
                    var mode = ""

                    if (isOfflineRouting && region != null) {
                        val vehicle = if (transportMode == "car") "car" else "foot"

                        val future = executorRef.get().submit<Pair<List<Pair<Double, Double>>?, Double?>?> {
                            val pts = OfflineRouter.getRoute(cur.latitude, cur.longitude, tLat, tLon, vehicle)
                            val dist = if (pts != null) {
                                OfflineRouter.getRouteDistance(cur.latitude, cur.longitude, tLat, tLon, vehicle)
                            } else null
                            Pair(pts, dist)
                        }

                        try {
                            val result = future.get(10, TimeUnit.SECONDS)
                            val pts = result?.first
                            val dist = result?.second

                            if (!pts.isNullOrEmpty()) {
                                points = pts
                                distance = dist
                                duration = dist?.let { d ->
                                    if (transportMode == "car") d / (50.0 / 3.6) else d / (5.0 / 3.6)
                                }
                                mode = "offline"
                            }
                        } catch (e: TimeoutException) {
                            future.cancel(true)
                            FileLogger.e("GeoRoute", "⏰ timeout, recreating executor")
                            val old = executorRef.getAndSet(Executors.newSingleThreadExecutor())
                            old.shutdownNow()
                        } catch (e: Exception) {
                            FileLogger.e("GeoRoute", "offline failed", e)
                        }
                    }

                    if (points == null) {
                        val online = OnlineRouter.route(
                            cur.latitude, cur.longitude, tLat, tLon,
                            if (transportMode == "car") "car" else "foot"
                        )

                        if (online != null) {
                            points = online.points
                            distance = online.distanceMeters
                            duration = online.durationSeconds
                            mode = "online"
                        }
                    }

                    if (!points.isNullOrEmpty()) {
                        routePoints = points

                        val first = points.first()
                        val last = points.last()

                        connectionStartPoints =
                            if (distanceBetween(cur.latitude, cur.longitude, first.first, first.second) > 1.0) {
                                listOf(Pair(cur.latitude, cur.longitude), first)
                            } else emptyList()

                        connectionEndPoints =
                            if (distanceBetween(last.first, last.second, tLat, tLon) > 1.0) {
                                listOf(last, Pair(tLat, tLon))
                            } else emptyList()

                        routeMode = mode
                        routeDistance = distance
                        routeDuration = duration
                    } else {
                        val directLine = listOf(Pair(cur.latitude, cur.longitude), Pair(tLat, tLon))
                        routePoints = directLine
                        connectionStartPoints = emptyList()
                        connectionEndPoints = emptyList()

                        val direct = distanceBetween(cur.latitude, cur.longitude, tLat, tLon)
                        routeMode = "direct"
                        routeDistance = direct
                        routeDuration = if (transportMode == "car") direct / (50.0 / 3.6) else direct / (5.0 / 3.6)

                        FileLogger.w(
                            "GeoRoute",
                            "fallback direct: ${direct.toInt()} m, offline=$isOfflineRouting region=${region?.id}"
                        )
                    }

                    isLoadingRoute = false
                    routeVersion++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                FileLogger.e("GeoRoute", "loop failed", e)
                isLoadingRoute = false
            }

            delay(5000)
        }
    }

    LaunchedEffect(routePoints, routeMode, transportMode, routeVersion, styleReady) {
        if (!styleReady) return@LaunchedEffect
        val map = mapRef ?: return@LaunchedEffect
        val style = map.style ?: return@LaunchedEffect

        val source = style.getSourceAs<GeoJsonSource>("route_source")
        val layer = style.getLayer("route_layer")

        if (source == null || layer == null) {
            FileLogger.e(
                "GeoRoute",
                "❌ source=${source != null} layer=${layer != null} — пересоздаю слои"
            )
            setupRouteLayers(style)
            return@LaunchedEffect
        }

        runCatching {
            val color = when {
                routeMode == "direct" -> "#7E57C2"
                transportMode == "car" -> "#E65100"
                else -> "#1565C0"
            }

            if (routePoints.isNotEmpty()) {
                val simplified = simplifyRoute(routePoints)
                source.setGeoJson(pointsToLineString(simplified))
                FileLogger.i(
                    "GeoRoute",
                    "✅ geometry set: ${routePoints.size} → ${simplified.size} pts, mode=$routeMode, color=$color"
                )
            } else {
                source.setGeoJson(emptyLineString())
                FileLogger.w("GeoRoute", "routePoints empty — линия очищена")
            }

            routeStartRef.set(routePoints.firstOrNull())

            (layer as? LineLayer)?.setProperties(PropertyFactory.lineColor(color))
            map.triggerRepaint()
        }.onFailure { FileLogger.e("GeoRoute", "draw failed", it) }
    }

    LaunchedEffect(routePoints, styleReady, routeRegenCounter, transportMode) {
        if (!styleReady || hasFitRoute) return@LaunchedEffect
        if (routePoints.isEmpty() && currentLocationRef.get() == null) return@LaunchedEffect

        hasFitRoute = true
        autoCenterEnabled = false
        fitRoute()
    }

    LaunchedEffect(connectionStartPoints, connectionEndPoints, styleReady) {
        if (!styleReady) return@LaunchedEffect
        val style = mapRef?.style ?: return@LaunchedEffect

        runCatching {
            style.getSourceAs<GeoJsonSource>("connection_start_source")
                ?.setGeoJson(
                    if (connectionStartPoints.isNotEmpty()) pointsToLineString(connectionStartPoints)
                    else emptyLineString()
                )

            style.getSourceAs<GeoJsonSource>("connection_end_source")
                ?.setGeoJson(
                    if (connectionEndPoints.isNotEmpty()) pointsToLineString(connectionEndPoints)
                    else emptyLineString()
                )

            mapRef?.triggerRepaint()
        }
    }

    LaunchedEffect(currentLocation, styleReady) {
        val loc = currentLocation ?: return@LaunchedEffect
        currentLocationRef.set(loc)
        if (!styleReady) return@LaunchedEffect

        val map = mapRef ?: return@LaunchedEffect

        runCatching {
            map.style?.getSourceAs<GeoJsonSource>("user_source")
                ?.setGeoJson(pointGeoJson(loc.latitude, loc.longitude))
        }

        if (!hasCenteredOnUser) {
            hasCenteredOnUser = true
            if (!hasFitRoute) {
                hasFitRoute = true
                fitRoute()
            }
        } else if (autoCenterEnabled) {
            val targetLatLng = LatLng(loc.latitude, loc.longitude)
            val cameraTarget = map.cameraPosition.target
            if (cameraTarget == null || cameraTarget.distanceTo(targetLatLng) > 50) {
                map.animateCamera(CameraUpdateFactory.newLatLng(targetLatLng), 1000)
            }
        }

        val routeStart = routeStartRef.get()
        if (routeStart != null) {
            connectionStartPoints =
                if (distanceBetween(loc.latitude, loc.longitude, routeStart.first, routeStart.second) > 1.0) {
                    listOf(Pair(loc.latitude, loc.longitude), routeStart)
                } else emptyList()
        }
    }

    DisposableEffect(Unit) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        var lastAzimuth = 0f

        val listener = object : SensorEventListener {
            val rotation = FloatArray(9)
            val orientation = FloatArray(3)

            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rotation, event.values)
                SensorManager.getOrientation(rotation, orientation)
                val azimuth = Math.toDegrees(orientation[0].toDouble()).toFloat()

                if (abs(azimuth - lastAzimuth) > 10f) {
                    lastAzimuth = azimuth
                    runCatching { userLayerRef?.setProperties(PropertyFactory.iconRotate(azimuth)) }
                }
                if (abs(azimuth - deviceAzimuth) > 3f) {
                    deviceAzimuth = azimuth
                }
            }

            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
        }

        if (sensor != null) {
            sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        }

        onDispose { sm.unregisterListener(listener) }
    }

    DisposableEffect(hasLocationPermission) {
        if (!hasLocationPermission) return@DisposableEffect onDispose { }

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                currentLocation = location
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }

        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).forEach { provider ->
            runCatching {
                if (lm.allProviders.contains(provider)) {
                    @Suppress("MissingPermission")
                    lm.requestLocationUpdates(provider, 2000L, 5f, listener)
                    FileLogger.i("GeoPoint", "tracking via $provider")
                }
            }.onFailure {
                FileLogger.w("GeoPoint", "provider $provider unavailable")
            }
        }

        onDispose { runCatching { lm.removeUpdates(listener) } }
    }

    val straightDistance = remember(currentLocation, node) {
        val cur = currentLocation
        val t = node
        if (cur != null && t?.latitude != null && t.longitude != null) {
            distanceBetween(cur.latitude, cur.longitude, t.latitude, t.longitude)
        } else null
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            contentWindowInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = { Text(node?.title ?: "Геоточка", maxLines = 1) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
                        }
                    },
                    actions = {
                        IconButton(onClick = onOpenOfflineMaps) {
                            Icon(Icons.Default.Map, contentDescription = "Офлайн-карты")
                        }
                        IconButton(
                            onClick = {
                                val t = node ?: return@IconButton
                                val lat = t.latitude ?: return@IconButton
                                val lon = t.longitude ?: return@IconButton
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(
                                    ClipData.newPlainText("Координаты", "%.6f, %.6f".format(lat, lon))
                                )
                                scope.launch { snackbarHostState.showSnackbar("Координаты скопированы") }
                            }
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Копировать координаты")
                        }
                    }
                )
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())

                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .navigationBarsPadding()
                        .padding(start = 16.dp, bottom = panelHeight + 16.dp)
                        .background(scheme.surface.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(Modifier.width(scaleBarWidth).height(2.dp).background(scheme.onSurface))
                    Text(scaleLabel, style = MaterialTheme.typography.labelSmall, color = scheme.onSurface)
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 16.dp, bottom = panelHeight + 12.dp)
                        .zIndex(100f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FloatingActionButton(
                        onClick = {
                            autoCenterEnabled = false
                            fitRoute()
                        },
                        shape = CircleShape,
                        containerColor = scheme.tertiaryContainer,
                        contentColor = scheme.onTertiaryContainer
                    ) {
                        Icon(Icons.Default.ZoomOutMap, contentDescription = "Показать маршрут целиком")
                    }

                    FloatingActionButton(
                        onClick = {
                            autoCenterEnabled = !autoCenterEnabled
                            if (autoCenterEnabled) {
                                currentLocationRef.get()?.let { loc ->
                                    mapRef?.animateCamera(
                                        CameraUpdateFactory.newLatLngZoom(LatLng(loc.latitude, loc.longitude), 16.0),
                                        600
                                    )
                                }
                                hasCenteredOnUser = true
                            }
                        },
                        shape = CircleShape,
                        containerColor = if (autoCenterEnabled) scheme.primary else scheme.primaryContainer,
                        contentColor = if (autoCenterEnabled) scheme.onPrimary else scheme.onPrimaryContainer
                    ) {
                        Icon(
                            if (autoCenterEnabled) Icons.Default.GpsFixed else Icons.Default.GpsNotFixed,
                            contentDescription = "Автоцентрирование"
                        )
                    }

                    FloatingActionButton(
                        onClick = {
                            val loc = currentLocationRef.get()
                            if (loc == null) {
                                scope.launch { snackbarHostState.showSnackbar("GPS ещё не определил позицию") }
                            } else {
                                mapRef?.animateCamera(
                                    CameraUpdateFactory.newLatLngZoom(LatLng(loc.latitude, loc.longitude), 16.0),
                                    600
                                )
                                hasCenteredOnUser = true
                            }
                        },
                        shape = CircleShape,
                        containerColor = scheme.primaryContainer,
                        contentColor = scheme.onPrimaryContainer
                    ) {
                        Icon(Icons.Default.MyLocation, contentDescription = "Моё местоположение")
                    }
                }

                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .fillMaxWidth()
                        .onGloballyPositioned { panelHeight = with(density) { it.size.height.toDp() } }
                        .zIndex(100f),
                    tonalElevation = 4.dp,
                    shape = RoundedCornerShape(18.dp),
                    color = scheme.surface.copy(alpha = 0.96f)
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(46.dp).background(scheme.primaryContainer, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "N",
                                    Modifier.align(Alignment.TopCenter).padding(top = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.error
                                )
                                Text(
                                    "S",
                                    Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onPrimaryContainer
                                )
                                Text(
                                    "E",
                                    Modifier.align(Alignment.CenterEnd).padding(end = 3.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onPrimaryContainer
                                )
                                Text(
                                    "W",
                                    Modifier.align(Alignment.CenterStart).padding(start = 3.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onPrimaryContainer
                                )
                                Icon(
                                    Icons.Default.Navigation,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp).rotate(deviceAzimuth),
                                    tint = scheme.onPrimaryContainer
                                )
                            }

                            Spacer(Modifier.width(10.dp))

                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = when {
                                        routeDistance != null -> formatRouteInfo(routeDistance, routeDuration, routeMode)
                                        isLoadingRoute -> "Строим маршрут..."
                                        straightDistance != null -> formatDistance(straightDistance.toFloat())
                                        else -> "Определение расстояния..."
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1
                                )
                                if (isPanelExpanded) {
                                    val t = node
                                    if (t?.latitude != null && t.longitude != null) {
                                        Text(
                                            "%.6f, %.6f".format(t.latitude, t.longitude),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = scheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        "линия: ${routePoints.size} точек · режим ${routeMode.ifEmpty { "—" }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = scheme.onSurfaceVariant
                                    )
                                }
                            }

                            IconButton(onClick = { routeRegenCounter++ }) {
                                Icon(Icons.Default.Refresh, contentDescription = "Перестроить", modifier = Modifier.size(20.dp))
                            }

                            IconButton(onClick = { isPanelExpanded = !isPanelExpanded }) {
                                Icon(
                                    if (isPanelExpanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                                    contentDescription = if (isPanelExpanded) "Свернуть" else "Развернуть",
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }

                        if (isPanelExpanded) {
                            HorizontalDivider(Modifier.padding(vertical = 6.dp))

                            Column(
                                Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "Транспорт:",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = scheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.width(8.dp))

                                    FilterChip(
                                        selected = transportMode == "foot",
                                        onClick = { transportMode = "foot" },
                                        label = { Text("Пешком", style = MaterialTheme.typography.bodySmall) },
                                        leadingIcon = { Icon(Icons.Default.DirectionsWalk, null, Modifier.size(16.dp)) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = scheme.primaryContainer,
                                            selectedLabelColor = scheme.onPrimaryContainer
                                        )
                                    )

                                    Spacer(Modifier.width(8.dp))

                                    FilterChip(
                                        selected = transportMode == "car",
                                        onClick = { transportMode = "car" },
                                        label = { Text("Машина", style = MaterialTheme.typography.bodySmall) },
                                        leadingIcon = { Icon(Icons.Default.DirectionsCar, null, Modifier.size(16.dp)) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = scheme.primaryContainer,
                                            selectedLabelColor = scheme.onPrimaryContainer
                                        )
                                    )
                                }

                                HorizontalDivider(Modifier.padding(vertical = 6.dp))

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        if (isOfflineMap) Icons.Default.CloudOff else Icons.Default.CloudDone,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = scheme.primary
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = when {
                                            isOfflineMap && isOfflineRouting -> "Оффлайн: карта + роутинг"
                                            isOfflineMap -> "Оффлайн: карта, онлайн-роутинг"
                                            isOfflineRouting -> "Онлайн-карта, оффлайн-роутинг"
                                            else -> "Онлайн-режим"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = onOpenOfflineMaps) {
                                        Icon(Icons.Default.Settings, contentDescription = "Карты", modifier = Modifier.size(18.dp))
                                    }
                                }

                                val current = node
                                if (current != null) {
                                    HorizontalDivider(Modifier.padding(vertical = 6.dp))

                                    if (current.attachmentId != null && photoThumb != null) {
                                        Image(
                                            bitmap = photoThumb.asImageBitmap(),
                                            contentDescription = "Фото геоточки",
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(max = 160.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(scheme.surfaceVariant),
                                            contentScale = ContentScale.Crop
                                        )
                                        Spacer(Modifier.height(8.dp))
                                    }

                                    PhotoSection(
                                        attachmentId = current.attachmentId,
                                        attachments = attachments,
                                        onAdd = { showPhotoPicker = true },
                                        onRemove = {
                                            scope.launch {
                                                withContext(Dispatchers.IO) {
                                                    nodes.setAttachment(current.id, null, null, 0L)
                                                }
                                                node = withContext(Dispatchers.IO) { nodes.getNode(current.id) }
                                            }
                                        }
                                    )

                                    if (current.content.isNotBlank()) {
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            current.content,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = scheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showPhotoPicker) {
            Surface(Modifier.fillMaxSize(), color = scheme.background) {
                PhotoPickerScreen(
                    nodes = nodes,
                    attachments = attachments,
                    onBack = { showPhotoPicker = false },
                    onPicked = { id ->
                        showPhotoPicker = false
                        scope.launch {
                            withContext(Dispatchers.IO) { nodes.setAttachment(nodeId, id, "image/jpeg", 0L) }
                            node = withContext(Dispatchers.IO) { nodes.getNode(nodeId) }
                        }
                    }
                )
            }
        }
    }
}