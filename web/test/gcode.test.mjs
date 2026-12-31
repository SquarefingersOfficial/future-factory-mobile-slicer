// G-code parser tests: node web/test/gcode.test.mjs  (no dependencies)
import assert from 'node:assert/strict'
import { ARC_TOLERANCE, parseGcode, parseNumber } from '../src/gcode.js'

const enc = (s) => new TextEncoder().encode(s)

// Numbers from bytes.
assert.equal(parseNumber(enc('12.5'), 0, 4), 12.5)
assert.equal(parseNumber(enc('-0.25'), 0, 5), -0.25)
assert.equal(parseNumber(enc('.5'), 0, 2), 0.5)
assert.ok(Number.isNaN(parseNumber(enc('x'), 0, 1)))

// Layers, roles, travels dropped, always-shown roles flagged (preview-performance AC5).
{
  const p = parseGcode([
    'M83',
    ';LAYER_CHANGE',
    'G1 Z0.2',
    ';TYPE:Skirt',
    ';WIDTH:0.5',
    'G1 X10 Y0 E1',
    'G0 X20 Y20',
    ';TYPE:Outer wall',
    'G1 X30 Y20 E1',
    ';LAYER_CHANGE',
    'G1 Z0.4',
    'G1 X30 Y30 E1',
  ].join('\n'))
  assert.equal(p.count, 3)
  assert.deepEqual(p.layerEnds, [2, 3])
  assert.deepEqual(Array.from(p.always), [1, 0, 0])
  assert.equal(p.alwaysCount, 1)
  assert.deepEqual(p.roles.map((r) => r.name), ['Skirt', 'Outer wall'])
  assert.equal(p.sizes[0], 0.5)
  assert.deepEqual(Array.from(p.segments.subarray(6, 12)).map((v) => Math.round(v * 10) / 10), [20, 20, 0.2, 30, 20, 0.2])
}

// AC9: collinear extrusion moves merge; a corner, a travel or a role change starts a new move.
{
  const p = parseGcode([
    'M83',
    ';TYPE:Outer wall',
    'G1 Z0.2',
    'G1 X1 Y0 E1',
    'G1 X2 Y0.01 E1', // 0.01 off the line X0..X3: merges
    'G1 X3 Y0 E1',
    'G1 X3 Y5 E1', // corner
    'G0 X10 Y10', // travel
    'G1 X11 Y10 E1',
    ';TYPE:Inner wall',
    'G1 X12 Y10 E1', // same line, other role
  ].join('\n'))
  assert.equal(p.count, 4)
  assert.deepEqual(Array.from(p.segments.subarray(0, 6)).map((v) => Math.round(v * 100) / 100), [0, 0, 0.2, 3, 0, 0.2])
}

// A joint too far from the merged line keeps the moves apart.
{
  const p = parseGcode('M83\nG1 Z0.2\nG1 X1 Y0 E1\nG1 X2 Y0.2 E1\n')
  assert.equal(p.count, 2)
}

// Absolute E: a retract / unretract pair is not an extrusion; Bambu dialect markers.
{
  const p = parseGcode([
    'M82',
    '; CHANGE_LAYER',
    '; FEATURE: Support',
    '; LINE_WIDTH: 0.42',
    'G1 Z0.2',
    'G1 X5 Y0 E1',
    'G1 E0.2',
    'G1 X5 Y5 E0.2',
    'G1 X0 Y5 E1.5',
  ].join('\n'))
  assert.equal(p.count, 2)
  assert.equal(p.alwaysCount, 2)
  assert.equal(Math.round(p.sizes[0] * 100) / 100, 0.42)
}


// Multi-color AC29: the tool of every move (T<n>), layer Z (;Z: / ; Z_HEIGHT:), implausible T numbers ignored.
{
  const p = parseGcode([
    'M83',
    ';LAYER_CHANGE',
    ';Z:0.2',
    'G1 X10 Y0 E1',
    'T1 S1 L0 D0',
    'G1 X20 Y0 E1',
    'T255',
    'G1 X30 Y0 E1',
    '; CHANGE_LAYER',
    '; Z_HEIGHT: 0.4',
    'T0',
    'G1 Z0.4',
    'G1 X30 Y10 E1',
    '; CHANGE_LAYER',
    'G1 X30 Y20 Z0.6 E1',
  ].join('\n'))
  assert.deepEqual(Array.from(p.tools), [0, 1, 0, 0])
  assert.deepEqual(p.toolsUsed, [0, 1])
  assert.deepEqual(p.layerZ, [0.2, 0.4, 0.6])
}

// Arc fitting: G2 / G3 follow the arc (not one straight line from start to end), within ARC_TOLERANCE.
{
  const moves = (p) => Array.from({ length: p.count }, (_, m) => Array.from(p.segments.subarray(m * 6, m * 6 + 6)))
  const onArc = (p, cx, cy, radius) => {
    for (const [x0, y0, , x1, y1] of moves(p)) {
      assert.ok(Math.abs(Math.hypot(x0 - cx, y0 - cy) - radius) < 1e-3)
      assert.ok(Math.abs(Math.hypot(x1 - cx, y1 - cy) - radius) < 1e-3)
      // The middle of each segment is at most ARC_TOLERANCE inside the arc.
      assert.ok(radius - Math.hypot((x0 + x1) / 2 - cx, (y0 + y1) / 2 - cy) <= ARC_TOLERANCE + 1e-6)
    }
  }
  // Half circle CCW (G3) around (10, 0), radius 10: from (0, 0) via (10, -10) to (20, 0).
  const ccw = parseGcode('M83\n;TYPE:Outer wall\nG1 Z0.2\nG1 X0 Y0\nG3 X20 Y0 I10 J0 E1\n')
  assert.ok(ccw.count > 10)
  onArc(ccw, 10, 0, 10)
  assert.ok(moves(ccw).every(([, y0, , , y1]) => y0 <= 1e-6 && y1 <= 1e-6)) // CCW from the left: below the centre
  const last = moves(ccw)[ccw.count - 1]
  assert.deepEqual([last[3], last[4]].map((v) => Math.round(v * 1000) / 1000), [20, 0])
  // The same half circle clockwise (G2) goes over the top.
  const cw = parseGcode('M83\nG1 Z0.2\nG1 X0 Y0\nG2 X20 Y0 I10 J0 E1\n')
  onArc(cw, 10, 0, 10)
  assert.ok(moves(cw).every(([, y0, , , y1]) => y0 >= -1e-6 && y1 >= -1e-6))
  // Full circle (same start and end), R form, quarter arc in Bambu dialect (absolute E), travel arcs dropped.
  const full = parseGcode('M83\nG1 Z0.2\nG1 X5 Y0\nG2 X5 Y0 I-5 J0 E3\n')
  onArc(full, 0, 0, 5)
  assert.ok(full.count > 20)
  const r = parseGcode('M83\nG1 Z0.2\nG1 X0 Y0\nG2 X10 Y10 R10 E1\n') // < half a turn: centre (10, 0)
  onArc(r, 10, 0, 10)
  const big = parseGcode('M83\nG1 Z0.2\nG1 X0 Y0\nG2 X10 Y10 R-10 E1\n') // > half a turn: centre (0, 10)
  onArc(big, 0, 10, 10)
  const travel = parseGcode('M82\nG92 E1\nG1 Z0.2\nG1 X0 Y0\nG2 X20 Y0 I10 J0\nG1 X20 Y5 E2\n')
  assert.equal(travel.count, 1)
  assert.deepEqual(Array.from(travel.segments.subarray(0, 2)), [20, 0])
}

console.log('gcode tests passed')
