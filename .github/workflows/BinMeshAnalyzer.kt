package com.pesfacestudio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Heuristic scanner. Every finding is a candidate, never proof of the proprietary layout. */
object BinMeshAnalyzer {
    data class Hit(val offset: Int, val matches: Int, val total: Int, val format: String)
    private data class Int16Candidate(
        val offset: Int, val stride: Int, val componentOffset: Int,
        val min: IntArray, val max: IntArray, val unique: Int, val records: Int,
        val duplicateRate: Float, val score: Double
    )
    private data class IndexCandidate(
        val offset: Int, val width: Int, val count: Int, val valid: Int,
        val distinct: Int, val maxValue: Int, val score: Double
    )
    private data class CountSizedCandidate(
        val offset: Int, val stride: Int, val componentOffset: Int,
        val unique: Int, val min: IntArray, val max: IntArray, val bboxError: Double
    )

    fun analyze(payload: ByteArray, obj: ObjDocument): String = buildString {
        appendLine("PES FACE STUDIO 3D — ANÁLISE AVANÇADA BIN + OBJ")
        appendLine("Payload BIN: ${payload.size} bytes")
        appendLine("OBJ: ${obj.vertices.size} vértices • ${obj.uvs.size} UVs • ${obj.triangles.size} triângulos")
        appendLine()

        appendLine("1) BUSCA DIRETA FLOAT32 / FLOAT16")
        val vertexSamples = obj.vertices.take(24).flatMap { it.toList() }
        val uvSamples = obj.uvs.take(32).flatMap { it.toList() }
        val xyz = findFloatValues(payload, vertexSamples)
        if (xyz.isEmpty()) appendLine("XYZ: nenhuma correspondência direta float32 suficiente.")
        else xyz.take(5).forEach { appendLine("XYZ float32 LE em 0x${hex(it.offset)}: ${it.matches}/${it.total}") }
        val uv32 = findFloatValues(payload, uvSamples)
        val uv16 = findHalfValues(payload, uvSamples)
        if (uv32.isEmpty() && uv16.isEmpty()) appendLine("UV: nenhuma correspondência direta float32/float16 suficiente.")
        uv32.take(3).forEach { appendLine("UV float32 LE em 0x${hex(it.offset)}: ${it.matches}/${it.total}") }
        uv16.take(3).forEach { appendLine("UV float16 LE em 0x${hex(it.offset)}: ${it.matches}/${it.total}") }
        appendLine()

        appendLine("2) PADRÕES DE TRIPLETOS INT16 (POSSÍVEIS VETORES / POSIÇÕES)")
        appendLine("Busca iniciada após o cabeçalho interno (0xF4) para evitar classificar campos do cabeçalho como vértices.")
        val int16 = scanInt16Triples(payload)
        if (int16.isEmpty()) appendLine("Nenhum bloco consistente de tripletos Int16 encontrado.")
        int16.take(10).forEachIndexed { i, c ->
            appendLine("${i + 1}. offset 0x${hex(c.offset)} • stride ${c.stride} • componentes +${c.componentOffset}")
            appendLine("   registros=${c.records}, únicos=${c.unique}, repetição=${"%.1f".format(c.duplicateRate * 100)}%")
            appendLine("   min=${c.min.joinToString(",")} max=${c.max.joinToString(",")}")
        }
        appendLine("Nota: Int16 pode representar posição, normal, tangente ou outro atributo; a classificação depende de validação com a malha.")
        appendLine()

        appendLine("3) BLOCOS INT16 COM CONTAGEM IGUAL À DE VÉRTICES OBJ")
        val sized = scanCountSizedInt16(payload, obj.vertices)
        if (sized.isEmpty()) appendLine("Nenhum bloco de ${obj.vertices.size} registros teve proporções de bounding box próximas às do OBJ.")
        sized.take(5).forEachIndexed { i, c ->
            appendLine("${i + 1}. offset 0x${hex(c.offset)} • stride ${c.stride} • dados +${c.componentOffset}")
            appendLine("   ${obj.vertices.size} registros • ${c.unique} distintos • min=${c.min.joinToString(",")} max=${c.max.joinToString(",")}")
            appendLine("   diferença normalizada do bounding box=${"%.4f".format(c.bboxError)}")
        }
        appendLine("A contagem e a proporção espacial ajudam a priorizar testes, mas não confirmam a ordem dos vértices.")
        appendLine()

        appendLine("4) BUSCA DE TABELAS DE ÍNDICES POR FAIXA")
        val indexCandidates = scanIndexTables(payload, obj.vertices.size)
        if (indexCandidates.isEmpty()) appendLine("Nenhuma tabela longa com valores predominantemente dentro de 0..${obj.vertices.size - 1} foi localizada.")
        indexCandidates.take(10).forEachIndexed { i, c ->
            appendLine("${i + 1}. ${if (c.width == 1) "UInt8" else if (c.width == 2) "UInt16" else "UInt32"} LE em 0x${hex(c.offset)}")
            appendLine("   itens=${c.count}, válidos=${c.valid}, distintos=${c.distinct}, maior=${c.maxValue}")
        }
        appendLine("Essas tabelas são apenas candidatas: cabeçalhos e outros campos também podem conter números pequenos.")
        appendLine()

        appendLine("5) POSSÍVEIS OFFSETS DECLARADOS NO CABEÇALHO INTERNO")
        val pointers = scanHeaderPointers(payload)
        if (pointers.isEmpty()) appendLine("Nenhum ponteiro interno plausível detectado no primeiro bloco de 0xF4 bytes.")
        else pointers.take(24).forEach { (at, value) -> appendLine("DWORD em 0x${hex(at)} -> 0x${hex(value)} (${value} decimal)") }
        appendLine()

        appendLine("6) ÍNDICES DO OBJ — REFERÊNCIA")
        val flat = obj.triangles.take(80).flatMap { it.toList() }
        val exact16 = findIndexRuns(payload, flat, obj.vertices.size, 2)
        val exact32 = findIndexRuns(payload, flat, obj.vertices.size, 4)
        if (exact16.isEmpty() && exact32.isEmpty()) appendLine("A ordem direta dos primeiros índices OBJ não aparece como sequência UInt16/UInt32.")
        exact16.take(3).forEach { appendLine("Sequência OBJ UInt16 em 0x${hex(it.offset)}: ${it.matches}/${it.total}") }
        exact32.take(3).forEach { appendLine("Sequência OBJ UInt32 em 0x${hex(it.offset)}: ${it.matches}/${it.total}") }
        appendLine()
        appendLine("CONCLUSÃO: o scanner amplia a busca para atributos compactados e tabelas por faixa. Nenhum bloco deve ser tratado como geometria confirmada sem reconstruir uma malha e comparar visualmente.")
    }

    private fun scanInt16Triples(data: ByteArray): List<Int16Candidate> {
        val out = mutableListOf<Int16Candidate>()
        val strides = intArrayOf(6, 8, 10, 12, 16, 20, 24, 32)
        for (stride in strides) {
            for (component in 0..stride - 6 step 2) {
                for (offset in minOf(0xF4, data.size - stride)..minOf(0x800, data.size - stride) step 2) {
                    val available = (data.size - offset - component) / stride
                    val records = minOf(available, 320)
                    if (records < 48) continue
                    val mins = IntArray(3) { Int.MAX_VALUE }
                    val maxs = IntArray(3) { Int.MIN_VALUE }
                    val seen = HashSet<Long>()
                    var nonZero = 0
                    var plausible = 0
                    for (r in 0 until records) {
                        val base = offset + r * stride + component
                        val a = readI16(data, base)
                        val b = readI16(data, base + 2)
                        val c = readI16(data, base + 4)
                        val vals = intArrayOf(a, b, c)
                        for (k in 0..2) { mins[k] = minOf(mins[k], vals[k]); maxs[k] = maxOf(maxs[k], vals[k]) }
                        if (a != 0 || b != 0 || c != 0) nonZero++
                        if (vals.all { abs(it) <= 12000 }) plausible++
                        seen.add((a.toLong() and 0xffff) or ((b.toLong() and 0xffff) shl 16) or ((c.toLong() and 0xffff) shl 32))
                    }
                    val unique = seen.size
                    val duplicateRate = 1f - unique.toFloat() / records
                    if (nonZero < records * 0.7 || plausible < records * 0.8 || unique < 24) continue
                    if (mins.any { abs(it) > 4096 } || maxs.any { abs(it) > 4096 }) continue
                    val span = (0..2).sumOf { (maxs[it] - mins[it]).toDouble() }
                    val score = unique * 1.0 + (1.0 - duplicateRate) * 20.0 + minOf(span / 1000.0, 20.0)
                    out += Int16Candidate(offset, stride, component, mins, maxs, unique, records, duplicateRate, score)
                }
            }
        }
        // Collapse near-identical descriptions caused by the same byte stream viewed at shifted component offsets.
        val sorted = out.sortedByDescending { it.score }
        val collapsed = mutableListOf<Int16Candidate>()
        for (candidate in sorted) {
            if (collapsed.none { it.stride == candidate.stride && abs(it.offset - candidate.offset) <= candidate.stride }) collapsed += candidate
        }
        return collapsed.take(20)
    }


    private fun scanCountSizedInt16(data: ByteArray, vertices: List<FloatArray>): List<CountSizedCandidate> {
        val count = vertices.size
        if (count < 16) return emptyList()
        val objMin = DoubleArray(3) { axis -> vertices.minOf { it[axis].toDouble() } }
        val objMax = DoubleArray(3) { axis -> vertices.maxOf { it[axis].toDouble() } }
        val objSpan = DoubleArray(3) { objMax[it] - objMin[it] }
        val objSorted = objSpan.sorted()
        val objNorm = DoubleArray(3) { objSorted[it] / (objSorted.maxOrNull() ?: 1.0) }
        val out = mutableListOf<CountSizedCandidate>()
        val strides = intArrayOf(8, 10, 12, 16, 20, 24, 28, 32)
        val maxOffset = minOf(0x1000, data.size - 2)
        for (stride in strides) {
            if (count * stride > data.size) continue
            for (component in 0..stride - 6 step 2) {
                for (offset in 0xF4..minOf(maxOffset, data.size - count * stride - component) step 2) {
                    val mins = IntArray(3) { Int.MAX_VALUE }
                    val maxs = IntArray(3) { Int.MIN_VALUE }
                    val unique = HashSet<Long>()
                    var acceptable = true
                    for (r in 0 until count) {
                        val base = offset + component + r * stride
                        val x = readI16(data, base); val y = readI16(data, base + 2); val z = readI16(data, base + 4)
                        val values = intArrayOf(x, y, z)
                        if (values.any { abs(it) > 4096 }) { acceptable = false; break }
                        for (axis in 0..2) { mins[axis] = minOf(mins[axis], values[axis]); maxs[axis] = maxOf(maxs[axis], values[axis]) }
                        unique.add((x.toLong() and 0xffff) or ((y.toLong() and 0xffff) shl 16) or ((z.toLong() and 0xffff) shl 32))
                    }
                    if (!acceptable || unique.size < count * 0.70) continue
                    val spans = (0..2).map { (maxs[it] - mins[it]).toDouble() }.sorted()
                    if (spans[2] <= 0.0 || spans[0] < 10.0) continue
                    val err = (0..2).sumOf { abs(spans[it] / spans[2] - objNorm[it]) } / 3.0
                    if (err < 0.12) out += CountSizedCandidate(offset, stride, component, unique.size, mins, maxs, err)
                }
            }
        }
        val sorted = out.sortedBy { it.bboxError + (1.0 - it.unique.toDouble() / count) * 0.2 }
        val collapsed = mutableListOf<CountSizedCandidate>()
        for (candidate in sorted) {
            if (collapsed.none { it.stride == candidate.stride && abs(it.offset - candidate.offset) <= candidate.stride }) collapsed += candidate
        }
        return collapsed.take(10)
    }

    private fun scanIndexTables(data: ByteArray, vertexCount: Int): List<IndexCandidate> {
        val out = mutableListOf<IndexCandidate>()
        val widths = if (vertexCount > 256) intArrayOf(2, 4) else intArrayOf(1, 2, 4)
        for (width in widths) {
            val step = width
            for (offset in 0..data.size - width * 64 step step) {
                val maxItems = minOf(512, (data.size - offset) / width)
                var valid = 0
                var maxValue = 0
                val distinct = HashSet<Int>()
                var count = 0
                // Measure a contiguous window; a true index buffer should have a high in-range ratio.
                for (i in 0 until maxItems) {
                    val value = readUnsigned(data, offset + i * width, width)
                    if (value in 0 until vertexCount) {
                        valid++; distinct.add(value); maxValue = maxOf(maxValue, value); count++
                    } else if (i < 96) break
                }
                if (count >= 96 && valid >= count * 0.92 && distinct.size >= 16) {
                    val score = count * 1.0 + distinct.size * 1.5
                    out += IndexCandidate(offset, width, count, valid, distinct.size, maxValue, score)
                }
            }
        }
        val sorted = out.sortedByDescending { it.score }
        val collapsed = mutableListOf<IndexCandidate>()
        for (candidate in sorted) {
            if (collapsed.none { it.width == candidate.width && abs(it.offset - candidate.offset) < 32 }) collapsed += candidate
        }
        return collapsed.take(20)
    }

    private fun scanHeaderPointers(data: ByteArray): List<Pair<Int, Int>> {
        val out = mutableListOf<Pair<Int, Int>>()
        val limit = minOf(0xF4, data.size - 4)
        for (p in 0..limit step 4) {
            val value = readUnsigned(data, p, 4)
            if (value in 0xF4 until data.size) out += p to value
        }
        return out
    }

    private fun findFloatValues(data: ByteArray, values: List<Float>): List<Hit> {
        if (values.isEmpty() || data.size < 4) return emptyList()
        val sample = values.distinct().take(48)
        val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val foundOffsets = mutableListOf<Int>()
        val foundValues = mutableSetOf<Int>()
        for (i in sample.indices) {
            val wanted = sample[i]
            var p = 0
            while (p <= data.size - 4) {
                val x = bb.getFloat(p)
                if (x.isFinite() && abs(x - wanted) <= maxOf(0.0001f, abs(wanted) * 0.00001f)) {
                    foundOffsets += p; foundValues += i; break
                }
                p += 4
            }
        }
        if (foundValues.size < maxOf(5, sample.size / 3)) return emptyList()
        return listOf(Hit(foundOffsets.minOrNull() ?: 0, foundValues.size, sample.size, "float32"))
    }

    private fun findHalfValues(data: ByteArray, values: List<Float>): List<Hit> {
        if (values.isEmpty() || data.size < 2) return emptyList()
        val wanted = values.distinct().take(32)
        val foundOffsets = mutableListOf<Int>()
        val foundValues = mutableSetOf<Int>()
        for (i in wanted.indices) {
            var p = 0
            while (p <= data.size - 2) {
                val h = halfToFloat((data[p].toInt() and 255) or ((data[p + 1].toInt() and 255) shl 8))
                if (h.isFinite() && abs(h - wanted[i]) < 0.002f) { foundOffsets += p; foundValues += i; break }
                p += 2
            }
        }
        if (foundValues.size < maxOf(5, wanted.size / 3)) return emptyList()
        return listOf(Hit(foundOffsets.minOrNull() ?: 0, foundValues.size, wanted.size, "float16"))
    }

    private fun halfToFloat(h: Int): Float {
        val sign = (h and 0x8000) shl 16
        var exp = (h ushr 10) and 0x1f
        var mant = h and 0x3ff
        val bits = when (exp) {
            0 -> if (mant == 0) sign else { exp = 1; while ((mant and 0x400) == 0) { mant = mant shl 1; exp-- }; mant = mant and 0x3ff; sign or ((exp + 112) shl 23) or (mant shl 13) }
            31 -> sign or 0x7f800000 or (mant shl 13)
            else -> sign or ((exp + 112) shl 23) or (mant shl 13)
        }
        return java.lang.Float.intBitsToFloat(bits)
    }

    private fun findIndexRuns(data: ByteArray, expected: List<Int>, vertexCount: Int, width: Int): List<Hit> {
        if (expected.size < 9) return emptyList()
        val max = minOf(expected.size, 120)
        val hits = mutableListOf<Hit>()
        val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        for (offset in 0..data.size - width * max step width) {
            var matches = 0
            for (i in 0 until max) {
                val value = if (width == 2) bb.getShort(offset + i * width).toInt() and 0xffff else bb.getInt(offset + i * width)
                if (value == expected[i] && value in 0 until vertexCount) matches++
            }
            if (matches >= maxOf(12, max * 3 / 4)) hits += Hit(offset, matches, max, if (width == 2) "UInt16" else "UInt32")
        }
        return hits.sortedByDescending { it.matches }.take(8)
    }

    private fun readI16(data: ByteArray, p: Int): Int = (data[p].toInt() and 255) or (data[p + 1].toInt() shl 8)
    private fun readUnsigned(data: ByteArray, p: Int, width: Int): Int {
        return when (width) {
            1 -> data[p].toInt() and 255
            2 -> (data[p].toInt() and 255) or ((data[p + 1].toInt() and 255) shl 8)
            else -> ((data[p].toInt() and 255) or ((data[p + 1].toInt() and 255) shl 8) or ((data[p + 2].toInt() and 255) shl 16) or ((data[p + 3].toInt() and 255) shl 24)).let { if (it < 0) Int.MAX_VALUE else it }
        }
    }
    private fun hex(n: Int) = "%08X".format(n)
}
