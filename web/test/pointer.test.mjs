import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import * as THREE from 'three'
import { buttonBit, createPanGate, createPinchGate, panDepth, screenPan, isSecondButton, opensMenu, orbitMode, pointerAction, pressTravel, releasedWhileOthersHeld, wheelDeltaForScale } from '../src/pointer.js'

const LEFT = 0
const MIDDLE = 1
const RIGHT = 2
const plate = {}
const paintOn = { painting: true, onModel: true }
const paintOff = { painting: true, onModel: false }
const fillOn = { painting: true, fillTool: true, onModel: true }
const fillOff = { painting: true, fillTool: true, onModel: false }

// [what, input, action, menu]
const table = [
  ['AC1 left outside painting is the one-finger path', { button: LEFT, ...plate }, 'plate', false],
  ['AC1 shift + left stays one finger', { button: LEFT, shiftKey: true }, 'plate', false],
  ['AC2 right turns', { button: RIGHT }, 'turn', true],
  ['AC2 middle pans', { button: MIDDLE }, 'pan', false],
  ['AC2 shift + right pans', { button: RIGHT, shiftKey: true }, 'pan', false],
  ['AC2 ctrl + left is a right click', { button: LEFT, ctrlKey: true }, 'turn', true],
  ['AC2 ctrl + shift + left pans', { button: LEFT, ctrlKey: true, shiftKey: true }, 'pan', false],
  ['AC4 left on the model paints', { button: LEFT, ...paintOn }, 'paint', false],
  ['AC5 left beside the model turns', { button: LEFT, ...paintOff }, 'turn', false],
  ['AC6 right on the model turns', { button: RIGHT, ...paintOn }, 'turn', true],
  ['AC6 middle on the model pans', { button: MIDDLE, ...paintOn }, 'pan', false],
  ['AC6 shift + right on the model pans', { button: RIGHT, shiftKey: true, ...paintOn }, 'pan', false],
  ['AC6 ctrl + left on the model never paints', { button: LEFT, ctrlKey: true, ...paintOn }, 'turn', true],
  ['AC7 space + left on the model turns', { button: LEFT, spaceHeld: true, ...paintOn }, 'turn', false],
  ['AC7 space + left beside the model turns', { button: LEFT, spaceHeld: true, ...paintOff }, 'turn', false],
  ['AC7 space + left on the plate turns', { button: LEFT, spaceHeld: true }, 'turn', false],
  ['AC10 fill: left on the model may fill', { button: LEFT, ...fillOn }, 'fill', false],
  ['AC10 fill: left beside the model turns', { button: LEFT, ...fillOff }, 'turn', false],
  ['AC10 fill: right never fills', { button: RIGHT, ...fillOn }, 'turn', true],
  ['a fourth button does nothing', { button: 3, ...paintOn }, 'ignore', false],
]

for (const [what, input, action, menu] of table) {
  test(what, () => assert.deepEqual(pointerAction({ pointerType: 'mouse', ...input }), { action, menu }))
}

test('AC13 touch and pen keep their own handling, whatever the button or hit', () => {
  for (const pointerType of ['touch', 'pen']) {
    for (const [, input] of table) assert.equal(pointerAction({ pointerType, ...input }).action, 'finger')
  }
})

test('AC2 OrbitControls mapping: a held modifier swaps rotate and pan there, so the mapping is swapped back', () => {
  assert.equal(orbitMode('turn'), 'rotate')
  assert.equal(orbitMode('plate'), 'rotate')
  assert.equal(orbitMode('pan'), 'pan')
  assert.equal(orbitMode('turn', { ctrlKey: true }), 'pan')
  assert.equal(orbitMode('plate', { shiftKey: true }), 'pan')
  assert.equal(orbitMode('plate', { metaKey: true }), 'pan')
  assert.equal(orbitMode('pan', { shiftKey: true }), 'rotate')
})

test('AC8 a second button is ignored, a press whose release got lost is not', () => {
  const press = { button: LEFT, bit: buttonBit(LEFT) }
  assert.equal(isSecondButton(press, { button: RIGHT, buttons: 3 }), true)
  assert.equal(isSecondButton(press, { button: MIDDLE, buttons: 5 }), true)
  assert.equal(isSecondButton(press, { button: LEFT, buttons: 1 }), false)
  assert.equal(isSecondButton(press, { button: RIGHT, buttons: 2 }), false)
})

test('AC8 the stroke ends when its button is let go, even with another one held', () => {
  const press = { button: LEFT, bit: buttonBit(LEFT) }
  assert.equal(releasedWhileOthersHeld(press, 3), false)
  assert.equal(releasedWhileOthersHeld(press, 1), false)
  assert.equal(releasedWhileOthersHeld(press, 2), true)
  assert.equal(releasedWhileOthersHeld(press, 0), false)
  assert.deepEqual([0, 1, 2].map(buttonBit), [1, 4, 2])
})

test('AC3 a trackpad pinch zooms by the change of its scale; a touch pinch is left alone', () => {
  const gate = createPinchGate()
  assert.equal(gate.start(false), true)
  assert.equal(gate.change(2), 2)
  assert.equal(gate.change(1), 0.5)
  assert.equal(gate.blocksWheel(true), true)
  assert.equal(gate.blocksWheel(false), false)
  gate.end()
  assert.equal(gate.change(2), null)
  assert.equal(gate.blocksWheel(true), false)
  assert.equal(gate.start(true), false)
  assert.equal(gate.change(2), null)
  assert.equal(gate.blocksWheel(true), false)
})

test('AC3 the wheel delta of a pinch factor gives that zoom in OrbitControls', () => {
  const distanceScale = (delta, speed) => (delta < 0 ? 0.95 ** (speed * Math.abs(delta * 0.01)) : 1 / 0.95 ** (speed * Math.abs(delta * 0.01)))
  for (const factor of [0.5, 0.9, 1.1, 2]) {
    assert.ok(Math.abs(distanceScale(wheelDeltaForScale(factor, 1.6), 1.6) - 1 / factor) < 1e-9, String(factor))
  }
})

test('AC19 a right click opens the menu, a right drag does not, also when it ends where it began', () => {
  const press = { menu: true, x: 100, y: 100 }
  assert.equal(opensMenu(press, 100, 100, 10), true)
  assert.equal(opensMenu(press, 106, 108, 10), true)
  assert.equal(opensMenu(press, 111, 100, 10), false)
  const dragged = { ...press, travel: pressTravel(press, 160, 100) }
  assert.equal(opensMenu(dragged, 100, 100, 10), false)
})

test('AC19 only the right button (or ctrl + click) asks for a menu; touch and pen never do', () => {
  assert.equal(pointerAction({ pointerType: 'mouse', button: RIGHT }).menu, true)
  assert.equal(pointerAction({ pointerType: 'mouse', button: LEFT }).menu, false)
  assert.equal(pointerAction({ pointerType: 'mouse', button: MIDDLE }).menu, false)
  assert.equal(pointerAction({ pointerType: 'touch', button: LEFT }).menu, false)
  assert.equal(pointerAction({ pointerType: 'pen', button: RIGHT }).menu, false)
  assert.equal(opensMenu({ menu: false, x: 0, y: 0 }, 0, 0, 10), false)
})

// mac spec AC3: a trackpad scroll moves the view 1:1
test('AC3 a point under the pointer stays under it while the view is panned', () => {
  const width = 1000, height = 700
  const camera = new THREE.PerspectiveCamera(35, width / height, 1, 10000)
  camera.position.set(120, -300, 260)
  camera.up.set(0, 0, 1)
  camera.lookAt(0, 0, 0)
  camera.updateMatrixWorld()
  const point = new THREE.Vector3(60, -40, 0) // on the plate, not at the target's depth
  const screen = () => {
    const p = point.clone().project(camera)
    return { x: ((p.x + 1) / 2) * width, y: ((1 - p.y) / 2) * height }
  }
  const before = screen()
  const depth = point.clone().sub(camera.position).dot(camera.getWorldDirection(new THREE.Vector3()))
  const pan = screenPan({ dx: 37, dy: -22, depth, fovDeg: camera.fov, viewHeight: height })
  camera.position
    .add(new THREE.Vector3().setFromMatrixColumn(camera.matrixWorld, 0).multiplyScalar(pan.right))
    .add(new THREE.Vector3().setFromMatrixColumn(camera.matrixWorld, 1).multiplyScalar(pan.up))
  camera.updateMatrixWorld()
  const after = screen()
  assert.ok(Math.abs(after.x - before.x - 37) < 1e-6, `x ${after.x - before.x}`)
  assert.ok(Math.abs(after.y - before.y + 22) < 1e-6, `y ${after.y - before.y}`)
})

test('AC3 the pan follows the plate under the pointer but not out to the horizon', () => {
  assert.equal(panDepth(300, 400), 300)
  assert.equal(panDepth(9000, 400), 1200)
  assert.equal(panDepth(10, 400), 100)
  assert.equal(panDepth(null, 400), 400)
  assert.equal(panDepth(-50, 400), 400)
})

test('AC3 scroll does not move the view during a pinch', () => {
  const gate = createPanGate(150)
  assert.ok(gate.allows(0))
  gate.pinched(1000)
  assert.ok(!gate.allows(1050))
  gate.pinched(1100)
  assert.ok(!gate.allows(1200))
  assert.ok(gate.allows(1300))
})

test('main.js imports every pointer helper it uses', () => {
  const main = readFileSync(new URL('../src/main.js', import.meta.url), 'utf8')
  const helpers = readFileSync(new URL('../src/pointer.js', import.meta.url), 'utf8')
  const imported = main.match(/import \{([^}]*)\} from '\.\/pointer\.js'/)[1].split(',').map((name) => name.trim())
  const code = main.replace(/\/\/.*$/gm, '')
  for (const [, name] of helpers.matchAll(/^export (?:function|const) (\w+)/gm)) {
    if (new RegExp(`(?<![\\w.])${name}\\(`).test(code)) assert.ok(imported.includes(name), `${name} is not imported`)
  }
})
