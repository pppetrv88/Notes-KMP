package com.google.notes.presentation.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.notes.utils.FileLogger
import com.google.notes.utils.MapDownloadManager
import com.google.notes.utils.MapStorage
import com.google.notes.utils.OfflineRegion
import com.google.notes.utils.RegionsProvider
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineMapsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    
    var regions by remember { mutableStateOf<List<OfflineRegion>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        isLoading = true
        regions = RegionsProvider.loadRegions(context)
        RegionsProvider.refreshRegionsFromServer(context).onSuccess { updated ->
            regions = updated
        }
        isLoading = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Офлайн-карты") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
                    }
                }
            )
        }
    ) { padding ->
        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (regions.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("Список регионов пуст")
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(regions, key = { it.id }) { region ->
                    RegionItem(region = region)
                }
            }
        }
    }
}

@Composable
private fun RegionItem(region: OfflineRegion) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    
    // Явно запоминаем StateFlow, чтобы collectAsState не пересоздавался
    val stateFlow = remember(region.id) { MapDownloadManager.getState(region.id) }
    val downloadState by stateFlow.collectAsState()
    
    val hasMap = MapStorage.hasMap(region.id)
    val hasGraph = MapStorage.hasGraph(region.id)
    val isComplete = hasMap && hasGraph

    // Логирование изменений состояния для отладки
    LaunchedEffect(downloadState.status, downloadState.progress) {
        FileLogger.d("MapUI", "Region ${region.id} state changed: status=${downloadState.status}, progress=${downloadState.progress}")
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = region.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Карта: ${if (hasMap) "✅" else "❌"} | Граф: ${if (hasGraph) "✅" else "❌"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                
                if (isComplete) {
                    IconButton(onClick = {
                        // Отменяем загрузку, если вдруг идёт
                        MapDownloadManager.pause(region.id)
                        // Удаляем файлы
                        MapStorage.deleteMap(region.id)
                        MapStorage.deleteGraph(region.id)
                        // Сбрасываем состояние, чтобы Compose перерисовал карточку
                        MapDownloadManager.resetState(region.id)
                    }) {
                        Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = MaterialTheme.colorScheme.error)
                    }
                } else {
                    when (downloadState.status) {
                        MapDownloadManager.Status.DOWNLOADING -> {
                            Column(horizontalAlignment = Alignment.End) {
                                Text("${(downloadState.progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                                LinearProgressIndicator(
                                    progress = { downloadState.progress },
                                    modifier = Modifier.width(60.dp).height(4.dp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            IconButton(onClick = { MapDownloadManager.pause(region.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Отмена")
                            }
                        }
                        MapDownloadManager.Status.ERROR -> {
                            Text("Ошибка", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.width(8.dp))
                            IconButton(onClick = { MapDownloadManager.start(context, region.id) }) {
                                Icon(Icons.Default.Download, contentDescription = "Повторить")
                            }
                        }
                        else -> {
                            IconButton(onClick = { MapDownloadManager.start(context, region.id) }) {
                                Icon(Icons.Default.Download, contentDescription = "Скачать")
                            }
                        }
                    }
                }
            }
            
            if (downloadState.status == MapDownloadManager.Status.DOWNLOADING) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = when (downloadState.phase) {
                        MapDownloadManager.Phase.MAPS -> "Загрузка карты..."
                        MapDownloadManager.Phase.GRAPH -> "Загрузка графа маршрутов..."
                        else -> ""
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}