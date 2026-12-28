package com.pesfacestudio

/** Parsed OBJ data, retaining source vertex/UV indices and triangulated faces. */
data class ObjDocument(
    val vertices: List<FloatArray>,
    val uvs: List<FloatArray>,
    val triangles: List<IntArray>,
    val uvTriangles: List<IntArray>
) {


    /** Returns a mesh containing the original plus a mirrored copy across the X center plane. */
    fun withMirroredGeometryX(): ObjDocument {
        require(vertices.isNotEmpty()) { "OBJ não contém vértices." }
        require(uvs.isNotEmpty()) { "A simetria exige coordenadas UV." }
        val minX = vertices.minOf { it[0] }
        val maxX = vertices.maxOf { it[0] }
        val centerX = (minX + maxX) * 0.5f
        val vertexBase = vertices.size
        val uvBase = uvs.size
        val mirroredVertices = vertices.map { v -> floatArrayOf(2f * centerX - v[0], v[1], v[2]) }
        val mirroredUvs = uvs.map { uv -> floatArrayOf(1f - uv[0], uv[1]) }
        val mirroredTriangles = triangles.map { tri ->
            // Reverse winding after reflection to preserve the original front-face orientation.
            intArrayOf(tri[2] + vertexBase, tri[1] + vertexBase, tri[0] + vertexBase)
        }
        val mirroredUvTriangles = uvTriangles.map { tri ->
            if (tri.size < 3 || tri.any { it !in uvs.indices }) intArrayOf(-1, -1, -1)
            else intArrayOf(tri[2] + uvBase, tri[1] + uvBase, tri[0] + uvBase)
        }
        return copy(
            vertices = vertices + mirroredVertices,
            uvs = uvs + mirroredUvs,
            triangles = triangles + mirroredTriangles,
            uvTriangles = uvTriangles + mirroredUvTriangles
        )
    }

    /** Welds only vertices lying on the model's central X plane; UV indices remain independent. */
    fun withWeldedCenterSeamX(relativeTolerance: Float = 0.001f): ObjDocument {
        require(vertices.isNotEmpty()) { "OBJ não contém vértices." }
        require(relativeTolerance > 0f && relativeTolerance <= 0.05f) { "Tolerância fora do intervalo seguro." }
        val minX = vertices.minOf { it[0] }
        val maxX = vertices.maxOf { it[0] }
        val centerX = (minX + maxX) * 0.5f
        val span = maxOf(maxX - minX, 0.0001f)
        val tolerance = span * relativeTolerance
        val remap = IntArray(vertices.size)
        val welded = mutableListOf<FloatArray>()
        val seamCandidates = mutableListOf<Int>()
        vertices.forEachIndexed { index, v ->
            if (kotlin.math.abs(v[0] - centerX) <= tolerance) {
                val match = seamCandidates.firstOrNull { candidate ->
                    val q = vertices[candidate]
                    val dx = v[0] - q[0]; val dy = v[1] - q[1]; val dz = v[2] - q[2]
                    dx * dx + dy * dy + dz * dz <= tolerance * tolerance
                }
                if (match != null) remap[index] = remap[match]
                else {
                    remap[index] = welded.size
                    welded += v.copyOf()
                    seamCandidates += index
                }
            } else {
                remap[index] = welded.size
                welded += v.copyOf()
            }
        }
        val mappedTriangles = mutableListOf<IntArray>()
        val mappedUvTriangles = mutableListOf<IntArray>()
        triangles.forEachIndexed { i, tri ->
            if (tri.size < 3 || tri.any { it !in remap.indices }) return@forEachIndexed
            val mapped = intArrayOf(remap[tri[0]], remap[tri[1]], remap[tri[2]])
            if (mapped.toSet().size == 3) {
                mappedTriangles += mapped
                mappedUvTriangles += uvTriangles.getOrNull(i)?.copyOf() ?: intArrayOf(-1, -1, -1)
            }
        }
        return copy(vertices = welded, triangles = mappedTriangles, uvTriangles = mappedUvTriangles)
    }

    /** Makes already paired vertices geometrically symmetric around the model X center.
     * UVs and triangle indices are unchanged. Vertices without a close mirrored partner are untouched.
     */
    fun withSymmetrizedGeometryX(relativeTolerance: Float = 0.03f): ObjDocument {
        require(vertices.isNotEmpty()) { "OBJ não contém vértices." }
        require(relativeTolerance > 0f && relativeTolerance <= 0.2f) { "Tolerância fora do intervalo seguro." }
        val minX = vertices.minOf { it[0] }
        val maxX = vertices.maxOf { it[0] }
        val centerX = (minX + maxX) * 0.5f
        val span = maxOf(maxX - minX, 0.0001f)
        val tolerance = span * relativeTolerance
        val result = vertices.map { it.copyOf() }.toMutableList()
        val paired = BooleanArray(vertices.size)
        for (i in vertices.indices) {
            if (paired[i]) continue
            val a = vertices[i]
            var best = -1
            var bestDistance = Float.POSITIVE_INFINITY
            for (j in i + 1 until vertices.size) {
                if (paired[j]) continue
                val b = vertices[j]
                if ((a[0] - centerX) * (b[0] - centerX) >= 0f) continue
                val dx = (a[0] - centerX) + (b[0] - centerX)
                val dy = a[1] - b[1]
                val dz = a[2] - b[2]
                val distance = dx * dx + dy * dy + dz * dz
                if (distance < bestDistance && distance <= tolerance * tolerance * 3f) {
                    best = j; bestDistance = distance
                }
            }
            if (best >= 0) {
                val b = vertices[best]
                val distanceFromCenter = (kotlin.math.abs(a[0] - centerX) + kotlin.math.abs(b[0] - centerX)) * 0.5f
                val y = (a[1] + b[1]) * 0.5f
                val z = (a[2] + b[2]) * 0.5f
                val sign = if (a[0] >= centerX) 1f else -1f
                result[i] = floatArrayOf(centerX + sign * distanceFromCenter, y, z)
                result[best] = floatArrayOf(centerX - sign * distanceFromCenter, y, z)
                paired[i] = true; paired[best] = true
            }
        }
        return copy(vertices = result)
    }

    companion object {
        fun parse(source: String): ObjDocument {
            val vertices = mutableListOf<FloatArray>()
            val uvs = mutableListOf<FloatArray>()
            val triangles = mutableListOf<IntArray>()
            val uvTriangles = mutableListOf<IntArray>()
            source.lineSequence().forEach { raw ->
                val line = raw.substringBefore('#').trim()
                if (line.isEmpty()) return@forEach
                val p = line.split(Regex("\\s+"))
                when (p[0]) {
                    "v" -> if (p.size >= 4) vertices += floatArrayOf(p[1].toFloat(), p[2].toFloat(), p[3].toFloat())
                    "vt" -> if (p.size >= 3) uvs += floatArrayOf(p[1].toFloat(), p[2].toFloat())
                    "f" -> if (p.size >= 4) {
                        val refs = p.drop(1).map { token ->
                            val fields = token.split('/')
                            fun resolve(s: String, count: Int): Int? {
                                if (s.isEmpty()) return null
                                val n = s.toInt()
                                return if (n > 0) n - 1 else count + n
                            }
                            val vertexIndex = resolve(fields[0], vertices.size) ?: -1
                            val uvIndex = if (fields.size > 1) (resolve(fields[1], uvs.size) ?: -1) else -1
                            vertexIndex to uvIndex
                        }
                        for (i in 1 until refs.size - 1) {
                            val tri = listOf(refs[0], refs[i], refs[i + 1])
                            require(tri.all { it.first in vertices.indices }) { "OBJ contém índice de vértice inválido." }
                            triangles += tri.map { it.first }.toIntArray()
                            uvTriangles += tri.map { it.second }.toIntArray()
                        }
                    }
                }
            }
            require(vertices.isNotEmpty()) { "OBJ não contém vértices." }
            require(triangles.isNotEmpty()) { "OBJ não contém faces." }
            return ObjDocument(vertices, uvs, triangles, uvTriangles)
        }
    }
}
