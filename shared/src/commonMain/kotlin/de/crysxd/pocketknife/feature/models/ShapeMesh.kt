package de.crysxd.pocketknife.feature.models

import de.crysxd.pocketknife.core.Files
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import okio.Buffer

/**
 * The basic shapes as binary STL (built-in models spec AC4): watertight, outward normals by vertex order (counter-clockwise seen from
 * outside; the stored facet normals are zero), standing on Z = 0. Shared vertices are the same array, so they are bit-identical.
 */
internal object ShapeMesh {
    const val SEGMENTS = 128
    const val TUBE_SEGMENTS = 64

    fun write(model: HandyModel, path: String) {
        val triangles = triangles(model)
        val buffer = Buffer()
        buffer.write(ByteArray(80))
        buffer.writeIntLe(triangles.size)
        triangles.forEach { triangle ->
            repeat(3) { buffer.writeIntLe(0) }
            triangle.forEach { vertex -> vertex.forEach { buffer.writeIntLe(it.toRawBits()) } }
            buffer.writeShortLe(0)
        }
        Files.writeBytes(path, buffer.readByteArray())
    }

    private fun triangles(model: HandyModel): List<List<FloatArray>> = when (model) {
        HandyModel.Cube -> box(edge = 20f)
        HandyModel.Cylinder -> cylinder(radius = 10f, height = 20f)
        HandyModel.Cone -> cone(radius = 10f, height = 20f)
        HandyModel.Disc -> cylinder(radius = 25f, height = 3f)
        HandyModel.Torus -> torus(majorRadius = 15f, minorRadius = 5f)
        HandyModel.Benchy, HandyModel.VoronCube, HandyModel.FdmTest, HandyModel.OrcaCube, HandyModel.ToleranceTest, HandyModel.StringHell ->
            error("$model is a bundled file")
    }

    private fun vertex(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)

    private fun box(edge: Float): List<List<FloatArray>> {
        val v = listOf(
            vertex(0f, 0f, 0f), vertex(edge, 0f, 0f), vertex(edge, edge, 0f), vertex(0f, edge, 0f),
            vertex(0f, 0f, edge), vertex(edge, 0f, edge), vertex(edge, edge, edge), vertex(0f, edge, edge),
        )
        return listOf(
            intArrayOf(0, 2, 1), intArrayOf(0, 3, 2), intArrayOf(4, 5, 6), intArrayOf(4, 6, 7),
            intArrayOf(0, 1, 5), intArrayOf(0, 5, 4), intArrayOf(1, 2, 6), intArrayOf(1, 6, 5),
            intArrayOf(2, 3, 7), intArrayOf(2, 7, 6), intArrayOf(3, 0, 4), intArrayOf(3, 4, 7),
        ).map { face -> face.map { v[it] } }
    }

    private fun ring(radius: Float, z: Float): List<FloatArray> = List(SEGMENTS) { i ->
        val angle = 2.0 * PI * i / SEGMENTS
        vertex((radius * cos(angle)).toFloat(), (radius * sin(angle)).toFloat(), z)
    }

    private fun cylinder(radius: Float, height: Float): List<List<FloatArray>> {
        val bottom = ring(radius = radius, z = 0f)
        val top = ring(radius = radius, z = height)
        val bottomCenter = vertex(0f, 0f, 0f)
        val topCenter = vertex(0f, 0f, height)
        return (0 until SEGMENTS).flatMap { i ->
            val j = (i + 1) % SEGMENTS
            listOf(
                listOf(bottomCenter, bottom[j], bottom[i]),
                listOf(topCenter, top[i], top[j]),
                listOf(bottom[i], bottom[j], top[j]),
                listOf(bottom[i], top[j], top[i]),
            )
        }
    }

    private fun cone(radius: Float, height: Float): List<List<FloatArray>> {
        val base = ring(radius = radius, z = 0f)
        val center = vertex(0f, 0f, 0f)
        val apex = vertex(0f, 0f, height)
        return (0 until SEGMENTS).flatMap { i ->
            val j = (i + 1) % SEGMENTS
            listOf(listOf(center, base[j], base[i]), listOf(base[i], base[j], apex))
        }
    }

    /** Lies flat: the tube's lowest ring touches Z = 0. */
    private fun torus(majorRadius: Float, minorRadius: Float): List<List<FloatArray>> {
        val rings = List(SEGMENTS) { i ->
            val around = 2.0 * PI * i / SEGMENTS
            List(TUBE_SEGMENTS) { j ->
                val tube = 2.0 * PI * j / TUBE_SEGMENTS
                val radius = majorRadius + minorRadius * cos(tube)
                vertex((radius * cos(around)).toFloat(), (radius * sin(around)).toFloat(), (minorRadius + minorRadius * sin(tube)).toFloat())
            }
        }
        return (0 until SEGMENTS).flatMap { i ->
            val next = rings[(i + 1) % SEGMENTS]
            (0 until TUBE_SEGMENTS).flatMap { j ->
                val k = (j + 1) % TUBE_SEGMENTS
                listOf(listOf(rings[i][j], next[j], next[k]), listOf(rings[i][j], next[k], rings[i][k]))
            }
        }
    }
}
