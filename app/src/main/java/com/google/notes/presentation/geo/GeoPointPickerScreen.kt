package com.google.notes.presentation.geo

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.notes.utils.FileLogger
import com.google.notes.utils.MapStorage
import com.google.notes.utils.MapStyleUtils
import com.google.notes.utils.OfflineMapManager
import com.google.notes.utils.RegionsProvider
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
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

private enum class InputMode { MAP, MANUAL }

private const val PICKER_VERSION = "v3-offline"
private const val MARKER_SOURCE = "selected-point-source"
private const val MARKER_LAYER = "selected-point-layer"
private const val ONLINE_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"

private fun geoLog(context: Context, tag: String, message: String) {
    FileLogger.d(tag, message)
    runCatching {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val file = java.io.File(dir, "map_log.txt")
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", java.util.Locale.getDefault())
            .format(java.util.Date())
        file.appendText("[$stamp] [$tag] $message\n")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeoPointPickerScreen(
    onBack: () -> Unit,
    onOpenOfflineMaps: () -> Unit,
    onConfirm: (String, Double, Double, String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var inputMode by remember { mutableStateOf(InputMode.MAP) }
    var selectedLat by remember { mutableStateOf<Double?>(null) }
    var selectedLon by remember { mutableStateOf<Double?>(null) }
    var cameraRequest by remember { mutableIntStateOf(0) }
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var manualCoordsText by remember { mutableStateOf("") }
    var manualError by remember { mutableStateOf<String?>(null) }
    var isLocating by remember { mutableStateOf(false) }
    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        hasLocationPermission = result.values.any { it }
    }

    LaunchedEffect(Unit) {
        geoLog(context, "GeoPicker", "$PICKER_VERSION screen created")
        hasLocationPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    LaunchedEffect(inputMode, selectedLat, selectedLon) {
        if (inputMode == InputMode.MANUAL && selectedLat != null && selectedLon != null) {
            manualCoordsText = "%.6f, %.6f".format(selectedLat, selectedLon)
        }
    }

    fun select(lat: Double, lon: Double, moveCamera: Boolean) {
        selectedLat = lat; selectedLon = lon; manualError = null
        if (moveCamera) cameraRequest++
    }

    fun requestLocation() {
        if (!hasLocationPermission) {
            permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            return
        }
        isLocating = true
        val client = LocationServices.getFusedLocationProviderClient(context)
        val cancellation = CancellationTokenSource()
        scope.launch {
            try {
                @Suppress("MissingPermission")
                val location = client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancellation.token).await()
                if (location != null) {
                    geoLog(context, "Location", "fix ${location.latitude}, ${location.longitude}")
                    select(location.latitude, location.longitude, moveCamera = true)
                    snackbarHostState.showSnackbar("Местоположение определено")
                } else {
                    snackbarHostState.showSnackbar("Не удалось определить местоположение")
                }
            } catch (e: Exception) {
                geoLog(context, "Location", "error: ${e.message}")
                snackbarHostState.showSnackbar("Ошибка: ${e.message}")
            } finally {
                isLocating = false; cancellation.cancel()
            }
        }
    }

    fun pasteFromClipboard() {
        val parsed = CoordinateParser.parseFromClipboard(context)
        if (parsed == null) {
            scope.launch { snackbarHostState.showSnackbar("Не удалось распознать координаты") }
            return
        }
        select(parsed.latitude, parsed.longitude, moveCamera = true)
        manualCoordsText = "%.6f, %.6f".format(parsed.latitude, parsed.longitude)
        scope.launch { snackbarHostState.showSnackbar("Координаты вставлены") }
    }

    fun copyCoordinates() {
        val lat = selectedLat ?: return; val lon = selectedLon ?: return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Координаты", "%.6f, %.6f".format(lat, lon)))
        scope.launch { snackbarHostState.showSnackbar("Координаты скопированы") }
    }

    fun confirm() {
        val lat = selectedLat ?: return; val lon = selectedLon ?: return
        val name = title.trim().ifEmpty { "%.6f, %.6f".format(lat, lon) }
        onConfirm(name, lat, lon, description.trim())
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Добавить геоточку") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Назад") } },
                actions = {
                    IconButton(onClick = onOpenOfflineMaps) { Icon(Icons.Default.Map, "Офлайн-карты") }
                    IconButton(onClick = { copyCoordinates() }, enabled = selectedLat != null) { Icon(Icons.Default.ContentCopy, "Копировать") }
                    IconButton(onClick = { pasteFromClipboard() }) { Icon(Icons.Default.ContentPaste, "Вставить") }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = inputMode == InputMode.MAP, onClick = { inputMode = InputMode.MAP }, label = { Text("Карта") }, leadingIcon = { Icon(Icons.Default.Map, null, Modifier.size(18.dp)) })
                FilterChip(selected = inputMode == InputMode.MANUAL, onClick = { inputMode = InputMode.MANUAL }, label = { Text("Вручную") }, leadingIcon = { Icon(Icons.Default.Edit, null, Modifier.size(18.dp)) })
            }

            if (inputMode == InputMode.MAP) {
                Box(modifier = Modifier.weight(1f)) {
                    MapPane(
                        selectedLat = selectedLat, selectedLon = selectedLon, cameraRequest = cameraRequest,
                        onMapClick = { lat, lon -> select(lat, lon, moveCamera = false) },
                        modifier = Modifier.fillMaxSize()
                    )
                    FloatingActionButton(
                        onClick = { requestLocation() },
                        modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        if (isLocating) CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Default.MyLocation, "Моё местоположение")
                    }
                }
            } else {
                Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                    OutlinedTextField(
                        value = manualCoordsText, onValueChange = { manualCoordsText = it; manualError = null },
                        label = { Text("Координаты") }, placeholder = { Text("55.7558, 37.6173") },
                        supportingText = { Text("Форматы: 55.7558, 37.6173 · 55°45'21\"N 37°37'02\"E · ссылка") },
                        isError = manualError != null, modifier = Modifier.fillMaxWidth(), singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                    if (manualError != null) Text(manualError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(12.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { requestLocation() }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.MyLocation, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("GPS") }
                        Button(onClick = { pasteFromClipboard() }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.ContentPaste, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Вставить") }
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = {
                        val parsed = CoordinateParser.parse(manualCoordsText)
                        if (parsed == null) manualError = "Не удалось распознать координаты"
                        else { select(parsed.latitude, parsed.longitude, moveCamera = true); scope.launch { snackbarHostState.showSnackbar("Координаты применены") } }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Применить координаты") }
                }
            }

            Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 6.dp, shadowElevation = 6.dp) {
                Column(modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(16.dp)) {
                    Text(
                        text = selectedLat?.let { lat -> selectedLon?.let { lon -> "%.6f, %.6f".format(lat, lon) } } ?: "Точка не выбрана",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (selectedLat == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Название (необязательно)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Описание (необязательно)") }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
                    Spacer(Modifier.height(14.dp))
                    Button(onClick = { confirm() }, enabled = selectedLat != null && selectedLon != null, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                        Icon(Icons.Default.Check, null); Spacer(Modifier.width(8.dp)); Text("Сохранить точку")
                    }
                }
            }
        }
    }
}

@Composable
private fun MapPane(
    selectedLat: Double?,
    selectedLon: Double?,
    cameraRequest: Int,
    onMapClick: (Double, Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestClick by rememberUpdatedState(onMapClick)
    val latestLat by rememberUpdatedState(selectedLat)
    val latestLon by rememberUpdatedState(selectedLon)

    // Загружаем регионы один раз
    val regions = remember { RegionsProvider.loadRegions(context) }

    // Определяем текущий регион по координатам
    val currentRegion = remember(selectedLat, selectedLon, regions) {
        if (selectedLat != null && selectedLon != null) {
            RegionsProvider.findRegionForPoint(regions, selectedLat, selectedLon)
        } else {
            // Если точка не выбрана, берем первый загруженный регион для превью
            regions.firstOrNull { MapStorage.hasMap(it.id) }
        }
    }

    val isOffline = currentRegion != null && MapStorage.hasMap(currentRegion.id)

    // Формируем стиль: офлайн через локальный сервер, онлайн через URL
    val styleJson = remember(isOffline, currentRegion?.id) {
        if (isOffline && currentRegion != null) {
            val tileUrl = OfflineMapManager.getTileSource(context, currentRegion.id)

            if (tileUrl.isBlank()) {
                geoLog(context, "MapPane", "server failed, fallback to online")
                null
            } else {
                val meta = OfflineMapManager.readMetadata(context, currentRegion.id)
                geoLog(context, "MapPane", "OFFLINE $tileUrl layers=${meta?.vectorLayers?.size ?: 0}")
                MapStyleUtils.buildOfflineStyle(tileUrl, meta)
            }
        } else {
            geoLog(context, "MapPane", "Using ONLINE tiles")
            null
        }
    }

    val mapView = remember {
        MapLibre.getInstance(context)
        geoLog(context, "MapPane", "$PICKER_VERSION creating MapView")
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
        mapView.onStart(); mapView.onResume()

        onDispose {
            destroyed = true
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { mapView.onPause(); mapView.onStop(); mapView.onDestroy() }
            // Останавливаем сервер при выходе
            currentRegion?.let { OfflineMapManager.stopServer(it.id) }
            geoLog(context, "MapPane", "MapView destroyed")
        }
    }

    LaunchedEffect(Unit) {
        mapView.getMapAsync { readyMap ->
            geoLog(context, "MapPane", "map ready")
            map = readyMap
            readyMap.uiSettings.isCompassEnabled = true
            readyMap.uiSettings.isZoomGesturesEnabled = true
            readyMap.uiSettings.isScrollGesturesEnabled = true
            readyMap.uiSettings.isAttributionEnabled = false
            readyMap.uiSettings.isLogoEnabled = false

            readyMap.addOnMapClickListener { latLng ->
                latestClick(latLng.latitude, latLng.longitude)
                true
            }

            val initialLat = latestLat ?: currentRegion?.let { (it.latNorth + it.latSouth) / 2 } ?: 55.7558
            val initialLon = latestLon ?: currentRegion?.let { (it.lonEast + it.lonWest) / 2 } ?: 37.6173
            val initialZoom = if (latestLat == null) 10.0 else 14.0

            val styleBuilder = if (styleJson != null) {
                Style.Builder().fromJson(styleJson)
            } else {
                Style.Builder().fromUri(ONLINE_STYLE_URL)
            }

            readyMap.setStyle(styleBuilder) { style ->
                geoLog(context, "MapPane", "style loaded (offline=$isOffline)")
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
                }
                readyMap.cameraPosition = CameraPosition.Builder().target(LatLng(initialLat, initialLon)).zoom(initialZoom).build()
                styleReady = true
            }
        }
    }

    LaunchedEffect(styleReady, selectedLat, selectedLon) {
        if (!styleReady) return@LaunchedEffect
        val lat = selectedLat ?: return@LaunchedEffect
        val lon = selectedLon ?: return@LaunchedEffect
        val style = map?.style ?: return@LaunchedEffect
        runCatching { style.getSourceAs<GeoJsonSource>(MARKER_SOURCE)?.setGeoJson(Point.fromLngLat(lon, lat)) }
    }

    LaunchedEffect(styleReady, cameraRequest) {
        if (!styleReady || cameraRequest == 0) return@LaunchedEffect
        val lat = latestLat ?: return@LaunchedEffect
        val lon = latestLon ?: return@LaunchedEffect
        map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), 15.0), 800)
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}