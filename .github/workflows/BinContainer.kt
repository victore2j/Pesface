package com.pesfacestudio

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

/**
 * Leitor/gravador do contêiner observado nas duas amostras.
 *
 * Estrutura validada nas amostras:
 * 0x00: magic/header marker (UInt32 LE) = 0x00010600
 * 0x04: tamanho do fluxo ZLIB (UInt32 LE)
 * 0x08: tamanho descompactado (UInt32 LE)
 * 0x0C..0x1F: 20 bytes preservados
 * 0x20: fluxo ZLIB
 * após o fluxo: trailer opcional, preservado sem interpretação.
 *
 * Isso NÃO descreve ainda o formato interno da malha facial.
 */
data class BinContainer(
    val header: ByteArray,
    val payload: ByteArray,
    val trailer: ByteArray
) {
    fun rebuild(newPayload: ByteArray = payload): ByteArray {
        val compressedOut = ByteArrayOutputStream()
        DeflaterOutputStream(compressedOut, Deflater(Deflater.DEFAULT_COMPRESSION, false)).use { it.write(newPayload) }
        val compressed = compressedOut.toByteArray()
        val outHeader = header.copyOf()
        ByteBuffer.wrap(outHeader).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0, MAGIC)
            putInt(4, compressed.size)
            putInt(8, newPayload.size)
        }
        return ByteArrayOutputStream(outHeader.size + compressed.size + trailer.size).apply {
            write(outHeader)
            write(compressed)
            write(trailer)
        }.toByteArray()
    }

    fun summary(fileName: String): String = buildString {
        appendLine("$fileName • contêiner PES identificado")
        appendLine("Marcador: 0x%08X".format(MAGIC))
        appendLine("Cabeçalho: ${header.size} bytes")
        appendLine("Payload descompactado: ${payload.size} bytes")
        appendLine("Trailer preservado: ${trailer.size} bytes")
        appendLine("SHA-256 do payload: ${sha256(payload)}")
        append("Malha/UV/texturas: ainda precisam de parser específico.")
    }

    companion object {
        const val MAGIC = 0x00010600
        private const val HEADER_SIZE = 32
        private const val MAX_PAYLOAD = 128 * 1024 * 1024

        fun parse(file: ByteArray): BinContainer {
            require(file.size >= HEADER_SIZE) { "Arquivo menor que o cabeçalho de 32 bytes." }
            val header = file.copyOfRange(0, HEADER_SIZE)
            val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val magic = bb.getInt(0)
            val compressedSize = bb.getInt(4)
            val rawSize = bb.getInt(8)
            require(magic == MAGIC) { "Marcador BIN não reconhecido: 0x%08X".format(magic) }
            require(compressedSize >= 0 && rawSize >= 0 && rawSize <= MAX_PAYLOAD) { "Tamanhos inválidos no cabeçalho." }
            val compressedEnd = HEADER_SIZE.toLong() + compressedSize.toLong()
            require(compressedSize > 0 && compressedEnd <= file.size) { "Tamanho ZLIB ultrapassa o arquivo." }

            val compressed = file.copyOfRange(HEADER_SIZE, compressedEnd.toInt())
            val trailer = file.copyOfRange(compressedEnd.toInt(), file.size)
            val payload = InflaterInputStream(ByteArrayInputStream(compressed)).use { it.readBytes() }
            require(payload.size == rawSize) {
                "Tamanho descompactado divergente: cabeçalho=$rawSize, real=${payload.size}."
            }
            return BinContainer(header, payload, trailer)
        }

        private fun sha256(bytes: ByteArray): String =
            java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
    }
}
