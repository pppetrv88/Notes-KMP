package com.google.notes.presentation.geo

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.notes.domain.repository.AttachmentStore
import com.google.notes.domain.repository.NodesRepository
import com.google.notes.presentation.picker.PhotoPickerScreen
import com.google.notes.presentation.viewer.rememberAttachmentThumbnail
import com.google.notes.utils.CoordinateRecognizer
import com.google.notes.utils.FileLogger
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private enum class PickerInputMode { MAP, MANUAL }

private enum class CoordsStatus { IDLE, VALID, INVALID }

private const val COORDS_DEBOUNCE_MS = 420L
private const val MINI_MAP_HEIGHT_DP = 150

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeoPointPickerScreen(
    nodes: NodesRepository,
    attachments: AttachmentStore,
    onBack: () -> Unit,
    onOpenOfflineMaps: () -> Unit,
    onConfirm: (String, Double, Double, String, String?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val scheme = MaterialTheme.colorScheme

    var inputMode by remember { mutableStateOf(PickerInputMode.MAP) }
    var selectedLat by remember { mutableStateOf<Double?>(null) }
    var selectedLon by remember { mutableStateOf<Double?>(null) }
    var cameraRequest by remember { mutableIntStateOf(0) }
    var lastCameraTarget by remember { mutableStateOf<Pair<Double, Double>?>(null) }

    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }

    var manualCoordsText by remember { mutableStateOf("") }
    var coordsStatus by remember { mutableStateOf(CoordsStatus.IDLE) }

    var isLocating by remember { mutableStateOf(false) }
    var photoAttachmentId by remember { mutableStateOf<String?>(null) }
    var showPhotoPicker by remember { mutableStateOf(false) }
    var showPhotoPreview by remember { mutableStateOf(false) }

    var autoRecognize by remember { mutableStateOf(true) }
    var recognizing by remember { mutableStateOf(false) }
    var coordsSource by remember { mutableStateOf<String?>(null) }

    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result -> hasLocationPermission = result.values.any { it } }

    LaunchedEffect(inputMode, selectedLat, selectedLon) {
        if (inputMode != PickerInputMode.MANUAL) return@LaunchedEffect
        val lat = selectedLat ?: return@LaunchedEffect
        val lon = selectedLon ?: return@LaunchedEffect

        val already = CoordinateParser.parse(manualCoordsText)
        if (already != null &&
            abs(already.latitude - lat) < 1e-9 &&
            abs(already.longitude - lon) < 1e-9
        ) return@LaunchedEffect

        manualCoordsText = "%.6f, %.6f".format(Locale.US, lat, lon)
    }

    LaunchedEffect(manualCoordsText, inputMode) {
        if (inputMode != PickerInputMode.MANUAL) return@LaunchedEffect

        val raw = manualCoordsText.trim()

        if (raw.isEmpty()) {
            coordsStatus = CoordsStatus.IDLE
            selectedLat = null
            selectedLon = null
            lastCameraTarget = null
            return@LaunchedEffect
        }

        val parsed = CoordinateParser.parse(raw)
        val inRange = parsed != null &&
            parsed.latitude in -90.0..90.0 &&
            parsed.longitude in -180.0..180.0

        if (parsed != null && inRange) {
            coordsStatus = CoordsStatus.VALID
            if (selectedLat != parsed.latitude || selectedLon != parsed.longitude) {
                selectedLat = parsed.latitude
                selectedLon = parsed.longitude
            }
        } else {
            delay(COORDS_DEBOUNCE_MS)
            coordsStatus = CoordsStatus.INVALID
        }
    }

    LaunchedEffect(selectedLat, selectedLon, inputMode) {
        if (inputMode != PickerInputMode.MANUAL) return@LaunchedEffect
        val lat = selectedLat ?: return@LaunchedEffect
        val lon = selectedLon ?: return@LaunchedEffect

        val target = lat to lon
        if (lastCameraTarget == target) return@LaunchedEffect

        delay(COORDS_DEBOUNCE_MS)
        lastCameraTarget = target
        cameraRequest++
    }

    fun select(lat: Double, lon: Double, moveCamera: Boolean) {
        selectedLat = lat
        selectedLon = lon
        if (moveCamera) {
            lastCameraTarget = lat to lon
            cameraRequest++
        }
    }

    fun recognizeFromPhoto(attachmentId: String) {
        if (recognizing) return
        recognizing = true
        coordsSource = null

        scope.launch {
            val found = runCatching {
                val bytes = withContext(Dispatchers.IO) {
                    attachments.open(attachmentId).use { it.readBytes() }
                }
                CoordinateRecognizer.recognizeBytes(bytes)
            }.onFailure {
                FileLogger.e("GeoPicker", "Распознавание не удалось", it)
            }.getOrNull()

            recognizing = false

            if (found != null) {
                coordsSource = found.source
                if (inputMode == PickerInputMode.MANUAL) {
                    manualCoordsText = "%.6f, %.6f".format(Locale.US, found.latitude, found.longitude)
                }
                select(found.latitude, found.longitude, moveCamera = true)

                val label = if (found.source == "EXIF") "из EXIF фото" else "распознаны с фото"
                snackbarHostState.showSnackbar("Координаты $label")
            } else {
                snackbarHostState.showSnackbar("Координаты на фото не найдены")
            }
        }
    }

    fun requestLocation() {
        if (!hasLocationPermission) {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
            return
        }

        isLocating = true
        val client = LocationServices.getFusedLocationProviderClient(context)
        val cancellation = CancellationTokenSource()

        scope.launch {
            try {
                @Suppress("MissingPermission")
                val location = client.getCurrentLocation(
                    Priority.PRIORITY_HIGH_ACCURACY,
                    cancellation.token
                ).await()

                if (location != null) {
                    select(location.latitude, location.longitude, moveCamera = true)
                    snackbarHostState.showSnackbar("Местоположение определено")
                } else {
                    snackbarHostState.showSnackbar("Не удалось определить местоположение")
                }
            } catch (e: Exception) {
                snackbarHostState.showSnackbar("Ошибка: ${e.message}")
            } finally {
                isLocating = false
                cancellation.cancel()
            }
        }
    }

    fun pasteFromClipboard() {
        val parsed = CoordinateParser.parseFromClipboard(context)

        if (parsed == null) {
            scope.launch { snackbarHostState.showSnackbar("Не удалось распознать координаты") }
            return
        }

        if (inputMode == PickerInputMode.MANUAL) {
            manualCoordsText = "%.6f, %.6f".format(Locale.US, parsed.latitude, parsed.longitude)
        }
        select(parsed.latitude, parsed.longitude, moveCamera = true)
        scope.launch { snackbarHostState.showSnackbar("Координаты вставлены") }
    }

    fun copyCoordinates() {
        val lat = selectedLat ?: return
        val lon = selectedLon ?: return

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(
            ClipData.newPlainText("Координаты", "%.6f, %.6f".format(Locale.US, lat, lon))
        )
        scope.launch { snackbarHostState.showSnackbar("Координаты скопированы") }
    }

    val coordsReady = selectedLat != null && selectedLon != null &&
        (inputMode != PickerInputMode.MANUAL || coordsStatus == CoordsStatus.VALID)

    val coordsLabel = selectedLat?.let { lat ->
        selectedLon?.let { lon -> "%.6f, %.6f".format(Locale.US, lat, lon) }
    } ?: "Точка не выбрана"

    fun confirm() {
        if (!coordsReady) return
        val lat = selectedLat ?: return
        val lon = selectedLon ?: return
        val baseName = title.trim().ifEmpty { "%.6f, %.6f".format(Locale.US, lat, lon) }
        onConfirm(baseName, lat, lon, description.trim(), photoAttachmentId)
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = { Text("Добавить геоточку") },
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
                            onClick = { copyCoordinates() },
                            enabled = selectedLat != null
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Копировать координаты")
                        }
                        IconButton(onClick = { pasteFromClipboard() }) {
                            Icon(Icons.Default.ContentPaste, contentDescription = "Вставить координаты")
                        }
                    }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = inputMode == PickerInputMode.MAP,
                        onClick = { inputMode = PickerInputMode.MAP },
                        label = { Text("Карта") },
                        leadingIcon = {
                            Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    )

                    FilterChip(
                        selected = inputMode == PickerInputMode.MANUAL,
                        onClick = { inputMode = PickerInputMode.MANUAL },
                        label = { Text("Вручную") },
                        leadingIcon = {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    )
                }

                if (inputMode == PickerInputMode.MAP) {
                    Box(modifier = Modifier.weight(1f)) {
                        GeoMapView(
                            latitude = selectedLat,
                            longitude = selectedLon,
                            cameraRequest = cameraRequest,
                            onClick = { lat, lon -> select(lat, lon, moveCamera = false) },
                            modifier = Modifier.fillMaxSize()
                        )

                        FloatingActionButton(
                            onClick = { requestLocation() },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(16.dp),
                            containerColor = scheme.primaryContainer
                        ) {
                            if (isLocating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.Default.MyLocation, contentDescription = "Моё местоположение")
                            }
                        }
                    }

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                        color = scheme.surface,
                        tonalElevation = 6.dp,
                        shadowElevation = 6.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .heightIn(max = 400.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp)
                        ) {
                            Text(
                                text = coordsLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (coordsReady) scheme.primary else scheme.onSurfaceVariant
                            )

                            Spacer(Modifier.height(12.dp))

                            PhotoAttachRow(
                                attachmentId = photoAttachmentId,
                                attachments = attachments,
                                onAdd = { showPhotoPicker = true },
                                onOpen = { showPhotoPreview = true },
                                onRemove = {
                                    photoAttachmentId = null
                                    coordsSource = null
                                }
                            )

                            Spacer(Modifier.height(10.dp))

                            RecognizeCard(
                                photoAttached = photoAttachmentId != null,
                                autoRecognize = autoRecognize,
                                onToggle = { autoRecognize = it },
                                recognizing = recognizing,
                                source = coordsSource,
                                onRun = {
                                    photoAttachmentId?.let { recognizeFromPhoto(it) }
                                }
                            )

                            Spacer(Modifier.height(12.dp))

                            PointTextFields(
                                title = title,
                                onTitleChange = { title = it },
                                description = description,
                                onDescriptionChange = { description = it }
                            )

                            Spacer(Modifier.height(14.dp))

                            Button(
                                onClick = { confirm() },
                                enabled = coordsReady,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Сохранить точку")
                            }

                            AnimatedVisibility(
                                visible = !coordsReady,
                                enter = fadeIn(),
                                exit = fadeOut()
                            ) {
                                Text(
                                    text = "Выберите точку на карте или добавьте фото с координатами",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                        }
                    }
                } else {
                    Column(modifier = Modifier.weight(1f)) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp)
                        ) {
                            OutlinedTextField(
                                value = manualCoordsText,
                                onValueChange = { manualCoordsText = it },
                                label = { Text("Координаты") },
                                placeholder = { Text("55.7558, 37.6173") },
                                isError = coordsStatus == CoordsStatus.INVALID,
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                trailingIcon = {
                                    if (manualCoordsText.isNotEmpty()) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (coordsStatus == CoordsStatus.VALID) {
                                                Icon(
                                                    Icons.Default.CheckCircle,
                                                    contentDescription = "Координаты распознаны",
                                                    tint = scheme.tertiary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                            IconButton(onClick = { manualCoordsText = "" }) {
                                                Icon(
                                                    Icons.Default.Close,
                                                    contentDescription = "Очистить",
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            )

                            Spacer(Modifier.height(10.dp))

                            CoordsStatusCard(
                                status = coordsStatus,
                                latitude = selectedLat,
                                longitude = selectedLon
                            )

                            Spacer(Modifier.height(12.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { requestLocation() },
                                    modifier = Modifier.weight(1f),
                                    enabled = !isLocating
                                ) {
                                    if (isLocating) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = scheme.onPrimary
                                        )
                                    } else {
                                        Icon(Icons.Default.MyLocation, null, Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text("GPS")
                                }

                                Button(
                                    onClick = { pasteFromClipboard() },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.ContentPaste, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Вставить")
                                }
                            }

                            Spacer(Modifier.height(16.dp))

                            PhotoAttachRow(
                                attachmentId = photoAttachmentId,
                                attachments = attachments,
                                onAdd = { showPhotoPicker = true },
                                onOpen = { showPhotoPreview = true },
                                onRemove = {
                                    photoAttachmentId = null
                                    coordsSource = null
                                }
                            )

                            Spacer(Modifier.height(10.dp))

                            RecognizeCard(
                                photoAttached = photoAttachmentId != null,
                                autoRecognize = autoRecognize,
                                onToggle = { autoRecognize = it },
                                recognizing = recognizing,
                                source = coordsSource,
                                onRun = {
                                    photoAttachmentId?.let { recognizeFromPhoto(it) }
                                }
                            )

                            Spacer(Modifier.height(12.dp))

                            PointTextFields(
                                title = title,
                                onTitleChange = { title = it },
                                description = description,
                                onDescriptionChange = { description = it }
                            )

                            Spacer(Modifier.height(16.dp))
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .height(MINI_MAP_HEIGHT_DP.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .border(1.dp, scheme.outlineVariant, RoundedCornerShape(18.dp))
                        ) {
                            GeoMapView(
                                latitude = selectedLat,
                                longitude = selectedLon,
                                cameraRequest = cameraRequest,
                                onClick = null,
                                modifier = Modifier.fillMaxSize()
                            )

                            Surface(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(8.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = scheme.surface.copy(alpha = 0.92f)
                            ) {
                                Text(
                                    text = when {
                                        recognizing -> "Ищем координаты на фото…"
                                        coordsStatus == CoordsStatus.VALID -> "Карта синхронизирована"
                                        else -> "Карта следует за вводом"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                    }

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = scheme.surface,
                        tonalElevation = 6.dp,
                        shadowElevation = 6.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = coordsLabel,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (coordsReady) scheme.primary else scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!coordsReady) {
                                    Text(
                                        text = "Введите координаты или добавьте фото",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = scheme.onSurfaceVariant
                                    )
                                }
                            }

                            Spacer(Modifier.width(12.dp))

                            Button(
                                onClick = { confirm() },
                                enabled = coordsReady,
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Сохранить")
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
                    onPicked = { pickedIds ->
                        val first = pickedIds.firstOrNull()
                        photoAttachmentId = first
                        showPhotoPicker = false
                        if (first != null && autoRecognize) {
                            recognizeFromPhoto(first)
                        }
                    }
                )
            }
        }

        val previewId = photoAttachmentId
        if (showPhotoPreview && previewId != null) {
            GeoPhotoPreview(
                attachmentId = previewId,
                title = title.ifBlank { "Фото геоточки" },
                attachments = attachments,
                onDismiss = { showPhotoPreview = false },
                onAdd = {
                    showPhotoPreview = false
                    showPhotoPicker = true
                },
                onRemove = {
                    photoAttachmentId = null
                    coordsSource = null
                    showPhotoPreview = false
                }
            )
        }
    }
}

@Composable
private fun RecognizeCard(
    photoAttached: Boolean,
    autoRecognize: Boolean,
    onToggle: (Boolean) -> Unit,
    recognizing: Boolean,
    source: String?,
    onRun: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = if (source != null) scheme.tertiaryContainer else scheme.surfaceVariant
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.PhotoCamera,
                    contentDescription = null,
                    tint = if (source != null) scheme.onTertiaryContainer else scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )

                Spacer(Modifier.width(10.dp))

                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Координаты с фото",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (source != null) scheme.onTertiaryContainer else scheme.onSurface
                    )
                    Text(
                        text = when {
                            recognizing -> "Читаем EXIF и текст на снимке…"
                            source == "EXIF" -> "Найдено в EXIF снимка"
                            source == "OCR" -> "Распознано с текста на фото"
                            photoAttached -> "Можно распознать повторно"
                            else -> "Искать автоматически при добавлении фото"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (source != null) {
                            scheme.onTertiaryContainer.copy(alpha = 0.85f)
                        } else {
                            scheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.width(8.dp))

                Switch(
                    checked = autoRecognize,
                    onCheckedChange = onToggle,
                    enabled = !recognizing
                )
            }

            if (recognizing) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (photoAttached && !recognizing) {
                TextButton(onClick = onRun) {
                    Text(if (source == null) "Распознать сейчас" else "Распознать повторно")
                }
            }
        }
    }
}

@Composable
private fun PointTextFields(
    title: String,
    onTitleChange: (String) -> Unit,
    description: String,
    onDescriptionChange: (String) -> Unit
) {
    Column {
        OutlinedTextField(
            value = title,
            onValueChange = onTitleChange,
            label = { Text("Название (необязательно)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = description,
            onValueChange = onDescriptionChange,
            label = { Text("Описание (необязательно)") },
            modifier = Modifier.fillMaxWidth(),
            maxLines = 3
        )
    }
}

@Composable
private fun PhotoAttachRow(
    attachmentId: String?,
    attachments: AttachmentStore,
    onAdd: () -> Unit,
    onOpen: () -> Unit,
    onRemove: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme

    Row(verticalAlignment = Alignment.CenterVertically) {
        PickerPhotoTile(
            attachmentId = attachmentId,
            attachments = attachments,
            onOpen = onOpen,
            onAdd = onAdd
        )

        Spacer(Modifier.width(12.dp))

        Column(Modifier.weight(1f)) {
            Text(
                text = if (attachmentId == null) "Фото не выбрано" else "Фото прикреплено",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            if (attachmentId != null) {
                TextButton(onClick = onRemove) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = scheme.error
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Убрать", color = scheme.error)
                }
            } else {
                TextButton(onClick = onAdd) {
                    Text("Выбрать фото")
                }
            }
        }
    }
}

@Composable
private fun CoordsStatusCard(
    status: CoordsStatus,
    latitude: Double?,
    longitude: Double?
) {
    val scheme = MaterialTheme.colorScheme

    val container = when (status) {
        CoordsStatus.VALID -> scheme.tertiaryContainer
        CoordsStatus.INVALID -> scheme.errorContainer
        CoordsStatus.IDLE -> scheme.surfaceVariant
    }
    val content = when (status) {
        CoordsStatus.VALID -> scheme.onTertiaryContainer
        CoordsStatus.INVALID -> scheme.onErrorContainer
        CoordsStatus.IDLE -> scheme.onSurfaceVariant
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = container
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = when (status) {
                    CoordsStatus.VALID -> Icons.Default.CheckCircle
                    CoordsStatus.INVALID -> Icons.Default.ErrorOutline
                    CoordsStatus.IDLE -> Icons.Default.Edit
                },
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(18.dp)
            )

            Spacer(Modifier.width(10.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    text = when (status) {
                        CoordsStatus.VALID -> "Координаты распознаны"
                        CoordsStatus.INVALID -> "Не удалось распознать"
                        CoordsStatus.IDLE -> "Введите координаты в любом формате"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = content
                )

                Text(
                    text = when (status) {
                        CoordsStatus.VALID -> {
                            if (latitude != null && longitude != null) {
                                "%.6f, %.6f".format(Locale.US, latitude, longitude)
                            } else ""
                        }
                        CoordsStatus.INVALID -> "Проверьте широту и долготу: 55.7558, 37.6173"
                        CoordsStatus.IDLE -> "Десятичные, с запятой, DMS или ссылка на карту"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = content.copy(alpha = 0.85f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PickerPhotoTile(
    attachmentId: String?,
    attachments: AttachmentStore,
    onOpen: () -> Unit,
    onAdd: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val thumb = rememberAttachmentThumbnail(attachmentId, attachments, 160)

    if (attachmentId == null) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(scheme.surfaceVariant.copy(alpha = 0.5f))
                .border(1.dp, scheme.outlineVariant, RoundedCornerShape(16.dp))
                .clickable(onClick = onAdd),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.AddPhotoAlternate,
                contentDescription = "Добавить фото",
                modifier = Modifier.size(24.dp),
                tint = scheme.onSurfaceVariant
            )
        }
        return
    }

    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceVariant)
            .border(1.dp, scheme.outlineVariant, RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen),
        contentAlignment = Alignment.Center
    ) {
        if (thumb != null) {
            Image(
                bitmap = thumb.asImageBitmap(),
                contentDescription = "Открыть фото",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        }
    }
}

@Composable
internal fun PhotoSection(
    attachmentId: String?,
    attachments: AttachmentStore,
    onAdd: () -> Unit,
    onRemove: () -> Unit
) {
    PhotoAttachRow(
        attachmentId = attachmentId,
        attachments = attachments,
        onAdd = onAdd,
        onOpen = onAdd,
        onRemove = onRemove
    )
}