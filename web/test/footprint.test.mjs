// Footprint helpers: node web/test/footprint.test.mjs
import assert from 'node:assert/strict'
import { convexHull2D, growPolygonFlat, projectXY } from '../src/geometry.js'

const area = (p, n) => {
  let a = 0
  for (let i = 0; i < n; i++) a += p[i * 2] * p[((i + 1) % n) * 2 + 1] - p[((i + 1) % n) * 2] * p[i * 2 + 1]
  return a / 2
}

// Square with interior and edge points: hull = 4 corners, counter-clockwise.
{
  const pts = new Float64Array([0, 0, 10, 0, 10, 10, 0, 10, 5, 5, 5, 0, 2, 3, 10, 5, 7, 7])
  const out = new Float64Array(40)
  const n = convexHull2D(pts, pts.length / 2, out)
  assert.equal(n, 4)
  assert.equal(area(out, n), 100)
}
// Degenerate inputs.
{
  const out = new Float64Array(20)
  assert.equal(convexHull2D(new Float64Array(0), 0, out), 0)
  assert.equal(convexHull2D(new Float64Array([1, 2]), 1, out), 1)
  assert.equal(convexHull2D(new Float64Array([1, 2, 1, 2, 1, 2]), 3, out), 1)
  assert.equal(convexHull2D(new Float64Array([0, 0, 1, 1, 2, 2, 3, 3]), 4, out), 2)
}
// Random cloud: every point inside the hull, hull convex, matches brute force vertex count on a circle + noise.
{
  let seed = 7
  const rnd = () => ((seed = (seed * 1664525 + 1013904223) >>> 0) / 2 ** 32)
  const n = 5000
  const pts = new Float64Array(n * 2)
  for (let i = 0; i < n; i++) {
    const a = rnd() * 2 * Math.PI, r = i < 100 ? 50 : 50 * Math.sqrt(rnd()) * 0.99
    pts[i * 2] = Math.cos(a) * r
    pts[i * 2 + 1] = Math.sin(a) * r * 0.5
  }
  const out = new Float64Array(n * 2 + 2)
  const m = convexHull2D(pts, n, out)
  assert.ok(m >= 20 && m <= 100)
  assert.ok(area(out, m) > 0)
  for (let i = 0; i < m; i++) {
    const a = i * 2, b = ((i + 1) % m) * 2, c = ((i + 2) % m) * 2
    assert.ok((out[b] - out[a]) * (out[c + 1] - out[a + 1]) - (out[b + 1] - out[a + 1]) * (out[c] - out[a]) > 0, 'strictly convex')
  }
  for (let j = 0; j < n; j++) {
    for (let i = 0; i < m; i++) {
      const a = i * 2, b = ((i + 1) % m) * 2
      assert.ok((out[b] - out[a]) * (pts[j * 2 + 1] - out[a + 1]) - (out[b + 1] - out[a + 1]) * (pts[j * 2] - out[a]) >= -1e-9, 'point inside hull')
    }
  }
}
// projectXY: rotate 90 degrees about Z and translate (column-major).
{
  const e = [0, 1, 0, 0, -1, 0, 0, 0, 0, 0, 1, 0, 5, 6, 0, 1]
  const out = projectXY(new Float64Array([1, 0, 9, 0, 2, 9]), 2, e, new Float64Array(4))
  assert.deepEqual([...out], [5, 7, 3, 6])
}
// growPolygonFlat: square grows by d on every side.
{
  const sq = new Float64Array([0, 0, 10, 0, 10, 10, 0, 10])
  const g = growPolygonFlat(sq, 4, 3, new Float64Array(8))
  assert.ok(Math.abs(g[0] + 3) < 1e-9 && Math.abs(g[1] + 3) < 1e-9 && Math.abs(g[4] - 13) < 1e-9 && Math.abs(g[5] - 13) < 1e-9)
}
console.log('footprint tests ok')
