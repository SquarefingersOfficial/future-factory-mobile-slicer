// Pure geometry tests for lay on face: node web/test/geometry.test.mjs  (no dependencies)
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { adjacencyBuilder, buildAdjacency, fillRegionsBuilder, growRegion, triangleNormal } from '../src/geometry.js'

/** Axis aligned box as a triangle soup (12 triangles, outward normals). */
function box(w = 10, d = 20, h = 30) {
  const v = (x, y, z) => [x * w, y * d, z * h]
  const quads = [
    [v(0, 0, 0), v(0, 1, 0), v(1, 1, 0), v(1, 0, 0)], // bottom (-z)
    [v(0, 0, 1), v(1, 0, 1), v(1, 1, 1), v(0, 1, 1)], // top
    [v(0, 0, 0), v(1, 0, 0), v(1, 0, 1), v(0, 0, 1)], // front (-y)
    [v(0, 1, 0), v(0, 1, 1), v(1, 1, 1), v(1, 1, 0)], // back
    [v(0, 0, 0), v(0, 0, 1), v(0, 1, 1), v(0, 1, 0)], // left (-x)
    [v(1, 0, 0), v(1, 1, 0), v(1, 1, 1), v(1, 0, 1)], // right
  ]
  const out = []
  for (const [a, b, c, e] of quads) out.push(...a, ...b, ...c, ...a, ...c, ...e)
  return new Float32Array(out)
}

// Cube: every face is two triangles; the region of one triangle is exactly its face.
{
  const p = box()
  const nb = buildAdjacency(p)
  assert.equal(nb.length, 36)
  for (const n of nb) assert.ok(n >= 0, 'closed mesh: every edge has a neighbour')
  for (let face = 0; face < 6; face++) {
    for (const t of [face * 2, face * 2 + 1]) {
      const region = growRegion(p, nb, t)
      assert.deepEqual([...region.triangles].sort((a, b) => a - b), [face * 2, face * 2 + 1], `face ${face} seed ${t}`)
      assert.equal(region.boundary.length, 4, 'a square face has 4 boundary edges')
    }
  }
  const top = growRegion(p, nb, 2)
  const n = top.normal
  assert.ok(Math.abs(n[2] - 1) < 1e-6 && Math.abs(n[0]) < 1e-6, 'top normal is +z')
  assert.deepEqual(triangleNormal(p, 0).map((x) => Math.round(x)), [0, 0, -1])
}

// Faulty STL: half of the triangles are wound the wrong way. Adjacency still pairs them and the region of a face is the whole face
// (flipped and correct triangles are coplanar); the winding normal of a flipped seed points into the solid (the caller flips it to the viewer).
{
  const p = box()
  for (let t = 0; t < 12; t += 2) {
    // flip the first triangle of every face: swap vertices 1 and 2
    for (let k = 0; k < 3; k++) {
      const a = p[t * 9 + 3 + k]
      p[t * 9 + 3 + k] = p[t * 9 + 6 + k]
      p[t * 9 + 6 + k] = a
    }
  }
  const nb = buildAdjacency(p)
  for (const n of nb) assert.ok(n >= 0, 'flipped triangles still have neighbours')
  for (let face = 0; face < 6; face++) {
    for (const t of [face * 2, face * 2 + 1]) {
      const region = growRegion(p, nb, t)
      assert.deepEqual([...region.triangles].sort((a, b) => a - b), [face * 2, face * 2 + 1], `flipped face ${face} seed ${t}`)
    }
  }
  const flipped = growRegion(p, nb, 2) // top, first triangle flipped
  assert.ok(flipped.normal[2] < -0.99, 'the winding normal of the flipped top triangle points down (into the solid)')
}

// Flat grid with a ramp: the region stops where the normal leaves the 1 degree cone.
{
  const n = 20
  const out = []
  const z = (i) => (i >= 10 ? (i - 10) * 0.5 : 0) // plane, then a ramp of about 26 degrees
  for (let i = 0; i < n; i++) {
    for (let j = 0; j < n; j++) {
      const a = [i, j, z(i)], b = [i + 1, j, z(i + 1)], c = [i + 1, j + 1, z(i + 1)], d = [i, j + 1, z(i)]
      out.push(...a, ...b, ...c, ...a, ...c, ...d)
    }
  }
  const p = new Float32Array(out)
  const nb = buildAdjacency(p)
  const region = growRegion(p, nb, 0)
  assert.equal(region.triangles.length, 10 * n * 2, 'flat half only')
  assert.ok(region.triangles.every((t) => Math.max(p[t * 9], p[t * 9 + 3], p[t * 9 + 6]) <= 10))
  const capped = growRegion(p, nb, 0, 50)
  assert.equal(capped.capped, true)
  assert.ok(capped.triangles.length >= 50 && capped.triangles.length < 60)
}

// Gentle curve: neighbours differ by 0.5 degrees, but the region compares to the seed and stops after about 2 degrees.
{
  const segments = 200, step = (0.5 * Math.PI) / 180
  const out = []
  for (let i = 0; i < segments; i++) {
    const a0 = i * step, a1 = (i + 1) * step
    const p0 = [Math.sin(a0) * 100, 0, Math.cos(a0) * 100], p1 = [Math.sin(a1) * 100, 0, Math.cos(a1) * 100]
    const q0 = [p0[0], 10, p0[2]], q1 = [p1[0], 10, p1[2]]
    out.push(...p0, ...q0, ...q1, ...p0, ...q1, ...p1)
  }
  const p = new Float32Array(out)
  const nb = buildAdjacency(p)
  const region = growRegion(p, nb, 0)
  assert.ok(region.triangles.length <= 8, `curved region stays small (${region.triangles.length})`)
}

// Degenerate seed; -0 and +0 weld to one vertex.
{
  const p = new Float32Array([0, 0, 0, 1, 0, 0, 2, 0, 0, -0, 0, 0, 0, 1, 0, 1, 0, 0])
  assert.equal(growRegion(p, buildAdjacency(p), 0), null)
  const q = new Float32Array([0, 0, 0, 1, 0, 0, 0, 1, 0, -0, 0, -0, 0, 1, 0, 0, 1, 1])
  const nb = buildAdjacency(q)
  assert.equal(nb[2], 1, 'edge v2-v0 of triangle 0 pairs with triangle 1 across -0 / 0')
}

console.log('geometry tests ok')

// Painting AC38a, mac AC26: the areas are those of the engine's smart fill.
const soup = (...triangles) => new Float32Array(triangles.flat(2))
const filled = (positions, angle) => {
  const adjacency = adjacencyBuilder(positions, { oriented: true })
  adjacency.step(Infinity)
  const regions = fillRegionsBuilder(positions, adjacency.neighbours, angle)
  regions.step(Infinity)
  return regions
}
/** A strip of quads, each tilted [step] degrees more than the one before. */
const bent = (quads, step) => {
  const points = [[0, 0]]
  for (let i = 0; i < quads; i++) {
    const [x, z] = points[i]
    points.push([x + Math.cos((i * step * Math.PI) / 180), z + Math.sin((i * step * Math.PI) / 180)])
  }
  return soup(...Array.from({ length: quads }, (_, i) => {
    const [ax, az] = points[i], [bx, bz] = points[i + 1]
    return [
      [[ax, 0, az], [bx, 0, bz], [bx, 1, bz]],
      [[ax, 0, az], [bx, 1, bz], [ax, 1, az]],
    ]
  }).flat())
}

test('a fill area follows the angle from triangle to triangle, not from the first one', () => {
  const positions = bent(10, 5) // 45 degrees from end to end
  assert.equal(filled(positions, 6).regions, 1)
  assert.equal(filled(positions, 4).regions, 10)
  const areas = filled(positions, 4)
  assert.deepEqual([...areas.triangles(areas.labels[3])].sort(), [2, 3])
})

test('a triangle wound the wrong way is no part of the fill area, unlike in lay on face', () => {
  const positions = soup(
    [[0, 0, 0], [1, 0, 0], [1, 1, 0]],
    [[0, 0, 0], [0, 1, 0], [1, 1, 0]], // clockwise: normal down, shared edge runs the same way
  )
  assert.equal(filled(positions, 30).regions, 2)
  assert.equal(growRegion(positions, buildAdjacency(positions), 0).triangles.length, 2)
})

test('at 90 degrees the whole connected shell is one area', () => {
  const positions = soup(
    [[0, 0, 0], [1, 0, 0], [0, 1, 0]],
    [[1, 0, 0], [0, 0, 0], [0, 0, -1]],
    [[5, 0, 0], [6, 0, 0], [5, 1, 0]],
  )
  const areas = filled(positions, 90)
  assert.equal(areas.regions, 2)
  assert.equal(areas.labels[0], areas.labels[1])
})
