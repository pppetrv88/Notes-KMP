import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.notes.utils.FileLogger
import com.google.notes.utils.MapDownloadManager
import com.google.notes.utils.MapStorage
import com.google.notes.utils.OfflineRegion

@Composable
fun RegionItem(region: OfflineRegion) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val stateFlow = remember(region.id) { MapDownloadManager.getState(region.id) }
    val downloadState by stateFlow.collectAsState()

    val hasMap = MapStorage.hasMap(region.id)
    val hasGraph = MapStorage.hasGraph(region.id)
    val isComplete = hasMap && hasGraph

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
                        MapDownloadManager.pause(region.id)
                        MapStorage.deleteMap(region.id)
                        MapStorage.deleteGraph(region.id)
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