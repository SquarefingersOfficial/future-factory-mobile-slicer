// node web/test/camera.test.mjs
import assert from 'node:assert/strict'
import { fitDistance, focusDistance, needsRefocus, reframeDistance, FOCUS_FILL, FOCUS_ZOOM_FACTOR } from '../src/camera.js'

const tanV = Math.tan((45 * Math.PI) / 360), tanH = tanV * 0.4
const free = { radius: 20, tanV, tanH, freeV: 0.4, freeH: 0.92 }

{
  // The limiting axis decides (portrait phone: width).
  const d = fitDistance(free)
  assert.ok(Math.abs(d * tanH * free.freeH * FOCUS_FILL - 20) < 1e-9)
  assert.ok(Math.abs(fitDistance({ ...free, tanH: 10 }) - 20 / (FOCUS_FILL * tanV * 0.4)) < 1e-9)
}
assert.equal(FOCUS_FILL, 0.7)
assert.equal(FOCUS_ZOOM_FACTOR, 0.35)
// Zoom in a bit: 35 % of the way, never past the fit.
assert.ok(Math.abs(focusDistance({ current: 400, fit: 200 }) - 330) < 1e-9)
// Does not fit: zoom out to the fit.
assert.equal(focusDistance({ current: 100, fit: 250 }), 250)
assert.equal(focusDistance({ current: 100, fit: 100 }), 100)

const insets = { top: 0.15, bottom: 0.5, left: 0.04, right: 0.04 }
// Free area centre y = (bottom - top) = 0.35 NDC.
assert.equal(needsRefocus({ ndcX: 0, ndcY: 0.35, ndcRadius: 0.2, insets }), false, 'centred: stay')
assert.equal(needsRefocus({ ndcX: 0, ndcY: 0.2, ndcRadius: 0.1, insets }), false, 'a little off: stay')
assert.equal(needsRefocus({ ndcX: 0, ndcY: -0.3, ndcRadius: 0.1, insets }), true, 'behind the sheet')
assert.equal(needsRefocus({ ndcX: 0, ndcY: 0.1, ndcRadius: 0.25, insets }), true, 'edge under the sheet')
assert.equal(needsRefocus({ ndcX: 0.8, ndcY: 0.35, ndcRadius: 0.1, insets }), true, 'far to the side')
// Reframe after a scale: out to the fit when it no longer fits, in a bit when small, else keep the distance.
assert.equal(reframeDistance({ current: 100, fit: 180 }), 180, 'grew past the view: zoom out')
assert.equal(reframeDistance({ current: 100, fit: 80 }), 100, 'still fits, not small: keep distance')
assert.ok(Math.abs(reframeDistance({ current: 100, fit: 40 }) - 79) < 1e-9, 'became small: 35 % of the way in')
console.log('camera tests ok')
