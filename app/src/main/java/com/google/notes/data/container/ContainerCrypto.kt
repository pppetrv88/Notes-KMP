package com.google.notes.data.container

import android.os.Build
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Примитивы контейнера: PBKDF2 + AES/GCM с покадровым шифрованием потока.
 * Кадр: [4 байта длины шифртекста][12 байт IV][шифртекст]; конец — длина 0.
 * Память ограничена размером кадра, файл целиком в RAM не грузится.
 */
internal object ContainerCrypto {

    const val SALT_SIZE = 16
    const val IV_SIZE = 12
    const val TAG_BITS = 128
    const val CHUNK = 512 * 1024
    const val DEFAULT_ITERATIONS = 120_000

    private const val TAG_BYTES = TAG_BITS / 8

    fun randomSalt(): ByteArray = ByteArray(SALT_SIZE).also { SecureRandom().nextBytes(it) }

    fun kdfName(): String =
        if (Build.VERSION.SDK_INT >= 26) "PBKDF2WithHmacSHA256" else "PBKDF2WithHmacSHA1"

    fun deriveKey(
        pin: String,
        salt: ByteArray,
        iterations: Int = DEFAULT_ITERATIONS,
        kdf: String = kdfName()
    ): SecretKey {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, 256)
        val bytes = SecretKeyFactory.getInstance(kdf).generateSecret(spec).encoded
        spec.clearPassword()
        val key = SecretKeySpec(bytes, "AES")
        bytes.fill(0)
        return key
    }

    private fun cipher(mode: Int, key: SecretKey, iv: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(TAG_BITS, iv))
        }

    fun encryptStream(input: InputStream, out: OutputStream, key: SecretKey) {
        val plain = ByteArray(CHUNK)
        val iv = ByteArray(IV_SIZE)

        while (true) {
            var read = 0
            while (read < CHUNK) {
                val n = input.read(plain, read, CHUNK - read)
                if (n <= 0) break
                read += n
            }
            if (read == 0) break

            SecureRandom().nextBytes(iv)
            val sealed = cipher(Cipher.ENCRYPT_MODE, key, iv).doFinal(plain, 0, read)

            writeIntBE(out, sealed.size)
            out.write(iv)
            out.write(sealed)
        }

        writeIntBE(out, 0)
        out.flush()
    }

    fun decryptStream(input: InputStream, out: OutputStream, key: SecretKey) {
        while (true) {
            val len = readIntBE(input)
            if (len == 0) return
            if (len < TAG_BYTES || len > CHUNK + TAG_BYTES) error("Повреждённый кадр контейнера")

            val iv = ByteArray(IV_SIZE)
            readFully(input, iv)

            val sealed = ByteArray(len)
            readFully(input, sealed)

            out.write(cipher(Cipher.DECRYPT_MODE, key, iv).doFinal(sealed))
        }
    }

    fun encryptBytes(plain: ByteArray, key: SecretKey): ByteArray {
        val out = ByteArrayOutputStream()
        encryptStream(ByteArrayInputStream(plain), out, key)
        return out.toByteArray()
    }

    fun decryptBytes(sealed: ByteArray, key: SecretKey): ByteArray {
        val out = ByteArrayOutputStream()
        decryptStream(ByteArrayInputStream(sealed), out, key)
        return out.toByteArray()
    }

    fun writeIntBE(out: OutputStream, value: Int) {
        out.write((value ushr 24) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    fun readIntBE(input: InputStream): Int {
        val b = ByteArray(4)
        readFully(input, b)
        return ((b[0].toInt() and 0xFF) shl 24) or
            ((b[1].toInt() and 0xFF) shl 16) or
            ((b[2].toInt() and 0xFF) shl 8) or
            (b[3].toInt() and 0xFF)
    }

    fun readFully(input: InputStream, target: ByteArray) {
        var read = 0
        while (read < target.size) {
            val n = input.read(target, read, target.size - read)
            if (n <= 0) error("Неожиданный конец контейнера")
            read += n
        }
    }
}

/** Потоковая расшифровка кадров поверх ограниченного источника. */
internal class ChunkDecryptInputStream(
    private val src: InputStream,
    private val key: SecretKey
) : InputStream() {

    private var buffer = ByteArray(0)
    private var position = 0
    private var finished = false

    private fun refill(): Boolean {
        if (finished) return false

        val len = ContainerCrypto.readIntBE(src)
        if (len == 0) {
            finished = true
            buffer = ByteArray(0)
            position = 0
            return false
        }

        val iv = ByteArray(ContainerCrypto.IV_SIZE)
        ContainerCrypto.readFully(src, iv)

        val sealed = ByteArray(len)
        ContainerCrypto.readFully(src, sealed)

        buffer = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(ContainerCrypto.TAG_BITS, iv))
        }.doFinal(sealed)

        position = 0
        return buffer.isNotEmpty()
    }

    override fun read(): Int {
        if (position >= buffer.size && !refill()) return -1
        return buffer[position++].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (position >= buffer.size && !refill()) return -1

        val n = minOf(len, buffer.size - position)
        System.arraycopy(buffer, position, b, off, n)
        position += n
        return n
    }

    override fun available(): Int = buffer.size - position

    override fun close() {
        buffer = ByteArray(0)
        position = 0
        finished = true
        runCatching { src.close() }
    }
}