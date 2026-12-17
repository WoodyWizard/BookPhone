package com.bookphone.app.data.smartlib

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Move-proof fast content fingerprint:
 * SHA-256(fileSize || head 32KB || tail 32KB), truncated to 24 lowercase hex chars (96 bits).
 * Runs in ~0.2ms per book without reading the entire file.
 */
object BookFingerprint {

    private const val CHUNK_SIZE = 32 * 1024

    fun compute(file: File): String {
        if (!file.exists() || !file.isFile) return ""
        return try {
            val len = file.length()
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(longToBytes(len))
            if (len > 0L) {
                RandomAccessFile(file, "r").use { raf ->
                    val headSize = minOf(len, CHUNK_SIZE.toLong()).toInt()
                    val head = ByteArray(headSize)
                    val headRead = raf.read(head)
                    if (headRead > 0) digest.update(head, 0, headRead)

                    if (len > CHUNK_SIZE.toLong()) {
                        val tailSize = minOf(len - CHUNK_SIZE.toLong(), CHUNK_SIZE.toLong()).toInt()
                        raf.seek(len - tailSize)
                        val tail = ByteArray(tailSize)
                        val tailRead = raf.read(tail)
                        if (tailRead > 0) digest.update(tail, 0, tailRead)
                    }
                }
            }
            toHexPrefix(digest.digest())
        } catch (_: Throwable) {
            ""
        }
    }

    fun computeFromUri(context: Context, uri: Uri, knownSize: Long = -1L): String {
        // Fast path: seekable file descriptor via FileChannel
        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { fis ->
                    val channel = fis.channel
                    val len = if (knownSize > 0L) knownSize else channel.size()
                    if (len >= 0L) {
                        val digest = MessageDigest.getInstance("SHA-256")
                        digest.update(longToBytes(len))
                        if (len > 0L) {
                            val headSize = minOf(len, CHUNK_SIZE.toLong()).toInt()
                            val headBuf = ByteBuffer.allocate(headSize)
                            channel.position(0L)
                            while (headBuf.hasRemaining()) {
                                if (channel.read(headBuf) <= 0) break
                            }
                            digest.update(headBuf.array(), 0, headBuf.position())

                            if (len > CHUNK_SIZE.toLong()) {
                                val tailSize = minOf(len - CHUNK_SIZE.toLong(), CHUNK_SIZE.toLong()).toInt()
                                val tailBuf = ByteBuffer.allocate(tailSize)
                                channel.position(len - tailSize)
                                while (tailBuf.hasRemaining()) {
                                    if (channel.read(tailBuf) <= 0) break
                                }
                                digest.update(tailBuf.array(), 0, tailBuf.position())
                            }
                        }
                        return toHexPrefix(digest.digest())
                    }
                }
            }
        } catch (_: Throwable) {
            // Fall through to stream fallback
        }

        // Stream fallback (for non-seekable SAF documents)
        return try {
            context.contentResolver.openInputStream(uri)?.use { ins ->
                val digest = MessageDigest.getInstance("SHA-256")
                val head = ByteArray(CHUNK_SIZE)
                var headLen = 0
                while (headLen < CHUNK_SIZE) {
                    val n = ins.read(head, headLen, CHUNK_SIZE - headLen)
                    if (n <= 0) break
                    headLen += n
                }
                val sizeVal = if (knownSize > 0L) knownSize else headLen.toLong()
                digest.update(longToBytes(sizeVal))
                if (headLen > 0) digest.update(head, 0, headLen)
                toHexPrefix(digest.digest())
            } ?: ""
        } catch (_: Throwable) {
            ""
        }
    }

    fun computeFromBytes(data: ByteArray): String {
        val len = data.size.toLong()
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(longToBytes(len))
        if (len > 0L) {
            val headSize = minOf(data.size, CHUNK_SIZE)
            digest.update(data, 0, headSize)
            if (data.size > CHUNK_SIZE) {
                val tailSize = minOf(data.size - CHUNK_SIZE, CHUNK_SIZE)
                digest.update(data, data.size - tailSize, tailSize)
            }
        }
        return toHexPrefix(digest.digest())
    }

    private fun longToBytes(value: Long): ByteArray {
        return ByteBuffer.allocate(8).putLong(value).array()
    }

    private fun toHexPrefix(bytes: ByteArray): String {
        val sb = StringBuilder(24)
        for (i in 0 until minOf(12, bytes.size)) {
            val v = bytes[i].toInt() and 0xFF
            sb.append(HEX[v ushr 4])
            sb.append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    private const val HEX = "0123456789abcdef"
}
