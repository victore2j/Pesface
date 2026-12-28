package com.pesfacestudio

data class ObjMesh(val positions: FloatArray, val texCoords: FloatArray) {
    val vertexCount get() = positions.size / 3
    val triangleCount get() = positions.size / 9

    companion object {
        fun parse(source: String): ObjMesh {
            val vertices = mutableListOf<FloatArray>()
            val uvs = mutableListOf<FloatArray>()
            val outPositions = mutableListOf<Float>()
            val outUvs = mutableListOf<Float>()
            source.lineSequence().forEach { raw ->
                val line = raw.substringBefore("#").trim()
                if (line.isEmpty()) return@forEach
                val parts = line.split(Regex("\\s+"))
                when (parts[0]) {
                    "v" -> if (parts.size >= 4)
                        vertices.add(floatArrayOf(parts[1].toFloat(), parts[2].toFloat(), parts[3].toFloat()))
                    "vt" -> if (parts.size >= 3)
                        uvs.add(floatArrayOf(parts[1].toFloat(), parts[2].toFloat()))
                    "f" -> if (parts.size >= 4) {
                        val refs = parts.drop(1).map { token ->
                            val fields = token.split("/")
                            val vi = fields[0].toInt().let { if (it > 0) it - 1 else vertices.size + it }
                            val ti = fields.getOrNull(1)?.takeIf { it.isNotEmpty() }?.toInt()?.let {
                                if (it > 0) it - 1 else uvs.size + it
                            } ?: -1
                            vi to ti
                        }
                        for (i in 1 until refs.size - 1) {
                            listOf(refs[0], refs[i], refs[i + 1]).forEach { (vi, ti) ->
                                require(vi in vertices.indices) { "Índice de vértice OBJ inválido: $vi" }
                                val v = vertices[vi]
                                outPositions.add(v[0]); outPositions.add(v[1]); outPositions.add(v[2])
                                val uv = uvs.getOrNull(ti)
                                if (uv != null) { outUvs.add(uv[0]); outUvs.add(1f - uv[1]) }
                                else { outUvs.add(0f); outUvs.add(0f) }
                            }
                        }
                    }
                }
            }
            require(outPositions.isNotEmpty()) { "OBJ sem faces válidas." }
            val p = outPositions.toFloatArray()
            normalize(p)
            return ObjMesh(p, outUvs.toFloatArray())
        }

        private fun normalize(a: FloatArray) {
            var minX = Float.POSITIVE_INFINITY; var minY = minX; var minZ = minX
            var maxX = Float.NEGATIVE_INFINITY; var maxY = maxX; var maxZ = maxX
            for (i in a.indices step 3) {
                minX = minOf(minX, a[i]); maxX = maxOf(maxX, a[i])
                minY = minOf(minY, a[i+1]); maxY = maxOf(maxY, a[i+1])
                minZ = minOf(minZ, a[i+2]); maxZ = maxOf(maxZ, a[i+2])
            }
            val cx = (minX + maxX)/2f; val cy = (minY + maxY)/2f; val cz = (minZ + maxZ)/2f
            val scale = 1.8f / maxOf(maxX-minX, maxY-minY, maxZ-minZ, 0.0001f)
            for (i in a.indices step 3) {
                a[i] = (a[i]-cx)*scale; a[i+1] = (a[i+1]-cy)*scale; a[i+2] = (a[i+2]-cz)*scale
            }
        }
    }
}
