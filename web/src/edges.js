import * as THREE from 'three'

/** Above this many triangles in one part the outline is skipped (the selection tint still shows). */
export const OUTLINE_MAX_TRIANGLES = 1_000_000
/** A part with more feature edges than this is too noisy to outline usefully; skipped as well. */
export const OUTLINE_MAX_SEGMENTS = 300_000

/** Mixes two int32 into a well spread hash. */
const mix = (a, b) => {
  let h = Math.imul(a, 0x9e3779b1) ^ Math.imul(b, 0x85ebca6b)
  h ^= h >>> 15
  return Math.imul(h, 0x2c1b3c6d) ^ (h >>> 13)
}

const pow2 = (n) => 1 << Math.max(10, Math.ceil(Math.log2(Math.max(n, 1))))

/**
 * Open-addressing hash of numeric (exact double) keys to int32 values, in typed arrays: a Map of millions of entries costs ~10x the
 * memory and is slow on a phone. Keys are non-negative integers below 2^53; value -1 is "no value".
 */
class IntMap {
  constructor(capacity = 1 << 16) {
    this.alloc(capacity)
    this.size = 0
  }

  alloc(capacity) {
    this.mask = capacity - 1
    this.keys = new Float64Array(capacity).fill(-1)
    this.values = new Int32Array(capacity)
    this.hashes = new Int32Array(capacity) // kept for rehashing
  }

  /** Slot of [key] (existing or the empty one it would take); [hash] is a well mixed int32 of the key's parts (see [mix]). */
  slot(key, hash) {
    const keys = this.keys, mask = this.mask
    let i = hash & mask
    while (keys[i] !== -1 && keys[i] !== key) i = (i + 1) & mask
    return i
  }

  /** Inserts [key] with [value] when absent. Returns the slot. */
  put(key, hash, value) {
    if ((this.size + 1) * 4 > (this.mask + 1) * 3) this.grow() // load factor 0.75
    const i = this.slot(key, hash)
    if (this.keys[i] === -1) {
      this.keys[i] = key
      this.values[i] = value
      this.hashes[i] = hash
      this.size++
    }
    return i
  }

  grow() {
    const oldKeys = this.keys, oldValues = this.values, oldHashes = this.hashes
    this.alloc((this.mask + 1) * 2)
    for (let j = 0; j < oldKeys.length; j++) {
      if (oldKeys[j] === -1) continue
      const i = this.slot(oldKeys[j], oldHashes[j])
      this.keys[i] = oldKeys[j]
      this.values[i] = oldValues[j]
      this.hashes[i] = oldHashes[j]
    }
  }
}

/**
 * Feature edges of a non-indexed triangle mesh (STL): edges whose two faces meet at more than [thresholdDeg], plus open edges.
 * Same result as THREE.EdgesGeometry, without its per-edge string keys: those allocate millions of strings on a large mesh and push
 * the iOS WebContent process over its memory limit (selecting a high-poly multi-part object crashed the canvas). Vertices are welded
 * on a 0.01 mm grid with numeric keys in typed-array hashes; the output is a growable Float32Array.
 *
 * Returns a LineSegments geometry with `position` and `lineDistance` (so the dashed material needs no computeLineDistances), or null
 * when the mesh is over [maxTriangles] or has more than [maxSegments] feature edges (no useful outline; nothing is allocated for it).
 */
export function featureEdges(geometry, thresholdDeg = 30, maxTriangles = OUTLINE_MAX_TRIANGLES, maxSegments = OUTLINE_MAX_SEGMENTS) {
  const arrays = featureEdgeArrays(geometry.getAttribute('position').array, geometry.getIndex()?.array ?? null, thresholdDeg, maxTriangles, maxSegments)
  if (!arrays) return null
  const edges = new THREE.BufferGeometry()
  edges.setAttribute('position', new THREE.BufferAttribute(arrays.position, 3))
  edges.setAttribute('lineDistance', new THREE.BufferAttribute(arrays.lineDistance, 1))
  return edges
}

/** True when a part with this many position values is over the triangle budget (no outline; nothing worth computing). */
export const overTriangleBudget = (positionArray, indexArray, maxTriangles = OUTLINE_MAX_TRIANGLES) =>
  (indexArray ? indexArray.length / 3 : positionArray.length / 9) > maxTriangles

/**
 * The typed-array part of [featureEdges] (no three.js geometry, so it also runs in the edges worker): `{ position, lineDistance }` or null.
 * [indexArray] is the geometry's index array, or null for a non-indexed mesh.
 */
export function featureEdgeArrays(p, indexArray, thresholdDeg = 30, maxTriangles = OUTLINE_MAX_TRIANGLES, maxSegments = OUTLINE_MAX_SEGMENTS) {
  const index = indexArray
  const triCount = index ? index.length / 3 : p.length / 9
  if (triCount > maxTriangles) return null
  const corner = (t, k) => (index ? index[t * 3 + k] : t * 3 + k)

  // Weld: grid key per corner -> vertex id. 0.01 mm over +-1000 mm = 2e5 cells per axis; 2e5^3 < 2^53, so the key is exact.
  const Q = 100, OFF = 1000, N = 200001
  const ids = new IntMap(pow2(triCount)) // closed meshes have ~triCount / 2 vertices
  const vid = new Int32Array(triCount * 3)
  for (let t = 0; t < triCount; t++) {
    for (let k = 0; k < 3; k++) {
      const c = corner(t, k), o = c * 3
      const qx = Math.round((p[o] + OFF) * Q), qy = Math.round((p[o + 1] + OFF) * Q), qz = Math.round((p[o + 2] + OFF) * Q)
      const slot = ids.put((qx * N + qy) * N + qz, mix(mix(qx, qy), qz), ids.size)
      vid[t * 3 + k] = ids.values[slot]
    }
  }
  const vertexCount = ids.size

  // Face normals.
  const normals = new Float32Array(triCount * 3)
  const a = new THREE.Vector3(), b = new THREE.Vector3(), c = new THREE.Vector3()
  for (let t = 0; t < triCount; t++) {
    const i0 = corner(t, 0) * 3, i1 = corner(t, 1) * 3, i2 = corner(t, 2) * 3
    a.set(p[i0], p[i0 + 1], p[i0 + 2]); b.set(p[i1], p[i1 + 1], p[i1 + 2]); c.set(p[i2], p[i2 + 1], p[i2 + 2])
    c.sub(b); a.sub(b); c.cross(a).normalize()
    normals[t * 3] = c.x; normals[t * 3 + 1] = c.y; normals[t * 3 + 2] = c.z
  }

  // Pair each edge with its first face; on the second face compare normals. Unpaired edges are open boundaries and are drawn too.
  const cos = Math.cos(THREE.MathUtils.DEG2RAD * thresholdDeg)
  const edgeMap = new IntMap(pow2(triCount * 2)) // ~1.5 * triCount edges // edge key -> face * 3 + k of its first face; -1 once paired
  let out = new Float32Array(3 * 2 * 1024)
  let segments = 0
  const push = (t, k) => {
    if (segments >= maxSegments) return false
    if ((segments + 1) * 6 > out.length) {
      const bigger = new Float32Array(out.length * 2)
      bigger.set(out)
      out = bigger
    }
    const o0 = corner(t, k) * 3, o1 = corner(t, (k + 1) % 3) * 3, o = segments * 6
    out[o] = p[o0]; out[o + 1] = p[o0 + 1]; out[o + 2] = p[o0 + 2]
    out[o + 3] = p[o1]; out[o + 4] = p[o1 + 1]; out[o + 5] = p[o1 + 2]
    segments++
    return true
  }
  for (let t = 0; t < triCount; t++) {
    for (let k = 0; k < 3; k++) {
      const v0 = vid[t * 3 + k], v1 = vid[t * 3 + (k + 1) % 3]
      if (v0 === v1) continue // degenerate
      const key = v0 < v1 ? v0 * vertexCount + v1 : v1 * vertexCount + v0
      const slot = edgeMap.put(key, mix(v0 < v1 ? v0 : v1, v0 < v1 ? v1 : v0), t * 3 + k)
      const first = edgeMap.values[slot]
      if (first === t * 3 + k) continue // new edge: our own value was stored
      if (first < 0) { edgeMap.values[slot] = t * 3 + k; continue } // third face on a paired edge: open again, as with a Map
      edgeMap.values[slot] = -1
      const f = (first / 3) | 0
      const dot = normals[f * 3] * normals[t * 3] + normals[f * 3 + 1] * normals[t * 3 + 1] + normals[f * 3 + 2] * normals[t * 3 + 2]
      if (dot <= cos && !push(t, k)) return null
    }
  }
  for (let i = 0; i <= edgeMap.mask; i++) {
    const value = edgeMap.values[i]
    if (edgeMap.keys[i] !== -1 && value >= 0 && !push((value / 3) | 0, value % 3)) return null
  }

  const distance = new Float32Array(segments * 2)
  // Cumulative like LineSegments.computeLineDistances: the dash pattern runs on across segments (high-poly edges are shorter than a dash).
  for (let s = 0, total = 0; s < segments; s++) {
    const o = s * 6
    distance[s * 2] = total
    total += Math.hypot(out[o + 3] - out[o], out[o + 4] - out[o + 1], out[o + 5] - out[o + 2])
    distance[s * 2 + 1] = total
  }
  return { position: out.slice(0, segments * 6), lineDistance: distance }
}

/**
 * Worker side of the edges precompute (edges.worker.js): [data] is `{ id, position, index }`; returns the reply and the buffers to
 * transfer. `position` / `lineDistance` are null when the part is over a budget.
 */
export function handleEdgesMessage(data) {
  const arrays = featureEdgeArrays(data.position, data.index ?? null, 30)
  if (!arrays) return { message: { id: data.id, position: null, lineDistance: null }, transfer: [] }
  return { message: { id: data.id, ...arrays }, transfer: [arrays.position.buffer, arrays.lineDistance.buffer] }
}
