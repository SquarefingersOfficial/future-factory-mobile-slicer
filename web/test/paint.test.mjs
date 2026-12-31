import assert from 'node:assert/strict'
import { test } from 'node:test'
import { COLOR, COLOR_PALETTE, SEAM, SUPPORTS, TAP_PX, createRenderGate, createStepper, createTap, createFilledAreas, segmentSamples, triangleIndex, FILL_SAMPLE_PX, decodeBase64, modeIndexOf, modeNameOf, parseRender, slotColor } from '../src/paint.js'

function render(blocks) {
  const parts = []
  const u32 = (v) => { const b = new Uint8Array(4); new DataView(b.buffer).setUint32(0, v, true); parts.push(b) }
  const u16 = (v) => { const b = new Uint8Array(2); new DataView(b.buffer).setUint16(0, v, true); parts.push(b) }
  const u8 = (v) => parts.push(Uint8Array.of(v))
  u32(blocks.length)
  for (const block of blocks) {
    u8(block.mesh); u8(block.mode); u8(block.full ? 1 : 0); u32(block.chunks.length)
    for (const c of block.chunks) {
      u16(c.id); u8(c.groups.length)
      for (const g of c.groups) { u8(g.state); u32(g.soup.length / 9) }
      for (const g of c.groups) parts.push(new Uint8Array(Float32Array.from(g.soup).buffer))
    }
  }
  const out = new Uint8Array(parts.reduce((n, p) => n + p.length, 0))
  let at = 0
  for (const p of parts) { out.set(p, at); at += p.length }
  return out
}

test('parseRender reads blocks, chunks and the state groups (supports: enforcer 1, blocker 2)', () => {
  const tri = [0, 0, 0, 1, 0, 0, 0, 1, 0]
  const bytes = render([
    { mesh: 1, mode: 0, full: true, chunks: [{ id: 5, groups: [{ state: 1, soup: tri }, { state: 2, soup: [...tri, ...tri] }] }] },
    { mesh: 0, mode: 1, full: false, chunks: [{ id: 300, groups: [] }] },
  ])
  const blocks = parseRender(bytes)
  assert.equal(blocks.length, 2)
  assert.deepEqual([blocks[0].mesh, blocks[0].mode, blocks[0].full], [1, 0, true])
  assert.equal(blocks[0].chunks[0].id, 5)
  assert.deepEqual(blocks[0].chunks[0].groups.map((g) => [g.state, g.soup.length]), [[1, 9], [2, 18]])
  assert.deepEqual(Array.from(blocks[0].chunks[0].groups[0].soup), tri)
  assert.deepEqual([blocks[1].mesh, blocks[1].mode, blocks[1].full], [0, 1, false])
  assert.equal(blocks[1].chunks[0].id, 300)
  assert.equal(blocks[1].chunks[0].groups.length, 0, 'a chunk without groups removes it')
})

test('parseRender reads one group per painted colour state', () => {
  const a = [1, 2, 3, 4, 5, 6, 7, 8, 9]
  const b = [9, 8, 7, 6, 5, 4, 3, 2, 1]
  const bytes = render([{ mesh: 0, mode: 2, full: true, chunks: [{ id: 0, groups: [{ state: 3, soup: a }, { state: 24, soup: [...a, ...b] }, { state: 7, soup: b }] }, { id: 9, groups: [{ state: 1, soup: b }] }] }])
  const [block] = parseRender(bytes)
  assert.equal(block.mode, COLOR)
  assert.deepEqual(block.chunks[0].groups.map((g) => g.state), [3, 24, 7], 'groups keep the engine order')
  assert.deepEqual(Array.from(block.chunks[0].groups[1].soup), [...a, ...b])
  assert.deepEqual(Array.from(block.chunks[0].groups[2].soup), b)
  assert.deepEqual(Array.from(block.chunks[1].groups[0].soup), b, 'the next chunk reads from the right offset')
})

test('mode names and indices', () => {
  assert.equal(modeIndexOf('supports'), SUPPORTS)
  assert.equal(modeIndexOf('seam'), SEAM)
  assert.equal(modeIndexOf('color'), COLOR)
  assert.equal(modeNameOf(COLOR), 'color')
  assert.equal(COLOR_PALETTE.length, 24)
})

test('parseRender works on a view into a larger buffer (unaligned floats)', () => {
  const tri = [1, 2, 3, 4, 5, 6, 7, 8, 9]
  const inner = render([{ mesh: 0, mode: 0, full: false, chunks: [{ id: 1, groups: [{ state: 1, soup: tri }] }] }])
  const padded = new Uint8Array(inner.length + 3)
  padded.set(inner, 3)
  const blocks = parseRender(padded.subarray(3))
  assert.deepEqual(Array.from(blocks[0].chunks[0].groups[0].soup), tri)
})

test('decodeBase64 round trips', () => {
  const bytes = Uint8Array.of(0, 1, 2, 253, 254, 255)
  assert.deepEqual(Array.from(decodeBase64(Buffer.from(bytes).toString('base64'))), Array.from(bytes))
  assert.equal(decodeBase64('').length, 0)
})

test('the render gate applies the active epoch, waits for newer ones and drops older ones', () => {
  const gate = createRenderGate()
  assert.deepEqual(gate.push({ id: 1, epoch: 3 }), [], 'epoch 3 is not announced yet')
  assert.equal(gate.waiting, 1)
  assert.deepEqual(gate.activate(3).map((r) => r.id), [1])
  assert.deepEqual(gate.push({ id: 2, epoch: 3 }).map((r) => r.id), [2])
  assert.deepEqual(gate.push({ id: 3, epoch: 2 }), [], 'older: dropped')
  gate.push({ id: 4, epoch: 5 })
  assert.deepEqual(gate.activate(4), [], 'epoch 4 has nothing waiting; 5 stays')
  assert.equal(gate.waiting, 1)
  assert.deepEqual(gate.activate(5).map((r) => r.id), [4])
  gate.activate(-1)
  assert.deepEqual(gate.push({ id: 5, epoch: 5 }), [], 'no workspace: dropped')
})

test('the render gate takes several active epochs: the selected preview plus the colour preview of other objects (AC14)', () => {
  const gate = createRenderGate()
  gate.push({ id: 1, epoch: 3 })
  gate.push({ id: 2, epoch: 4 })
  assert.deepEqual(gate.activate([3, 4]).map((r) => r.id), [1, 2])
  assert.equal(gate.active, 4)
  assert.deepEqual(gate.push({ id: 3, epoch: 3 }).map((r) => r.id), [3], 'both epochs stay active')
  assert.deepEqual(gate.push({ id: 4, epoch: 4 }).map((r) => r.id), [4])
  assert.deepEqual(gate.activate([4]), [], 'epoch 3 left the scene')
  assert.deepEqual(gate.push({ id: 5, epoch: 3 }), [], 'older than the newest active epoch and not active: dropped')
  gate.push({ id: 6, epoch: 6 })
  assert.deepEqual(gate.activate([4, 6]).map((r) => r.id), [6])
  assert.deepEqual(gate.activate([]), [])
  assert.equal(gate.active, -1)
})

test('slotColor reads the project palette and falls back to the fixed one', () => {
  assert.equal(slotColor(['#112233', '#445566'], 2), '#445566')
  assert.equal(slotColor(['#112233'], 3), COLOR_PALETTE[2])
  assert.equal(slotColor(null, 1), COLOR_PALETTE[0])
})

test('the stepper keeps one step in flight and coalesces pointer moves', () => {
  const sent = []
  const stepper = createStepper((s) => sent.push(s))
  stepper.move({ first: true, x: 1 })
  assert.equal(sent.length, 1)
  assert.equal(sent[0].seq, 1)
  stepper.move({ first: false, x: 2 })
  stepper.move({ first: false, x: 3 })
  stepper.move({ first: false, x: 4 })
  assert.equal(sent.length, 1, 'waiting for the render')
  stepper.answered(99) // not the step in flight
  assert.equal(sent.length, 1)
  stepper.answered(1)
  assert.equal(sent.length, 2)
  assert.equal(sent[1].x, 4, 'the newest move only')
  assert.equal(sent[1].seq, 2)
  stepper.answered(2)
  assert.equal(sent.length, 2)
  assert.equal(stepper.inFlight, 0)
})

test('a coalesced step keeps the first flag of the stroke start', () => {
  const sent = []
  const stepper = createStepper((s) => sent.push(s))
  stepper.move({ first: false, x: 0 })
  stepper.move({ first: true, x: 1 }) // a new stroke while the old step is in flight
  stepper.move({ first: false, x: 2 })
  stepper.answered(1)
  assert.deepEqual([sent[1].x, sent[1].first], [2, true])
})

test('reset forgets the step in flight and the waiting one', () => {
  const sent = []
  const stepper = createStepper((s) => sent.push(s))
  stepper.move({ first: true })
  stepper.move({ first: false })
  stepper.reset()
  assert.equal(stepper.inFlight, 0)
  assert.equal(stepper.waiting, false)
  stepper.move({ first: true })
  assert.equal(sent.length, 2)
})

test('flush sends the waiting step at the end of a stroke', () => {
  const sent = []
  const stepper = createStepper((s) => sent.push(s))
  stepper.move({ first: true, x: 1 })
  stepper.move({ first: false, x: 2 })
  stepper.flush()
  assert.deepEqual(sent.map((s) => [s.x, s.seq]), [[1, 1], [2, 2]])
  stepper.flush()
  assert.equal(sent.length, 2, 'nothing waiting')
})

// Painting AC38: the Fill tool fills on the release of a tap only.
test('createTap: a press that stays put is a tap, wiggling within TAP_PX too', () => {
  const tap = createTap(100, 100)
  assert.equal(tap.isTap, true)
  tap.move(100 + TAP_PX - 1, 100)
  tap.move(100, 100)
  assert.equal(tap.isTap, true, 'coming back does not matter, only the furthest point')
})

test('createTap: a drag is no tap, and coming back does not make it one', () => {
  const tap = createTap(100, 100)
  tap.move(100 + TAP_PX + 1, 100)
  assert.equal(tap.isTap, false)
  tap.move(100, 100)
  assert.equal(tap.isTap, false)
})

test('createTap: a second finger or a cancelled pointer takes the tap back (the stray rule)', () => {
  const tap = createTap(10, 10)
  tap.drop()
  assert.equal(tap.isTap, false)
})

test('a move without movement is not sent: the engine would get a brush tube of no length', () => {
  const sent = []
  const stepper = createStepper((s) => sent.push(s))
  stepper.move({ first: true, x: 5, y: 5 })
  stepper.answered(1)
  stepper.move({ first: false, x: 5, y: 5 })
  assert.equal(sent.length, 1)
  assert.equal(stepper.inFlight, 0, 'the next real move goes out at once')
  stepper.move({ first: false, x: 6, y: 5 })
  stepper.move({ first: false, x: 7, y: 5 })
  stepper.move({ first: false, x: 6, y: 5 }) // back to where the step in flight is
  stepper.answered(2)
  assert.equal(sent.length, 2, 'coalesced back to the same point')
  assert.equal(stepper.inFlight, 0)
  stepper.move({ first: false, x: 7, y: 5 })
  stepper.move({ first: false, x: 7, y: 5 })
  stepper.flush()
  assert.equal(sent.length, 3, 'nor at the end of the stroke')
  stepper.reset()
  stepper.move({ first: true, x: 7, y: 5 })
  assert.equal(sent.length, 4, 'a new stroke may start where the last one ended')
})

// Painting AC38a: dragging with Fill fills every area the pointer passes over.
test('createTap: past TAP_PX the press is a drag, a dropped one is neither', () => {
  const press = createTap(0, 0)
  assert.equal(press.isDrag, false)
  press.move(TAP_PX + 1, 0)
  assert.equal(press.isDrag, true)
  press.drop()
  assert.equal(press.isDrag, false)
})

test('segmentSamples leaves no gap between two pointer events', () => {
  const points = segmentSamples(0, 0, 100, 0)
  assert.equal(points.length, Math.ceil(100 / FILL_SAMPLE_PX))
  assert.deepEqual(points.at(-1), [100, 0])
  let x = 0
  for (const [px] of points) {
    assert.ok(px - x <= FILL_SAMPLE_PX + 1e-9)
    x = px
  }
  assert.deepEqual(segmentSamples(5, 5, 5, 5), [[5, 5]])
})

test('an area is filled once per drag, per part', () => {
  const areas = createFilledAreas()
  assert.equal(areas.take(0, 7), true)
  assert.equal(areas.take(0, 7), false)
  assert.equal(areas.take(1, 7), true)
  assert.equal(areas.take(0, 8), true)
})

test('the stepper queues fill steps instead of coalescing them, and flush sends all of them', () => {
  const sent = []
  const stepper = createStepper((s) => sent.push(s))
  for (const x of [1, 2, 3]) stepper.move({ fill: true, first: x === 1, x, y: 0 })
  assert.equal(sent.length, 1)
  stepper.answered(1)
  assert.deepEqual(sent.map((s) => s.x), [1, 2])
  stepper.move({ fill: true, x: 4, y: 0 })
  stepper.flush()
  assert.deepEqual(sent.map((s) => s.x), [1, 2, 3, 4])
  assert.equal(stepper.waiting, false)
})

test('unstick goes on with the queued fills, reset drops them', () => {
  const sent = []
  const stepper = createStepper((s) => sent.push(s))
  for (const x of [1, 2, 3]) stepper.move({ fill: true, x, y: 0 })
  stepper.unstick()
  assert.deepEqual(sent.map((s) => s.x), [1, 2])
  stepper.reset()
  stepper.answered(2)
  stepper.flush()
  assert.equal(sent.length, 2)
})

// mac AC26: the highlight draws the triangles of one area out of the model's vertices.
test('triangleIndex lists the three vertices of each triangle of the area', () => {
  const into = new Uint32Array(12)
  assert.equal(triangleIndex(Int32Array.of(2, 0), into), 6)
  assert.deepEqual([...into.subarray(0, 6)], [6, 7, 8, 0, 1, 2])
})
