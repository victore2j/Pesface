package com.pesfacestudio

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Inspeção somente leitura; não presume um layout BIN universal. */
object BinInspector {
    fun inspect(name: String, bytes: ByteArray): String {
        val hex = bytes.take(32).joinToString(" ") { "%02X".format(it) }
        val ascii = bytes.take(16).joinToString("") {
            val n = it.toInt() and 255
            if (n in 32..126) n.toChar().toString() else "."
        }
        val firstInt = if (bytes.size >= 4)
            ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int else 0
        return "$name • BIN\nTamanho: ${bytes.size} bytes\nInt32 little-endian inicial: $firstInt\nASCII: $ascii\nHex: $hex\nFormato não identificado; arquivo não foi modificado."
    }
}
