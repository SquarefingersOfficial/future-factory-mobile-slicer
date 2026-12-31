import { test } from 'node:test'
import assert from 'node:assert/strict'
import * as THREE from 'three'
import { featureEdges } from '../src/edges.js'

const key = (a) => {
  const out = []
  for (let i = 0; i < a.length; i += 6) {
    const p = [...a.slice(i, i + 3)].join(','), q = [...a.slice(i + 3, i + 6)].join(',')
    out.push(p < q ? `${p}|${q}` : `${q}|${p}`)
  }
  return out.sort()
}
const segments = (g) => key(g.getAttribute('position').array)

test('matches THREE.EdgesGeometry on closed and open meshes', () => {
  const box = new THREE.BoxGeometry(10, 20, 30, 3, 4, 5).toNonIndexed()
  const sphere = new THREE.SphereGeometry(10, 24, 16).toNonIndexed()
  const open = new THREE.PlaneGeometry(10, 10, 4, 4).toNonIndexed()
  for (const g of [box, sphere, open]) {
    assert.deepEqual(segments(featureEdges(g, 30)), segments(new THREE.EdgesGeometry(g, 30)))
  }
})

test('three faces on one edge (a book) do not break it', () => {
  const book = new THREE.BufferGeometry().setAttribute('position', new THREE.Float32BufferAttribute([
    0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, -1, 1,
  ], 3))
  assert.ok(featureEdges(book, 30).getAttribute('position').count > 0)
})

test('lineDistance matches LineSegments.computeLineDistances (cumulative, dashes run on across segments)', () => {
  const g = featureEdges(new THREE.BoxGeometry(2, 3, 4).toNonIndexed(), 30)
  const d = g.getAttribute('lineDistance').array
  const reference = new THREE.LineSegments(new THREE.BufferGeometry().setAttribute('position', g.getAttribute('position').clone()))
  reference.computeLineDistances()
  const r = reference.geometry.getAttribute('lineDistance').array
  assert.equal(d.length, r.length)
  for (let i = 0; i < d.length; i++) assert.ok(Math.abs(d[i] - r[i]) < 1e-4, `vertex ${i}: ${d[i]} vs ${r[i]}`)
})

test('over the triangle or segment budget there is no outline', () => {
  const box = new THREE.BoxGeometry(10, 10, 10).toNonIndexed()
  assert.equal(featureEdges(box, 30, 5), null)
  assert.equal(featureEdges(box, 30, 1e6, 3), null)
  assert.notEqual(featureEdges(box, 30), null)
})
