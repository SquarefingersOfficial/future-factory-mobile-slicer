// Pure mesh helpers for lay on face (arrange-objects AC20): triangle adjacency and coplanar region growth.
// Meshes are non-indexed triangle soups as STLLoader produces them: positions = Float32Array, 9 floats per triangle.
// No three.js here so it runs under node (web/test/geometry.test.mjs).

const COS_TOLERANCE = Math.cos((1 * Math.PI) / 180)
/** A region never grows past this many triangles (work cap; ~15 ms per 250k triangles on the Android emulator). */
export const REGION_CAP = 1000000

const nextPow2 = (n) => 2 ** Math.ceil(Math.log2(Math.max(n, 2)))

/**
 * Resumable adjacency build of a triangle soup: for triangle t and edge e (0: v0-v1, 1: v1-v2, 2: v2-v0) `neighbours[3 * t + e]` is
 * the triangle on the other side of that edge, or -1 (open edge). Vertices are welded by exact position; non-manifold edges
 * (3+ triangles) pair the first two only. Two open-addressing hash passes, no per-vertex objects. `step(ms)` works for about
 * [ms] milliseconds (the page does it in idle slices so the UI keeps running), `done` flips when `neighbours` is complete.
 *
 * With [oriented] edges pair as the slicing engine pairs them (libslic3r its_face_neighbors): only with an edge running the other way,
 * and a non-manifold edge pairs each triangle with the earliest free partner.
 */
export function adjacencyBuilder(positions, { oriented = false } = {}) {
  const triangles = Math.floor(positions.length / 9)
  const count = triangles * 3
  const scratch = new Float32Array(3)
  const bits = new Uint32Array(scratch.buffer)
  const welded = new Int32Array(count)
  const size = nextPow2(count * 2)
  const mask = size - 1
  const table = new Int32Array(size).fill(-1)
  const neighbours = new Int32Array(count).fill(-1)
  const edges = new Int32Array(size).fill(-1)
  const CHUNK = 2048
  let phase = 0 // 0 weld vertices, 1 pair edges
  let cursor = 0

  function weld(i) {
    // + 0 turns -0 into 0 so both hash and compare the same.
    const x = positions[i * 3] + 0, y = positions[i * 3 + 1] + 0, z = positions[i * 3 + 2] + 0
    scratch[0] = x
    scratch[1] = y
    scratch[2] = z
    let h = (Math.imul(bits[0], 0x9e3779b1) ^ Math.imul(bits[1], 0x85ebca77) ^ Math.imul(bits[2], 0xc2b2ae3d)) >>> 0
    h = (h ^ (h >>> 15)) & mask
    for (;;) {
      const other = table[h]
      if (other < 0) {
        table[h] = i
        welded[i] = i
        return
      }
      if (positions[other * 3] === x && positions[other * 3 + 1] === y && positions[other * 3 + 2] === z) {
        welded[i] = other
        return
      }
      h = (h + 1) & mask
    }
  }

  /** Free half-edges stay in the table in the order they came in, so the earliest one with the opposite direction is met first. */
  function pairOpposite(t) {
    for (let e = 0; e < 3; e++) {
      const half = t * 3 + e
      const a = welded[half], b = welded[t * 3 + ((e + 1) % 3)]
      if (a === b) continue
      let h = (Math.imul(a < b ? a : b, 0x9e3779b1) ^ Math.imul(a < b ? b : a, 0x85ebca77)) >>> 0
      h = (h ^ (h >>> 15)) & mask
      for (;;) {
        const other = edges[h]
        if (other < 0) {
          edges[h] = half
          break
        }
        const face = Math.floor(other / 3)
        if (face !== t && neighbours[other] < 0 && welded[other] === b && welded[face * 3 + ((other % 3) + 1) % 3] === a) {
          neighbours[half] = face
          neighbours[other] = t
          break
        }
        h = (h + 1) & mask
      }
    }
  }

  function pair(t) {
    for (let e = 0; e < 3; e++) {
      const half = t * 3 + e
      const a = welded[half], b = welded[t * 3 + ((e + 1) % 3)]
      if (a === b) continue // degenerate edge
      const lo = a < b ? a : b, hi = a < b ? b : a
      let h = (Math.imul(lo, 0x9e3779b1) ^ Math.imul(hi, 0x85ebca77)) >>> 0
      h = (h ^ (h >>> 15)) & mask
      for (;;) {
        const other = edges[h]
        if (other < 0) {
          edges[h] = half
          break
        }
        const oa = welded[other], ob = welded[Math.floor(other / 3) * 3 + ((other % 3) + 1) % 3]
        if ((oa === lo && ob === hi) || (oa === hi && ob === lo)) {
          if (neighbours[half] < 0 && neighbours[other] < 0) {
            neighbours[half] = Math.floor(other / 3)
            neighbours[other] = t
          }
          break
        }
        h = (h + 1) & mask
      }
    }
  }

  const builder = {
    done: count === 0,
    neighbours,
    step(ms) {
      const end = performance.now() + ms
      while (!builder.done) {
        if (phase === 0) {
          const to = Math.min(cursor + CHUNK, count)
          for (; cursor < to; cursor++) weld(cursor)
          if (cursor >= count) {
            phase = 1
            cursor = 0
          }
        } else {
          const to = Math.min(cursor + CHUNK, triangles)
          if (oriented) for (; cursor < to; cursor++) pairOpposite(cursor)
          else for (; cursor < to; cursor++) pair(cursor)
          if (cursor >= triangles) builder.done = true
        }
        if (performance.now() >= end) break
      }
      return builder.done
    },
  }
  return builder
}

/** Adjacency in one go (tests, small meshes). */
export function buildAdjacency(positions) {
  const builder = adjacencyBuilder(positions)
  builder.step(Infinity)
  return builder.neighbours
}

/** The engine's tolerance on the cosine of the fill angle (libslic3r EPSILON). */
const FILL_EPSILON = 1e-4

/**
 * The areas the Fill tool fills (painting AC38a, mac AC26), for every triangle of a soup at once: the engine's rule
 * (TriangleSelector::seed_fill_select_triangles) takes a neighbour when the angle between it and the triangle it is reached from is at
 * most [angleDeg] (0..90), whatever is painted there. The rule holds both ways, so the areas are the connected pieces under it and
 * moving inside one costs nothing. [neighbours] = an `oriented` adjacency. Resumable like it: `step(ms)` until `done`; then
 * `labels[t]` is the area of triangle t and `triangles(label)` its triangles.
 */
export function fillRegionsBuilder(positions, neighbours, angleDeg) {
  const count = Math.floor(positions.length / 9)
  const limit = Math.cos((Math.min(90, Math.max(0, angleDeg)) * Math.PI) / 180) - FILL_EPSILON
  const normals = new Float32Array(count * 3)
  const labels = new Int32Array(count).fill(-1)
  const order = new Int32Array(count) // the triangles area by area; also the queue of the area being grown
  const starts = []
  const CHUNK = 4096
  let normalCursor = 0
  let head = 0
  let tail = 0
  let seed = 0

  function grow(t) {
    const label = starts.length - 1
    for (let e = 0; e < 3; e++) {
      const n = neighbours[t * 3 + e]
      if (n < 0 || labels[n] >= 0) continue
      const cos = normals[t * 3] * normals[n * 3] + normals[t * 3 + 1] * normals[n * 3 + 1] + normals[t * 3 + 2] * normals[n * 3 + 2]
      if (Math.min(1, Math.max(0, cos)) >= limit) {
        labels[n] = label
        order[tail++] = n
      }
    }
  }

  const builder = {
    done: count === 0,
    labels,
    step(ms) {
      const end = performance.now() + ms
      while (!builder.done) {
        if (normalCursor < count) {
          for (const to = Math.min(normalCursor + CHUNK, count); normalCursor < to; normalCursor++) {
            const normal = triangleNormal(positions, normalCursor)
            if (normal) normals.set(normal, normalCursor * 3) // a degenerate triangle keeps the zero vector, as in the engine
          }
        } else {
          for (let i = 0; i < CHUNK && !builder.done; i++) {
            if (head < tail) {
              grow(order[head++])
            } else {
              while (seed < count && labels[seed] >= 0) seed++
              if (seed >= count) {
                builder.done = true
              } else {
                labels[seed] = starts.length
                starts.push(tail)
                order[tail++] = seed
              }
            }
          }
        }
        if (performance.now() >= end) break
      }
      return builder.done
    },
    /** The triangles of area [label] (only once `done`). */
    triangles: (label) => order.subarray(starts[label], starts[label + 1] ?? count),
    get regions() {
      return starts.length
    },
  }
  return builder
}

/** Unit normal of triangle [t] (right-hand rule, outward for STL) or null for a degenerate triangle. */
export function triangleNormal(positions, t) {
  const o = t * 9
  const ax = positions[o + 3] - positions[o], ay = positions[o + 4] - positions[o + 1], az = positions[o + 5] - positions[o + 2]
  const bx = positions[o + 6] - positions[o], by = positions[o + 7] - positions[o + 1], bz = positions[o + 8] - positions[o + 2]
  const x = ay * bz - az * by, y = az * bx - ax * bz, z = ax * by - ay * bx
  const length = Math.hypot(x, y, z)
  return length > 1e-12 ? [x / length, y / length, z / length] : null
}

/**
 * Coplanar region around triangle [seed]: connected triangles whose normal is within 1 degree of the seed's normal, in either direction
 * (flipped triangles of a faulty STL count; compared to the seed, so a gentle curve cannot drift). The returned normal is the seed's winding
 * normal: the caller points it at the viewer. Returns { triangles: number[], normal, boundary: number[] (half-edge ids 3 * t + e that
 * border the outside), capped } or null for a degenerate seed. */
export function growRegion(positions, neighbours, seed, cap = REGION_CAP) {
  const normal = triangleNormal(positions, seed)
  if (!normal) return null
  const triangles = Math.floor(positions.length / 9)
  const state = new Uint8Array(triangles) // 1 in region, 2 looked at and rejected
  const region = []
  const stack = [seed]
  state[seed] = 1
  let capped = false
  while (stack.length > 0) {
    const t = stack.pop()
    region.push(t)
    for (let e = 0; e < 3; e++) {
      const n = neighbours[t * 3 + e]
      if (n < 0 || state[n] !== 0) continue
      const m = triangleNormal(positions, n)
      // Coplanar, whichever way the triangle is wound: faulty STLs mix flipped and correct triangles, and a flipped one lies in the same plane.
      if (m && Math.abs(m[0] * normal[0] + m[1] * normal[1] + m[2] * normal[2]) >= COS_TOLERANCE) {
        if (region.length + stack.length >= cap) {
          capped = true
          continue
        }
        state[n] = 1
        stack.push(n)
      } else {
        state[n] = 2
      }
    }
  }
  const boundary = []
  for (const t of region) {
    for (let e = 0; e < 3; e++) {
      const n = neighbours[t * 3 + e]
      if (n < 0 || state[n] !== 1) boundary.push(t * 3 + e)
    }
  }
  return { triangles: region, normal, boundary, capped, contains: (t) => state[t] === 1 }
}

// ---- Selection footprint (2D) --------------------------------------------------------------------
// Pure helpers so the footprint can follow an animated object every frame (web/test/footprint.test.mjs). Points are flat xy / xyz arrays.

let scratchPoints = new Float64Array(0)
let scratchOrder = new Uint32Array(0)
let scratchChain = new Float64Array(0)
const edges = new Float64Array(32)

/**
 * Projects the mesh-space points [hull] (xyz triples) with a three.js column-major 4x4 matrix [e] to the XY plane, into [out] (x y pairs,
 * length >= 2 * count). Returns [out].
 */
export function projectXY(hull, count, e, out) {
  const e0 = e[0], e1 = e[1], e4 = e[4], e5 = e[5], e8 = e[8], e9 = e[9], e12 = e[12], e13 = e[13]
  for (let i = 0, j = 0, k = 0; i < count; i++, j += 3, k += 2) {
    const x = hull[j], y = hull[j + 1], z = hull[j + 2]
    out[k] = e0 * x + e4 * y + e8 * z + e12
    out[k + 1] = e1 * x + e5 * y + e9 * z + e13
  }
  return out
}

/**
 * Convex hull (counter-clockwise, no collinear points) of the [n] points in [xy] (x y pairs). Points strictly inside the octagon of the
 * extremes along 8 directions are dropped first (O(n), leaves a few percent of a 10k point hull), then monotone chain on the rest.
 * Writes the hull into [out] (length >= 2 * n + 2), returns the number of hull points. Reuses module scratch buffers.
 */
export function convexHull2D(xy, n, out) {
  if (n === 0) return 0
  if (scratchPoints.length < n * 2) {
    scratchPoints = new Float64Array(n * 2)
    scratchOrder = new Uint32Array(n)
    scratchChain = new Float64Array(n * 2 + 4)
  }
  // Extremes along +x, +x+y, +y, -x+y, -x, -x-y, -y, +x-y (counter-clockwise).
  let i0 = 0, i1 = 0, i2 = 0, i3 = 0, i4 = 0, i5 = 0, i6 = 0, i7 = 0
  let b0 = -Infinity, b1 = -Infinity, b2 = -Infinity, b3 = -Infinity, b4 = -Infinity, b5 = -Infinity, b6 = -Infinity, b7 = -Infinity
  for (let i = 0, k = 0; i < n; i++, k += 2) {
    const x = xy[k], y = xy[k + 1]
    if (x > b0) { b0 = x; i0 = i }
    if (x + y > b1) { b1 = x + y; i1 = i }
    if (y > b2) { b2 = y; i2 = i }
    if (y - x > b3) { b3 = y - x; i3 = i }
    if (-x > b4) { b4 = -x; i4 = i }
    if (-x - y > b5) { b5 = -x - y; i5 = i }
    if (-y > b6) { b6 = -y; i6 = i }
    if (x - y > b7) { b7 = x - y; i7 = i }
  }
  // Octagon edges as origin + direction; a point strictly left of every edge is strictly inside.
  const ex = [i0, i1, i2, i3, i4, i5, i6, i7]
  let e = 0
  for (let k = 0; k < 8; k++) {
    if (e > 0 && ex[e - 1] === ex[k]) continue
    ex[e++] = ex[k]
  }
  while (e > 1 && ex[0] === ex[e - 1]) e--
  const filter = e >= 3
  for (let k = 0; k < e; k++) {
    const a = ex[k] * 2, b = ex[(k + 1) % e] * 2
    edges[k * 4] = xy[a]
    edges[k * 4 + 1] = xy[a + 1]
    edges[k * 4 + 2] = xy[b] - xy[a]
    edges[k * 4 + 3] = xy[b + 1] - xy[a + 1]
  }
  let m = 0
  for (let i = 0, k = 0; i < n; i++, k += 2) {
    const x = xy[k], y = xy[k + 1]
    let inside = filter
    for (let j = 0; inside && j < e * 4; j += 4) {
      if (edges[j + 2] * (y - edges[j + 1]) - edges[j + 3] * (x - edges[j]) <= 0) inside = false
    }
    if (inside) continue
    scratchPoints[m * 2] = x
    scratchPoints[m * 2 + 1] = y
    scratchOrder[m] = m
    m++
  }
  const p = scratchPoints
  scratchOrder.subarray(0, m).sort((a, b) => p[a * 2] - p[b * 2] || p[a * 2 + 1] - p[b * 2 + 1])
  // Drop exact duplicates (neighbours after sorting).
  let u = 0
  for (let i = 0; i < m; i++) {
    if (u > 0 && p[scratchOrder[i] * 2] === p[scratchOrder[u - 1] * 2] && p[scratchOrder[i] * 2 + 1] === p[scratchOrder[u - 1] * 2 + 1]) continue
    scratchOrder[u++] = scratchOrder[i]
  }
  m = u
  const order = scratchOrder
  if (m < 3) {
    for (let i = 0; i < m; i++) { out[i * 2] = p[order[i] * 2]; out[i * 2 + 1] = p[order[i] * 2 + 1] }
    return m
  }
  const chain = scratchChain
  let k = 0
  const cross = (o, a, x, y) => (chain[a * 2] - chain[o * 2]) * (y - chain[o * 2 + 1]) - (chain[a * 2 + 1] - chain[o * 2 + 1]) * (x - chain[o * 2])
  for (let i = 0; i < m; i++) {
    const x = p[order[i] * 2], y = p[order[i] * 2 + 1]
    while (k >= 2 && cross(k - 2, k - 1, x, y) <= 0) k--
    chain[k * 2] = x
    chain[k * 2 + 1] = y
    k++
  }
  const lower = k + 1
  for (let i = m - 2; i >= 0; i--) {
    const x = p[order[i] * 2], y = p[order[i] * 2 + 1]
    while (k >= lower && cross(k - 2, k - 1, x, y) <= 0) k--
    chain[k * 2] = x
    chain[k * 2 + 1] = y
    k++
  }
  k-- // last point repeats the first
  for (let i = 0; i < k * 2; i++) out[i] = chain[i]
  return k
}

/** Counter-clockwise convex polygon [pts] (x y pairs, [n] points) pushed outwards by [d] (miter, clamped), into [out] (length >= 2 * n). */
export function growPolygonFlat(pts, n, d, out) {
  for (let i = 0; i < n; i++) {
    const a = ((i + n - 1) % n) * 2, p = i * 2, b = ((i + 1) % n) * 2
    let dx = pts[p] - pts[a], dy = pts[p + 1] - pts[a + 1]
    let l = Math.hypot(dx, dy) || 1
    const n1x = dy / l, n1y = -dx / l // outward for counter-clockwise
    dx = pts[b] - pts[p]
    dy = pts[b + 1] - pts[p + 1]
    l = Math.hypot(dx, dy) || 1
    const n2x = dy / l, n2y = -dx / l
    const k = d / Math.max(0.3, 1 + n1x * n2x + n1y * n2y)
    out[p] = pts[p] + (n1x + n2x) * k
    out[p + 1] = pts[p + 1] + (n1y + n2y) * k
  }
  return out
}
