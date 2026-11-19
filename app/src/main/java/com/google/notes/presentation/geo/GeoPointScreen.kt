package com.google.notes.presentation.geo

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.RectF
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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LinearScale
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import com.google.notes.domain.model.GeoPhotos
import com.google.notes.domain.model.NoteNode
import com.google.notes.domain.repository.AttachmentStore
import com.google.notes.domain.repository.NodesRepository
import com.google.notes.presentation.picker.PhotoPickerScreen
import com.google.notes.presentation.viewer.PhotoViewerDialog
import com.google.notes.utils.FileLogger
import com.google.notes.utils.OfflineMapManager
import com.google.notes.utils.OfflineRouter
import com.google.notes.utils.RegionsProvider
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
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
import org.maplibre.android.geometry.LatLngBounds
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

    var target by remember { mutableStateOf<NoteNode?>(null) }
    var currentLocation by remember { mutableStateOf<Location?>(null) }

    var routePoints by remember { mutableStateOf<List<Pair<Double, Double>>>(emptyList()) }
    var connectionStartPoints by remember { mutableStateOf<List<Pair<Double, Double>>>(emptyList()) }
    var connectionEndPoints by remember { mutableStateOf<List<Pair<Double, Double>>>(emptyList()) }

    var routeDistance by remember { mutableStateOf<Double?>(null) }
    var routeDuration by remember { mutableStateOf<Double?>(null) }
    var routeMode by remember { mutableStateOf("") }
    var routeNote by remember { mutableStateOf<String?>(null) }
    var detourRatio by remember { mutableFloatStateOf(0f) }
    var alternativesUsed by remember { mutableIntStateOf(0) }

    var isLoadingRoute by remember { mutableStateOf(false) }
    var isOfflineRouting by remember { mutableStateOf(false) }
    var hasCenteredOnUser by remember { mutableStateOf(false) }
    var autoCenterEnabled by remember { mutableStateOf(false) }
    var forceDirect by remember { mutableStateOf(false) }
    var transportMode by remember { mutableStateOf("foot") }
    var isOfflineMode by remember { mutableStateOf(false) }
    var currentRegionId by remember { mutableStateOf<String?>(null) }

    var isPanelExpanded by remember { mutableStateOf(false) }
    var panelHeight by remember { mutableStateOf(0.dp) }
    var routeRegenCounter by remember { mutableIntStateOf(0) }
    var routeVersion by remember { mutableIntStateOf(0) }
    var deviceAzimuth by remember { mutableFloatStateOf(0f) }

    var scaleLabel by remember { mutableStateOf("100 м") }
    var scaleBarWidth by remember { mutableStateOf(100.dp) }

    var showPhotoPicker by remember { mutableStateOf(false) }
    var showPhotoViewer by remember { mutableStateOf(false) }
    var viewerIndex by remember { mutableIntStateOf(0) }
    var previewIndex by remember { mutableIntStateOf(0) }

    val currentLocationRef = remember { AtomicReference<Location?>(null) }
    val routeStartRef = remember { AtomicReference<Pair<Double, Double>?>(null) }
    val executorRef = remember { AtomicReference(Executors.newSingleThreadExecutor()) }

    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var userLayerRef by remember { mutableStateOf<SymbolLayer?>(null) }

    val regions = remember { RegionsProvider.loadRegions(context) }

    val arrowPx = with(density) { 40.dp.roundToPx() }
    val pinPx = with(density) { 52.dp.roundToPx() }

    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { hasLocationPermission = it.values.any { granted -> granted } }

    val photoIds = GeoPhotos.of(target)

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

    fun setupMapStyle(style: Style, logPrefix: String = "initial") {
        try {
            listOf(
                "route_layer", "connection_start_layer", "connection_end_layer",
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

            val connectionEndSource = GeoJsonSource("connection_end_source")
            style.addSource(connectionEndSource)
            val connectionEndLayer = LineLayer("connection_end_layer", "connection_end_source").withProperties(
                PropertyFactory.lineColor("#9E9E9E"),
                PropertyFactory.lineWidth(8f),
                PropertyFactory.lineCap("round"),
                PropertyFactory.lineJoin("round"),
                PropertyFactory.lineOpacity(0.9f)
            )

            val connectionStartSource = GeoJsonSource("connection_start_source")
            style.addSource(connectionStartSource)
            val connectionStartLayer = LineLayer("connection_start_layer", "connection_start_source").withProperties(
                PropertyFactory.lineColor("#9E9E9E"),
                PropertyFactory.lineWidth(8f),
                PropertyFactory.lineCap("round"),
                PropertyFactory.lineJoin("round"),
                PropertyFactory.lineOpacity(0.9f)
            )

            val routeSource = GeoJsonSource("route_source")
            style.addSource(routeSource)
            val routeLayer = LineLayer("route_layer", "route_source").withProperties(
                PropertyFactory.lineColor("#1565C0"),
                PropertyFactory.lineWidth(8f),
                PropertyFactory.lineCap("round"),
                PropertyFactory.lineJoin("round"),
                PropertyFactory.lineOpacity(1.0f)
            )

            if (topLayerId != null) {
                style.addLayerAbove(connectionEndLayer, topLayerId)
                style.addLayerAbove(connectionStartLayer, "connection_end_layer")
                style.addLayerAbove(routeLayer, "connection_start_layer")
            } else {
                style.addLayer(connectionEndLayer)
                style.addLayer(connectionStartLayer)
                style.addLayer(routeLayer)
            }

            val userSource = GeoJsonSource("user_source")
            style.addSource(userSource)
            val userLayer = SymbolLayer("user_layer", "user_source").withProperties(
                PropertyFactory.iconImage("user_arrow"),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true)
            )
            style.addLayer(userLayer)
            userLayerRef = userLayer

            val targetSource = GeoJsonSource("target_source")
            target?.let { t ->
                if (t.latitude != null && t.longitude != null) {
                    targetSource.setGeoJson(pointGeoJson(t.latitude, t.longitude))
                }
            }
            style.addSource(targetSource)
            style.addLayer(
                SymbolLayer("target_layer", "target_source").withProperties(
                    PropertyFactory.iconImage("target_pin"),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                    PropertyFactory.iconAnchor("bottom")
                )
            )

            if (routePoints.isNotEmpty()) routeSource.setGeoJson(pointsToLineString(simplifyRoute(routePoints)))
            if (connectionStartPoints.isNotEmpty()) connectionStartSource.setGeoJson(pointsToLineString(connectionStartPoints))
            if (connectionEndPoints.isNotEmpty()) connectionEndSource.setGeoJson(pointsToLineString(connectionEndPoints))

            currentLocation?.let { userSource.setGeoJson(pointGeoJson(it.latitude, it.longitude)) }

            FileLogger.i("Map", "[$logPrefix] layers=${style.layers.size}")
        } catch (e: Exception) {
            FileLogger.e("Map", "[$logPrefix] setup failed", e)
        }
    }

    LaunchedEffect(nodeId) {
        target = withContext(Dispatchers.IO) { nodes.getNode(nodeId) }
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

    LaunchedEffect(mapRef, target?.id) {
        val map = mapRef ?: return@LaunchedEffect
        val t = target ?: return@LaunchedEffect
        if (map.style != null) return@LaunchedEffect

        val geoStyle = resolveGeoStyle(context, regions, t.latitude, t.longitude)
        isOfflineMode = geoStyle.isOffline
        currentRegionId = geoStyle.regionId

        map.setStyle(geoStyle.builder) { style ->
            setupMapStyle(style, "initial")

            val lat = t.latitude
            val lon = t.longitude
            if (lat != null && lon != null) {
                map.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(lat, lon))
                    .zoom(if (isOfflineMode) 12.0 else 15.0)
                    .build()
            }
        }
    }

    LaunchedEffect(target?.id, mapRef) {
        val t = target ?: return@LaunchedEffect
        val style = mapRef?.style ?: return@LaunchedEffect
        val lat = t.latitude ?: return@LaunchedEffect
        val lon = t.longitude ?: return@LaunchedEffect

        runCatching {
            style.getSourceAs<GeoJsonSource>("target_source")?.setGeoJson(pointGeoJson(lat, lon))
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
            ).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
                .maxByOrNull { it.time }
        }.getOrNull()

        if (last != null && currentLocation == null) currentLocation = last

        runCatching {
            val client = LocationServices.getFusedLocationProviderClient(context)
            val cancellation = CancellationTokenSource()

            @Suppress("MissingPermission")
            val fresh = client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancellation.token).await()
            if (fresh != null) currentLocation = fresh
        }
    }

    LaunchedEffect(target?.id, transportMode, routeRegenCounter, forceDirect) {
        val t = target ?: return@LaunchedEffect
        val tLat = t.latitude ?: return@LaunchedEffect
        val tLon = t.longitude ?: return@LaunchedEffect

        val region = RegionsProvider.findRegionForPoint(regions, tLat, tLon)
            ?: currentLocationRef.get()?.let {
                RegionsProvider.findRegionForPoint(regions, it.latitude, it.longitude)
            }

        if (!forceDirect && region != null && OfflineRouter.isGraphDownloaded(context, region.id)) {
            val loadError = withContext(Dispatchers.IO) { OfflineRouter.loadGraph(context, region.id) }
            isOfflineRouting = loadError == null
            if (loadError != null) routeNote = loadError
        } else {
            isOfflineRouting = false
        }

        var graphLoadFailed = false

        while (true) {
            try {
                val cur = currentLocationRef.get()

                if (cur == null) {
                    routeNote = "Нет GPS-фикса"
                } else {
                    isLoadingRoute = true
                    routeNote = null
                    detourRatio = 0f
                    alternativesUsed = 0

                    val straight = distanceBetween(cur.latitude, cur.longitude, tLat, tLon)

                    var points: List<Pair<Double, Double>>? = null
                    var distance: Double? = null
                    var duration: Double? = null
                    var mode = ""

                    if (forceDirect) {
                        mode = "forced"
                    } else {
                        val useOffline = if (region != null && !graphLoadFailed) {
                            if (!isOfflineRouting && OfflineRouter.isGraphDownloaded(context, region.id)) {
                                val loadError = withContext(Dispatchers.IO) {
                                    OfflineRouter.loadGraph(context, region.id)
                                }
                                if (loadError != null) {
                                    graphLoadFailed = true
                                    routeNote = loadError
                                    false
                                } else {
                                    isOfflineRouting = true
                                    true
                                }
                            } else {
                                isOfflineRouting
                            }
                        } else false

                        if (useOffline) {
                            val vehicle = if (transportMode == "car") "car" else "foot"

                            val future = executorRef.get().submit<OfflineRouter.Outcome> {
                                OfflineRouter.route(cur.latitude, cur.longitude, tLat, tLon, vehicle)
                            }

                            try {
                                when (val outcome = future.get(12, TimeUnit.SECONDS)) {
                                    is OfflineRouter.Outcome.Ok -> {
                                        val route = outcome.route
                                        if (route.points.size >= 2) {
                                            points = route.points
                                            distance = route.distanceMeters
                                            duration = route.durationSeconds
                                            mode = "offline"
                                            alternativesUsed = route.alternatives

                                            if (straight in 30.0..800.0 && distance > straight * 2.4) {
                                                detourRatio = (distance / straight).toFloat()
                                            }
                                        }
                                    }

                                    is OfflineRouter.Outcome.Failed -> {
                                        routeNote = outcome.reason
                                    }
                                }
                            } catch (e: TimeoutException) {
                                future.cancel(true)
                                routeNote = "Таймаут построения маршрута"
                                val old = executorRef.getAndSet(Executors.newSingleThreadExecutor())
                                old.shutdownNow()
                            } catch (e: Exception) {
                                routeNote = e.message ?: "Ошибка построения"
                                FileLogger.e("Route", "offline attempt failed", e)
                            }
                        }

                        if (points == null) {
                            val online = OnlineRouter.route(cur.latitude, cur.longitude, tLat, tLon, transportMode)
                            if (online != null && online.points.size >= 2) {
                                points = online.points
                                distance = online.distanceMeters
                                duration = online.durationSeconds
                                mode = "online"
                                if (straight in 30.0..800.0 && distance > straight * 2.4) {
                                    detourRatio = (distance / straight).toFloat()
                                }
                            }
                        }
                    }

                    if (points != null && points.size >= 2) {
                        routePoints = points

                        val firstPoint = points.first()
                        val lastPoint = points.last()

                        connectionStartPoints =
                            if (distanceBetween(cur.latitude, cur.longitude, firstPoint.first, firstPoint.second) > 0) {
                                listOf(Pair(cur.latitude, cur.longitude), firstPoint)
                            } else emptyList()

                        connectionEndPoints =
                            if (distanceBetween(lastPoint.first, lastPoint.second, tLat, tLon) > 0) {
                                listOf(lastPoint, Pair(tLat, tLon))
                            } else emptyList()

                        routeMode = mode
                        routeDistance = distance
                        routeDuration = duration
                    } else {
                        routePoints = emptyList()
                        connectionStartPoints = emptyList()
                        connectionEndPoints = listOf(Pair(cur.latitude, cur.longitude), Pair(tLat, tLon))

                        routeMode = if (forceDirect) "forced" else "direct"
                        routeDistance = straight
                        routeDuration = straight / if (transportMode == "car") 13.9 else 1.39
                    }

                    isLoadingRoute = false
                    routeVersion++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                FileLogger.e("Route", "loop crashed", e)
                routeNote = e.message
                isLoadingRoute = false
            }

            delay(5000)
        }
    }

    LaunchedEffect(routePoints, routeMode, transportMode, routeVersion, routeRegenCounter) {
        try {
            val map = mapRef ?: return@LaunchedEffect
            val style = map.style ?: return@LaunchedEffect

            if (style.getSource("route_source") == null) {
                setupMapStyle(style, "recovery")
                return@LaunchedEffect
            }

            val routeColor = when {
                routeMode == "direct" || routeMode == "forced" -> "#7E57C2"
                transportMode == "car" -> "#E65100"
                else -> "#1565C0"
            }

            val routeSource = style.getSourceAs<GeoJsonSource>("route_source")
            if (routePoints.size >= 2) {
                routeSource?.setGeoJson(pointsToLineString(simplifyRoute(routePoints)))
            } else {
                routeSource?.setGeoJson(emptyLineString())
            }

            routeStartRef.set(routePoints.firstOrNull())

            (style.getLayer("route_layer") as? LineLayer)?.setProperties(PropertyFactory.lineColor(routeColor))
            (style.getLayer("connection_start_layer") as? LineLayer)?.setProperties(PropertyFactory.lineColor(routeColor))

            map.triggerRepaint()

            delay(700)
            runCatching {
                val box = RectF(0f, 0f, mapView.width.toFloat(), mapView.height.toFloat())
                FileLogger.i(
                    "RenderCheck",
                    "route=${map.queryRenderedFeatures(box, "route_layer").size} " +
                            "user=${map.queryRenderedFeatures(box, "user_layer").size} mode=$routeMode"
                )
            }
        } catch (e: Exception) {
            FileLogger.e("Route", "draw failed", e)
        }
    }

    LaunchedEffect(connectionStartPoints, connectionEndPoints) {
        try {
            val style = mapRef?.style ?: return@LaunchedEffect

            style.getSourceAs<GeoJsonSource>("connection_start_source")
                ?.setGeoJson(
                    if (connectionStartPoints.size >= 2) pointsToLineString(connectionStartPoints)
                    else emptyLineString()
                )

            style.getSourceAs<GeoJsonSource>("connection_end_source")
                ?.setGeoJson(
                    if (connectionEndPoints.size >= 2) pointsToLineString(connectionEndPoints)
                    else emptyLineString()
                )

            mapRef?.triggerRepaint()
        } catch (e: Exception) {
            FileLogger.e("Route", "connection draw failed", e)
        }
    }

    LaunchedEffect(currentLocation, routeRegenCounter) {
        currentLocation?.let { loc ->
            currentLocationRef.set(loc)

            mapRef?.style?.getSourceAs<GeoJsonSource>("user_source")
                ?.setGeoJson(pointGeoJson(loc.latitude, loc.longitude))

            mapRef?.let { map ->
                val targetLatLng = LatLng(loc.latitude, loc.longitude)
                if (!hasCenteredOnUser) {
                    map.animateCamera(CameraUpdateFactory.newLatLngZoom(targetLatLng, 15.0), 1000)
                    hasCenteredOnUser = true
                } else if (autoCenterEnabled) {
                    val currentTarget = map.cameraPosition.target
                    if (currentTarget == null || currentTarget.distanceTo(targetLatLng) > 50) {
                        map.animateCamera(CameraUpdateFactory.newLatLng(targetLatLng), 1000)
                    }
                }
            }

            val routeStart = routeStartRef.get()
            if (routeStart != null) {
                connectionStartPoints =
                    if (distanceBetween(loc.latitude, loc.longitude, routeStart.first, routeStart.second) > 0) {
                        listOf(Pair(loc.latitude, loc.longitude), routeStart)
                    } else emptyList()
            }
        }
    }

    DisposableEffect(Unit) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        var lastAzimuth = 0f

        val listener = object : SensorEventListener {
            val rm = FloatArray(9)
            val or = FloatArray(3)

            override fun onSensorChanged(e: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rm, e.values)
                SensorManager.getOrientation(rm, or)
                val azimuth = Math.toDegrees(or[0].toDouble()).toFloat()

                if (abs(azimuth - lastAzimuth) > 10f) {
                    lastAzimuth = azimuth
                    runCatching { userLayerRef?.setProperties(PropertyFactory.iconRotate(azimuth)) }
                }
                if (abs(azimuth - deviceAzimuth) > 3f) deviceAzimuth = azimuth
            }

            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
        }

        if (sensor != null) sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm.unregisterListener(listener) }
    }

    DisposableEffect(hasLocationPermission) {
        if (!hasLocationPermission) return@DisposableEffect onDispose { }

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

        val listener = object : LocationListener {
            override fun onLocationChanged(l: Location) { currentLocation = l }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(p: String?, s: Int, b: Bundle?) = Unit
            override fun onProviderEnabled(p: String) = Unit
            override fun onProviderDisabled(p: String) = Unit
        }

        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).forEach { provider ->
            runCatching {
                if (lm.allProviders.contains(provider)) {
                    @Suppress("MissingPermission")
                    lm.requestLocationUpdates(provider, 2000L, 5f, listener)
                }
            }
        }

        onDispose { runCatching { lm.removeUpdates(listener) } }
    }

    val straightDistance = remember(currentLocation, target) {
        val cur = currentLocation
        val t = target
        if (cur != null && t?.latitude != null && t.longitude != null) {
            distanceBetween(cur.latitude, cur.longitude, t.latitude, t.longitude)
        } else null
    }

    fun showWholeRoute() {
        val map = mapRef ?: return
        val t = target
        val builder = LatLngBounds.Builder()
        var count = 0

        routePoints.forEach { builder.include(LatLng(it.first, it.second)); count++ }
        connectionEndPoints.forEach { builder.include(LatLng(it.first, it.second)); count++ }
        currentLocationRef.get()?.let { builder.include(LatLng(it.latitude, it.longitude)); count++ }
        if (t?.latitude != null && t.longitude != null) { builder.include(LatLng(t.latitude, t.longitude)); count++ }

        if (count < 2) return

        runCatching {
            val padding = with(density) { 72.dp.roundToPx() }
            map.animateCamera(CameraUpdateFactory.newLatLngBounds(builder.build(), padding), 800)
        }
    }

    suspend fun persistPhotos(ids: List<String>) {
        val current = target ?: return
        withContext(Dispatchers.IO) {
            nodes.setAttachment(current.id, GeoPhotos.encode(ids), "image/jpeg", 0L)
        }
        target = withContext(Dispatchers.IO) { nodes.getNode(current.id) }
    }

    val diagnosticMessage = buildString {
        append("Режим: ")
        append(
            when (routeMode) {
                "offline" -> "оффлайн-роутинг"
                "online" -> "онлайн-роутинг"
                "forced" -> "по прямой (вручную)"
                "direct" -> "по прямой (маршрут не найден)"
                else -> "ожидание"
            }
        )
        if (alternativesUsed > 1) append("\nВыбран кратчайший из $alternativesUsed вариантов")
        if (detourRatio > 0f) {
            append("\nКрюк ×${"%.1f".format(Locale.US, detourRatio)} относительно прямой")
            append("\nТочка может быть за забором, водой или ж/д — включите режим «по прямой»")
        }
        routeNote?.let { append("\n$it") }
        straightDistance?.let { append("\nПо прямой: ${it.toInt()} м") }
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            contentWindowInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = { Text(target?.title ?: "Карта", maxLines = 1) },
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
                                val t = target ?: return@IconButton
                                val lat = t.latitude ?: return@IconButton
                                val lon = t.longitude ?: return@IconButton
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(
                                    ClipData.newPlainText("Координаты", "%.6f, %.6f".format(Locale.US, lat, lon))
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
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.width(scaleBarWidth).height(2.dp).background(scheme.onSurface))
                    Spacer(Modifier.width(8.dp))
                    Text(scaleLabel, style = MaterialTheme.typography.labelSmall, color = scheme.onSurface)
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 16.dp, bottom = panelHeight + 12.dp)
                        .zIndex(100f)
                ) {
                    FloatingActionButton(
                        onClick = { showWholeRoute() },
                        shape = CircleShape,
                        containerColor = scheme.tertiaryContainer,
                        contentColor = scheme.onTertiaryContainer
                    ) {
                        Icon(Icons.Default.ZoomOutMap, contentDescription = "Показать маршрут целиком")
                    }

                    Spacer(Modifier.height(12.dp))

                    FloatingActionButton(
                        onClick = {
                            autoCenterEnabled = !autoCenterEnabled
                            if (autoCenterEnabled) {
                                currentLocationRef.get()?.let { loc ->
                                    mapRef?.animateCamera(
                                        CameraUpdateFactory.newLatLngZoom(LatLng(loc.latitude, loc.longitude), 15.0),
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

                    Spacer(Modifier.height(12.dp))

                    FloatingActionButton(
                        onClick = {
                            currentLocationRef.get()?.let { loc ->
                                mapRef?.animateCamera(
                                    CameraUpdateFactory.newLatLngZoom(LatLng(loc.latitude, loc.longitude), 15.0),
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
                    tonalElevation = 6.dp,
                    shape = RoundedCornerShape(22.dp),
                    color = scheme.surface.copy(alpha = 0.97f)
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CompassRose(roseSize = 40.dp, azimuth = deviceAzimuth)

                            Spacer(Modifier.weight(1f))

                            StatusIcon(
                                icon = if (transportMode == "car") Icons.Default.DirectionsCar else Icons.Default.DirectionsWalk,
                                label = if (transportMode == "car") "На машине" else "Пешком",
                                container = scheme.primaryContainer,
                                content = scheme.onPrimaryContainer,
                                onClick = { transportMode = if (transportMode == "car") "foot" else "car" }
                            )

                            Spacer(Modifier.width(6.dp))

                            StatusIcon(
                                icon = Icons.Default.LinearScale,
                                label = if (forceDirect) "Вернуть построение по дорогам" else "Показать по прямой",
                                container = if (forceDirect) scheme.tertiaryContainer else scheme.surfaceVariant,
                                content = if (forceDirect) scheme.onTertiaryContainer else scheme.onSurfaceVariant,
                                onClick = { forceDirect = !forceDirect }
                            )

                            Spacer(Modifier.width(6.dp))

                            StatusIcon(
                                icon = if (isOfflineMode) Icons.Default.CloudOff else Icons.Default.CloudDone,
                                label = when {
                                    isOfflineMode && isOfflineRouting -> "Оффлайн: карта и роутинг"
                                    isOfflineMode -> "Оффлайн-карта"
                                    isOfflineRouting -> "Оффлайн-роутинг"
                                    else -> "Онлайн"
                                },
                                container = if (isOfflineMode) scheme.secondaryContainer else scheme.surfaceVariant,
                                content = if (isOfflineMode) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                                onClick = onOpenOfflineMaps
                            )

                            Spacer(Modifier.width(6.dp))

                            StatusIcon(
                                icon = Icons.Default.Refresh,
                                label = "Перестроить маршрут",
                                container = scheme.surfaceVariant,
                                content = scheme.onSurfaceVariant,
                                onClick = { routeRegenCounter++ }
                            )

                            Spacer(Modifier.width(6.dp))

                            StatusIcon(
                                icon = if (isPanelExpanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                                label = if (isPanelExpanded) "Свернуть" else "Развернуть",
                                container = Color.Transparent,
                                content = scheme.onSurfaceVariant,
                                onClick = { isPanelExpanded = !isPanelExpanded }
                            )
                        }

                        Spacer(Modifier.height(6.dp))

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = when {
                                    routeDistance != null -> formatDistanceTime(routeDistance, routeDuration)
                                    isLoadingRoute -> "Строим маршрут…"
                                    straightDistance != null -> formatDistance(straightDistance.toFloat())
                                    else -> "Определение расстояния…"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )

                            if (detourRatio > 0f || routeNote != null || alternativesUsed > 1) {
                                Spacer(Modifier.width(6.dp))
                                StatusIcon(
                                    icon = if (detourRatio > 0f || routeNote != null) {
                                        Icons.Default.ReportProblem
                                    } else {
                                        Icons.Default.Info
                                    },
                                    label = "Диагностика маршрута",
                                    container = if (detourRatio > 0f || routeNote != null) {
                                        scheme.errorContainer
                                    } else {
                                        scheme.surfaceVariant
                                    },
                                    content = if (detourRatio > 0f || routeNote != null) {
                                        scheme.onErrorContainer
                                    } else {
                                        scheme.onSurfaceVariant
                                    },
                                    onClick = {
                                        scope.launch { snackbarHostState.showSnackbar(diagnosticMessage) }
                                    }
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        if (isPanelExpanded) {
                            GeoPhotoPreview(
                                photoIds = photoIds,
                                attachments = attachments,
                                previewHeight = 168.dp,
                                onIndexChanged = { previewIndex = it },
                                onOpen = { index ->
                                    viewerIndex = index
                                    showPhotoViewer = true
                                },
                                onAdd = { showPhotoPicker = true },
                                modifier = Modifier.fillMaxWidth()
                            )

                            HorizontalDivider(Modifier.padding(vertical = 10.dp))

                            Column(
                                Modifier
                                    .heightIn(max = 150.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                val t = target
                                if (t?.latitude != null && t.longitude != null) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                clipboard.setPrimaryClip(
                                                    ClipData.newPlainText(
                                                        "Координаты",
                                                        "%.6f, %.6f".format(Locale.US, t.latitude, t.longitude)
                                                    )
                                                )
                                                scope.launch { snackbarHostState.showSnackbar("Координаты скопированы") }
                                            }
                                            .padding(horizontal = 6.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Default.ContentCopy,
                                            contentDescription = "Копировать координаты",
                                            modifier = Modifier.size(14.dp),
                                            tint = scheme.onSurfaceVariant
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            "%.6f, %.6f".format(Locale.US, t.latitude, t.longitude),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = scheme.onSurfaceVariant
                                        )
                                    }
                                }

                                if (t != null && t.content.isNotBlank()) {
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        t.content,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = scheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            GeoPhotoStrip(
                                photoIds = photoIds,
                                attachments = attachments,
                                tileSize = 46.dp,
                                onOpen = { index ->
                                    viewerIndex = index
                                    showPhotoViewer = true
                                },
                                onAdd = { showPhotoPicker = true },
                                modifier = Modifier.fillMaxWidth()
                            )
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
                    maxSelection = GeoPhotos.slotsLeft(photoIds),
                    excludeIds = photoIds,
                    onBack = { showPhotoPicker = false },
                    onPicked = { picked ->
                        showPhotoPicker = false
                        scope.launch {
                            persistPhotos((photoIds + picked).distinct().take(GeoPhotos.MAX))
                            snackbarHostState.showSnackbar("Добавлено фото: ${picked.size}")
                        }
                    }
                )
            }
        }

        if (showPhotoViewer && photoIds.isNotEmpty()) {
            PhotoViewerDialog(
                photoIds = photoIds,
                startIndex = viewerIndex,
                title = target?.title ?: "Фото геоточки",
                attachments = attachments,
                onDismiss = { showPhotoViewer = false },
                onRemove = { id ->
                    scope.launch {
                        val updated = photoIds - id
                        persistPhotos(updated)
                        if (updated.isEmpty()) showPhotoViewer = false
                    }
                },
                onAdd = {
                    showPhotoViewer = false
                    showPhotoPicker = true
                }
            )
        }
    }
}

private fun formatDistanceTime(distance: Double?, duration: Double?): String {
    val dist = distance ?: return "—"
    val total = Math.round(dist).toLong()
    val distStr = if (total < 1000) "$total м" else formatKmMeters(total)
    val minutes = duration?.let { (it / 60).toInt() }

    return when {
        minutes == null -> distStr
        minutes < 1 -> "$distStr • <1 мин"
        else -> "$distStr • $minutes мин"
    }
}

@Composable
private fun StatusIcon(
    icon: ImageVector,
    label: String,
    container: Color,
    content: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(container)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier.size(18.dp),
            tint = content
        )
    }
}

@Composable
private fun CompassRose(roseSize: Dp, azimuth: Float) {
    val scheme = MaterialTheme.colorScheme

    Box(
        Modifier.size(roseSize).background(scheme.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            "N",
            Modifier.align(Alignment.TopCenter).padding(top = 1.dp),
            style = MaterialTheme.typography.labelSmall,
            color = scheme.error
        )
        Text(
            "S",
            Modifier.align(Alignment.BottomCenter).padding(bottom = 1.dp),
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onPrimaryContainer
        )
        Text(
            "E",
            Modifier.align(Alignment.CenterEnd).padding(end = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onPrimaryContainer
        )
        Text(
            "W",
            Modifier.align(Alignment.CenterStart).padding(start = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onPrimaryContainer
        )
        Icon(
            Icons.Default.Navigation,
            contentDescription = null,
            modifier = Modifier.size(14.dp).rotate(azimuth),
            tint = scheme.onPrimaryContainer
        )
    }
}