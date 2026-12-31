// Ghost cube bob timing: node web/test/ghost.test.mjs
import assert from 'node:assert/strict'
import { bobPhase, GHOST_PERIOD_MS } from '../src/ghost.js'

assert.equal(bobPhase(0), 0)
assert.ok(Math.abs(bobPhase(GHOST_PERIOD_MS / 2) - 1) < 1e-9)
assert.ok(Math.abs(bobPhase(GHOST_PERIOD_MS)) < 1e-9)
const quarter = bobPhase(GHOST_PERIOD_MS / 4)
assert.ok(quarter > 0.45 && quarter < 0.55)
console.log('ghost.test ok')
