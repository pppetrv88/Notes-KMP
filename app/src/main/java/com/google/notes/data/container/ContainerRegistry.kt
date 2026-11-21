package com.google.notes.data.container

import android.content.Context
import android.os.Environment
import com.google.notes.utils.FileLogger
import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class ContainerCapabilities(
    val allowNotes: Boolean = false,
    val allowGeo: Boolean = false
) {
    val allowFiles: Boolean get() = true

    companion object {
        val FULL = ContainerCapabilities(allowNotes = true, allowGeo = true)
        val FILES_ONLY = ContainerCapabilities()
    }
}

data class ContainerDescriptor(
    val id: String,
    val label: String,
    val dirPath: String,
    val fileName: String,
    val capabilities: ContainerCapabilities,
    val createdAt: Long
) {
    val file: File get() = File(dirPath, fileName)
    val isPortable: Boolean
        get() = dirPath.startsWith(Environment.getExternalStorageDirectory().absolutePath)
}

class ContainerRegistry(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun list(): List<ContainerDescriptor> {
        val raw = prefs.getString(KEY_CONTAINERS, null) ?: return emptyList()

        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i -> decode(array.getJSONObject(i)) }
        }.getOrElse {
            FileLogger.e("Containers", "Реестр повреждён", it)
            emptyList()
        }
    }

    fun find(id: String): ContainerDescriptor? = list().firstOrNull { it.id == id }

    fun defaultDir(): File =
        File(Environment.getExternalStorageDirectory(), "NotesContainers").apply { mkdirs() }

    fun create(
        label: String,
        pin: String,
        dir: File = defaultDir(),
        capabilities: ContainerCapabilities = ContainerCapabilities.FILES_ONLY
    ): Result<ContainerDescriptor> = runCatching {
        require(pin.length >= 4) { "PIN слишком короткий" }
        require(label.isNotBlank()) { "Укажите название контейнера" }

        val id = UUID.randomUUID().toString().replace("-", "").take(10)
        val fileName = neutralFileName(id)
        val descriptor = ContainerDescriptor(
            id = id,
            label = label.trim(),
            dirPath = dir.absolutePath,
            fileName = fileName,
            capabilities = capabilities,
            createdAt = System.currentTimeMillis()
        )

        dir.mkdirs()
        val container = NotesContainer(descriptor.file)
        check(!container.exists()) { "Файл контейнера уже существует" }
        container.create(pin)
        container.putMetaBlocking(META_CAPS, encodeCaps(capabilities).toString().toByteArray())
        container.lock()

        save(list() + descriptor)
        FileLogger.i("Containers", "Создан контейнер ${descriptor.label} → $fileName")
        descriptor
    }

    /** Подключает файл контейнера, опознанный по сигнатуре. */
    fun attach(
        file: File,
        pin: String,
        label: String? = null
    ): Result<ContainerDescriptor> = runCatching {
        require(ContainerProbe.isContainer(file)) { "Файл не является контейнером" }

        val container = NotesContainer(file)
        container.open(pin)

        val caps = container.getMetaBlocking(META_CAPS)
            ?.let { runCatching { decodeCaps(JSONObject(String(it))) }.getOrNull() }
            ?: ContainerCapabilities.FILES_ONLY

        container.lock()

        val existing = list().firstOrNull { it.file.absolutePath == file.absolutePath }
        if (existing != null) return@runCatching existing

        val descriptor = ContainerDescriptor(
            id = UUID.randomUUID().toString().replace("-", "").take(10),
            label = label?.trim()?.ifBlank { null } ?: file.nameWithoutExtension,
            dirPath = file.parentFile?.absolutePath ?: defaultDir().absolutePath,
            fileName = file.name,
            capabilities = caps,
            createdAt = System.currentTimeMillis()
        )

        save(list() + descriptor)
        FileLogger.i("Containers", "Подключён контейнер ${descriptor.fileName}")
        descriptor
    }

    fun updateCapabilities(
        id: String,
        pin: String,
        capabilities: ContainerCapabilities
    ): Result<Unit> = runCatching {
        val descriptor = find(id) ?: error("Контейнер не найден")
        val container = NotesContainer(descriptor.file)
        container.open(pin)
        container.putMetaBlocking(META_CAPS, encodeCaps(capabilities).toString().toByteArray())
        container.lock()

        save(list().map { if (it.id == id) it.copy(capabilities = capabilities) else it })
    }

    fun rename(id: String, label: String) {
        save(list().map { if (it.id == id) it.copy(label = label.trim()) else it })
    }

    fun detach(id: String, deleteFile: Boolean): Result<Unit> = runCatching {
        val descriptor = find(id) ?: error("Контейнер не найден")
        save(list().filterNot { it.id == id })
        if (deleteFile) runCatching { descriptor.file.delete() }
        FileLogger.i("Containers", "Отключён ${descriptor.fileName}, файл удалён=$deleteFile")
    }

    /** Нейтральное имя без опознавательного расширения. */
    private fun neutralFileName(id: String): String = "cache_$id.bin"

    private fun save(items: List<ContainerDescriptor>) {
        val array = JSONArray()
        items.forEach { array.put(encode(it)) }
        prefs.edit().putString(KEY_CONTAINERS, array.toString()).apply()
    }

    private fun encode(descriptor: ContainerDescriptor): JSONObject =
        JSONObject()
            .put("id", descriptor.id)
            .put("label", descriptor.label)
            .put("dir", descriptor.dirPath)
            .put("file", descriptor.fileName)
            .put("createdAt", descriptor.createdAt)
            .put("caps", encodeCaps(descriptor.capabilities))

    private fun decode(json: JSONObject): ContainerDescriptor? = runCatching {
        ContainerDescriptor(
            id = json.getString("id"),
            label = json.getString("label"),
            dirPath = json.getString("dir"),
            fileName = json.getString("file"),
            capabilities = json.optJSONObject("caps")?.let { decodeCaps(it) }
                ?: ContainerCapabilities.FILES_ONLY,
            createdAt = json.optLong("createdAt", 0L)
        )
    }.getOrNull()

    private fun encodeCaps(caps: ContainerCapabilities): JSONObject =
        JSONObject().put("notes", caps.allowNotes).put("geo", caps.allowGeo)

    private fun decodeCaps(json: JSONObject): ContainerCapabilities =
        ContainerCapabilities(
            allowNotes = json.optBoolean("notes", false),
            allowGeo = json.optBoolean("geo", false)
        )

    private companion object {
        const val PREFS = "notes_containers"
        const val KEY_CONTAINERS = "containers"
        const val META_CAPS = "capabilities"
    }
}