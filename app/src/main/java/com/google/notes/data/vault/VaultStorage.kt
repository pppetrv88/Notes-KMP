package com.google.notes.data.vault

import android.content.Context
import android.os.Build
import android.util.Base64
import com.google.notes.data.container.ContainerAttachmentStore
import com.google.notes.data.container.ContainerCapabilities
import com.google.notes.data.container.ContainerDescriptor
import com.google.notes.data.container.ContainerNodesRepository
import com.google.notes.data.container.ContainerRegistry
import com.google.notes.data.container.NotesContainer
import com.google.notes.data.repository.InMemoryNodesRepository
import com.google.notes.domain.model.NodeType
import com.google.notes.domain.model.NoteNode
import com.google.notes.domain.repository.AttachmentStore
import com.google.notes.domain.repository.NodesRepository
import com.google.notes.utils.FileLogger
import java.io.File
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class VaultInvalidPinException : Exception()

class VaultBundle(
    val repository: NodesRepository,
    val attachments: AttachmentStore,
    val capabilities: ContainerCapabilities = ContainerCapabilities.FULL,
    val isMain: Boolean = true,
    val label: String = "Основное хранилище",
    val container: NotesContainer? = null
)

class VaultManager(
    context: Context
) {

    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, "vault")
    private val blobDir = File(dir, "blob")
    private val configFile = File(dir, "config.json")
    private val dataFile = File(dir, "nodes.enc")

    val containers = ContainerRegistry(appContext)

    fun isConfigured(): Boolean = configFile.exists()

    suspend fun setup(pin: String): VaultBundle = withContext(Dispatchers.IO) {
        require(pin.length >= 4) { "PIN слишком короткий" }

        if (configFile.exists()) {
            error("Vault уже настроен")
        }

        dir.mkdirs()
        blobDir.mkdirs()

        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val kdf = if (Build.VERSION.SDK_INT >= 26) KDF_SHA256 else KDF_SHA1
        val iterations = 120_000
        val key = deriveKey(pin, salt, iterations, kdf)
        val crypto = VaultCrypto(key)

        val verifier = crypto.encrypt(VERIFIER.toByteArray(Charsets.UTF_8))
        val config = VaultConfig(1, salt, iterations, kdf, verifier)

        writeTextAtomic(configFile, config.toJson().toString())
        writeTextAtomic(dataFile, crypto.encrypt("[]".toByteArray(Charsets.UTF_8)).toJson().toString())

        bundle(crypto)
    }

    suspend fun unlock(pin: String): VaultBundle = withContext(Dispatchers.IO) {
        if (!configFile.exists()) {
            error("Vault не настроен")
        }

        val config = VaultConfig.fromJson(JSONObject(configFile.readText()))
        val key = deriveKey(pin, config.salt, config.iterations, config.kdf)
        val crypto = VaultCrypto(key)

        val verifier = try {
            String(crypto.decrypt(config.verifier), Charsets.UTF_8)
        } catch (e: GeneralSecurityException) {
            throw VaultInvalidPinException()
        }

        if (verifier != VERIFIER) {
            throw VaultInvalidPinException()
        }

        blobDir.mkdirs()

        bundle(crypto)
    }

    suspend fun openContainer(id: String, pin: String): VaultBundle = withContext(Dispatchers.IO) {
        val descriptor = containers.find(id) ?: error("Контейнер не найден")
        openContainer(descriptor, pin)
    }

    suspend fun openContainer(
        descriptor: ContainerDescriptor,
        pin: String
    ): VaultBundle = withContext(Dispatchers.IO) {
        val container = NotesContainer(descriptor.file)
        check(container.exists()) { "Файл контейнера недоступен: ${descriptor.file.name}" }

        try {
            container.open(pin)
        } catch (e: GeneralSecurityException) {
            throw VaultInvalidPinException()
        } catch (e: Exception) {
            if (e.message?.contains("tag", ignoreCase = true) == true) {
                throw VaultInvalidPinException()
            }
            throw e
        }

        val repository = ContainerNodesRepository.load(container, descriptor.capabilities)

        VaultBundle(
            repository = repository,
            attachments = ContainerAttachmentStore(container),
            capabilities = descriptor.capabilities,
            isMain = false,
            label = descriptor.label,
            container = container
        )
    }

    fun close(bundle: VaultBundle) {
        bundle.container?.lock()
    }

    suspend fun changePin(oldPin: String, newPin: String) = withContext(Dispatchers.IO) {
        require(newPin.length >= 4) { "Новый PIN слишком короткий" }

        if (!configFile.exists()) error("Vault не настроен")

        val oldConfig = VaultConfig.fromJson(JSONObject(configFile.readText()))
        val oldKey = deriveKey(oldPin, oldConfig.salt, oldConfig.iterations, oldConfig.kdf)
        val oldCrypto = VaultCrypto(oldKey)

        val verifier = try {
            String(oldCrypto.decrypt(oldConfig.verifier), Charsets.UTF_8)
        } catch (e: GeneralSecurityException) {
            throw VaultInvalidPinException()
        }
        if (verifier != VERIFIER) throw VaultInvalidPinException()

        val payload = VaultPayload.fromJson(JSONObject(dataFile.readText()))
        val nodesJson = String(oldCrypto.decrypt(payload), Charsets.UTF_8)

        val newSalt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val kdf = if (Build.VERSION.SDK_INT >= 26) KDF_SHA256 else KDF_SHA1
        val iterations = 120_000
        val newKey = deriveKey(newPin, newSalt, iterations, kdf)
        val newCrypto = VaultCrypto(newKey)

        val newVerifier = newCrypto.encrypt(VERIFIER.toByteArray(Charsets.UTF_8))
        val newConfig = VaultConfig(1, newSalt, iterations, kdf, newVerifier)
        val newPayload = newCrypto.encrypt(nodesJson.toByteArray(Charsets.UTF_8))

        writeTextAtomic(configFile, newConfig.toJson().toString())
        writeTextAtomic(dataFile, newPayload.toJson().toString())
    }

    /**
     * Пытается открыть любое хранилище по PIN:
     * сначала основное, затем все подключённые контейнеры.
     * Возвращает null, если ни один PIN не подошёл.
     */
    suspend fun tryOpenAny(pin: String): VaultBundle? = withContext(Dispatchers.IO) {
        if (configFile.exists()) {
            try {
                return@withContext unlock(pin)
            } catch (e: VaultInvalidPinException) {
                // Основное не подошло, пробуем контейнеры
            }
        }

        for (descriptor in containers.list()) {
            if (!descriptor.file.exists()) continue
            try {
                return@withContext openContainer(descriptor, pin)
            } catch (e: VaultInvalidPinException) {
                continue
            } catch (e: Exception) {
                FileLogger.w("Vault", "Контейнер ${descriptor.fileName} недоступен: ${e.message}")
                continue
            }
        }

        null
    }

    /**
     * Проверяет, свободен ли PIN: не совпадает ли он
     * с основным хранилищем или другими контейнерами.
     */
    suspend fun isPinAvailable(
        pin: String,
        excludeContainerId: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        if (configFile.exists()) {
            try {
                unlock(pin)
                return@withContext false
            } catch (e: VaultInvalidPinException) {
                // Не совпадает с основным
            }
        }

        for (descriptor in containers.list()) {
            if (descriptor.id == excludeContainerId) continue
            if (!descriptor.file.exists()) continue
            try {
                val container = NotesContainer(descriptor.file)
                container.open(pin)
                container.lock()
                return@withContext false
            } catch (e: Exception) {
                continue
            }
        }

        true
    }

    private suspend fun bundle(crypto: VaultCrypto): VaultBundle {
        val nodes = if (dataFile.exists()) {
            val payload = VaultPayload.fromJson(JSONObject(dataFile.readText()))
            VaultJson.decode(String(crypto.decrypt(payload), Charsets.UTF_8))
        } else {
            emptyList()
        }

        val delegate = InMemoryNodesRepository(seedData = false)
        delegate.restore(nodes)

        return VaultBundle(
            repository = EncryptedVaultRepository(delegate, crypto, dataFile),
            attachments = EncryptedAttachmentStore(blobDir, crypto),
            capabilities = ContainerCapabilities.FULL,
            isMain = true,
            label = "Основное хранилище"
        )
    }

    private fun deriveKey(
        pin: String,
        salt: ByteArray,
        iterations: Int,
        kdf: String
    ): SecretKey {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, 256)
        val factory = SecretKeyFactory.getInstance(kdf)
        val bytes = factory.generateSecret(spec).encoded
        spec.clearPassword()

        val key = SecretKeySpec(bytes, "AES")
        bytes.fill(0)

        return key
    }

    private companion object {
        const val VERIFIER = "notes-vault-v1"
        const val KDF_SHA256 = "PBKDF2WithHmacSHA256"
        const val KDF_SHA1 = "PBKDF2WithHmacSHA1"
    }
}

internal class VaultCrypto(
    private val key: SecretKey
) {

    fun newIv(): ByteArray {
        return ByteArray(12).also { SecureRandom().nextBytes(it) }
    }

    fun cipher(mode: Int, iv: ByteArray): Cipher {
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(128, iv))
        }
    }

    fun encrypt(plain: ByteArray): VaultPayload {
        val iv = newIv()
        return VaultPayload(iv, cipher(Cipher.ENCRYPT_MODE, iv).doFinal(plain))
    }

    fun decrypt(payload: VaultPayload): ByteArray {
        return cipher(Cipher.DECRYPT_MODE, payload.iv).doFinal(payload.cipherText)
    }
}

internal data class VaultPayload(
    val iv: ByteArray,
    val cipherText: ByteArray
) {

    fun toJson(): JSONObject {
        return JSONObject()
            .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            .put("cipher", Base64.encodeToString(cipherText, Base64.NO_WRAP))
    }

    companion object {
        fun fromJson(json: JSONObject): VaultPayload {
            return VaultPayload(
                iv = Base64.decode(json.getString("iv"), Base64.NO_WRAP),
                cipherText = Base64.decode(json.getString("cipher"), Base64.NO_WRAP)
            )
        }
    }
}

internal data class VaultConfig(
    val version: Int,
    val salt: ByteArray,
    val iterations: Int,
    val kdf: String,
    val verifier: VaultPayload
) {

    fun toJson(): JSONObject {
        return JSONObject()
            .put("version", version)
            .put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .put("iterations", iterations)
            .put("kdf", kdf)
            .put("verifier", verifier.toJson())
    }

    companion object {
        fun fromJson(json: JSONObject): VaultConfig {
            val version = json.getInt("version")
            if (version != 1) error("Неизвестная версия Vault")

            return VaultConfig(
                version = version,
                salt = Base64.decode(json.getString("salt"), Base64.NO_WRAP),
                iterations = json.getInt("iterations"),
                kdf = json.getString("kdf"),
                verifier = VaultPayload.fromJson(json.getJSONObject("verifier"))
            )
        }
    }
}

internal object VaultJson {

    fun encode(nodes: List<NoteNode>): String {
        val array = JSONArray()

        nodes.forEach { node ->
            val photos = JSONArray()
            node.photoIds.forEach { photos.put(it) }

            array.put(
                JSONObject()
                    .put("id", node.id)
                    .put("parentId", node.parentId)
                    .put("type", node.type.name)
                    .put("title", node.title)
                    .put("content", node.content)
                    .put("sortOrder", node.sortOrder)
                    .put("createdAt", node.createdAt)
                    .put("updatedAt", node.updatedAt)
                    .put("mime", node.mimeType ?: JSONObject.NULL)
                    .put("size", node.sizeBytes)
                    .put("attachment", node.attachmentId ?: JSONObject.NULL)
                    .put("lat", node.latitude ?: JSONObject.NULL)
                    .put("lon", node.longitude ?: JSONObject.NULL)
                    .put("photos", photos)
            )
        }

        return array.toString()
    }

    fun decode(json: String): List<NoteNode> {
        val array = JSONArray(json)
        val result = mutableListOf<NoteNode>()

        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)

            val attachment = obj.optString("attachment").takeIf { it.isNotEmpty() && it != "null" }

            val photos = mutableListOf<String>()
            obj.optJSONArray("photos")?.let { arr ->
                for (p in 0 until arr.length()) {
                    val value = arr.optString(p)
                    if (value.isNotEmpty() && value != "null") photos.add(value)
                }
            }
            if (photos.isEmpty() && attachment != null) photos.add(attachment)

            result.add(
                NoteNode(
                    id = obj.getLong("id"),
                    parentId = obj.getLong("parentId"),
                    type = NodeType.valueOf(obj.getString("type")),
                    title = obj.getString("title"),
                    content = obj.getString("content"),
                    sortOrder = obj.getLong("sortOrder"),
                    createdAt = obj.getLong("createdAt"),
                    updatedAt = obj.getLong("updatedAt"),
                    mimeType = obj.optString("mime").takeIf { it.isNotEmpty() && it != "null" },
                    sizeBytes = obj.optLong("size", 0L),
                    attachmentId = attachment,
                    latitude = if (obj.has("lat") && !obj.isNull("lat")) obj.getDouble("lat") else null,
                    longitude = if (obj.has("lon") && !obj.isNull("lon")) obj.getDouble("lon") else null,
                    photoIds = photos
                )
            )
        }

        return result
    }
}

internal fun writeTextAtomic(file: File, text: String) {
    file.parentFile?.mkdirs()

    val tmp = File(file.parentFile, file.name + ".tmp")
    tmp.writeText(text)

    if (!tmp.renameTo(file)) {
        tmp.copyTo(file, overwrite = true)
        tmp.delete()
    }
}