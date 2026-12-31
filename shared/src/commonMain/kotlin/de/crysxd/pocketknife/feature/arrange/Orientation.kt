package de.crysxd.pocketknife.feature.arrange

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** 3x3 rotation / scale matrix, row major. */
class Mat3(val m: DoubleArray) {
    operator fun times(o: Mat3): Mat3 {
        val r = DoubleArray(9)
        for (i in 0..2) for (j in 0..2) {
            var s = 0.0
            for (k in 0..2) s += m[i * 3 + k] * o.m[k * 3 + j]
            r[i * 3 + j] = s
        }
        return Mat3(r)
    }

    fun apply(x: Double, y: Double, z: Double): DoubleArray = doubleArrayOf(
        m[0] * x + m[1] * y + m[2] * z,
        m[3] * x + m[4] * y + m[5] * z,
        m[6] * x + m[7] * y + m[8] * z,
    )

    fun scaledColumns(sx: Double, sy: Double, sz: Double): Mat3 = Mat3(
        doubleArrayOf(m[0] * sx, m[1] * sy, m[2] * sz, m[3] * sx, m[4] * sy, m[5] * sz, m[6] * sx, m[7] * sy, m[8] * sz),
    )

    companion object {
        val Identity = Mat3(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0))
    }
}

/**
 * Rotations as Orca stores them in 3MF / `ModelInstance`: Euler angles in degrees, matrix = Rz * Ry * Rx (x applied first),
 * applied after the scale: world = position + R * S * mesh.
 */
object Orientation {
    private const val DEG = PI / 180.0

    fun fromEuler(rx: Double, ry: Double, rz: Double): Mat3 = rotation(2, rz) * rotation(1, ry) * rotation(0, rx)

    fun fromEuler(angles: List<Double>): Mat3 = fromEuler(angles[0], angles[1], angles[2])

    /** Rotation by [degrees] about the world axis [axis] (0 = X, 1 = Y, 2 = Z). */
    fun rotation(axis: Int, degrees: Double): Mat3 {
        val c = cos(degrees * DEG)
        val s = sin(degrees * DEG)
        return Mat3(
            when (axis) {
                0 -> doubleArrayOf(1.0, 0.0, 0.0, 0.0, c, -s, 0.0, s, c)
                1 -> doubleArrayOf(c, 0.0, s, 0.0, 1.0, 0.0, -s, 0.0, c)
                else -> doubleArrayOf(c, -s, 0.0, s, c, 0.0, 0.0, 0.0, 1.0)
            },
        )
    }

    /** Euler angles (x, y, z in degrees) of a rotation matrix: y in -90..90, x and z in (-180, 180]. */
    fun toEuler(r: Mat3): List<Double> {
        val m = r.m
        val sy = (-m[6]).coerceIn(-1.0, 1.0)
        val ry = asin(sy)
        val rx: Double
        val rz: Double
        if (abs(sy) < 0.999999) {
            rx = atan2(m[7], m[8])
            rz = atan2(m[3], m[0])
        } else {
            // Gimbal lock: only x -/+ z is defined; put it all on z.
            rx = 0.0
            rz = atan2(-m[1], m[4])
        }
        return listOf(clean(rx / DEG), clean(ry / DEG), clean(rz / DEG))
    }

    /** Minimal rotation taking the unit-ish vector [from] onto [to]. */
    fun between(from: DoubleArray, to: DoubleArray): Mat3 {
        val a = normalize(from)
        val b = normalize(to)
        val dot = (a[0] * b[0] + a[1] * b[1] + a[2] * b[2]).coerceIn(-1.0, 1.0)
        if (dot > 1 - 1e-12) return Mat3.Identity
        var axis = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        if (dot < -1 + 1e-12) {
            // Opposite: any axis perpendicular to a.
            axis = if (abs(a[0]) < 0.9) doubleArrayOf(0.0, a[2], -a[1]) else doubleArrayOf(-a[2], 0.0, a[0])
        }
        return axisAngle(normalize(axis), acos(dot))
    }

    private fun axisAngle(u: DoubleArray, radians: Double): Mat3 {
        val c = cos(radians)
        val s = sin(radians)
        val t = 1 - c
        val (x, y, z) = u
        return Mat3(
            doubleArrayOf(
                t * x * x + c, t * x * y - s * z, t * x * z + s * y,
                t * x * y + s * z, t * y * y + c, t * y * z - s * x,
                t * x * z - s * y, t * y * z + s * x, t * z * z + c,
            ),
        )
    }

    private fun normalize(v: DoubleArray): DoubleArray {
        val len = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        return if (len < 1e-15) doubleArrayOf(0.0, 0.0, 1.0) else doubleArrayOf(v[0] / len, v[1] / len, v[2] / len)
    }

    /** Wraps [degrees] into (-180, 180] and removes float noise. */
    fun wrap(degrees: Double): Double {
        var d = degrees % 360.0
        if (d > 180.0) d -= 360.0
        if (d <= -180.0) d += 360.0
        return clean(d)
    }

    private fun clean(degrees: Double): Double {
        val rounded = kotlin.math.round(degrees * 1e6) / 1e6
        return if (abs(rounded) < 1e-6) 0.0 else rounded
    }
}
