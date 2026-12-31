// Page options from the URL + the toolpath helpers that work without CPU segment arrays: node web/test/options.test.mjs
import assert from 'node:assert/strict'
import * as THREE from 'three'
import { parseOptions } from '../src/options.js'
import { createToolpathMesh, setVisibleMoves, moveEnd, layerCutZ, movesBox, toolpathBounds } from '../src/toolpaths.js'

assert.deepEqual(parseOptions(''), { smoothEdges: true, debug: false })
assert.deepEqual(parseOptions('?aa=0'), { smoothEdges: false, debug: false })
assert.deepEqual(parseOptions('?aa=0&debug=1'), { smoothEdges: false, debug: true })
assert.deepEqual(parseOptions('?debug=1'), { smoothEdges: true, debug: true })
assert.equal(parseOptions('?aa=1').smoothEdges, true)

const segments = new Float32Array([0, 0, 0.2, 10, 0, 0.2, 10, 0, 0.2, 10, 5, 0.2, 1, 1, 0.4, 2, 3, 0.4])
const mesh = createToolpathMesh({
  segments, sizes: new Float32Array([0.4, 0.2, 0.4, 0.2, 0.4, 0.2]), colors: new Uint8Array(9), always: new Uint8Array(3).fill(0),
  tools: new Uint8Array(3), count: 3,
})
assert.ok(mesh.userData.segments === undefined)
const p = new THREE.Vector3()
assert.deepEqual(moveEnd(mesh, 1, p).toArray(), [10, 5, Math.fround(0.2)])
assert.ok(Math.abs(layerCutZ(mesh, 2) - 0.2) < 1e-6)
assert.ok(toolpathBounds(mesh).containsPoint(new THREE.Vector3(10, 5, Math.fround(0.2))))
assert.ok(movesBox(mesh, 1, 3).containsPoint(new THREE.Vector3(10, 5, Math.fround(0.2))))

// The upload callback drops the arrays of segments and sizes, but not the colours (recolouring rewrites them).
mesh.userData.buffers.segments.onUploadCallback()
mesh.userData.buffers.sizes.onUploadCallback()
mesh.userData.buffers.colors.onUploadCallback()
assert.equal(mesh.userData.buffers.segments.array.length, 0)
assert.equal(mesh.userData.buffers.sizes.array.length, 0)
assert.ok(mesh.userData.buffers.colors.array)
// A layer window makes new attributes on the freed buffers (they read the array type).
setVisibleMoves(mesh, 3, 1, null)
assert.equal(mesh.geometry.instanceCount, 2)
console.log('options tests ok')
