import './console.js'
import * as THREE from 'three'
import { OrbitControls } from 'three/addons/controls/OrbitControls.js'
import { STLLoader } from 'three/addons/loaders/STLLoader.js'
import { parseGcode, OUTER_WALL_COLOR } from './gcode.js'
import { createToolpathMesh, setVisibleMoves, setOpacity, disposeToolpaths, recolorToolpaths, moveEnd, layerCutZ, movesBox, toolpathBounds, toolpathCpuBytes } from './toolpaths.js'
import { OPTIONS } from './options.js'
import { adjacencyBuilder, fillRegionsBuilder, convexHull2D, growPolygonFlat, growRegion, projectXY } from './geometry.js'
import { COLOR, COLOR_STATES, SEAM, SUPPORTS, createRenderGate, createStepper, createTap, createFilledAreas, segmentSamples, triangleIndex, decodeBase64, modeIndexOf, modeNameOf, parseRender, slotColor } from './paint.js'
import { createGhost } from './ghost.js'
import { EdgesCache, EDGES_SKIPPED } from './outlines.js'
import { buttonBit, createPanGate, createPinchGate, isSecondButton, orbitMode, panDepth, pointerAction, pointerKind, releasedWhileOthersHeld, wheelDeltaForScale, opensMenu, pressTravel, screenPan } from './pointer.js'
import { fitDistance, focusDistance, needsRefocus, reframeDistance } from './camera.js'

// The plate canvas. Kotlin (PlateScript) owns all state and calls window.pk.setScene(scene) with the full scene;
// this page only diffs and renders it and reports events back. No app logic lives here.
// Slicer coordinates: Z up, origin at the front-left bed corner, millimetres.
THREE.Object3D.DEFAULT_UP.set(0, 0, 1)

// ---- Bridge to the app -------------------------------------------------------------------------
// Messages are "type|payload" strings, payload is JSON or empty. Parsed by PlateScript.parseEvent (Kotlin).
function send(type, payload) {
  const message = payload === undefined ? `${type}|` : `${type}|${JSON.stringify(payload)}`
  try {
    if (window.PocketKnifeAndroid) window.PocketKnifeAndroid.postMessage(message)
    else if (window.webkit?.messageHandlers?.pk) window.webkit.messageHandlers.pk.postMessage(message)
    else console.log('[pk]', message)
  } catch (e) {
    console.warn(e)
  }
}

// ---- Scene -------------------------------------------------------------------------------------
// Transparent: the native screen background shows through.
// Smooth edges off (options.js) drops multisampling on sharp screens only (devicePixelRatio >= 2); a context attribute, fixed at creation.
const ANTIALIAS = OPTIONS.smoothEdges || window.devicePixelRatio < 2
const renderer = new THREE.WebGLRenderer({ antialias: ANTIALIAS, alpha: true })
const FULL_PIXEL_RATIO = Math.min(window.devicePixelRatio, 2)
renderer.setPixelRatio(FULL_PIXEL_RATIO)
renderer.setClearColor(0x000000, 0)
renderer.localClippingEnabled = true // object materials: cut below a layer window (preview-performance AC4)
// GPU memory lifecycle (see releaseGpuBuffers / teardown below); declared here so early callbacks never hit them uninitialised.
let gpuReleased = false
let tornDown = false
document.body.appendChild(renderer.domElement)
// The canvas fades in once the first scene is drawn with its final camera (no jump of a half-placed plate when the editor opens).
renderer.domElement.style.opacity = '0'
renderer.domElement.style.transition = 'opacity 500ms ease-out 200ms' // 500 ms fade after 200 ms
let canvasRevealed = false
/** The host shows the editor (scene `revealed`); false while the canvas preloads behind the Projects screen. */
let hostRevealed = false
function revealCanvas() {
  if (canvasRevealed || resetWhenSized || !hostRevealed) return
  canvasRevealed = true
  requestRender()
  // Two frames: the scene is drawn before the fade starts.
  requestAnimationFrame(() => requestAnimationFrame(() => { renderer.domElement.style.opacity = '1' }))
}
// Never stay invisible (a scene that never arrives, a view that never gets a size).
// Counted from the host's reveal: a scene that never settles still shows.
let revealFallback = null
function armRevealFallback() {
  if (revealFallback || !hostRevealed) return
  revealFallback = setTimeout(() => { resetWhenSized = false; revealCanvas() }, 1500)
}
// Preview-performance AC13: a GPU watchdog / driver reset takes the context away. preventDefault lets the browser restore it; three
// re-uploads the scene on restore. Kotlin shrinks the layer window so the next frames stay small.
renderer.domElement.addEventListener('webglcontextlost', (e) => {
  if (tornDown) return // teardown(): lost on purpose, no restore
  e.preventDefault()
  send('contextLost', {})
})
renderer.domElement.addEventListener('webglcontextrestored', () => {
  send('contextRestored', {})
  // The toolpath buffers keep no CPU array to upload again (toolpaths.js); rebuild them from the G-code.
  if (toolpaths) {
    const url = toolpathsKey
    detachToolpaths()
    reloadToolpaths(url)
  }
  requestRender()
})

const scene = new THREE.Scene()
const camera = new THREE.PerspectiveCamera(35, 1, 1, 10000)
scene.add(camera)
scene.add(new THREE.HemisphereLight(0xffffff, 0x505050, 1.7))
const headlight = new THREE.DirectionalLight(0xffffff, 1.6)
headlight.position.set(0.3, 0.5, 1)
camera.add(headlight)

const controls = new OrbitControls(camera, renderer.domElement)
controls.enableDamping = true
controls.dampingFactor = 0.12
controls.screenSpacePanning = true
controls.zoomToCursor = true // pinch zooms toward the fingers, not the orbit centre
controls.zoomSpeed = 1.6
controls.minDistance = 0.5
controls.maxDistance = 3000

// Ghost cube of the empty plate (empty-plate AC4 / AC5). `prefers-reduced-motion` is Reduce Motion on iOS and "Remove animations" on Android.
const ghost = createGhost()
scene.add(ghost.object)
const reducedMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)')
function updateGhost() {
  return ghost.update(camera, reducedMotion?.matches ? null : performance.now())
}
reducedMotion?.addEventListener?.('change', () => requestRender())

let renderRequested = false
function requestRender() {
  if (renderRequested || tornDown) return
  renderRequested = true
  requestAnimationFrame(() => {
    renderRequested = false
    applyCameraAnimation()
    applyShiftAnimation()
    controls.update() // emits 'change' while damping -> keeps rendering until settled
    updateClipping()
    applyReveal()
    applyLayMix()
    applyObjectAnimation()
    applySpawns()
    applyPoofs()
    // Camera below the bed plane: hide the bed so the underside of the print is visible.
    bedGroup.visible = layMixValue < 0.999 && camera.position.z >= 0
    footprintGroup.visible = bedGroup.visible && layMixValue === 0 && modelGroup.visible && !!footprintGroup.userData.shown && !objectAnimation?.hideFootprint
    const ghostMoving = updateGhost()
    adaptResolution()
    renderFrame()
    if (ghostMoving) requestRender() // the bob needs a frame per tick, only while the ghost shows and motion is allowed
  })
}
controls.addEventListener('change', () => {
  lastMotionAt = performance.now()
  requestRender()
})
controls.addEventListener('start', () => { cameraAnimation = null }) // user takes over

// Preview-performance AC8: while the camera moves and frames are slow (rAF interval, which stretches when the GPU cannot keep up), draw at
// pixel ratio 1; back to full resolution once the camera rests. Only with toolpaths: the model alone is cheap.
const SLOW_FRAME_MS = 22
const REST_MS = 200
let lastMotionAt = 0
let lastFrameAt = 0
let frameMsAvg = 0
let lowRes = false
let restoreTimer = null

function adaptResolution() {
  const now = performance.now()
  const dt = now - lastFrameAt
  lastFrameAt = now
  if (dt < 100 && !lowRes) frameMsAvg = frameMsAvg * 0.7 + dt * 0.3 // only full-resolution frames tell how slow the scene is
  const moving = now - lastMotionAt < REST_MS
  const want = !!toolpaths && moving && (lowRes || frameMsAvg > SLOW_FRAME_MS) && FULL_PIXEL_RATIO > 1
  if (want === lowRes) return
  lowRes = want
  renderer.setPixelRatio(want ? 1 : FULL_PIXEL_RATIO)
  if (want) {
    clearTimeout(restoreTimer)
    const check = () => {
      if (performance.now() - lastMotionAt < REST_MS) restoreTimer = setTimeout(check, REST_MS)
      else requestRender()
    }
    restoreTimer = setTimeout(check, REST_MS)
  } else {
    frameMsAvg = 0
  }
}

// Near/far follow the camera distance so close-ups aren't clipped and depth precision stays good.
function updateClipping() {
  const distance = camera.position.distanceTo(controls.target)
  const near = THREE.MathUtils.clamp(distance / 500, 0.01, 1)
  const far = distance + 5000
  if (Math.abs(near - camera.near) > near * 0.1 || camera.far !== far) {
    camera.near = near
    camera.far = far
    camera.updateProjectionMatrix()
  }
}

// The free area's centre is moved with a projection offset (principal point shift), not by moving the camera target off the
// framed object: the orbit pivot (controls.target) stays on the plate / object, also with a sidebar or sheet beside it.
// viewShift = NDC position of the target on screen. Animated when the insets change.
let viewShift = { x: 0, y: 0 }
let shiftAnimation = null
let insetsSeen = false
const SHIFT_MS = 380
// Mouse pan in the paint workspace moves the image the same way: the pivot stays in the model's centre (NDC, zero everywhere else).
let paintPan = { x: 0, y: 0 }
const insetsShift = () => ({ x: UI_INSETS.left - UI_INSETS.right + paintPan.x, y: UI_INSETS.bottom - UI_INSETS.top + paintPan.y })

/** Offset of the visible view inside the shifted "full" image, in CSS px (setViewOffset). */
function viewOffsetPx() {
  const w = window.innerWidth, h = window.innerHeight
  return { x: (-viewShift.x * w) / 2, y: (viewShift.y * h) / 2, w, h }
}

function applyViewShift() {
  const o = viewOffsetPx()
  // Both update the projection matrix.
  if (o.w > 0 && o.h > 0 && (viewShift.x !== 0 || viewShift.y !== 0)) camera.setViewOffset(o.w, o.h, o.x, o.y, o.w, o.h)
  else camera.clearViewOffset()
}

/** New insets: glide the image to the new free area (instant the first time, before the first camera fit). */
function updateViewShift(animated) {
  const to = insetsShift()
  if (to.x === viewShift.x && to.y === viewShift.y && !shiftAnimation) return
  if (!animated) {
    shiftAnimation = null
    viewShift = to
    applyViewShift()
  } else {
    shiftAnimation = { start: performance.now(), from: { ...viewShift }, to }
  }
  requestRender()
}

function applyShiftAnimation() {
  if (!shiftAnimation) return
  const a = shiftAnimation
  const t = Math.min(1, (performance.now() - a.start) / SHIFT_MS)
  const e = 1 - Math.pow(1 - t, 3)
  viewShift = { x: a.from.x + (a.to.x - a.from.x) * e, y: a.from.y + (a.to.y - a.from.y) * e }
  applyViewShift()
  if (t >= 1) shiftAnimation = null
  else requestRender()
}

/** The WebView had no size when the camera was placed (hidden editor, e.g. opened right after another one closed); place it again once it has one. */
let resetWhenSized = false
let resetTimer = null
const hasSize = () => window.innerWidth > 0 && window.innerHeight > 0

function resize() {
  const w = window.innerWidth, h = window.innerHeight
  renderer.setSize(w, h, false)
  // A zero-sized view keeps the last aspect: aspect 0 makes every camera fit infinite, the camera NaN and each frame throw (blank canvas).
  if (w > 0 && h > 0) camera.aspect = w / h
  applyViewShift() // offset in px of the new size; updates the projection
  ghost.setResolution(w, h)
  if (resetWhenSized && hasSize()) {
    // The view grows in steps while it appears: fit once the size settled.
    clearTimeout(resetTimer)
    resetTimer = setTimeout(() => {
      if (!resetWhenSized || !hasSize()) return
      resetWhenSized = false
      resetCamera()
      revealCanvas()
    }, 200)
  }
  requestRender()
}
window.addEventListener('resize', resize)
resize()

// ---- Gestures ---------------------------------------------------------------------------------
// One finger: tap (object -> 'objectTap', empty -> 'tap', in lay on face: pick / clear a face), double tap (reset camera),
// drag that starts on the SELECTED object moves it (arrange AC13); any other drag orbits (OrbitControls). Two fingers pan / zoom.
// A mouse or trackpad (pointer.js, mac spec): the left button is one finger, right turns, middle pans, see "Mouse and trackpad" below.
const TAP_SLOP = 10 // px: slice-loop AC20
let down = null
let lastTap = null
let dragEnabled = false
const pointers = new Set()
const canvasPoint = (e) => {
  const rect = renderer.domElement.getBoundingClientRect()
  return { x: e.clientX - rect.left, y: e.clientY - rect.top }
}

// Capture on body so this runs before OrbitControls' own pointerdown on the canvas (it can then be switched off for a drag).
document.body.addEventListener('pointerdown', (e) => {
  if (e.target !== renderer.domElement) return
  if (replayingPointer) return // paintPointerDown re-sends the first finger to OrbitControls; nothing else wants it
  if (pointerKind(e) === 'mouse' && !mousePointerDown(e)) return
  pointers.add(e.pointerId)
  if (paintMode) {
    paintPointerDown(e)
    return
  }
  if (pointers.size > 1) {
    cancelDrag()
    down = null
    controls.enabled = true
    return
  }
  const point = canvasPoint(e)
  down = { x: e.clientX, y: e.clientY, t: performance.now(), hit: pickAt(point.x, point.y), drag: null, tower: false }
  // Prime tower (multi-color AC16, AC17): a tap selects it, a drag moves it while it is selected. An object in front of an unselected tower wins.
  if (!layMode && !toolpaths && towerData && pickTower(point.x, point.y) && (!down.hit || towerData.selected)) {
    down.hit = null
    down.tower = true
    if (dragEnabled && towerData.selected) {
      const grab = planePoint(point.x, point.y)
      if (grab) {
        down.drag = { grab, started: false, tower: true }
        controls.enabled = false
      }
    }
  } else if (dragEnabled && !layMode && selectedId && down.hit?.id === selectedId && !toolpaths) {
    const grab = planePoint(point.x, point.y)
    if (grab) {
      down.drag = { grab, started: false }
      controls.enabled = false // OrbitControls ignores this pointer; the object follows the finger instead
    }
  }
}, true)

const pointerEnd = (e) => {
  endPress(e)
  if (pointerKind(e) === 'mouse') mouseReleased(e)
}
function endPress(e) {
  if (!pointers.delete(e.pointerId)) return
  if (paintMode) {
    paintPointerEnd(e)
    return
  }
  const current = down
  down = null
  controls.enabled = true
  if (!current) return
  if (current.drag?.started) {
    if (e.type === 'pointerup') commitDrag(current.drag)
    else cancelDrag(current.drag)
    return
  }
  if (e.type !== 'pointerup') return
  if (Math.hypot(e.clientX - current.x, e.clientY - current.y) > TAP_SLOP) return
  const now = performance.now()
  if (now - (lastTap?.t ?? -1e9) < 320 && Math.hypot(e.clientX - lastTap.x, e.clientY - lastTap.y) < 40) {
    lastTap = null
    if (layMode) resetLayView(true)
    else resetCamera(true)
    return
  }
  lastTap = { x: e.clientX, y: e.clientY, t: now }
  if (layMode) tapFace(current.hit)
  else if (current.hit) send('objectTap', { id: current.hit.id })
  else if (current.tower) send('towerTap')
  else send('tap')
}
renderer.domElement.addEventListener('pointerup', pointerEnd)
renderer.domElement.addEventListener('pointercancel', pointerEnd)
renderer.domElement.addEventListener('pointermove', (e) => {
  if (pointerKind(e) === 'mouse' && !mousePointerMove(e)) return
  if (paintMode) {
    paintPointerMove(e)
    return
  }
  if (!down || pointers.size !== 1) return
  const moved = Math.hypot(e.clientX - down.x, e.clientY - down.y)
  if (down.drag) {
    if (!down.drag.started && moved > TAP_SLOP) down.drag.started = true
    if (down.drag.started) dragTo(down.drag, canvasPoint(e))
  }
})

// ---- Mouse and trackpad (mac spec AC1 to AC13) ------------------------------------------------------
// pointer.js decides what a press does; here it is applied. 'paint', 'fill' and 'plate' run through the handlers above like a finger,
// 'turn' and 'pan' never reach them.
let mouse = null // the held button: { pointerId, button, bit, action, menu, x, y, lastX, lastY, released }
let mouseAt = null // canvas point of the mouse while it is over the canvas
let mouseSeen = false
let spaceHeld = false
const fingers = new Set() // touch and pen pointers that are down
const pinch = createPinchGate()
const DEFAULT_MOUSE_BUTTONS = { ...controls.mouseButtons }
const BUTTON_NAMES = ['LEFT', 'MIDDLE', 'RIGHT']

/** Kotlin picks the mouse wording of the paint hint from this (AC11). */
function noteMouse() {
  if (mouseSeen) return
  mouseSeen = true
  send('mouseDetected')
}

/** A mouse button went down; true = the press goes on to the one-finger handling. */
function mousePointerDown(e) {
  noteMouse()
  hideFillHighlight()
  if (mouse) {
    if (isSecondButton(mouse, e)) return false // AC8
    pointerEnd({ type: 'pointercancel', pointerType: 'mouse', pointerId: mouse.pointerId, clientX: e.clientX, clientY: e.clientY }) // its release never arrived
  }
  const point = canvasPoint(e)
  mouseAt = point
  const { action, menu } = pointerAction({
    pointerType: pointerKind(e), button: e.button, ctrlKey: e.ctrlKey, shiftKey: e.shiftKey, spaceHeld,
    painting: paintMode, fillTool: !!paint?.fillTool, onModel: paintMode && e.button === 0 && pickAt(point.x, point.y)?.id === paint.id,
  })
  mouse = { pointerId: e.pointerId, button: e.button, bit: buttonBit(e.button), action, menu, x: e.clientX, y: e.clientY, lastX: e.clientX, lastY: e.clientY, released: false }
  // The release arrives even outside the view.
  try { renderer.domElement.setPointerCapture(e.pointerId) } catch { /* the pointer is gone already */ }
  const name = BUTTON_NAMES[e.button]
  if (name) controls.mouseButtons = { ...DEFAULT_MOUSE_BUTTONS, [name]: orbitMode(action, e) === 'pan' ? THREE.MOUSE.PAN : THREE.MOUSE.ROTATE }
  if (action === 'paint' || action === 'fill' || action === 'plate') return true
  hideBrush()
  // In the paint workspace the pan is ours (paintPan); OrbitControls' pan would move the pivot off the model.
  controls.enabled = action === 'turn' || (action === 'pan' && !paintMode)
  return false
}

/** True = the move goes on to the one-finger handling (a stroke, a drag of an object). */
function mousePointerMove(e) {
  noteMouse()
  mouseAt = canvasPoint(e)
  if (!mouse) {
    if (e.buttons === 0) hoverBrush()
    return true
  }
  if (!mouse.released && releasedWhileOthersHeld(mouse, e.buttons)) {
    mouse.released = true
    endPress({ type: 'pointerup', pointerType: 'mouse', pointerId: mouse.pointerId, clientX: e.clientX, clientY: e.clientY })
    controls.enabled = false // OrbitControls stops turning too; back on with the pointerup of the last button
  }
  if (mouse.released) return false
  mouse.travel = pressTravel(mouse, e.clientX, e.clientY)
  if (mouse.action === 'pan' && paintMode) panPaintView(e.clientX - mouse.lastX, e.clientY - mouse.lastY)
  mouse.lastX = e.clientX
  mouse.lastY = e.clientY
  return mouse.action === 'paint' || mouse.action === 'fill' || mouse.action === 'plate'
}

/** The last mouse button is up (or the pointer was cancelled). */
function mouseReleased(e) {
  const press = mouse
  if (!press) return
  mouse = null
  controls.mouseButtons = { ...DEFAULT_MOUSE_BUTTONS }
  if (pointers.size === 0) controls.enabled = true
  if (e.type !== 'pointerup') return
  if (opensMenu(press, e.clientX, e.clientY, TAP_SLOP)) {
    // AC19: Kotlin builds the menu for this point and the model under it.
    const point = canvasPoint(e)
    const id = pickAt(point.x, point.y)?.id
    send('menu', id === undefined ? { x: point.x, y: point.y } : { x: point.x, y: point.y, id })
  }
  if (paint && press.action !== 'paint') paint.ringRadiusPx = 0 // the depth under the brush is another one now
  mouseAt = canvasPoint(e)
  hoverBrush()
}

/** AC9: the brush circle follows the mouse while no button is down. */
function hoverBrush() {
  if (!mouseAt || !paintMode || paint.stroke || mouse) return
  if (paint.fillTool) return hoverFill(mouseAt)
  showBrush(mouseAt.x, mouseAt.y, paint.ringRadiusPx || brushRadiusAtCentre())
}

function panPaintView(dx, dy) {
  if (!hasSize()) return
  paintPan = { x: paintPan.x + (2 * dx) / window.innerWidth, y: paintPan.y - (2 * dy) / window.innerHeight }
  updateViewShift(false)
}

// No system menu over the canvas.
renderer.domElement.addEventListener('contextmenu', (e) => e.preventDefault())

// AC7. The page only gets keys while the web view has the focus.
window.addEventListener('keydown', (e) => {
  if (e.code !== 'Space' || e.target.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(e.target.tagName)) return
  e.preventDefault()
  spaceHeld = true
})
window.addEventListener('keyup', (e) => {
  if (e.code === 'Space') spaceHeld = false
})
window.addEventListener('blur', () => { spaceHeld = false })

// Scroll zooms through OrbitControls (toward the pointer, about the model while painting). This listener runs after it.
renderer.domElement.addEventListener('wheel', (e) => {
  e.preventDefault() // also while OrbitControls is off (during a stroke): never a page zoom
  noteMouse()
  if (!paintMode || paint.stroke) return
  paint.ringRadiusPx = 0
  hoverBrush()
}, { passive: false })

// Trackpad pinch in WebKit (pointer.js createPinchGate).
for (const type of ['pointerdown', 'pointerup', 'pointercancel']) {
  window.addEventListener(type, (e) => {
    if (pointerKind(e) === 'mouse') return
    if (type === 'pointerdown') fingers.add(e.pointerId)
    else fingers.delete(e.pointerId)
  }, true)
}
window.addEventListener('wheel', (e) => {
  if (!pinch.blocksWheel(e.ctrlKey)) return
  e.preventDefault()
  e.stopImmediatePropagation()
}, { capture: true, passive: false })
window.addEventListener('gesturestart', (e) => {
  if (pinch.start(fingers.size > 0)) e.preventDefault()
}, { passive: false })
window.addEventListener('gesturechange', (e) => {
  const factor = pinch.change(e.scale)
  if (factor === null) return
  e.preventDefault()
  const rect = renderer.domElement.getBoundingClientRect()
  wheelAt(wheelDeltaForScale(factor, controls.zoomSpeed), e.clientX ?? rect.left + (mouseAt?.x ?? rect.width / 2), e.clientY ?? rect.top + (mouseAt?.y ?? rect.height / 2))
}, { passive: false })
window.addEventListener('gestureend', () => pinch.end())

function wheelAt(deltaY, clientX, clientY) {
  if (!Number.isFinite(deltaY) || deltaY === 0) return
  renderer.domElement.dispatchEvent(new WheelEvent('wheel', { deltaY, bubbles: true, cancelable: true, clientX, clientY }))
}

// Wheel, trackpad scroll and pinch the host received because the page does not get them (iOS web view with its scrolling off). Where
// the page does get them, the host's copy is dropped, so nothing zooms twice.
const HOST_INPUT_PAUSE_MS = 300
let ownScrollAt = -Infinity
const panGate = createPanGate()
for (const type of ['wheel', 'gesturestart', 'gesturechange']) {
  window.addEventListener(type, (e) => { if (e.isTrusted) ownScrollAt = performance.now() }, { capture: true, passive: true })
}
const hostMayMoveView = () => fingers.size === 0 && performance.now() - ownScrollAt > HOST_INPUT_PAUSE_MS

function hostWheel(deltaY, x, y) {
  if (hostMayMoveView()) wheelAt(deltaY, x, y)
}

function hostPinch(factor, x, y) {
  panGate.pinched(performance.now())
  if (hostMayMoveView() && factor > 0) wheelAt(wheelDeltaForScale(factor, controls.zoomSpeed), x, y)
}

/** A trackpad scroll of ([dx], [dy]) CSS px with the pointer at ([x], [y]): the view moves with the fingers, as with a middle drag. */
function hostPan(dx, dy, x, y) {
  // Not under a held button or finger: they are doing something with the view already (a stroke, a drag, a turn).
  if (!hostMayMoveView() || !panGate.allows(performance.now()) || mouse || pointers.size > 0 || !hasSize()) return
  if (!Number.isFinite(dx) || !Number.isFinite(dy) || (dx === 0 && dy === 0)) return
  noteMouse()
  mouseAt = { x, y }
  if (paintMode) {
    panPaintView(dx, dy)
    paint.ringRadiusPx = 0 // the depth under the brush is another one now
    hoverBrush()
    return
  }
  cameraAnimation = null // the user takes over
  camera.updateMatrixWorld()
  const forward = camera.getWorldDirection(new THREE.Vector3())
  const under = planePoint(x, y)
  const targetDepth = camera.position.distanceTo(controls.target)
  const depth = panDepth(under ? under.clone().sub(camera.position).dot(forward) : null, targetDepth)
  const pan = screenPan({ dx, dy, depth, fovDeg: camera.fov, zoom: camera.zoom, viewHeight: renderer.domElement.clientHeight })
  const offset = new THREE.Vector3().setFromMatrixColumn(camera.matrixWorld, 0).multiplyScalar(pan.right)
    .add(new THREE.Vector3().setFromMatrixColumn(camera.matrixWorld, 1).multiplyScalar(pan.up))
  camera.position.add(offset)
  controls.target.add(offset)
  controls.update()
  requestRender()
}

// ---- Drag move (AC13) ---------------------------------------------------------------------------
// The object follows the finger on the bed plane (z = 0) locally; Kotlin gets one 'objectMoved' on release.
const planeRay = new THREE.Raycaster()
const bedPlane = new THREE.Plane(new THREE.Vector3(0, 0, 1), 0)
const ndc = new THREE.Vector2()

/** Bed plane point (z = 0) under canvas point (x, y) in CSS px, or null if the ray misses the plane. */
function planePoint(x, y) {
  ndc.set((x / window.innerWidth) * 2 - 1, -(y / window.innerHeight) * 2 + 1)
  camera.updateMatrixWorld()
  planeRay.setFromCamera(ndc, camera)
  return planeRay.ray.intersectPlane(bedPlane, new THREE.Vector3())
}

function dragTo(drag, point) {
  if (drag.tower) {
    const at = planePoint(point.x, point.y)
    if (!towerData || !at) return
    drag.dx = at.x - drag.grab.x
    drag.dy = at.y - drag.grab.y
    drag.id = TOWER_ID
    towerGroup.position.set(towerData.x + drag.dx, towerData.y + drag.dy, 0)
    dragging = drag
    requestRender()
    return
  }
  const entry = objectMeshes.get(selectedId)
  const at = planePoint(point.x, point.y)
  if (!entry || !at) return
  drag.dx = at.x - drag.grab.x
  drag.dy = at.y - drag.grab.y
  drag.id = selectedId
  entry.mesh.position.set(entry.data.position[0] + drag.dx, entry.data.position[1] + drag.dy, entry.data.position[2])
  entry.mesh.updateMatrix()
  footprintGroup.position.set(drag.dx, drag.dy, 0)
  dragging = drag
  requestRender()
}

function commitDrag(drag) {
  dragging = null
  if (drag.id === undefined || (drag.dx === 0 && drag.dy === 0)) return
  if (drag.tower) {
    if (!towerData) return
    send('towerMoved', { x: towerData.x + drag.dx, y: towerData.y + drag.dy })
    // Stays where it was dropped until Kotlin's position arrives; goes back after 1.5 s if Kotlin ignored the move.
    const until = performance.now() + 1500
    towerHold = until
    setTimeout(() => {
      if (towerHold !== until || dragging) return
      towerHold = 0
      if (towerData) towerGroup.position.set(towerData.x, towerData.y, 0)
      requestRender()
    }, 1550)
    return
  }
  const entry = objectMeshes.get(drag.id)
  const fp = entry?.data.footprint
  if (!entry || !fp || fp.length === 0) {
    cancelDrag(drag)
    return
  }
  // Footprint centre = centre of the footprint's bounding box (what Kotlin calls the object's X / Y).
  const xs = fp.map((p) => p[0]), ys = fp.map((p) => p[1])
  const cx = (Math.min(...xs) + Math.max(...xs)) / 2, cy = (Math.min(...ys) + Math.max(...ys)) / 2
  send('objectMoved', { id: drag.id, x: cx + drag.dx, y: cy + drag.dy })
  // The mesh stays where it was dropped until Kotlin's state (with the committed transform) arrives.
  const until = performance.now() + 1500
  entry.hold = until
  // Kotlin may ignore the move (no change, wrong state): after the hold the mesh goes back to the last scene's transform.
  setTimeout(() => {
    if (entry.hold !== until || objectMeshes.get(drag.id) !== entry || dragging) return
    entry.hold = 0
    applyTransform(entry.mesh, entry.data)
    footprintGroup.position.set(0, 0, 0)
    requestRender()
  }, 1550)
}

function cancelDrag(drag = dragging) {
  dragging = null
  if (!drag || drag.id === undefined) return
  if (drag.tower) {
    if (towerData) towerGroup.position.set(towerData.x, towerData.y, 0)
    requestRender()
    return
  }
  const entry = objectMeshes.get(drag.id)
  if (entry) {
    applyTransform(entry.mesh, entry.data)
    footprintGroup.position.set(0, 0, 0)
  }
  requestRender()
}
let dragging = null

// ---- Prime tower (multi-color AC15 to AC18) -------------------------------------------------------
// Kotlin sends {x, y (anchor, bed coordinates), outline (relative to the anchor), brim, height, colors (bottom to top bands), selected, error,
// ribWidth (rib wall: null = plain), ribExtra}.
const TOWER_ID = '__prime_tower'
const towerGroup = new THREE.Group()
towerGroup.visible = false
scene.add(towerGroup)
// The drawn tower; a new wall type (rib <-> plain / cone) swaps in a new body: the old one plays the remove animation, the new one spawns.
let towerBody = newTowerBody()

function newTowerBody() {
  const body = new THREE.Group()
  body.matrixAutoUpdate = false
  towerGroup.add(body)
  return body
}
let towerData = null
let towerKey = ''
let towerHold = 0
const towerRay = new THREE.Raycaster()

function disposeTowerParts(group) {
  for (const child of [...group.children]) {
    group.remove(child)
    child.geometry?.dispose()
    if (Array.isArray(child.material)) child.material.forEach((m) => m.dispose())
    else child.material?.dispose()
  }
}

function clearTower() {
  disposeTowerParts(towerBody)
}

function setTower(t) {
  towerData = t
  const toggled = towerTogglePending > performance.now()
  if (!t) {
    if (towerKey && toggled && towerBody.children.length > 0 && !reducedMotion?.matches) {
      // Switched off: the tower lifts and shrinks away.
      towerTogglePending = 0
      const old = towerBody
      towerBody = newTowerBody()
      animateOut(old, () => {
        disposeTowerParts(old)
        old.parent?.remove(old)
        if (!towerData) towerGroup.visible = false
      })
    } else {
      clearTower()
      towerGroup.visible = false
    }
    towerKey = ''
    towerShape = null
    return
  }
  const appears = !towerKey
  if (!(dragging && dragging.tower) && towerHold < performance.now()) towerGroup.position.set(t.x, t.y, 0)
  const key = JSON.stringify([t.outline, t.brim, t.height, t.colors, t.selected, t.error, t.ribWidth, t.ribExtra])
  towerGroup.visible = true
  if (key === towerKey) {
    requestRender()
    return
  }
  towerKey = key
  // Another wall type: the old body leaves (lift + shrink), then the new one drops in. Switched on: it drops in.
  const shapeChanged = towerShape !== null && towerShape !== towerShapeOf(t)
  towerShape = towerShapeOf(t)
  let dropDelay = 0
  if (shapeChanged && towerBody.children.length > 0 && !reducedMotion?.matches) {
    const old = towerBody
    towerBody = newTowerBody()
    animateOut(old, () => {
      disposeTowerParts(old)
      old.parent?.remove(old)
    })
    dropDelay = OUT_MS
  } else {
    clearTower()
  }
  const dropIn = shapeChanged || (appears && toggled)
  if (appears && toggled) towerTogglePending = 0
  const toShape = (poly) => new THREE.Shape(poly.map((p) => new THREE.Vector2(p[0], p[1])))
  const shape = toShape(t.outline)
  const bands = t.colors.length > 0 ? t.colors : ['#BBBBBB']
  const bandHeight = Math.max(t.height, 1) / bands.length
  const edge = t.error ? '#E5484D' : t.selected ? '#FFFFFF' : '#000000'
  // Rib wall: the box plus its diagonal ribs per band (they overlap the box; the ribs' extra length shrinks band by band towards the top).
  const ribsAt = (i) => (t.ribWidth ? towerRibs(t.outline, t.ribWidth, t.ribExtra ?? 0, 1 - i / bands.length) : [])
  bands.forEach((hex, i) => {
    const geometry = new THREE.ExtrudeGeometry([shape, ...ribsAt(i).map(toShape)], { depth: bandHeight, bevelEnabled: false })
    const mesh = new THREE.Mesh(geometry, colorMaterial(hex))
    mesh.position.z = i * bandHeight
    towerBody.add(mesh)
    const lines = new THREE.LineSegments(
      new THREE.EdgesGeometry(geometry, 30),
      new THREE.LineBasicMaterial({ color: edge, transparent: true, opacity: t.error || t.selected ? 1 : 0.3 }),
    )
    lines.position.z = i * bandHeight
    lines.raycast = () => {}
    towerBody.add(lines)
  })
  // Brim and the footprint on the bed: red when the tower touches an object or leaves the bed.
  const footprint = [...t.outline, ...ribsAt(0).flat()]
  const xs = footprint.map((p) => p[0]), ys = footprint.map((p) => p[1])
  const b = Math.max(t.brim, 0.5)
  const w = Math.max(...xs) - Math.min(...xs) + 2 * b, d = Math.max(...ys) - Math.min(...ys) + 2 * b
  const plane = new THREE.Mesh(
    new THREE.PlaneGeometry(w, d),
    new THREE.MeshBasicMaterial({ color: t.error ? '#E5484D' : t.selected ? '#FFFFFF' : '#888888', transparent: true, opacity: t.error ? 0.35 : 0.22, depthWrite: false, side: THREE.DoubleSide }),
  )
  plane.position.set(Math.min(...xs) - b + w / 2, Math.min(...ys) - b + d / 2, 0.06)
  towerBody.add(plane)
  if (dropIn && !reducedMotion?.matches) animateIn(towerBody, dropDelay)
  requestRender()
}

let towerTogglePending = 0 // until then (ms), the tower's next appearance / disappearance animates (the switch was flipped)
let lastTowerToggle = null
let towerShape = null // the drawn wall type (towerShapeOf), null = no tower yet
const towerShapeOf = (t) => (t.ribWidth ? 'rib' : `plain:${t.outline.length}`)

/**
 * The rib wall's two diagonal ribs over the tower box (Orca WipeTower2::generate_rib_polygon): bars of [width] from corner to opposite corner,
 * [extra] mm longer than the diagonal at the base and shrinking to it at the top ([taper] 1 = base, 0 = top). Rib width is at most half the
 * shorter side, as Orca clamps it. [outline] = the (possibly rotated) box, 4 corners in order.
 */
function towerRibs(outline, width, extra, taper) {
  if (outline.length !== 4 || !(width > 0)) return []
  const side = (a, b) => Math.hypot(b[0] - a[0], b[1] - a[1])
  const half = Math.min(width, Math.min(side(outline[0], outline[1]), side(outline[1], outline[2])) / 2) / 2
  const out = Math.max(0, extra) / 2 * taper
  return [[outline[0], outline[2]], [outline[1], outline[3]]].map(([a, c]) => {
    const len = side(a, c)
    const dx = (c[0] - a[0]) / len, dy = (c[1] - a[1]) / len
    const s = [a[0] - dx * out, a[1] - dy * out], e = [c[0] + dx * out, c[1] + dy * out]
    const nx = -dy * half, ny = dx * half
    return [[s[0] + nx, s[1] + ny], [e[0] + nx, e[1] + ny], [e[0] - nx, e[1] - ny], [s[0] - nx, s[1] - ny]]
  })
}

/** True when the tower is under canvas point (x, y) in CSS px. */
function pickTower(x, y) {
  if (!towerGroup.visible) return false
  ndc.set((x / window.innerWidth) * 2 - 1, -(y / window.innerHeight) * 2 + 1)
  camera.updateMatrixWorld()
  towerGroup.updateMatrixWorld(true)
  towerRay.setFromCamera(ndc, camera)
  return towerRay.intersectObjects(towerBody.children.filter((c) => c.isMesh), false).length > 0
}

// ---- Bed ---------------------------------------------------------------------------------------
const bedGroup = new THREE.Group()
// The plate is drawn a hair below Z 0 (0.05 mm; 0.5 mm was visible) and its surface is depth-offset backwards, so model bottoms
// (exactly at Z 0) never z-fight with it. Only the drawing moves: dragging, fit checks and the engine still use Z 0.
const BED_DRAW_OFFSET = -0.05
const BED_DEPTH_OFFSET = { polygonOffset: true, polygonOffsetFactor: 2, polygonOffsetUnits: 2 }
bedGroup.position.z = BED_DRAW_OFFSET
scene.add(bedGroup)
let bed = { width: 0, depth: 0, height: 0 }
let bedKey = null

function insidePolygon(x, y, polygon) {
  let inside = false
  for (let i = 0, j = polygon.length - 1; i < polygon.length; j = i++) {
    const [xi, yi] = polygon[i], [xj, yj] = polygon[j]
    if (yi > y !== yj > y && x < ((xj - xi) * (y - yi)) / (yj - yi) + xi) inside = !inside
  }
  return inside
}

/**
 * Bed slab + grid. [polygon] = outline of a non-rectangular printable_area in bed coordinates (null = the rectangle),
 * [excluded] = rectangles {x, y, w, d} drawn hatched on the plate (printers AC27), [hot] = indices of the ones an object overlaps (stronger red, AC5).
 */
function setBed(width, depth, height, polygon = null, excluded = [], hot = []) {
  const key = JSON.stringify([width, depth, height, polygon, excluded, hot])
  if (bedKey === key) return
  bedKey = key
  // Only a different bed size moves the camera (editing the excluded areas must not).
  const resized = bed.width !== width || bed.depth !== depth || bed.height !== height
  bed = { width, depth, height }
  ghost.setBed(width, depth)
  bedGroup.clear()

  // Dark slab with a 10 / 50 mm grid on top.
  const thickness = Math.max(width, depth) * 0.025
  const slabMaterials = [
    new THREE.MeshLambertMaterial({ color: 0x1f2125 }),
    new THREE.MeshLambertMaterial({ color: 0x1f2125 }),
    new THREE.MeshLambertMaterial({ color: 0x26282d }),
    new THREE.MeshLambertMaterial({ color: 0x26282d }),
    new THREE.MeshBasicMaterial({ color: 0x2e3036, ...BED_DEPTH_OFFSET }),
    new THREE.MeshLambertMaterial({ color: 0x1f2125 }),
  ]
  if (polygon && polygon.length >= 3) {
    // Real outline: extruded shape; ExtrudeGeometry uses material 0 for both caps (the bottom one is hidden) and 1 for the sides.
    const shape = new THREE.Shape(polygon.map(([x, y]) => new THREE.Vector2(x, y)))
    const geometry = new THREE.ExtrudeGeometry(shape, { depth: thickness, bevelEnabled: false })
    const slab = new THREE.Mesh(geometry, [new THREE.MeshBasicMaterial({ color: 0x2e3036, ...BED_DEPTH_OFFSET }), new THREE.MeshLambertMaterial({ color: 0x1f2125 })])
    slab.position.set(0, 0, -thickness - 0.05)
    bedGroup.add(slab)
  } else {
    const slab = new THREE.Mesh(new THREE.BoxGeometry(width, depth, thickness), slabMaterials)
    slab.position.set(width / 2, depth / 2, -thickness / 2 - 0.05)
    bedGroup.add(slab)
  }

  const minor = [], major = []
  const keep = polygon && polygon.length >= 3 ? (x, y) => insidePolygon(x, y, polygon) : () => true
  // Grid lines, cut into 1 mm pieces and clipped to the outline.
  const addLine = (arr, x0, y0, x1, y1) => {
    if (!polygon) {
      arr.push(x0, y0, 0, x1, y1, 0)
      return
    }
    const length = Math.hypot(x1 - x0, y1 - y0)
    const steps = Math.max(1, Math.ceil(length))
    for (let i = 0; i < steps; i++) {
      const a = i / steps, b = (i + 1) / steps
      const mx = x0 + (x1 - x0) * (a + b) / 2, my = y0 + (y1 - y0) * (a + b) / 2
      if (keep(mx, my)) arr.push(x0 + (x1 - x0) * a, y0 + (y1 - y0) * a, 0, x0 + (x1 - x0) * b, y0 + (y1 - y0) * b, 0)
    }
  }
  for (let x = 0; x <= width + 1e-6; x += 10) addLine(x % 50 === 0 ? major : minor, x, 0, x, depth)
  for (let y = 0; y <= depth + 1e-6; y += 10) addLine(y % 50 === 0 ? major : minor, 0, y, width, y)
  const lines = (arr, color) => {
    const geometry = new THREE.BufferGeometry()
    geometry.setAttribute('position', new THREE.Float32BufferAttribute(arr, 3))
    return new THREE.LineSegments(geometry, new THREE.LineBasicMaterial({ color }))
  }
  bedGroup.add(lines(minor, 0x3a3d44))
  bedGroup.add(lines(major, 0x4a4e57))
  if (polygon && polygon.length >= 3) {
    const outline = []
    polygon.forEach(([x, y], i) => {
      const [nx, ny] = polygon[(i + 1) % polygon.length]
      outline.push(x, y, 0.05, nx, ny, 0.05)
    })
    bedGroup.add(lines(outline, 0x6a6f7a))
  }
  excluded.forEach((area, i) => bedGroup.add(hatchedArea(area, hot.includes(i))))
  bedGroup.add(floorGrid(width, depth))
  bedOpacityApplied = 1 // new materials: the next frame applies the lay on face fade again
  if (resized) resetCamera()
}

// Excluded area (printers AC27): translucent red fill, 45 degree hatch lines and an outline, slightly above the plate.
function hatchedArea({ x, y, w, d }, hot = false) {
  const group = new THREE.Group()
  const fill = new THREE.Mesh(
    new THREE.PlaneGeometry(w, d),
    new THREE.MeshBasicMaterial({ color: hot ? 0xe5484d : 0xb42318, transparent: true, opacity: hot ? 0.6 : 0.28, depthWrite: false }),
  )
  fill.position.set(x + w / 2, y + d / 2, 0.08)
  group.add(fill)
  const hatch = []
  const step = 6
  for (let k = -d; k <= w; k += step) {
    // Line y = x - k clipped to the rectangle.
    const x0 = Math.max(0, k), x1 = Math.min(w, k + d)
    if (x1 > x0) hatch.push(x + x0, y + (x0 - k), 0.1, x + x1, y + (x1 - k), 0.1)
  }
  const geometry = (arr) => {
    const g = new THREE.BufferGeometry()
    g.setAttribute('position', new THREE.Float32BufferAttribute(arr, 3))
    return g
  }
  group.add(new THREE.LineSegments(geometry(hatch), new THREE.LineBasicMaterial({ color: hot ? 0xff8a8d : 0xe5484d, transparent: true, opacity: hot ? 1 : 0.8 })))
  const o = [x, y, 0.1, x + w, y, 0.1, x + w, y, 0.1, x + w, y + d, 0.1, x + w, y + d, 0.1, x, y + d, 0.1, x, y + d, 0.1, x, y, 0.1]
  group.add(new THREE.LineSegments(geometry(o), new THREE.LineBasicMaterial({ color: 0xe5484d })))
  return group
}

// XY plane beyond the bed: faint lines continuing the 50 mm grid, fading out with distance.
// Black with low alpha on the light app background, white on the dark one (setDark); skipped inside the bed rectangle.
// One colour uniform shared by every rebuild of the grid.
const floorGridColor = { value: new THREE.Color(0x000000) }

function setDark(dark) {
  floorGridColor.value.setScalar(dark ? 1 : 0)
}

function floorGrid(width, depth) {
  const step = 50
  const extent = Math.max(width, depth) * 6
  const positions = []
  const x0 = -Math.ceil(extent / step) * step, x1 = width + Math.ceil(extent / step) * step
  const y0 = -Math.ceil(extent / step) * step, y1 = depth + Math.ceil(extent / step) * step
  for (let x = x0; x <= x1 + 1e-6; x += step) positions.push(x, y0, 0, x, y1, 0)
  for (let y = y0; y <= y1 + 1e-6; y += step) positions.push(x0, y, 0, x1, y, 0)
  const geometry = new THREE.BufferGeometry()
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3))
  const material = new THREE.ShaderMaterial({
    transparent: true,
    depthWrite: false,
    uniforms: {
      uBedMin: { value: new THREE.Vector2(0, 0) },
      uBedMax: { value: new THREE.Vector2(width, depth) },
      uCenter: { value: new THREE.Vector2(width / 2, depth / 2) },
      uFade: { value: new THREE.Vector2(Math.max(width, depth) * 0.6, Math.max(width, depth) * 3) },
      uOpacity: { value: 1 },
      uColor: floorGridColor,
    },
    vertexShader: /* glsl */ `
      varying vec2 vXY;
      void main() {
        vXY = position.xy;
        gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
      }`,
    fragmentShader: /* glsl */ `
      uniform vec2 uBedMin, uBedMax, uCenter, uFade;
      uniform float uOpacity;
      uniform vec3 uColor;
      varying vec2 vXY;
      void main() {
        if (all(greaterThan(vXY, uBedMin - 0.5)) && all(lessThan(vXY, uBedMax + 0.5))) discard;
        float alpha = uOpacity * 0.13 * (1.0 - smoothstep(uFade.x, uFade.y, distance(vXY, uCenter)));
        gl_FragColor = vec4(uColor, alpha);
      }`,
  })
  const grid = new THREE.LineSegments(geometry, material)
  grid.position.z = -0.05
  grid.renderOrder = -1
  return grid
}

// ---- Camera framing ----------------------------------------------------------------------------
function frameBox() {
  const box = new THREE.Box3(new THREE.Vector3(0, 0, 0), new THREE.Vector3(bed.width, bed.depth, 0))
  const models = modelBox()
  if (models) box.union(models)
  return box
}

// ---- Animated camera moves ---------------------------------------------------------------------
// Screen areas covered by app UI (fractions of the viewport): chips on top, cards at the bottom, layer slider right.
// Viewport fractions covered by app UI; sent by Kotlin per phase (ViewportInsets).
let UI_INSETS = { top: 0.15, bottom: 0.2, left: 0.04, right: 0.04 }
const LAYER_ZOOM_MIN_DISTANCE = 80 // mm: max zoom when focusing a layer (small layers don't fill the screen)
let cameraAnimation = null


function animateCamera(toPosition, toTarget, duration = 600, ease = 'inOut') {
  // Clear leftover swipe momentum: with damping off, update() applies and resets the pending deltas.
  controls.enableDamping = false
  controls.update()
  controls.enableDamping = true
  const from = toOrbit(camera.position, controls.target)
  const to = toOrbit(toPosition, toTarget)
  // Shortest way around.
  let dTheta = to.theta - from.theta
  if (dTheta > Math.PI) dTheta -= 2 * Math.PI
  if (dTheta < -Math.PI) dTheta += 2 * Math.PI
  cameraAnimation = { start: performance.now(), duration, ease, from, to, dTheta, fromTarget: controls.target.clone(), toTarget: toTarget.clone() }
  requestRender()
}

/** Camera relative to its target in z-up spherical coordinates. */
function toOrbit(position, target) {
  const o = position.clone().sub(target)
  const radius = Math.max(o.length(), 1e-6)
  return { radius, theta: Math.atan2(o.y, o.x), phi: Math.acos(THREE.MathUtils.clamp(o.z / radius, -1, 1)) }
}

// Orbits around the (moving) target instead of moving in a straight line: no cutting through the model, no flips.
function applyCameraAnimation() {
  if (!cameraAnimation) return
  const a = cameraAnimation
  const t = Math.min(1, (performance.now() - a.start) / a.duration)
  const e = a.ease === 'out' ? 1 - Math.pow(1 - t, 3) : t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2
  const theta = a.from.theta + a.dTheta * e
  const phi = a.from.phi + (a.to.phi - a.from.phi) * e
  const radius = a.from.radius * Math.pow(a.to.radius / a.from.radius, e) // even zoom speed
  controls.target.lerpVectors(a.fromTarget, a.toTarget, e)
  camera.position.set(
    Math.sin(phi) * Math.cos(theta),
    Math.sin(phi) * Math.sin(theta),
    Math.cos(phi),
  ).multiplyScalar(radius).add(controls.target)
  if (t >= 1) cameraAnimation = null
  else requestRender()
}

/** Fits moves [from, to) into the free part of the viewport, keeping the view direction. */
function zoomToMoves(from, to) {
  if (!toolpaths || to <= from) return
  const box = movesBox(toolpaths, from, to)
  if (box.isEmpty()) return
  const forward = controls.target.clone().sub(camera.position).normalize()
  const { position, target } = fitBox(box, forward, LAYER_ZOOM_MIN_DISTANCE)
  animateCamera(position, target)
}

/**
 * Camera position + target that show [box] looking along [forward], fitted into the viewport area not covered
 * by app UI (UI_INSETS).
 */
function fitBox(box, forward, minDistance = 1, margin = 1, atLeast = 0) {
  const center = box.getCenter(new THREE.Vector3())
  const tanV = Math.tan(THREE.MathUtils.degToRad(camera.fov) / 2)
  const tanH = tanV * camera.aspect
  const freeV = 1 - UI_INSETS.top - UI_INSETS.bottom
  const freeH = 1 - UI_INSETS.left - UI_INSETS.right
  const worldUp = Math.abs(forward.z) > 0.99 ? new THREE.Vector3(0, 1, 0) : camera.up
  const right = new THREE.Vector3().crossVectors(forward, worldUp).normalize()
  const up = new THREE.Vector3().crossVectors(right, forward).normalize()
  // Extent in screen directions (+ depth margin for boxes that aren't flat).
  let halfW = 5, halfH = 5, halfD = 0
  const p = new THREE.Vector3()
  for (const x of [box.min.x, box.max.x]) for (const y of [box.min.y, box.max.y]) for (const z of [box.min.z, box.max.z]) {
    const d = p.set(x, y, z).sub(center)
    halfW = Math.max(halfW, Math.abs(d.dot(right)))
    halfH = Math.max(halfH, Math.abs(d.dot(up)))
    halfD = Math.max(halfD, Math.abs(d.dot(forward)))
  }
  const distance = Math.max(Math.max(halfW / (tanH * freeH), halfH / (tanV * freeV), minDistance) * margin + halfD, atLeast)
  return placeCamera(center, forward, distance)
}

/**
 * Camera looking along [forward] from [distance] at [center]. The target stays on [center] (orbit pivot); the projection offset
 * (viewShift) shows it at the centre of the free area, not the viewport centre.
 */
function placeCamera(center, forward, distance) {
  const target = center.clone()
  const position = target.clone().addScaledVector(forward, -distance)
  // Never hand a non-finite pose to the camera: one NaN breaks every following frame.
  if (![position.x, position.y, position.z, target.x, target.y, target.z].every(Number.isFinite)) {
    return { position: camera.position.clone(), target: controls.target.clone() }
  }
  return { position, target }
}

// Camera presets (cube button). Direction = where the camera looks; tiny y offset keeps OrbitControls stable for top/bottom.
const VIEW_DIRECTIONS = {
  top: new THREE.Vector3(0, 0.02, -1),
  bottom: new THREE.Vector3(0, 0.02, 1),
  front: new THREE.Vector3(0, 1, 0),
  back: new THREE.Vector3(0, -1, 0),
  right: new THREE.Vector3(-1, 0, 0),
  left: new THREE.Vector3(1, 0, 0),
  hero: new THREE.Vector3(-0.45, 1, -0.6), // debug driver only (store screenshots): 3/4 view, a bit flatter than DEFAULT_DIRECTION
}
let cameraRequestId = null

function showView(name) {
  const forward = VIEW_DIRECTIONS[name]?.clone().normalize()
  if (!forward) return
  // Hero frames the model only: toolpaths include the purge line along the bed edge.
  const box = name === 'hero' ? (modelBox() ?? frameBox()) : toolpaths ? toolpathBox() : (modelBox() ?? frameBox())
  const { position, target } = fitBox(box, forward, 1, name === 'hero' ? 1.0 : 1.15)
  animateCamera(position, target, 700)
}

function toolpathBox() {
  return toolpathBounds(toolpaths)
}

const DEFAULT_DIRECTION = new THREE.Vector3(-0.45, 1, -0.85).normalize()

/** Default 3/4 view of bed + model, fitted into the free area. Animated (double tap) or instant (load). */
function resetCamera(animated = false) {
  if (!hasSize()) resetWhenSized = true
  const { position, target } = fitBox(frameBox(), DEFAULT_DIRECTION, 1, 1.05)
  if (animated) {
    animateCamera(position, target, 600)
  } else {
    cameraAnimation = null
    camera.position.copy(position)
    controls.target.copy(target)
    controls.update()
    requestRender()
  }
}

// ---- Selection look (AC7) ------------------------------------------------------------------------
// The selected object is drawn in the selection colour (chosen by Kotlin), every other object semi-transparent while one is selected
// (ghosts: no depth write, drawn after the opaque selected object). Footprint = a ring + translucent fill on the bed in the selection colour.
const ACCENT = 0xc2410c
let selectionColor = '#3b82f6'
const footprintGroup = new THREE.Group()
scene.add(footprintGroup)
let footprintKey = ''
let selectedId = null

const FOOTPRINT_MARGIN = 3 // mm the ring sits outside the object's foot
let footprintCap = 0 // vertices the footprint buffers hold
let footprintFill = null
let footprintLine = null
let footprintRing = new Float64Array(0) // grown polygon, x y pairs
let footprintFollows = false // an animation drives the buffers; Kotlin's static polygon waits until it ends

/** Footprint meshes (fill: triangle fan around the centroid, ring: line loop) with room for [n] ring points; buffers are reused. */
function ensureFootprintCapacity(n) {
  if (footprintFill && n <= footprintCap) return
  footprintCap = Math.max(64, n * 2)
  if (footprintFill) {
    footprintGroup.remove(footprintFill, footprintLine)
    footprintFill.geometry.dispose()
    footprintLine.geometry.dispose()
  } else {
    // Lifted a quarter millimetre and depth-offset so it never fights with the bed surface (flickered at 0.06 mm).
    footprintFill = new THREE.Mesh(
      new THREE.BufferGeometry(),
      new THREE.MeshBasicMaterial({ color: selectionColor, transparent: true, opacity: 0.22, depthWrite: false, polygonOffset: true, polygonOffsetFactor: -4, polygonOffsetUnits: -4 }),
    )
    footprintLine = new THREE.LineLoop(new THREE.BufferGeometry(), new THREE.LineBasicMaterial({ color: selectionColor }))
    footprintFill.frustumCulled = false
    footprintLine.frustumCulled = false
  }
  const fill = new THREE.BufferGeometry()
  fill.setAttribute('position', new THREE.BufferAttribute(new Float32Array((footprintCap + 1) * 3), 3).setUsage(THREE.DynamicDrawUsage))
  fill.setIndex(new THREE.BufferAttribute(new Uint32Array(footprintCap * 3), 1).setUsage(THREE.DynamicDrawUsage))
  const line = new THREE.BufferGeometry()
  line.setAttribute('position', new THREE.BufferAttribute(new Float32Array(footprintCap * 3), 3).setUsage(THREE.DynamicDrawUsage))
  footprintFill.geometry = fill
  footprintLine.geometry = line
  footprintGroup.add(footprintFill, footprintLine)
}

/** Writes the ring polygon [ring] (x y pairs, [n] points, already grown) into the footprint buffers. */
function writeFootprint(ring, n) {
  ensureFootprintCapacity(n)
  let cx = 0, cy = 0
  for (let i = 0; i < n; i++) { cx += ring[i * 2]; cy += ring[i * 2 + 1] }
  cx /= n
  cy /= n
  const fp = footprintFill.geometry.attributes.position.array
  const index = footprintFill.geometry.index.array
  const lp = footprintLine.geometry.attributes.position.array
  fp[0] = cx; fp[1] = cy; fp[2] = 0.25
  for (let i = 0; i < n; i++) {
    const x = ring[i * 2], y = ring[i * 2 + 1]
    fp[3 + i * 3] = x; fp[4 + i * 3] = y; fp[5 + i * 3] = 0.25
    lp[i * 3] = x; lp[i * 3 + 1] = y; lp[i * 3 + 2] = 0.3
    index[i * 3] = 0; index[i * 3 + 1] = 1 + i; index[i * 3 + 2] = 1 + ((i + 1) % n)
  }
  footprintFill.geometry.attributes.position.needsUpdate = true
  footprintFill.geometry.index.needsUpdate = true
  footprintLine.geometry.attributes.position.needsUpdate = true
  footprintFill.geometry.setDrawRange(0, n * 3)
  footprintLine.geometry.setDrawRange(0, n)
}

/** Grows the convex [pts] (x y pairs) by the ring margin and draws it. */
function drawFootprint(pts, n) {
  if (footprintRing.length < n * 2) footprintRing = new Float64Array(Math.max(128, n * 4))
  // The footprint is counter-clockwise (convex hull); make sure.
  let area = 0
  for (let i = 0; i < n; i++) area += pts[i * 2] * pts[((i + 1) % n) * 2 + 1] - pts[((i + 1) % n) * 2] * pts[i * 2 + 1]
  if (area < 0) {
    const r = new Float64Array(n * 2)
    for (let i = 0; i < n; i++) { r[i * 2] = pts[(n - 1 - i) * 2]; r[i * 2 + 1] = pts[(n - 1 - i) * 2 + 1] }
    pts = r
  }
  growPolygonFlat(pts, n, FOOTPRINT_MARGIN, footprintRing)
  writeFootprint(footprintRing, n)
}

function setFootprint(points) {
  const key = JSON.stringify(points) + selectionColor
  if (key === footprintKey) return
  footprintKey = key
  footprintGroup.position.set(0, 0, 0)
  footprintGroup.userData.shown = !!points && points.length >= 3
  if (!footprintGroup.userData.shown) return
  ensureFootprintCapacity(points.length)
  footprintFill.material.color.set(selectionColor)
  footprintLine.material.color.set(selectionColor)
  if (footprintFollows) return // the running animation owns the buffers; applyObjectAnimation redraws Kotlin's polygon at its end
  const flat = new Float64Array(points.length * 2)
  points.forEach((p, i) => { flat[i * 2] = p[0]; flat[i * 2 + 1] = p[1] })
  drawFootprint(flat, points.length)
}

// Convex hulls of the meshes (mesh space, xyz triples) by mesh URL; sent once per mesh by the host (pk.setHull), used to animate the footprint.
const hulls = new Map()

/**
 * Pick proxies of an object: meshes that share the object's geometry (its parts' geometries when the carrier is empty, see
 * carrierGeometry) and follow its matrix. They exist only for the GPU pick pass; the geometry is not copied or uploaded twice.
 */
function pickProxiesOf(entry) {
  const geometries = entry.hasParts && !entry.merged ? entry.partMeshes.map((m) => m.geometry) : [entry.mesh.geometry]
  if (!entry.pickMaterial) entry.pickMaterial = pickMaterial(0)
  if (!entry.pickProxies || entry.pickProxies.length !== geometries.length || geometries.some((g, i) => entry.pickProxies[i].geometry !== g)) {
    entry.pickProxies = geometries.map((g) => {
      const proxy = new THREE.Mesh(g, entry.pickMaterial)
      proxy.matrixAutoUpdate = false
      proxy.matrixWorldAutoUpdate = false
      proxy.frustumCulled = false
      return proxy
    })
  }
  for (const proxy of entry.pickProxies) {
    proxy.matrix.copy(entry.mesh.matrix)
    proxy.matrixWorld.copy(entry.mesh.matrix) // parent (modelGroup) is the identity
  }
  return entry.pickProxies
}

let frameRec = null // { label, frames: [{ t, cpu }] } while paintDebug.frames is recording

function renderFrame() {
  if (tornDown) return // teardown(): the renderer is disposed
  // The view turned or moved under a still pointer: what is highlighted is no longer under it.
  if (fillHighlight?.mesh.visible && !(sameView(camera.matrixWorld, fillHighlight.view) && sameView(camera.projectionMatrix, fillHighlight.projection))) {
    fillHighlight.mesh.visible = false
    fillHighlight.key = null
  }
  if (!frameRec) {
    renderer.render(scene, camera)
    return
  }
  const t0 = performance.now()
  renderer.render(scene, camera)
  const t1 = performance.now()
  frameRec.frames.push({ t: t0, cpu: t1 - t0, calls: renderer.info.render.calls, triangles: renderer.info.render.triangles })
}

/** `PK_TIMING frames <label> ...`: gaps between drawn frames (ms), CPU time of renderer.render, draw calls, triangles, pixel ratio, canvas size. */
function reportFrames(rec) {
  const f = rec.frames
  const q = (list, p) => { const v = [...list].sort((a, b) => a - b); return v.length ? v[Math.min(v.length - 1, Math.floor(p * v.length))] : 0 }
  const gaps = []
  for (let i = 1; i < f.length; i++) { const g = f[i].t - f[i - 1].t; if (g < 250) gaps.push(g) }
  const cpu = f.map((x) => x.cpu)
  const last = f[f.length - 1]
  console.info(`PK_TIMING frames ${rec.label}: ${f.length} frames in ${rec.ms} ms | gap p50=${q(gaps, 0.5).toFixed(1)} p95=${q(gaps, 0.95).toFixed(1)} max=${q(gaps, 1).toFixed(1)} ms | cpu p50=${q(cpu, 0.5).toFixed(1)} p95=${q(cpu, 0.95).toFixed(1)} ms | calls=${last?.calls ?? 0} triangles=${last?.triangles ?? 0} pixelRatio=${renderer.getPixelRatio()} canvas=${renderer.domElement.width}x${renderer.domElement.height} overlayChunks=${overlay ? overlay.chunks.size : 0}`)
}

// ---- Picking ------------------------------------------------------------------------------------
// GPU picking: the visible objects are drawn into a 1 x 1 target (camera frustum narrowed to the touched pixel) with the triangle
// index (gl_VertexID / 3) in RGB and the object number in alpha. No BVH and no CPU work over triangles, so a tap on a 578k triangle
// mesh costs one draw. A multi-part object is drawn from its parts (triangle index = index inside the part; only lay on face uses it, and
// then the object is one merged geometry). STLLoader geometry is non-indexed, which the triangle index relies on.
const pickTarget = new THREE.WebGLRenderTarget(1, 1, { depthBuffer: true })
const pickScene = new THREE.Scene()
const pickCamera = new THREE.PerspectiveCamera()
const pickBuffer = new Uint8Array(4)
const perf = { pickMs: 0, adjacencyMs: 0, regionMs: 0, regionTriangles: 0, triangles: 0 }

function pickMaterial(index) {
  return new THREE.ShaderMaterial({
    blending: THREE.NoBlending,
    side: THREE.DoubleSide, // faulty STLs: a flipped triangle must be pickable
    transparent: false,
    toneMapped: false,
    uniforms: { uIndex: { value: index } },
    vertexShader: /* glsl */ `
      flat varying float vTriangle;
      void main() {
        vTriangle = float(gl_VertexID / 3);
        gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
      }`,
    fragmentShader: /* glsl */ `
      uniform float uIndex;
      flat varying float vTriangle;
      void main() {
        float t = floor(vTriangle + 0.5);
        gl_FragColor = vec4(mod(t, 256.0) / 255.0, mod(floor(t / 256.0), 256.0) / 255.0, floor(t / 65536.0) / 255.0, uIndex / 255.0);
      }`,
  })
}

/** Draws [pickScene] into the 1 x 1 target for canvas point (x, y) in CSS px and reads the pixel into [pickBuffer]. */
function renderPickPixel(x, y) {
  camera.updateMatrixWorld(true)
  const shift = viewOffsetPx() // the pick pixel inside the shifted full image
  camera.setViewOffset(window.innerWidth, window.innerHeight, Math.floor(x) + shift.x, Math.floor(y) + shift.y, 1, 1)
  pickCamera.projectionMatrix.copy(camera.projectionMatrix)
  pickCamera.projectionMatrixInverse.copy(camera.projectionMatrixInverse)
  applyViewShift()
  pickCamera.matrixWorld.copy(camera.matrixWorld)
  pickCamera.matrixWorldInverse.copy(camera.matrixWorldInverse)
  pickCamera.matrixWorldAutoUpdate = false
  renderer.setRenderTarget(pickTarget)
  renderer.render(pickScene, pickCamera)
  renderer.readRenderTargetPixels(pickTarget, 0, 0, 1, 1, pickBuffer)
  renderer.setRenderTarget(null)
}

/** { id, triangle, entry } of the object under canvas point (x, y) in CSS px, or null. */
function pickAt(x, y) {
  if (!modelGroup.visible || objectMeshes.size === 0) return null
  const t0 = performance.now()
  const list = [...objectMeshes.values()].filter((entry) => entry.mesh.visible)
  pickScene.clear()
  list.forEach((entry, i) => {
    pickProxiesOf(entry) // creates the material
    entry.pickMaterial.uniforms.uIndex.value = i + 1
    pickScene.add(...pickProxiesOf(entry))
  })
  if (list.length > 254) list.length = 254
  renderPickPixel(x, y)
  perf.pickMs = performance.now() - t0
  const entry = list[pickBuffer[3] - 1]
  if (!entry || pickBuffer[3] === 0) return null
  return { id: entry.id, triangle: pickBuffer[0] + pickBuffer[1] * 256 + pickBuffer[2] * 65536, entry }
}

// ---- Fill areas (painting AC38a) ----------------------------------------------------------------
// Which area a fill at a point would take, per part of the painted object, worked out in idle slices on the page (geometry.js).
const fillData = new WeakMap() // geometry -> { adjacency (while it is built), neighbours, angle, regions }
const fillTarget = new THREE.WebGLRenderTarget(1, 1, { depthBuffer: true })
const fillPickScene = new THREE.Scene()
const fillPickProxies = new WeakMap() // entry -> meshes, one per part, each with its own pick colour
let fillPrepare = null // the pending idle slice
const FILL_SLICE_MS = 6
const FILL_PICK_BATCH = 64

/** The geometries of an object's parts, in the engine's mesh order. */
const fillGeometries = (entry) => (entry.hasParts && !entry.merged ? entry.partMeshes.map((m) => m.geometry) : [entry.mesh.geometry])

/** Works on the areas of [geometry] at [angle] for about [ms]; returns them once complete, else null. */
function fillRegionsOf(geometry, angle, ms = Infinity) {
  const positions = geometry.attributes.position.array
  let data = fillData.get(geometry)
  if (!data) fillData.set(geometry, (data = { adjacency: adjacencyBuilder(positions, { oriented: true }), neighbours: null, angle: null, regions: null }))
  const end = performance.now() + ms
  if (data.adjacency) {
    if (!data.adjacency.done && !data.adjacency.step(ms)) return null
    data.neighbours = data.adjacency.neighbours
    data.adjacency = null // its hash tables are several times the size of what it found
  }
  if (data.angle !== angle) {
    data.angle = angle
    data.regions = fillRegionsBuilder(positions, data.neighbours, angle)
  }
  if (!data.regions.done && !data.regions.step(Math.max(0, end - performance.now()))) return null
  return data.regions
}

/** Gets the areas of the painted object ready, a slice at a time, so the page never stands still for it. */
function prepareFillAreas() {
  if (fillPrepare !== null || !paint?.fillTool) return
  fillPrepare = setTimeout(() => {
    fillPrepare = null
    if (!paint?.fillTool) return
    const t0 = performance.now()
    for (const geometry of fillGeometries(paint.entry)) {
      const left = FILL_SLICE_MS - (performance.now() - t0)
      if (left <= 0 || !fillRegionsOf(geometry, paint.fillAngle, left)) {
        paint.fillPrepareMs += performance.now() - t0
        prepareFillAreas()
        return
      }
    }
    const ms = paint.fillPrepareMs + performance.now() - t0
    if (ms >= 1) console.info(`PK_TIMING fillAreas angle=${paint.fillAngle} ready in ${ms.toFixed(0)} ms of slices`)
    paint.fillPrepareMs = 0
    if (hoverPoint) hoverFill(hoverPoint)
  }, 0)
}

/**
 * What lies under the canvas points [points] on the painted object: per point { part, triangle } or null. One small render per batch
 * of points (the points of a batch are close together).
 */
function pickFillTriangles(points) {
  const entry = paint.entry
  let proxies = fillPickProxies.get(entry)
  const geometries = fillGeometries(entry)
  if (!proxies || proxies.length !== geometries.length || geometries.some((g, i) => proxies[i].geometry !== g)) {
    proxies = geometries.map((g, i) => {
      const proxy = new THREE.Mesh(g, pickMaterial(i + 1))
      proxy.matrixAutoUpdate = false
      proxy.matrixWorldAutoUpdate = false
      proxy.frustumCulled = false
      return proxy
    })
    fillPickProxies.set(entry, proxies)
  }
  entry.mesh.updateMatrixWorld(true)
  for (const proxy of proxies) {
    proxy.matrix.copy(entry.mesh.matrix)
    proxy.matrixWorld.copy(entry.mesh.matrix)
  }
  fillPickScene.clear()
  fillPickScene.add(...proxies)
  const found = []
  for (let from = 0; from < points.length; from += FILL_PICK_BATCH) {
    const batch = points.slice(from, from + FILL_PICK_BATCH).map(([x, y]) => [Math.floor(x), Math.floor(y)])
    const left = Math.min(...batch.map((p) => p[0])), top = Math.min(...batch.map((p) => p[1]))
    const width = Math.max(...batch.map((p) => p[0])) - left + 1, height = Math.max(...batch.map((p) => p[1])) - top + 1
    const pixels = new Uint8Array(width * height * 4)
    camera.updateMatrixWorld(true)
    const shift = viewOffsetPx()
    camera.setViewOffset(window.innerWidth, window.innerHeight, left + shift.x, top + shift.y, width, height)
    pickCamera.projectionMatrix.copy(camera.projectionMatrix)
    pickCamera.projectionMatrixInverse.copy(camera.projectionMatrixInverse)
    applyViewShift()
    pickCamera.matrixWorld.copy(camera.matrixWorld)
    pickCamera.matrixWorldInverse.copy(camera.matrixWorldInverse)
    pickCamera.matrixWorldAutoUpdate = false
    fillTarget.setSize(width, height)
    renderer.setRenderTarget(fillTarget)
    renderer.render(fillPickScene, pickCamera)
    renderer.readRenderTargetPixels(fillTarget, 0, 0, width, height, pixels)
    renderer.setRenderTarget(null)
    for (const [x, y] of batch) {
      const at = ((height - 1 - (y - top)) * width + (x - left)) * 4 // rows come bottom up
      found.push(pixels[at + 3] === 0 ? null : { part: pixels[at + 3] - 1, triangle: pixels[at] + pixels[at + 1] * 256 + pixels[at + 2] * 65536 })
    }
  }
  return found
}

// ---- Fill highlight (mac AC26) ------------------------------------------------------------------
// With Fill, the area a click would take lies under the mouse or the hovering pen, in the paint's colour but weaker.
const fillHighlightMaterial = new THREE.MeshBasicMaterial({
  transparent: true, opacity: 0.45, depthWrite: false, side: THREE.DoubleSide, toneMapped: false,
  polygonOffset: true, polygonOffsetFactor: -4, polygonOffsetUnits: -4,
})
let fillHighlight = null // { geometry, mesh, key, view, projection }
let hoverPoint = null // canvas point of the mouse / hovering pen
let hoverFrame = null

/** The same up to the noise of the controls, which rebuild the camera's matrices every frame. */
const sameView = (a, b) => a.elements.every((v, i) => Math.abs(v - b.elements[i]) <= 1e-4 * Math.max(1, Math.abs(v)))

/** The pointer hovers at [point]: at most one look per frame. */
function hoverFill(point) {
  hoverPoint = point
  if (hoverFrame === null) hoverFrame = requestAnimationFrame(drawFillHighlight)
}

function hideFillHighlight() {
  if (!fillHighlight?.mesh.visible) return
  fillHighlight.mesh.visible = false
  fillHighlight.key = null
  requestRender()
}

function disposeFillHighlight() {
  hoverPoint = null
  if (!fillHighlight) return
  scene.remove(fillHighlight.mesh)
  fillHighlight.mesh.geometry.deleteAttribute('position') // shared with the model: not ours to free
  fillHighlight.mesh.geometry.dispose()
  fillHighlight = null
  requestRender()
}

/** The highlight mesh of one part: the part's own vertices, an index of its own that holds the area shown. */
function fillHighlightFor(geometry) {
  if (fillHighlight?.geometry === geometry) return fillHighlight
  const keep = hoverPoint
  disposeFillHighlight()
  hoverPoint = keep
  const drawn = new THREE.BufferGeometry()
  drawn.setAttribute('position', geometry.attributes.position)
  drawn.setIndex(new THREE.BufferAttribute(new Uint32Array(geometry.attributes.position.count), 1).setUsage(THREE.DynamicDrawUsage))
  const mesh = new THREE.Mesh(drawn, fillHighlightMaterial)
  mesh.matrixAutoUpdate = false
  mesh.frustumCulled = false
  mesh.renderOrder = 3
  mesh.visible = false
  scene.add(mesh)
  fillHighlight = { geometry, mesh, key: null, view: new THREE.Matrix4(), projection: new THREE.Matrix4() }
  return fillHighlight
}

function drawFillHighlight() {
  hoverFrame = null
  if (!hoverPoint || !paintMode || !paint.fillTool || paint.stroke || paint.fill || mouse) return hideFillHighlight()
  const hit = pickFillTriangles([[hoverPoint.x, hoverPoint.y]])[0]
  if (!hit) return hideFillHighlight()
  const geometry = fillGeometries(paint.entry)[hit.part]
  const t0 = performance.now()
  const regions = fillRegionsOf(geometry, paint.fillAngle, 0) // never waits: prepareFillAreas looks again once they are there
  if (!regions) {
    hideFillHighlight()
    prepareFillAreas()
    return
  }
  const highlight = fillHighlightFor(geometry)
  const colour = paint.value === 0 ? '#FFFFFF' : paintHex() ?? '#FFFFFF' // Erase: neutral
  const key = `${regions.labels[hit.triangle]}:${paint.fillAngle}:${colour}`
  camera.updateMatrixWorld()
  highlight.view.copy(camera.matrixWorld)
  highlight.projection.copy(camera.projectionMatrix)
  if (key === highlight.key) return // the same area: nothing to do
  const triangles = regions.triangles(regions.labels[hit.triangle])
  const index = highlight.mesh.geometry.index
  const count = triangleIndex(triangles, index.array)
  index.clearUpdateRanges()
  index.addUpdateRange(0, count)
  index.needsUpdate = true
  highlight.mesh.geometry.setDrawRange(0, count)
  paint.entry.mesh.updateMatrixWorld(true)
  highlight.mesh.matrix.copy(paint.entry.mesh.matrixWorld)
  highlight.mesh.matrixWorldNeedsUpdate = true
  highlight.mesh.visible = true
  highlight.key = key
  fillHighlightMaterial.color.set(colour)
  if (performance.now() - t0 > 8) console.info(`PK_TIMING fillHighlight ${triangles.length} triangles in ${(performance.now() - t0).toFixed(1)} ms`)
  requestRender()
}

// ---- Lay on face (AC20, AC21) ---------------------------------------------------------------------
// Kotlin sends layOnFace = object id: only that object is drawn (no bed, no other objects), the camera is free to turn around it.
// A tap grows the coplanar region (connected triangles within 1 degree of the tapped one) and reports its world normal.
let layMode = false
let layKind = 'lay' // 'lay' (lay on face) or 'paint' (paint workspace)
let layId = null
let layRegion = null // { entry, region, mesh, lines }
let savedView = null
let lastResetViewId = null
const adjacency = new WeakMap() // geometry -> { builder, neighbours }
let adjacencyTimer = null

function adjacencyFor(geometry) {
  let item = adjacency.get(geometry)
  if (!item) {
    item = { builder: adjacencyBuilder(geometry.attributes.position.array), ms: 0 }
    adjacency.set(geometry, item)
  }
  return item
}

/** Builds the adjacency of the lay on face object in idle slices (6 ms each) while the user looks around. */
function prepareAdjacency(geometry) {
  const item = adjacencyFor(geometry)
  clearTimeout(adjacencyTimer)
  const tick = () => {
    if (item.builder.done) return
    const t0 = performance.now()
    item.builder.step(6)
    item.ms += performance.now() - t0
    if (item.builder.done) {
      perf.adjacencyMs = item.ms
      console.log(`[pk-perf] adjacency ${Math.round(item.ms)} ms (${geometry.attributes.position.count / 3} triangles)`)
    } else {
      adjacencyTimer = setTimeout(tick, 0)
    }
  }
  adjacencyTimer = setTimeout(tick, 30)
}

function clearRegion() {
  if (!layRegion) return
  layRegion.entry.mesh.remove(layRegion.mesh, layRegion.lines)
  for (const o of [layRegion.mesh, layRegion.lines]) {
    o.geometry.dispose()
    o.material.dispose()
  }
  layRegion = null
  requestRender()
}

function layBox() {
  const entry = objectMeshes.get(layId)
  if (!entry) return null
  entry.mesh.updateMatrixWorld(true)
  const geometry = entry.mesh.geometry
  return geometry.boundingBox.clone().applyMatrix4(entry.mesh.matrixWorld)
}

/** "Reset view" (lay on face button, right-click menu): back to the default view of what is shown, the paint workspace's pan undone. */
function resetView() {
  if (!layMode) {
    resetCamera(true)
    return
  }
  if (paintPan.x !== 0 || paintPan.y !== 0) {
    paintPan = { x: 0, y: 0 }
    updateViewShift(true)
  }
  resetLayView(true)
}

/** Default view of the lay on face object: the 3/4 direction of the plate, fitted into the free part of the viewport. */
function resetLayView(animated) {
  const box = layBox()
  if (!box) return
  const { position, target } = fitBox(box, DEFAULT_DIRECTION, 1, 1.25)
  if (animated) {
    animateCamera(position, target, 500)
  } else {
    cameraAnimation = null
    camera.position.copy(position)
    controls.target.copy(target)
    controls.update()
    requestRender()
  }
}

// Enter / leave transition (AC20): the bed and every other object fade out while the camera glides to the object; leaving reverses it.
// layMixValue: 0 = plate scene, 1 = only the lay on face object. layKeepId = the object that stays while the others fade.
let layMixValue = 0
let layMixAnim = null
let layKeepId = null
const LAY_MS = 450
let bedOpacityApplied = 1
const fadedMaterials = new WeakMap() // base material -> transparent clone

function setLayMix(target, animated) {
  if (!animated) {
    layMixValue = target
    layMixAnim = null
  } else if (layMixValue !== target) {
    layMixAnim = { from: layMixValue, to: target, start: performance.now() }
  }
  requestRender()
}

function fadedMaterial(base, fade) {
  let material = fadedMaterials.get(base)
  if (!material) {
    material = base.clone()
    material.transparent = true
    material.depthWrite = false
    fadedMaterials.set(base, material)
  }
  material.opacity = (base.transparent ? base.opacity : 1) * fade
  return material
}

function setBedOpacity(fade) {
  bedGroup.traverse((o) => {
    const list = Array.isArray(o.material) ? o.material : o.material ? [o.material] : []
    for (const m of list) {
      if (m.uniforms?.uOpacity) {
        m.uniforms.uOpacity.value = fade
        continue
      }
      m.userData.base ??= { opacity: m.opacity, transparent: m.transparent }
      const transparent = fade < 1 || m.userData.base.transparent
      // three.js compiles opaque materials with alpha forced to 1: switching `transparent` needs a recompile, else the plate never fades.
      if (m.transparent !== transparent) {
        m.transparent = transparent
        m.needsUpdate = true
      }
      m.opacity = m.userData.base.opacity * fade
    }
  })
  bedOpacityApplied = fade
}

function applyLayMix() {
  if (layMixAnim) {
    const t = Math.min(1, (performance.now() - layMixAnim.start) / LAY_MS)
    layMixValue = layMixAnim.from + (layMixAnim.to - layMixAnim.from) * easeOut(t)
    if (t >= 1) {
      layMixValue = layMixAnim.to
      layMixAnim = null
    } else {
      requestRender()
    }
  }
  if (!layMode && layMixValue === 0) layKeepId = null
  const fade = 1 - layMixValue
  for (const entry of objectMeshes.values()) {
    const other = layKeepId !== null && entry.id !== layKeepId
    entry.mesh.visible = !(other && fade <= 0.001)
    const base = windowModel ? windowModelMaterial : entry.base
    const material = carrierMaterial(entry, other && fade < 0.999 ? fadedMaterial(base, fade) : base)
    if (entry.mesh.material !== material) entry.mesh.material = material
  }
  if (bedOpacityApplied !== fade) setBedOpacity(fade)
}

/**
 * Lay on face needs the triangles of a multi-part object in one array (triangle index, adjacency, region): its parts' positions are
 * concatenated into the carrier geometry while the mode is on (positions only, ~36 B per triangle) and dropped on leave.
 */
function mergeParts(entry) {
  if (!entry.hasParts || entry.merged) return
  const arrays = entry.partMeshes.map((m) => m.geometry.attributes.position.array)
  const merged = new Float32Array(arrays.reduce((n, a) => n + a.length, 0))
  let at = 0
  for (const a of arrays) {
    merged.set(a, at)
    at += a.length
  }
  const geometry = new THREE.BufferGeometry().setAttribute('position', new THREE.BufferAttribute(merged, 3))
  geometry.boundingBox = entry.mesh.geometry.boundingBox
  geometry.boundingSphere = entry.mesh.geometry.boundingSphere
  entry.mergedGeometry = geometry
  entry.merged = true
  entry.mesh.geometry = geometry
}

function unmergeParts(entry) {
  if (!entry.merged) return
  entry.merged = false
  if (entry.ownCarrier) entry.mesh.geometry = entry.ownCarrier
  entry.mergedGeometry?.dispose()
  entry.mergedGeometry = null
}

function setLayMode(id, kind = 'lay') {
  const next = id != null && objectMeshes.has(id) ? id : null
  if (next === layId && (next === null || kind === layKind)) return
  if (layMode) {
    // Leave: the plate scene fades back in and the camera glides back to where it was.
    const leaving = objectMeshes.get(layId)
    if (layKind === 'paint') endPaintWorkspace()
    if (leaving) unmergeParts(leaving)
    clearRegion()
    clearTimeout(adjacencyTimer)
    layMode = false
    layId = null
    setLayMix(0, true)
    if (paintPan.x !== 0 || paintPan.y !== 0) {
      paintPan = { x: 0, y: 0 }
      updateViewShift(true)
    }
    if (savedView) {
      animateCamera(savedView.position, savedView.target, 500)
      savedView = null
    }
  }
  if (next !== null) {
    savedView = { position: camera.position.clone(), target: controls.target.clone() }
    layMode = true
    layKind = kind
    layId = next
    layKeepId = next
    setLayMix(1, true)
    resetLayView(true)
    if (kind === 'lay') {
      mergeParts(objectMeshes.get(next))
      prepareAdjacency(objectMeshes.get(next).mesh.geometry)
    }
  }
  requestRender()
}

function tapFace(hit) {
  if (!layMode || layKind !== 'lay') return
  const entry = objectMeshes.get(layId)
  if (!entry) return
  if (!hit || hit.id !== layId) {
    if (layRegion) {
      clearRegion()
      send('faceCleared')
    }
    return
  }
  const geometry = entry.mesh.geometry
  const positions = geometry.attributes.position.array
  const item = adjacencyFor(geometry)
  if (!item.builder.done) {
    const t0 = performance.now()
    item.builder.step(Infinity)
    item.ms += performance.now() - t0
    perf.adjacencyMs = item.ms
  }
  if (layRegion?.region.contains(hit.triangle) && layRegion.entry === entry) {
    clearRegion()
    send('faceCleared')
    return
  }
  const t0 = performance.now()
  const region = growRegion(positions, item.builder.neighbours, hit.triangle)
  perf.regionMs = performance.now() - t0
  if (!region) return // degenerate triangle
  perf.regionTriangles = region.triangles.length
  console.log(`[pk-perf] pick ${perf.pickMs.toFixed(1)} ms, region ${perf.regionMs.toFixed(1)} ms (${region.triangles.length} triangles${region.capped ? ', capped' : ''}), adjacency ${Math.round(perf.adjacencyMs)} ms`)
  clearRegion()
  const normalMatrix = new THREE.Matrix3().getNormalMatrix(entry.mesh.matrixWorld)
  const normal = new THREE.Vector3(...region.normal).applyNormalMatrix(normalMatrix).normalize()
  // The user tapped the side they see: point the normal at the viewer, whichever way the (possibly flipped) triangle is wound.
  const o = hit.triangle * 9
  const centroid = new THREE.Vector3(
    (positions[o] + positions[o + 3] + positions[o + 6]) / 3,
    (positions[o + 1] + positions[o + 4] + positions[o + 7]) / 3,
    (positions[o + 2] + positions[o + 5] + positions[o + 8]) / 3,
  ).applyMatrix4(entry.mesh.matrixWorld)
  if (normal.dot(centroid.sub(camera.position)) > 0) {
    normal.negate()
    region.normal = region.normal.map((v) => -v)
  }
  showRegion(entry, region)
  send('facePicked', { x: normal.x, y: normal.y, z: normal.z })
}

/** Accent fill + white boundary on the picked region, lifted a hair off the surface along its normal. */
function showRegion(entry, region) {
  const positions = entry.mesh.geometry.attributes.position.array
  const radius = entry.mesh.geometry.boundingBox.getSize(new THREE.Vector3()).length() / 2
  const lift = Math.max(radius * 0.0015, 0.01)
  const [nx, ny, nz] = region.normal.map((v) => v * lift)
  const fill = new Float32Array(region.triangles.length * 9)
  region.triangles.forEach((t, i) => {
    for (let k = 0; k < 9; k += 3) {
      fill[i * 9 + k] = positions[t * 9 + k] + nx
      fill[i * 9 + k + 1] = positions[t * 9 + k + 1] + ny
      fill[i * 9 + k + 2] = positions[t * 9 + k + 2] + nz
    }
  })
  const mesh = new THREE.Mesh(
    new THREE.BufferGeometry().setAttribute('position', new THREE.BufferAttribute(fill, 3)),
    new THREE.MeshBasicMaterial({ color: ACCENT, side: THREE.DoubleSide, polygonOffset: true, polygonOffsetFactor: -2, polygonOffsetUnits: -2 }),
  )
  mesh.frustumCulled = false
  const edges = new Float32Array(region.boundary.length * 6)
  region.boundary.forEach((half, i) => {
    const t = Math.floor(half / 3), e = half % 3, a = t * 9 + e * 3, b = t * 9 + ((e + 1) % 3) * 3
    edges.set([positions[a] + nx * 1.5, positions[a + 1] + ny * 1.5, positions[a + 2] + nz * 1.5, positions[b] + nx * 1.5, positions[b + 1] + ny * 1.5, positions[b + 2] + nz * 1.5], i * 6)
  })
  const lines = new THREE.LineSegments(
    new THREE.BufferGeometry().setAttribute('position', new THREE.BufferAttribute(edges, 3)),
    new THREE.LineBasicMaterial({ color: 0xffffff }),
  )
  lines.frustumCulled = false
  entry.mesh.add(mesh, lines)
  layRegion = { entry, region, mesh, lines }
  requestRender()
}

// ---- Paint workspace ----------------------------------------------------------------
// The brush is Orca's TriangleSelector running in the engine (Kotlin forwards each step). The scene carries `paint` = { objectId, ready,
// epoch, mode, brushState, sizeMm, penMode, fingerPaints } while the workspace is open (it reuses the lay on face isolation: layKind
// 'paint') and `paintPreview` = { objectId, epoch } for the selected object on the plate (AC30, both modes). The painted geometry does
// not come in the scene but as `pk.paintApply(render)` calls (CanvasPaintRender: base64 of the engine's render format, see
// paint.js parseRender), once each and in order, tagged with the epoch of the scene that shows them.
// One finger / the pen sends 'paintStep' events (ray + camera in the object's mesh file coordinates, brush radius there, first flag), at most
// one in flight: the next goes out when the render that answers it was applied (pointer moves in between are coalesced). A finished
// stroke is 'paintStrokeEnd', a taken back one (AC12, pointer cancel) 'paintStrokeCancel'. Painted geometry is drawn as overlay meshes
// (one per chunk, enforcer / blocker) that are children of the object's mesh, so they follow its transform; paintApplied tells Kotlin
// a render was received.
const PAINT_COLORS = [['#16A34A', '#7C3AED'], ['#0891B2', '#DB2777']] // [mode][enforcer, blocker]
const STRAY_MS = 350 // a second finger this soon after a stroke started takes the stroke back (AC12)
const STRAY_PX = 40 // ... and so does one that lands while the first finger has not travelled further than this (accidental paint)
let paintMode = false // the workspace is open and ready: pointers paint
let paint = null // the workspace, see startPaintWorkspace
let paintTarget = null // { objectId, epoch, workspace } the scene says to draw paint for
let overlay = null // { epoch, objectId, group, chunks: Map('<mesh>:<mode>:<chunk>' -> { meshes: [THREE.Mesh] }) }
let replayingPointer = false
const renderGate = createRenderGate()
const paintUniforms = { uPaintPeriod: { value: 7 } }
const paintPerf = []

/** Lit, translucent overlay material for one mode / state; blockers are hatched in screen space (diagonal stripes of full and half opacity). */
function makePaintMaterial(hex, blocker) {
  const material = new THREE.MeshStandardMaterial({
    color: hex, roughness: 0.65, metalness: 0.0, side: THREE.DoubleSide, flatShading: true,
    transparent: true, depthWrite: false, polygonOffset: true, polygonOffsetFactor: -2, polygonOffsetUnits: -2,
  })
  material.userData.blocker = blocker
  material.customProgramCacheKey = () => (blocker ? 'pk-paint-blocker' : 'pk-paint-enforcer')
  if (blocker) {
    material.onBeforeCompile = (shader) => {
      shader.uniforms.uPaintPeriod = paintUniforms.uPaintPeriod
      shader.fragmentShader = shader.fragmentShader
        .replace('#include <common>', '#include <common>\nuniform float uPaintPeriod;')
        .replace('#include <color_fragment>', '#include <color_fragment>\ndiffuseColor.a *= mix(0.5, 1.0, step(0.5, fract((gl_FragCoord.x + gl_FragCoord.y) / uPaintPeriod)));')
    }
  }
  return material
}

const paintMaterials = PAINT_COLORS.map((pair) => pair.map((hex, i) => makePaintMaterial(hex, i === 1)))
// Colour mode: one material per state 1..24 (index state - 1), coloured by the project's slot colours (setPaintPalette; AC13).
paintMaterials[COLOR] = Array.from({ length: COLOR_STATES }, (_, i) => makePaintMaterial(slotColor(null, i + 1), false))
let paintPalette = [] // the scene's paintPalette: slot colours as '#RRGGBB', index 0 = slot 1

/** Slot colour changes recolour the colour paint at once (AC13). */
function setPaintPalette(palette) {
  const next = palette ?? []
  // No palette = nothing painted is left; keep the colours (a deleted painted model still shrinks away in them).
  if (next.length === 0) return
  if (next.length === paintPalette.length && next.every((c, i) => c === paintPalette[i])) return
  paintPalette = next
  paintMaterials[COLOR].forEach((material, i) => material.color.set(slotColor(paintPalette, i + 1)))
  requestRender()
}

/** The overlay material of a render group: supports / seam state 1 = enforcer, 2 = blocker; colour state n = palette entry n. */
function paintMaterialFor(mode, state) {
  return paintMaterials[mode]?.[state - 1]
}

/** The current mode at full strength, the other at 22 % (AC8); [both] (plate preview, AC30) draws both at full strength. */
function setPaintStrength(mode, both) {
  paintMaterials.forEach((pair, m) => pair.forEach((material) => {
    const full = material.userData.blocker || m === COLOR ? 1 : 0.92 // colour paint is what prints: opaque
    material.opacity = both || m === mode ? full : full * 0.22
  }))
  paintUniforms.uPaintPeriod.value = 7 * Math.min(window.devicePixelRatio, 2) / 1.4
  requestRender()
}

/**
 * While a stroke runs, chunks the engine's renders replace are not disposed but kept (detached) in [paint.journal]: a taken back stroke
 * (AC12) puts them back at once, without the engine re-sending its geometry; a finished one disposes them. Key -> old chunk or null (new).
 */
function detachChunk(chunk) {
  for (const mesh of chunk.meshes) mesh.parent?.remove(mesh)
}

function releaseChunk(o, key, chunk) {
  if (paint?.journal && !paint.journal.has(key)) {
    detachChunk(chunk)
    paint.journal.set(key, chunk)
  } else {
    disposeChunk(chunk)
  }
}

function disposeJournal(journal) {
  for (const chunk of journal.values()) if (chunk) for (const mesh of chunk.meshes) mesh.geometry.dispose()
}

/** The stroke is taken back: every chunk it replaced or added goes back to what it was. */
function restoreJournal() {
  const journal = paint.journal
  paint.journal = null
  const o = overlay
  if (!journal || !o) return
  for (const [key, old] of journal) {
    const now = o.chunks.get(key)
    if (now) {
      disposeChunk(now)
      o.chunks.delete(key)
    }
    if (old) {
      for (const mesh of old.meshes) o.group.add(mesh)
      o.chunks.set(key, old)
    }
  }
  requestRender()
}

function disposeChunk(chunk) {
  for (const mesh of chunk.meshes) {
    mesh.parent?.remove(mesh)
    mesh.geometry.dispose()
  }
}

function disposeOverlay() {
  if (!overlay) return
  for (const chunk of overlay.chunks.values()) disposeChunk(chunk)
  overlay.group.parent?.remove(overlay.group)
  overlay = null
  requestRender()
}

/** The overlay of the active epoch, created under the object's mesh; null while the object is not on the canvas. */
function ensureOverlay() {
  if (!paintTarget) return null
  if (overlay && overlay.epoch === paintTarget.epoch && overlay.objectId === paintTarget.objectId && overlay.group.parent === objectMeshes.get(overlay.objectId)?.mesh) return overlay
  disposeOverlay()
  const entry = objectMeshes.get(paintTarget.objectId)
  if (!entry) return null
  const group = new THREE.Group()
  group.matrixAutoUpdate = false
  entry.mesh.add(group)
  overlay = { epoch: paintTarget.epoch, objectId: paintTarget.objectId, group, chunks: new Map() }
  return overlay
}

// AC14: the colour paint of every other painted object on the plate: one overlay per epoch (the scene's `paintPreviews`).
const extraOverlays = new Map() // epoch -> { epoch, objectId, group, chunks }
let extraTargets = new Map() // epoch -> objectId

function disposeExtra(epoch) {
  const o = extraOverlays.get(epoch)
  if (!o) return
  for (const chunk of o.chunks.values()) disposeChunk(chunk)
  o.group.parent?.remove(o.group)
  extraOverlays.delete(epoch)
}

/** The overlay of one of the other objects' preview epochs, created under that object's mesh (moved when the mesh was rebuilt). */
function ensureExtraOverlay(epoch) {
  const objectId = extraTargets.get(epoch)
  const entry = objectId ? objectMeshes.get(objectId) : null
  if (!entry) return null
  let o = extraOverlays.get(epoch)
  if (!o) {
    const group = new THREE.Group()
    group.matrixAutoUpdate = false
    o = { epoch, objectId, group, chunks: new Map() }
    extraOverlays.set(epoch, o)
  }
  if (o.group.parent !== entry.mesh) entry.mesh.add(o.group)
  return o
}

function syncExtraPreviews(list) {
  const next = new Map((list ?? []).map((pv) => [pv.epoch, pv.objectId]))
  for (const epoch of [...extraOverlays.keys()]) if (next.get(epoch) !== extraTargets.get(epoch) || !next.has(epoch)) disposeExtra(epoch)
  extraTargets = next
  requestRender()
}

function applyBlock(o, block, meshOffset, preview = false) {
  const mesh = block.mesh + meshOffset
  const prefix = `${mesh}:${block.mode}:`
  if (block.full) {
    for (const [key, chunk] of [...o.chunks]) {
      if (!key.startsWith(prefix)) continue
      releaseChunk(o, key, chunk)
      o.chunks.delete(key)
    }
  }
  if (block.full && (preview || (paintTarget && !paintTarget.workspace))) {
    // The plate preview is never edited: one mesh per state instead of a mesh per chunk (a painted Benchy is 270 chunks = 560 draw calls).
    const meshes = []
    const states = new Set()
    for (const c of block.chunks) for (const g of c.groups) states.add(g.state)
    for (const state of [...states].sort((a, b) => a - b)) {
      const material = paintMaterialFor(block.mode, state)
      if (!material) continue
      const groups = block.chunks.flatMap((c) => c.groups.filter((g) => g.state === state))
      const total = groups.reduce((n, g) => n + g.soup.length, 0)
      if (total === 0) continue
      const soup = new Float32Array(total)
      let at = 0
      for (const g of groups) {
        soup.set(g.soup, at)
        at += g.soup.length
      }
      const geometry = new THREE.BufferGeometry()
      geometry.setAttribute('position', new THREE.BufferAttribute(soup, 3))
      const m = new THREE.Mesh(geometry, material)
      m.frustumCulled = false
      m.matrixAutoUpdate = false
      m.renderOrder = 2
      o.group.add(m)
      meshes.push(m)
    }
    if (meshes.length > 0) o.chunks.set(prefix + 'all', { meshes })
    return
  }
  for (const c of block.chunks) {
    const key = prefix + c.id
    const old = o.chunks.get(key)
    if (old) {
      releaseChunk(o, key, old)
      o.chunks.delete(key)
    } else if (paint?.journal && !paint.journal.has(key)) {
      paint.journal.set(key, null)
    }
    const meshes = []
    for (const { state, soup } of c.groups) {
      const material = paintMaterialFor(block.mode, state)
      if (soup.length === 0 || !material) continue
      const geometry = new THREE.BufferGeometry()
      geometry.setAttribute('position', new THREE.BufferAttribute(soup, 3))
      const m = new THREE.Mesh(geometry, material)
      m.frustumCulled = false
      m.matrixAutoUpdate = false
      m.renderOrder = 2
      o.group.add(m)
      meshes.push(m)
    }
    if (meshes.length > 0) o.chunks.set(key, { meshes })
  }
}

/** Draws one render of the engine; an answer to a brush step also releases the next step and sizes the brush circle. */
function applyRender(render) {
  const extra = extraTargets.has(render.epoch) && render.epoch !== paintTarget?.epoch
  const o = extra ? ensureExtraOverlay(render.epoch) : ensureOverlay()
  if (o && render.data && render.data.length && !render.answers) console.info(`[pk-paint] preview render of epoch ${render.epoch} applied to ${extra ? 'extra' : 'main'} overlay of ${o.objectId} (${render.data.length} chars)`)
  if (!o && render.data && render.data.length) console.warn(`[pk-paint] render of epoch ${render.epoch} dropped: no ${extra ? 'extra ' : ''}overlay (object ${extra ? extraTargets.get(render.epoch) : paintTarget?.objectId} not on the canvas)`)
  const cancelled = paint && render.answers && render.answers <= paint.cancelledUpTo // a step of a stroke that was taken back
  if (o && !cancelled && render.data && render.data.length) {
    const t0 = performance.now()
    const bytes = typeof render.data === 'string' ? decodeBase64(render.data) : render.data
    for (const block of parseRender(bytes)) applyBlock(o, block, render.meshOffset ?? 0, extra)
    paintPerf.push({ apply: performance.now() - t0, bytes: render.data.length })
    if (paintPerf.length > 2000) paintPerf.splice(0, 1000)
    requestRender()
  }
  if (render.answers && paint) {
    if (render.arrived !== undefined) {
      const done = clockMs()
      const sent = paint.steps.get(render.answers)
      paint.stroke?.parts.push({
        toKotlin: sent ? render.received - sent.sentEpoch : 0, engine: render.engineMs, back: render.arrived - render.out, fetch: render.fetched - render.arrived, apply: done - render.fetched,
        total: sent ? performance.now() - sent.at : 0,
      })
      const doneAt = performance.now()
      requestAnimationFrame(() => paint?.stroke?.frames.push(performance.now() - doneAt))
    }
    onStepAnswered(render)
  }
}

/** `PK_TIMING paintPhase page <label> at=<epoch ms mod 100000>`: the open path's page side, same clock as Kotlin's paintPhase lines. */
function pageTime(label) {
  console.info(`PK_TIMING paintPhase page ${label} at=${Math.round(clockMs() % 100000)}`)
}

/** pk.paintApply: the host hands over one render (once, in order). */
function paintApply(render) {
  pageTime(`paintApply ${render.data?.length ?? 0} chars`)
  for (const r of renderGate.push(render)) applyRender(r)
  pageTime('paintApplied')
  send('paintApplied', { id: render.id })
}

const clockMs = () => performance.timeOrigin + performance.now() // epoch ms, the clock Kotlin stamps with

/** pk.paintStepApply: the render of one brush step on the fast path (no ack); stamps are Kotlin clock epoch ms, [blob] the id of the bytes to fetch (0 = none). */
function paintStepApply(epoch, answers, hit, distance, received, engineMs, out, blob, meshOffset = 0) {
  const arrived = clockMs()
  const finish = (data) => {
    const render = { epoch, answers, hit, distance, data, meshOffset, arrived, received, engineMs, out, fetched: clockMs() }
    for (const r of renderGate.push(render)) applyRender(r)
  }
  if (!blob) {
    finish(null)
    return
  }
  fetch(new URL(`/paint/${blob}`, location.href)).then((r) => r.arrayBuffer()).then((buffer) => finish(new Uint8Array(buffer)), () => finish(null))
}

// ---- Brush circle -------------------------------------------------------------------------------------------------
const brushRay = new THREE.Raycaster()
const brushInverse = new THREE.Matrix4()
const brushRight = new THREE.Vector3()
const brushRing = document.createElement('div')
brushRing.style.cssText = 'position:fixed;left:0;top:0;pointer-events:none;border-radius:50%;display:none;box-sizing:border-box;border:2px solid #fff;box-shadow:0 0 0 1px rgba(0,0,0,.35),inset 0 0 0 1px rgba(0,0,0,.25);z-index:5'
document.body.appendChild(brushRing)
let brushHideTimer = null

/** The colour of what is being painted, undefined for Erase. */
const paintHex = () => (paint.value === 0 ? undefined : paint.mode === COLOR ? slotColor(paintPalette, paint.value) : PAINT_COLORS[paint.mode][paint.value - 1])

function brushColor() {
  if (!paint) return 'rgba(255,255,255,0.18)'
  const hex = paintHex()
  if (!hex) return 'rgba(255,255,255,0.18)'
  const n = parseInt(hex.slice(1), 16)
  return `rgba(${n >> 16},${(n >> 8) & 255},${n & 255},0.28)`
}

function showBrush(x, y, radiusPx, autoHideMs = 0) {
  const r = Math.max(radiusPx, 3)
  brushRing.style.display = 'block'
  brushRing.style.width = brushRing.style.height = `${2 * r}px`
  brushRing.style.transform = `translate(${x - r}px, ${y - r}px)`
  brushRing.style.background = brushColor()
  clearTimeout(brushHideTimer)
  if (autoHideMs > 0) brushHideTimer = setTimeout(hideBrush, autoHideMs)
}

/** A white ring where a fill landed (the tap marker); fades out in 300 ms. */
const tapRing = document.createElement('div')
tapRing.style.cssText = 'position:fixed;left:0;top:0;width:32px;height:32px;margin:-16px 0 0 -16px;pointer-events:none;border-radius:50%;box-sizing:border-box;border:2.5px solid #fff;background:rgba(255,255,255,.35);opacity:0;z-index:5;transition:opacity 300ms ease-out'
const tapDot = document.createElement('div')
tapDot.style.cssText = 'position:absolute;left:50%;top:50%;width:10px;height:10px;margin:-5px 0 0 -5px;border-radius:50%;background:#fff'
tapRing.appendChild(tapDot)
document.body.appendChild(tapRing)

function showTapRing(x, y) {
  tapRing.style.transition = 'none'
  tapRing.style.transform = `translate(${x}px, ${y}px)`
  tapRing.style.opacity = '1'
  void tapRing.offsetWidth
  tapRing.style.transition = 'opacity 300ms ease-out'
  tapRing.style.opacity = '0'
}

function hideBrush() {
  clearTimeout(brushHideTimer)
  brushRing.style.display = 'none'
}

/** Screen radius (CSS px) of the brush at world point [world] for a brush of [paint.sizeMm]. */
function brushRadiusPx(world) {
  camera.updateMatrixWorld()
  brushRight.setFromMatrixColumn(camera.matrixWorld, 0)
  const a = world.clone().project(camera)
  const b = world.clone().addScaledVector(brushRight, paint.sizeMm / 2).project(camera)
  return (Math.abs(b.x - a.x) * window.innerWidth) / 2
}

function brushRadiusAtCentre() {
  const box = layBox()
  return box ? brushRadiusPx(box.getCenter(new THREE.Vector3())) : 10
}

/** Brush circle in the middle of the model view while the size slider moves (AC14). */
function previewBrushSize() {
  const box = layBox()
  if (!box) return
  const centre = box.getCenter(new THREE.Vector3())
  const p = centre.clone().project(camera)
  showBrush(((p.x + 1) / 2) * window.innerWidth, ((1 - p.y) / 2) * window.innerHeight, brushRadiusPx(centre), 900)
}

// ---- Workspace --------------------------------------------------------------------------------------------------
function startPaintWorkspace(p) {
  endPaintWorkspace()
  const entry = objectMeshes.get(p.objectId)
  if (!entry) return
  paint = {
    id: p.objectId, epoch: p.epoch, entry,
    mode: 0, value: 1, sizeMm: p.sizeMm, fillTool: !!p.fill, fillAngle: p.fillAngleDeg ?? 2, fill: null, penMode: !!p.penMode, fingerPaints: !!p.fingerPaints,
    penSeen: false, fillPrepareMs: 0, stroke: null, firstTouch: null, journal: null, cancelledUpTo: 0, ringRadiusPx: 0, steps: new Map(), lastSentAt: 0,
    stepper: createStepper((step) => sendStep(step)),
  }
  paintMode = true
  // Painting AC12: one finger paints, so two fingers must turn (drag) and zoom (pinch); OrbitControls' default two-finger gesture
  // is zoom + pan, which left no way to turn the model.
  controls.touches.TWO = THREE.TOUCH.DOLLY_ROTATE
  controls.zoomToCursor = false // the pivot stays in the model's centre, so turning always turns about the model
  updatePaintWorkspace(p, true)
  if (mouseSeen) send('mouseDetected') // again for a view model that is newer than this page
  prepareFillAreas()
  pageTime('workspaceReady')
  console.log('[pk-paint] workspace ready')
}

function updatePaintWorkspace(p, first = false) {
  if (!paint) return
  const modeIndex = modeIndexOf(p.mode)
  const resized = !first && p.sizeMm !== paint.sizeMm
  paint.mode = modeIndex
  paint.value = p.brushState
  paint.sizeMm = p.sizeMm
  if (paint.fillTool !== !!p.fill) {
    paint.fillTool = !!p.fill
    paint.fill = null
    hideBrush()
  }
  paint.fillAngle = p.fillAngleDeg ?? 2
  if (!first) prepareFillAreas()
  if (!paint.fillTool) hideFillHighlight()
  else if (hoverPoint) hoverFill(hoverPoint) // another colour or angle
  paint.penMode = !!p.penMode
  paint.fingerPaints = !!p.fingerPaints
  setPaintStrength(modeIndex, false)
  if (resized) previewBrushSize()
  requestRender()
}

function endPaintWorkspace() {
  if (!paint) return
  const old = paint
  if (old.stroke) cancelStroke()
  if (old.journal) disposeJournal(old.journal)
  paintMode = false
  paint = null
  hideBrush()
  disposeFillHighlight()
  controls.touches.TWO = THREE.TOUCH.DOLLY_PAN
  controls.zoomToCursor = true
  controls.enabled = true
  requestRender()
}

/**
 * Selecting or deselecting a painted object moves its preview between the selected slot (`paintPreview`) and the others (`paintPreviews`).
 * With the same epoch the drawn overlay moves along instead of being dropped (its renders were applied once and do not come again),
 * so the paint never blinks. The workspace ([pv] null) never takes an overlay over.
 */
function handOffPreviews(pv, extras) {
  if (paintTarget?.workspace) return
  const nextExtras = new Map(extras.map((e) => [e.epoch, e.objectId]))
  // The selected one's overlay becomes one of the others (deselect, or another object selected).
  if (overlay && nextExtras.get(overlay.epoch) === overlay.objectId && !extraOverlays.has(overlay.epoch)) {
    extraOverlays.set(overlay.epoch, overlay)
    extraTargets.set(overlay.epoch, overlay.objectId)
    overlay = null
  }
  // One of the others becomes the selected one's.
  const taken = pv ? extraOverlays.get(pv.epoch) : null
  if (taken && taken.objectId === pv.objectId && !nextExtras.has(pv.epoch)) {
    extraOverlays.delete(pv.epoch)
    extraTargets.delete(pv.epoch)
    disposeOverlay()
    overlay = taken
  }
}

/** Scene says which paint to show: the workspace of an object, or its preview on the plate, or none. */
function syncPaint(p, pv, others, palette) {
  setPaintPalette(palette)
  const active = p ?? pv
  const extras = p ? [] : (others ?? []) // the workspace shows its object alone
  handOffPreviews(p ? null : pv, extras)
  paintTarget = active ? { objectId: active.objectId, epoch: active.epoch, workspace: !!p } : null
  syncExtraPreviews(extras)
  if (!active) {
    disposeOverlay()
    endPaintWorkspace()
    for (const render of renderGate.activate(extras.map((e) => e.epoch))) applyRender(render)
    return
  }
  if (overlay && (overlay.epoch !== active.epoch || overlay.objectId !== active.objectId)) disposeOverlay()
  setPaintStrength(p ? modeIndexOf(p.mode) : SUPPORTS, !p)
  for (const render of renderGate.activate([active.epoch, ...extras.map((e) => e.epoch)])) applyRender(render)
  if (p && p.ready && layMode && layKind === 'paint') {
    if (!paint || paint.id !== p.objectId || paint.epoch !== p.epoch) startPaintWorkspace(p)
    else updatePaintWorkspace(p)
  } else {
    endPaintWorkspace()
  }
}

/** The overlay of an object that left the canvas goes with it. */
/** The paint overlays drawn on object [id], taken out of the scene's bookkeeping without disposing them (they leave with the remove animation). */
function detachPaintOf(id) {
  const out = []
  if (overlay?.objectId === id) {
    out.push(overlay)
    overlay = null
  }
  for (const [epoch, o] of [...extraOverlays]) {
    if (o.objectId !== id) continue
    out.push(o)
    extraOverlays.delete(epoch)
    extraTargets.delete(epoch)
  }
  return out
}

function dropPaintOf(id) {
  if (overlay?.objectId === id) disposeOverlay()
  for (const [epoch, o] of [...extraOverlays]) if (o.objectId === id) disposeExtra(epoch)
  if (paint?.id === id) endPaintWorkspace()
}

// ---- Steps ------------------------------------------------------------------------------------------------------
/** The step for canvas point (x, y): ray and camera in the object's mesh file coordinates, brush radius there. */
function buildStep(x, y, first) {
  const entryMesh = paint.entry.mesh
  entryMesh.updateMatrixWorld(true)
  camera.updateMatrixWorld()
  brushInverse.copy(entryMesh.matrixWorld).invert()
  ndc.set((x / window.innerWidth) * 2 - 1, -(y / window.innerHeight) * 2 + 1)
  brushRay.setFromCamera(ndc, camera)
  const origin = brushRay.ray.origin.clone().applyMatrix4(brushInverse)
  const direction = brushRay.ray.direction.clone().transformDirection(brushInverse)
  const eye = camera.position.clone().applyMatrix4(brushInverse)
  const scale = paint.entry.data.scale
  const meanScale = (Math.abs(scale[0]) + Math.abs(scale[1]) + Math.abs(scale[2])) / 3 || 1
  return {
    mode: modeNameOf(paint.mode), state: paint.value, radius: paint.sizeMm / 2 / meanScale, first,
    origin: origin.toArray(), dir: direction.toArray(), camera: eye.toArray(), x, y, made: performance.now(),
    ...(paint.fillTool ? { fill: true, angle: paint.fillAngle } : {}),
  }
}

function sendStep(step) {
  paint.lastSentAt = performance.now()
  paint.stroke.queue.push(paint.lastSentAt - step.made) // how long the newest pointer position waited for the step before it to be answered
  paint.steps.set(step.seq, { sentEpoch: clockMs(), at: performance.now(), origin: step.origin, dir: step.dir, x: step.x, y: step.y })
  paint.stroke.sent++
  send('paintStep', {
    seq: step.seq, mode: step.mode, state: step.state, radius: step.radius, first: step.first,
    origin: step.origin, dir: step.dir, camera: step.camera, sent: paint.steps.get(step.seq).sentEpoch,
    ...(step.fill ? { fill: true, angle: step.angle } : {}),
  })
}

/** The engine's answer to step [render.answers]: round trip timing, the brush circle at the hit's depth, the next coalesced step. */
function onStepAnswered(render) {
  const sent = paint.steps.get(render.answers)
  paint.steps.delete(render.answers)
  if (sent) {
    const ms = performance.now() - sent.at
    paint.stroke?.rtt.push(ms)
    paintPerf.push({ roundTrip: ms, hit: render.hit })
    if (render.hit && render.distance > 0) {
      const world = new THREE.Vector3().fromArray(sent.origin).addScaledVector(new THREE.Vector3().fromArray(sent.dir), render.distance).applyMatrix4(paint.entry.mesh.matrixWorld)
      paint.ringRadiusPx = brushRadiusPx(world)
      if (paint.stroke && !paint.stroke.areas) showBrush(paint.stroke.x, paint.stroke.y, paint.ringRadiusPx)
    }
  }
  paint.stepper.answered(render.answers)
  paint.lastAnswerAt = performance.now()
  reportTail()
  // A finished stroke's journal is not needed once every step of it was answered (a cancel can only come while it runs).
  if (!paint.stroke && paint.steps.size === 0 && paint.journal) {
    disposeJournal(paint.journal)
    paint.journal = null
  }
}

/** Once a finished stroke has every step answered: how long after the last pointer move the last render came, and how long steps waited behind the one in flight. */
function reportTail() {
  const t = paint?.tail
  if (!t || paint.stroke || paint.steps.size > 0) return
  paint.tail = null
  const qs = [...t.queue].sort((a, b) => a - b)
  const qa = (p) => (qs.length ? qs[Math.min(qs.length - 1, Math.floor(p * qs.length))] : 0).toFixed(1)
  console.info(`PK_TIMING paintTail last render ${Math.max(0, (paint.lastAnswerAt ?? 0) - t.lastMoveAt).toFixed(1)} ms after the last pointer move | stroke ${t.duration.toFixed(0)} ms, ${t.steps} steps (${(t.steps / (t.duration / 1000)).toFixed(0)}/s), a step waited for the one before it p50=${qa(0.5)} p95=${qa(0.95)} max=${qa(1)} ms`)
}

function startStrokeDebug(x, y) {
  paint.stroke = { pointerId: -1, start: performance.now(), touch: true, sent: 0, rtt: [], queue: [], parts: [], frames: [], x, y, x0: x, y0: y, travel: 0 }
  paint.stepper.reset()
  paint.steps.clear()
  if (paint.journal) disposeJournal(paint.journal)
  paint.journal = new Map()
  strokeTo(x, y, true)
}

function startStroke(e, x, y) {
  const touch = e.pointerType === 'touch'
  paint.stroke = { pointerId: e.pointerId, start: performance.now(), touch, sent: 0, rtt: [], queue: [], parts: [], frames: [], x, y, x0: x, y0: y, travel: 0 }
  paint.stepper.reset()
  paint.steps.clear()
  if (paint.journal) disposeJournal(paint.journal)
  paint.journal = new Map()
  controls.enabled = false
  paint.firstTouch = touch ? { id: e.pointerId, x: e.clientX, y: e.clientY } : null
  try { renderer.domElement.setPointerCapture(e.pointerId) } catch { /* the pointer is gone already */ }
  strokeTo(x, y, true)
}

/** The pointer is at (x, y): a step (coalesced while one is in flight) and the circle at the finger. */
function strokeTo(x, y, first = false) {
  const s = paint.stroke
  s.x = x
  s.y = y
  s.lastMoveAt = performance.now()
  if (s.x0 !== undefined) s.travel = Math.max(s.travel, Math.hypot(x - s.x0, y - s.y0))
  // An answer that never came (the engine failed, the page and Kotlin disagree) must not freeze the brush.
  if (paint.stepper.inFlight && performance.now() - paint.lastSentAt > 2500) paint.stepper.reset()
  paint.stepper.move(buildStep(x, y, first))
  showBrush(x, y, paint.ringRadiusPx || brushRadiusAtCentre())
}

/** Ends the stroke: the waiting step is sent, then 'paintStrokeEnd' (Kotlin handles them in order). */
function finishStroke() {
  const s = paint.stroke
  paint.stepper.flush() // while the stroke is still set: counts the step
  paint.stroke = null
  paint.tail = { lastMoveAt: s.lastMoveAt ?? performance.now(), duration: (s.lastMoveAt ?? performance.now()) - s.start, steps: s.sent, queue: s.queue }
  if (paint.steps.size === 0) reportTail()
  // The flushed step's render may still come: it replaces chunks like the others, so the journal stays open until every step is answered.
  if (paint.steps.size === 0 && paint.journal) {
    disposeJournal(paint.journal)
    paint.journal = null
  }
  paint.firstTouch = null
  hideBrush()
  paint.stepper.reset()
  if (s.sent > 0) {
    send('paintStrokeEnd')
    const rtt = [...s.rtt].sort((a, b) => a - b)
    const at = (q) => (rtt.length ? rtt[Math.min(rtt.length - 1, Math.floor(q * rtt.length))] : 0)
    const med = (list) => { const v = [...list].sort((a, b) => a - b); return v.length ? v[Math.floor(v.length / 2)] : 0 }
    const leg = (k) => med(s.parts.map((p) => p[k])).toFixed(1)
    const p95 = (k) => { const v = s.parts.map((p) => p[k]).sort((a, b) => a - b); return (v.length ? v[Math.min(v.length - 1, Math.floor(0.95 * v.length))] : 0).toFixed(1) }
    const gap = (p) => p.total - p.toKotlin - p.engine - p.back - p.fetch - p.apply
    console.info(`PK_TIMING paintStroke steps=${s.sent} roundTrip p50=${at(0.5).toFixed(1)} p95=${at(0.95).toFixed(1)} max=${at(1).toFixed(1)} ms | p50 canvasToKotlin=${leg('toKotlin')} engine=${leg('engine')} kotlinToPage=${leg('back')} fetch=${leg('fetch')} apply=${leg('apply')} frameAfterApply=${med(s.frames).toFixed(1)} | p95 canvasToKotlin=${p95('toKotlin')} kotlinToPage=${p95('back')} fetch=${p95('fetch')} | gap(p50 ${med(s.parts.map(gap)).toFixed(1)} p95 ${(() => { const v = s.parts.map(gap).sort((a, b) => a - b); return (v.length ? v[Math.min(v.length - 1, Math.floor(0.95 * v.length))] : 0).toFixed(1) })()}) ms`)
  }
}

/** Takes the stroke back: Kotlin returns the engine to the paint before it (AC12 stray dab, pointercancel). */
function cancelStroke() {
  const s = paint.stroke
  paint.stroke = null
  paint.firstTouch = null
  hideBrush()
  paint.cancelledUpTo = paint.stepper.lastSeq // renders of the steps sent so far are dropped when they come
  paint.stepper.reset()
  restoreJournal()
  if (s.sent > 0) send('paintStrokeCancel')
}

function notePen() {
  if (paint.penSeen) return
  paint.penSeen = true
  paint.penMode = true
  send('penDetected')
}

/** A second finger lands: OrbitControls never saw the first one (it was painting), so it gets it now and then the second (two-finger turn / zoom). */
function handOverToControls(first) {
  if (controls.enabled || !first) {
    controls.enabled = true
    return
  }
  controls.enabled = true
  replayingPointer = true
  try {
    renderer.domElement.dispatchEvent(new PointerEvent('pointerdown', {
      pointerId: first.id, pointerType: 'touch', isPrimary: true, bubbles: true, cancelable: true, button: 0, buttons: 1, clientX: first.x, clientY: first.y,
    }))
  } finally {
    replayingPointer = false
  }
}

/**
 * Fill tool (AC37, AC38): a press is first only tracked ([paint.fill]); the release of a tap (no movement beyond TAP_PX, no second finger)
 * sends one fill step and ends the stroke, so a fill is one undo step. A second finger or a cancelled pointer before that sends nothing.
 */
function startFill(e, x, y) {
  const touch = e.pointerType === 'touch'
  paint.fill = { pointerId: e.pointerId, touch, x, y, x0: x, y0: y, start: performance.now(), tap: createTap(x, y) }
  controls.enabled = false
  paint.firstTouch = touch ? { id: e.pointerId, x: e.clientX, y: e.clientY } : null
  try { renderer.domElement.setPointerCapture(e.pointerId) } catch { /* the pointer is gone already */ }
}

function dropFill() {
  if (!paint.fill) return
  paint.fill.tap.drop()
  paint.fill = null
  paint.firstTouch = null
}

/**
 * AC38a: the press became a drag. From here it is a stroke like the brush's (second finger, cancel, one undo step), made of one fill per
 * area it passes, starting with the one that was pressed.
 */
function startFillDrag() {
  const f = paint.fill
  paint.fill = null
  paint.stroke = { pointerId: f.pointerId, start: f.start, touch: f.touch, sent: 0, rtt: [], queue: [], parts: [], frames: [], x: f.x0, y: f.y0, x0: f.x0, y0: f.y0, travel: 0, areas: createFilledAreas(), started: false }
  paint.stepper.reset()
  paint.steps.clear()
  if (paint.journal) disposeJournal(paint.journal)
  paint.journal = new Map()
  fillAlong([[f.x0, f.y0]])
}

/** The Fill drag is at (x, y): every area between there and the last point that the drag has not filled yet. */
function fillTo(x, y) {
  const s = paint.stroke
  const points = segmentSamples(s.x, s.y, x, y)
  s.x = x
  s.y = y
  s.lastMoveAt = performance.now()
  s.travel = Math.max(s.travel, Math.hypot(x - s.x0, y - s.y0))
  if (paint.stepper.inFlight && performance.now() - paint.lastSentAt > 2500) paint.stepper.unstick()
  fillAlong(points)
}

function fillAlong(points) {
  const s = paint.stroke
  const geometries = fillGeometries(paint.entry)
  pickFillTriangles(points).forEach((hit, i) => {
    if (!hit) return
    const regions = fillRegionsOf(geometries[hit.part], paint.fillAngle) // complete by now, or finished here
    if (!s.areas.take(hit.part, regions.labels[hit.triangle])) return
    // The ray through the middle of the pixel that was looked at.
    paint.stepper.move(buildStep(Math.floor(points[i][0]) + 0.5, Math.floor(points[i][1]) + 0.5, !s.started))
    s.started = true
  })
}

/** The tap at (x, y) is released: one fill step, then the stroke end (Kotlin handles them in order). */
function commitFill(x, y, pointerId, touch) {
  paint.fill = null
  paint.firstTouch = null
  paint.stroke = { pointerId, start: performance.now(), touch, sent: 0, rtt: [], queue: [], parts: [], frames: [], x, y, x0: x, y0: y, travel: 0 }
  paint.stepper.reset()
  paint.steps.clear()
  if (paint.journal) disposeJournal(paint.journal)
  paint.journal = new Map()
  paint.stepper.move(buildStep(x, y, true))
  showTapRing(x, y)
  finishStroke()
}

function paintPointerDown(e) {
  hoverPoint = null
  hideFillHighlight()
  const pen = e.pointerType === 'pen'
  if (pen) notePen()
  if (!pen && pointers.size > 1) {
    const s = paint.stroke
    const first = paint.firstTouch
    dropFill()
    if (s) {
      if (s.touch && (performance.now() - s.start < STRAY_MS || s.travel < STRAY_PX)) cancelStroke()
      else finishStroke()
    }
    handOverToControls(first)
    return
  }
  const paints = pen || e.pointerType !== 'touch' || !paint.penMode || paint.fingerPaints
  if (!paints) {
    controls.enabled = true // pen mode: a finger turns
    return
  }
  if (paint.stroke) finishStroke()
  const p = canvasPoint(e)
  if (paint.fillTool) {
    dropFill()
    startFill(e, p.x, p.y)
    return
  }
  startStroke(e, p.x, p.y)
}

function paintPointerMove(e) {
  const f = paint.fill
  if (f && f.pointerId === e.pointerId) {
    if (paint.firstTouch) {
      paint.firstTouch.x = e.clientX
      paint.firstTouch.y = e.clientY
    }
    const p = canvasPoint(e)
    f.x = p.x
    f.y = p.y
    f.tap.move(p.x, p.y)
    if (f.tap.isDrag) {
      startFillDrag()
      fillTo(p.x, p.y)
    }
    return
  }
  const s = paint.stroke
  if (s && s.pointerId === e.pointerId) {
    if (paint.firstTouch) {
      paint.firstTouch.x = e.clientX
      paint.firstTouch.y = e.clientY
    }
    const p = canvasPoint(e)
    if (s.areas) fillTo(p.x, p.y)
    else strokeTo(p.x, p.y)
    return
  }
  if (!s && e.pointerType === 'pen' && e.buttons === 0) {
    notePen() // AC33: the circle follows the hovering pen
    const p = canvasPoint(e)
    if (paint.fillTool) return hoverFill(p) // mac AC26
    showBrush(p.x, p.y, paint.ringRadiusPx || brushRadiusAtCentre())
  }
}

function paintPointerEnd(e) {
  const f = paint.fill
  if (f && f.pointerId === e.pointerId) {
    if (e.type === 'pointerup' && f.tap.isTap) commitFill(f.x, f.y, f.pointerId, f.touch)
    else dropFill()
  }
  const s = paint.stroke
  if (s && s.pointerId === e.pointerId) {
    if (e.type === 'pointerup') finishStroke()
    else cancelStroke()
  }
  if (pointers.size === 0) controls.enabled = true
  if (e.pointerType === 'pen' && e.type === 'pointerup') hideBrush()
}

renderer.domElement.addEventListener('pointerleave', (e) => {
  if (pointerKind(e) === 'mouse') mouseAt = null
  if (e.pointerType === 'pen' || pointerKind(e) === 'mouse') {
    hoverPoint = null
    hideFillHighlight()
  }
  if (paintMode && (e.pointerType === 'pen' || pointerKind(e) === 'mouse') && !paint.stroke) hideBrush()
})

// Debug / perf: drives the brush without pointer events and reads the numbers back.
const paintDebug = {
  state: () => paint && {
    mode: paint.mode, value: paint.value, sizeMm: paint.sizeMm, penMode: paint.penMode, fingerPaints: paint.fingerPaints, controls: controls.enabled,
    chunks: overlay ? overlay.chunks.size : 0, waiting: renderGate.waiting, epoch: overlay?.epoch ?? null,
  },
  /** A fill tap at canvas point (x, y), as a finger tap would (Fill tool must be selected). */
  fill: (x, y) => {
    if (!paint || !paint.fillTool) return false
    commitFill(x, y, -1, false)
    return true
  },
  /** A stroke along [points] (canvas px), reported to Kotlin like a finger would; resolves with the stroke's round trip times (ms) once it is over. */
  stroke: (points) => new Promise((resolve) => {
    if (!paint) {
      resolve(null)
      return
    }
    const s = { pointerId: -1, start: performance.now(), touch: false, sent: 0, rtt: [], queue: [], parts: [], frames: [], x: points[0][0], y: points[0][1] }
    paint.stroke = s
    paint.stepper.reset()
    paint.steps.clear()
    let i = 0
    const next = () => {
      if (!paint || paint.stroke !== s) {
        resolve(null)
        return
      }
      if (i >= points.length) {
        finishStroke()
        resolve(s.rtt.slice())
        return
      }
      const [x, y] = points[i]
      strokeTo(x, y, i === 0)
      i++
      const wait = () => (paint.stepper.inFlight === 0 ? next() : setTimeout(wait, 2))
      setTimeout(wait, 2)
    }
    next()
  }),
  /** A stroke along [points] at [hz] pointer events a second whatever the engine does (a finger does not wait): shows the backlog. */
  strokeAt: (points, hz = 120) => {
    if (!paint) return
    const s = { pointerId: -1, start: performance.now(), touch: false, sent: 0, rtt: [], queue: [], parts: [], frames: [], x: points[0][0], y: points[0][1], x0: points[0][0], y0: points[0][1], travel: 0 }
    paint.stroke = s
    paint.stepper.reset()
    paint.steps.clear()
    if (paint.journal) disposeJournal(paint.journal)
    paint.journal = new Map()
    let i = 0
    const timer = setInterval(() => {
      if (!paint || paint.stroke !== s || i >= points.length) {
        clearInterval(timer)
        if (paint && paint.stroke === s) finishStroke()
        return
      }
      strokeTo(points[i][0], points[i][1], i === 0)
      i++
    }, 1000 / hz)
  },
  overlayVisible: (on) => { if (overlay) overlay.group.visible = on; requestRender() },
  /** Logs every stretch of more than [limit] ms the page's main thread was busy (a 4 ms ticker): `PK_TIMING pageStall`. */
  watch: (limit = 30) => {
    let last = performance.now()
    setInterval(() => {
      const now = performance.now()
      if (now - last - 4 > limit) console.info(`PK_TIMING pageStall ${Math.round(now - last - 4)} ms late, ended at=${Math.round(clockMs() % 100000)}`)
      last = now
    }, 4)
  },
  /** A debug stroke of one step that is taken back at once, like a second finger does (AC12): logs the page cost of the cancel. */
  cancelCycle: (x, y) => {
    if (!paint) return
    startStrokeDebug(x, y)
    setTimeout(() => {
      const t0 = performance.now()
      cancelStroke()
      console.info(`PK_TIMING paintCancel page ${(performance.now() - t0).toFixed(2)} ms at=${Math.round(clockMs() % 100000)}`)
    }, 120)
  },
  /** Records the frames drawn in the next [ms] and logs them; with [orbit] the camera turns about the target meanwhile (what two fingers do). */
  frames: (label, ms, orbit = false) => {
    const rec = { label, ms, frames: [] }
    frameRec = rec
    const start = performance.now()
    const tick = () => {
      if (performance.now() - start >= ms) {
        frameRec = null
        reportFrames(rec)
        return
      }
      if (orbit) {
        const offset = camera.position.clone().sub(controls.target)
        offset.applyAxisAngle(new THREE.Vector3(0, 0, 1), 0.02)
        camera.position.copy(controls.target).add(offset)
        camera.lookAt(controls.target)
        controls.dispatchEvent({ type: 'change' })
      }
      requestAnimationFrame(tick)
    }
    requestAnimationFrame(tick)
  },
  perf: () => paintPerf.slice(),
  clearPerf: () => { paintPerf.length = 0 },
}

// ---- Objects -----------------------------------------------------------------------------------
// Every object of the plate (Kotlin: CanvasState.objects). Mesh files are loaded once per URL and shared by all objects that use them
// (copies); the object's transform (bed coordinates, Orca Euler angles: matrix = Rz * Ry * Rx) is applied to the mesh as stored.
const modelGroup = new THREE.Group()
scene.add(modelGroup)
const geometries = new Map() // url -> Promise<BufferGeometry>
const loadedGeometries = new Set() // the same geometries, for the memory readout
const objectMeshes = new Map() // id -> { id, mesh, url, selected, data, hold, pickProxies, pickMaterial, partMeshes, hasParts, merged }
const materials = new Map() // '#rrggbb' -> material
// Double sided: faulty STLs (flipped or inconsistent winding) must not look see-through; three flips the normal of back faces, so they light correctly.
// Layer window (preview-performance AC4): keeps the model below the window's lowest layer; far away (no cut) otherwise.
const NO_CUT = 1e6
const modelCut = new THREE.Plane(new THREE.Vector3(0, 0, -1), NO_CUT)
// Flat shading from screen-space derivatives: the model geometries carry no normal attribute (loadGeometry), which saves memory
// (about 50 MB per 1.4 M triangles).
const errorMaterial = new THREE.MeshStandardMaterial({ color: '#e5484d', emissive: 0x400000, roughness: 0.65, metalness: 0.0, side: THREE.DoubleSide, clippingPlanes: [modelCut], flatShading: true })
let objectsKey = ''

// Below a layer window the objects are drawn in the outer wall colour, lit like the toolpaths (toolpaths.js), and washed out like the
// faded layers while scrubbing moves (preview-performance AC4).
const windowModelMaterial = new THREE.ShaderMaterial({
  vertexShader: /* glsl */ `
    #include <clipping_planes_pars_vertex>
    varying vec3 vViewPosition;
    void main() {
      vec4 mvPosition = modelViewMatrix * vec4(position, 1.0);
      vViewPosition = mvPosition.xyz;
      gl_Position = projectionMatrix * mvPosition;
      #include <clipping_planes_vertex>
    }
  `,
  fragmentShader: /* glsl */ `
    #include <clipping_planes_pars_fragment>
    uniform vec3 uColor;
    uniform float uFaded;
    varying vec3 vViewPosition;
    void main() {
      #include <clipping_planes_fragment>
      vec3 n = normalize(cross(dFdx(vViewPosition), dFdy(vViewPosition))); // screen-space derivatives: already faces the viewer
      float head = max(dot(n, normalize(vec3(0.3, 0.4, 1.0))), 0.0);
      float key = max(dot(n, normalize((viewMatrix * vec4(0.2, -0.3, 1.0, 0.0)).xyz)), 0.0);
      float light = 0.22 + 0.62 * head + 0.3 * key;
      vec3 color = mix(uColor * light, vec3(0.62, 0.64, 0.68) * (0.75 + 0.25 * light), uFaded * 0.8);
      gl_FragColor = vec4(color, 1.0);
      #include <colorspace_fragment>
    }
  `,
  uniforms: { uColor: { value: new THREE.Color(OUTER_WALL_COLOR) }, uFaded: { value: 0 } },
  side: THREE.DoubleSide,
  clipping: true,
  clippingPlanes: [modelCut],
})

function colorMaterial(hex) {
  let material = materials.get(hex)
  if (!material) {
    material = new THREE.MeshStandardMaterial({ color: hex, roughness: 0.65, metalness: 0.0, side: THREE.DoubleSide, clippingPlanes: [modelCut], flatShading: true })
    material.transparent = modelTransparent
    material.depthWrite = !modelTransparent
    materials.set(hex, material)
  }
  return material
}

const ghostMaterials = new Map() // '#rrggbb' -> semi-transparent material of the objects that are not selected
const GHOST_OPACITY = 0.35
const ghostError = new THREE.MeshStandardMaterial({ color: '#e5484d', emissive: 0x400000, roughness: 0.65, metalness: 0.0, transparent: true, opacity: GHOST_OPACITY, depthWrite: false, side: THREE.DoubleSide, flatShading: true })

function ghostMaterial(hex) {
  let material = ghostMaterials.get(hex)
  if (!material) {
    material = new THREE.MeshStandardMaterial({ color: hex, roughness: 0.65, metalness: 0.0, transparent: true, opacity: GHOST_OPACITY, depthWrite: false, side: THREE.DoubleSide, flatShading: true })
    ghostMaterials.set(hex, material)
  }
  return material
}

/** Material of an object: red wins, then the selection colour (a colour painted one keeps its slot colour, like a multi-part object);
 * the others are ghosts while something is selected. */
let paintScene = false // the scene being applied is the paint workspace: never red (the paint is what matters, the fit warning is on the plate)
let layScene = false // the scene being applied is lay on face: the object keeps its filament colour

function materialOf(o, anySelected) {
  if (layScene) return o.error && !paintScene ? errorMaterial : colorMaterial(o.color)
  if (o.selected) return o.error ? errorMaterial : colorMaterial(o.colorPainted ? o.color : selectionColor)
  if (anySelected) return o.error ? ghostError : ghostMaterial(o.color)
  return o.error ? errorMaterial : colorMaterial(o.color)
}

function allMaterials() {
  return [...materials.values(), errorMaterial]
}

// ---- Parts (multi-color AC14) ------------------------------------------------------------------
// A multi-part object keeps its merged mesh as the carrier (transform, picking, bounds, layer window) but draws it with this invisible
// material; each part is a child mesh in object coordinates with its own slot colour. The selected part gets a dashed outline in the
// selection colour, the other parts of its object (and of other objects while one is selected) are ghosts.
const hiddenMaterial = new THREE.MeshBasicMaterial({ visible: false })

function partMaterial(o, part) {
  if (layScene) return o.error && !paintScene ? errorMaterial : colorMaterial(part.color)
  if (o.error) return part.dimmed ? ghostError : errorMaterial
  return part.dimmed ? ghostMaterial(part.color) : colorMaterial(part.color)
}

// Feature edges per part geometry (outlines.js): computed once in a worker (own edge finder, edges.js: THREE.EdgesGeometry allocated millions
// of strings on high-poly parts and the iOS WebView was killed on select), shared by every mesh with that geometry, freed with it.
const edgesCache = new EdgesCache({ log: (m) => console.info(`[pk-edges] ${m}`), createWorker: () => new Worker(new URL('./edges.worker.js', import.meta.url), { type: 'module' }) })

function setOutline(mesh, on) {
  const line = mesh.userData.outline
  mesh.userData.outlineWanted = on
  if (line === EDGES_SKIPPED) return
  if (!on) {
    if (line) line.visible = false
    return
  }
  if (line) {
    line.material.color.set(selectionColor)
    line.visible = true
    return
  }
  if (mesh.userData.outlinePending) return // shown when the edges arrive
  mesh.userData.outlinePending = true
  edgesCache.request(mesh.geometry, (edges) => {
    mesh.userData.outlinePending = false
    if (!mesh.userData.outlineWanted || mesh.userData.outline) return
    // Over the triangle / edge budget there is no outline; the selection tint still shows.
    if (edges === EDGES_SKIPPED) {
      mesh.userData.outline = EDGES_SKIPPED
      return
    }
    const line = new THREE.LineSegments(edges, new THREE.LineDashedMaterial({ color: selectionColor, dashSize: 2.2, gapSize: 1.6, depthTest: true }))
    line.renderOrder = 2
    mesh.userData.outline = line
    // A child of the part mesh: move / rotate / scale of the object reach it through the scene graph, nothing is recomputed.
    mesh.add(line)
    requestRender()
  })
}

/** Each mesh owns its outline material; the edges geometry is shared and belongs to [edgesCache]. */
function disposeOutline(mesh) {
  const line = mesh.userData.outline
  if (line && line !== EDGES_SKIPPED) line.material.dispose()
  mesh.userData.outline = null
  mesh.userData.outlineWanted = false
}

/** Brings the part meshes of [entry] in line with [o].parts (more than one part), or removes them. */
function syncParts(entry, o, byUrl) {
  const parts = hasParts(o) ? o.parts : null
  const key = parts ? parts.map((p) => p.mesh).join('|') : ''
  if (entry.partKey !== key) {
    for (const m of entry.partMeshes ?? []) {
      disposeOutline(m)
      entry.mesh.remove(m)
    }
    entry.pickProxies = null
    entry.mergedGeometry?.dispose()
    entry.mergedGeometry = null
    entry.merged = false
    entry.partMeshes = parts ? parts.map((p) => {
      const m = new THREE.Mesh(byUrl.get(p.mesh))
      entry.mesh.add(m)
      if (!layScene) edgesCache.prefetch(m.geometry) // outline ready before the first select
      return m
    }) : []
    entry.partKey = key
    entry.ownCarrier?.dispose()
    entry.ownCarrier = null
    if (parts) {
      // The merged STL is not loaded for a multi-part object (it would be a second copy of every triangle on the CPU and, through the
      // pick pass, on the GPU). The carrier keeps transform, bounds and visibility as an empty geometry with the parts' bounds.
      const box = new THREE.Box3()
      for (const m of entry.partMeshes) box.union(m.geometry.boundingBox)
      const carrier = new THREE.BufferGeometry()
      carrier.boundingBox = box
      carrier.boundingSphere = box.getBoundingSphere(new THREE.Sphere())
      entry.ownCarrier = carrier
      entry.mesh.geometry = carrier
    }
  }
  entry.hasParts = !!parts
  if (!parts) return
  parts.forEach((p, i) => {
    const m = entry.partMeshes[i]
    m.material = partMaterial(o, p)
    setOutline(m, p.outlined && !layScene)
  })
}

/** A selected colour painted one-mesh object shows its real colours (base + paint) with the dashed outline instead of the selection tint. */
function syncObjectOutline(entry, o) {
  const wanted = !entry.hasParts && o.selected && !!o.colorPainted && !o.error && !layScene
  // A new mesh (another file) needs new edges.
  if (entry.mesh.userData.outlineGeometry !== entry.mesh.geometry) {
    if (entry.mesh.userData.outline && entry.mesh.userData.outline !== EDGES_SKIPPED) entry.mesh.remove(entry.mesh.userData.outline)
    disposeOutline(entry.mesh)
    entry.mesh.userData.outlineGeometry = entry.mesh.geometry
  }
  setOutline(entry.mesh, wanted)
}

/** Thumbnails and snapshots: parts in plain slot colours, no outline, no ghosts (on); back to the selection look (off). */
function plainParts(on) {
  for (const entry of objectMeshes.values()) {
    if (!entry.hasParts) {
      setOutline(entry.mesh, !on && !entry.hasParts && entry.data.selected && !!entry.data.colorPainted && !entry.data.error && !layScene)
      continue
    }
    entry.partMeshes.forEach((m, i) => {
      const p = entry.data.parts[i]
      m.material = on ? colorMaterial(p.color) : partMaterial(entry.data, p)
      setOutline(m, !on && p.outlined && !layScene)
    })
  }
}

/** Material of [entry]'s merged mesh: invisible when its parts are drawn. */
const hasParts = (o) => !!(o.parts && o.parts.length > 1)

const carrierMaterial = (entry, material) => (entry.hasParts ? hiddenMaterial : material)

function loadGeometry(url) {
  let promise = geometries.get(url)
  if (!promise) {
    promise = (async () => {
      const response = await fetch(url)
      if (!response.ok) throw new Error(`HTTP ${response.status} for ${url}`)
      const geometry = new STLLoader().parse(await response.arrayBuffer())
      // Many exporters write zero (or wrong) facet normals; the file's normals render black. Drop them: the materials use flat shading,
      // which derives the face normal from the winding in the shader, like Orca ignores the file's normals.
      geometry.deleteAttribute('normal')
      geometry.computeBoundingBox()
      loadedGeometries.add(geometry)
      return geometry
    })()
    geometries.set(url, promise)
    promise.catch(() => { if (geometries.get(url) === promise) geometries.delete(url) })
  }
  return promise
}

/** World bounds of all objects, or null without objects. */
function modelBox() {
  if (modelGroup.children.length === 0) return null
  modelGroup.updateMatrixWorld(true)
  const box = new THREE.Box3()
  for (const { mesh } of objectMeshes.values()) box.union(new THREE.Box3().setFromObject(mesh))
  return box
}

function applyTransform(mesh, o) {
  mesh.position.set(o.position[0], o.position[1], o.position[2])
  const d = Math.PI / 180
  mesh.rotation.set(o.rotation[0] * d, o.rotation[1] * d, o.rotation[2] * d, 'ZYX')
  mesh.scale.set(o.scale[0], o.scale[1], o.scale[2])
  mesh.updateMatrix()
}

const sameTransform = (a, b) => [0, 1, 2].every((i) => a.position[i] === b.position[i] && a.rotation[i] === b.rotation[i] && a.scale[i] === b.scale[i])

function disposeEntry(entry) {
  dropPaintOf(entry.id)
  entry.pickMaterial?.dispose()
  entry.pickMaterial = null
  entry.pickProxies = null
  for (const m of entry.partMeshes ?? []) disposeOutline(m) // the parts' geometries are shared by url and disposed with it
  disposeOutline(entry.mesh)
  entry.ownCarrier?.dispose()
  entry.mergedGeometry?.dispose()
}

let removingIds = new Set() // objects the next scene removes with the remove animation (Kotlin's `remove`)
const fadingGeometries = new Set() // geometries of meshes still playing the remove animation
const lateDisposals = new Set() // ... of those, the ones no scene uses any more: disposed when the animation is over

function disposeGeometry(g) {
  g.dispose()
  edgesCache.release(g)
  loadedGeometries.delete(g)
}

/** Brings the drawn objects in line with [list] (diff by id; transforms, colours and selection update in place). */
async function syncObjects(list, version) {
  const urls = [...new Set(list.flatMap((o) => (hasParts(o) ? o.parts.map((p) => p.mesh) : [o.mesh])))]
  const loaded = await Promise.all(urls.map(loadGeometry))
  if (version !== sceneVersion) return
  const byUrl = new Map(urls.map((url, i) => [url, loaded[i]]))
  const before = modelGroup.children.length
  const ids = new Set(list.map((o) => o.id))
  for (const [id, entry] of [...objectMeshes]) {
    if (!ids.has(id)) {
      if (layId === id) setLayMode(null)
      objectMeshes.delete(id)
      if (removingIds.has(id) && !reducedMotion?.matches) {
        // Kotlin asked for the remove animation (delete): the mesh, its parts and its paint stay until it is over.
        const paintOverlays = detachPaintOf(id)
        const used = [entry.mesh.geometry, ...(entry.partMeshes ?? []).map((m) => m.geometry)]
        used.forEach((g) => fadingGeometries.add(g))
        animateOut(entry.mesh, () => {
          for (const o of paintOverlays) {
            for (const chunk of o.chunks.values()) disposeChunk(chunk)
            o.group.parent?.remove(o.group)
          }
          disposeEntry(entry)
          modelGroup.remove(entry.mesh)
          for (const g of used) {
            fadingGeometries.delete(g)
            if (lateDisposals.delete(g)) disposeGeometry(g)
          }
          requestRender()
        })
      } else {
        disposeEntry(entry)
        modelGroup.remove(entry.mesh)
      }
    }
  }
  removingIds = new Set()
  const now = performance.now()
  const anySelected = list.some((o) => o.selected)
  for (const o of list) {
    let entry = objectMeshes.get(o.id)
    if (!entry) {
      entry = { id: o.id, mesh: new THREE.Mesh(byUrl.get(o.mesh) ?? new THREE.BufferGeometry(), materialOf(o, anySelected)), url: o.mesh, selected: false, data: o, hold: 0, pickProxies: null, pickMaterial: null, base: null }
      entry.mesh.matrixAutoUpdate = false
      objectMeshes.set(o.id, entry)
      modelGroup.add(entry.mesh)
      applyTransform(entry.mesh, o)
    } else {
      entry.url = o.mesh
      // After a drag the mesh stays where it was dropped until Kotlin's committed transform arrives (or 1.5 s pass).
      const held = entry.hold > now && sameTransform(entry.data, o)
      if (!held && !(dragging && dragging.id === o.id) && objectAnimation?.entry !== entry) {
        entry.hold = 0
        applyTransform(entry.mesh, o)
        // A spawning model keeps animating towards its (possibly new) final place.
        const spawn = spawns.get(o.id)
        if (spawn) spawn.final.copy(entry.mesh.matrix)
      }
    }
    entry.data = o
    entry.selected = o.selected
    entry.base = materialOf(o, anySelected)
    syncParts(entry, o, byUrl)
    entry.mesh.frustumCulled = !entry.hasParts // the carrier's geometry is only bounds
    if (!entry.hasParts && entry.mesh.geometry !== byUrl.get(o.mesh)) entry.mesh.geometry = byUrl.get(o.mesh)
    entry.mesh.material = carrierMaterial(entry, entry.base)
    syncObjectOutline(entry, o)
  }
  selectedId = list.find((o) => o.selected)?.id ?? null
  const selectedData = objectMeshes.get(selectedId)?.data
  if (!(dragging && dragging.id === selectedId)) setFootprint(selectedData?.footprint ?? null)
  // Meshes nobody uses any more.
  for (const url of [...geometries.keys()]) {
    if (!byUrl.has(url)) geometries.get(url).then((g) => (fadingGeometries.has(g) ? lateDisposals.add(g) : disposeGeometry(g)), () => {})
  }
  for (const url of [...geometries.keys()]) if (!byUrl.has(url)) geometries.delete(url)
  modelGroup.visible = !toolpaths || !!reveal || windowFrom > 0
  const key = list.map((o) => `${o.id}|${o.mesh}|${(o.parts ?? []).length}`).join(',')
  if (key !== objectsKey) {
    objectsKey = key
    // First objects on an empty plate (or none left): frame the plate again; later changes keep the user's view.
    if (before === 0 || list.length === 0) resetCamera()
    if (list.length > 0) {
      let triangles = 0
      for (const o of list) triangles += (hasParts(o) ? o.parts.map((p) => byUrl.get(p.mesh)) : [byUrl.get(o.mesh)]).reduce((n, g) => n + g.attributes.position.count / 3, 0)
      perf.triangles = triangles
      scheduleMemoryLog('model loaded')
      send('model', { triangles })
    }
  }
  requestRender()
}

// ---- Focus on the selection (AC11a) -------------------------------------------------------------
// Kotlin sends focusRequestId (+ focusObjectId): one glide per request, keeping the view direction.
//  - object: the object's bounding sphere is centred in the free part of the viewport (above the Arrange sheet) and the camera zooms
//    a gentle share of the way towards "sphere fills FOCUS_FILL of the free area" (or out to it when the object does not fit).
//  - focusIfNeeded (sheet height changed): moves only when the object is hidden or off centre, keeps the distance.
//  - no object: the sheet closed, the plate (bed + models) is framed again with the edit insets.
let lastFocusId = null
const FOCUS_MS = 400

function focusObject(id, onlyIfNeeded, reframe = false) {
  const entry = objectMeshes.get(id)
  if (!entry || layMode) return
  entry.mesh.updateMatrixWorld(true)
  const box = new THREE.Box3().setFromObject(entry.mesh)
  if (box.isEmpty()) return
  const sphere = box.getBoundingSphere(new THREE.Sphere())
  const forward = controls.target.clone().sub(camera.position).normalize()
  const current = camera.position.distanceTo(controls.target)
  const tanV = Math.tan(THREE.MathUtils.degToRad(camera.fov) / 2)
  const tanH = tanV * camera.aspect
  if (onlyIfNeeded) {
    const ndc = sphere.center.clone().project(camera)
    const ndcRadius = sphere.radius / (current * tanV)
    if (!needsRefocus({ ndcX: ndc.x, ndcY: ndc.y, ndcRadius, insets: UI_INSETS })) return
    const { position, target } = placeCamera(sphere.center, forward, current)
    animateCamera(position, target, FOCUS_MS, 'out')
    return
  }
  const fit = fitDistance({
    radius: sphere.radius, tanV, tanH,
    freeV: 1 - UI_INSETS.top - UI_INSETS.bottom, freeH: 1 - UI_INSETS.left - UI_INSETS.right,
  })
  // reframe = the object was scaled: recentre, zoom out if it no longer fits, in a bit if it became small.
  const distance = reframe ? reframeDistance({ current, fit }) : focusDistance({ current, fit })
  const { position, target } = placeCamera(sphere.center, forward, distance)
  animateCamera(position, target, FOCUS_MS, 'out')
}

/** The sheet closed: glide back to the plate framing (current view direction, edit insets). */
function recentrePlate() {
  if (layMode) return
  const forward = controls.target.clone().sub(camera.position).normalize()
  const { position, target } = fitBox(frameBox(), forward, 1, 1.05)
  animateCamera(position, target, FOCUS_MS, 'out')
}

// ---- Spawn (instances.md: new copies / clones) ---------------------------------------------------------
// Each new model grows from nothing (slight overshoot) while it drops onto the bed, then squashes a little on landing; the models
// start one after another. Kotlin already holds the final transforms; the mesh matrix is animated on top of them.
let lastSpawnId = null
let lastRemoveId = null
const spawns = new Map() // id -> { entry, final: Matrix4, start, height }
const SPAWN_FALL_MS = 420
const SPAWN_SETTLE_MS = 170
const SPAWN_SPAN_MS = 450 // all start within this, however many there are
const SPAWN_STAGGER_MAX_MS = 30

function startSpawn(ids) {
  if (reducedMotion?.matches) return
  const now = performance.now()
  const entries = ids.map((id) => objectMeshes.get(id)).filter(Boolean)
  const stagger = entries.length > 1 ? Math.min(SPAWN_STAGGER_MAX_MS, SPAWN_SPAN_MS / (entries.length - 1)) : 0
  entries.forEach((entry, i) => {
    const final = entry.mesh.matrix.clone()
    if (!entry.mesh.geometry.boundingBox) entry.mesh.geometry.computeBoundingBox()
    const box = entry.mesh.geometry.boundingBox.clone().applyMatrix4(final)
    const size = box.getSize(new THREE.Vector3())
    spawns.set(entry.id, { entry, final, start: now + i * stagger, height: Math.max(25, size.z * 1.5) / 3 })
    entry.mesh.visible = false
  })
  applySpawns()
  requestRender()
}

const easeOutBack = (t) => {
  const c1 = 1.70158, c3 = c1 + 1
  return 1 + c3 * Math.pow(t - 1, 3) + c1 * Math.pow(t - 1, 2)
}

const spawnScratch = { m: new THREE.Matrix4(), t: new THREE.Matrix4(), box: new THREE.Box3(), pivot: new THREE.Vector3() }

function applySpawns() {
  if (spawns.size === 0) return
  const now = performance.now()
  for (const [id, sp] of [...spawns]) {
    const mesh = sp.entry.mesh
    if (objectMeshes.get(id) !== sp.entry) { spawns.delete(id); continue } // removed meanwhile
    const elapsed = now - sp.start
    if (elapsed < 0) { mesh.visible = false; continue }
    mesh.visible = true
    if (elapsed >= SPAWN_FALL_MS + SPAWN_SETTLE_MS) {
      mesh.matrix.copy(sp.final)
      spawns.delete(id)
      continue
    }
    let sxy, sz, dz
    if (elapsed < SPAWN_FALL_MS) {
      const u = elapsed / SPAWN_FALL_MS
      const grow = Math.max(0.001, easeOutBack(Math.min(1, u / 0.7)))
      sxy = grow
      sz = grow
      dz = sp.height * (1 - u * u) // falls faster and faster
    } else {
      const v = (elapsed - SPAWN_FALL_MS) / SPAWN_SETTLE_MS
      const k = Math.sin(v * Math.PI) * 0.09 * (1 - v)
      sxy = 1 + k
      sz = 1 - k * 1.4
      dz = 0
    }
    // Scale about the bottom centre of the final pose, then lift.
    const { m, t, box, pivot } = spawnScratch
    box.copy(mesh.geometry.boundingBox).applyMatrix4(sp.final)
    box.getCenter(pivot)
    pivot.z = box.min.z
    m.makeTranslation(-pivot.x, -pivot.y, -pivot.z).premultiply(t.makeScale(sxy, sxy, sz)).premultiply(t.makeTranslation(pivot.x, pivot.y, pivot.z + dz))
    mesh.matrix.multiplyMatrices(m, sp.final)
  }
  if (spawns.size > 0) requestRender()
}

// ---- Remove / swap animations ------------------------------------------------------------------------------
// animateOut: a removed thing rises off the bed while it shrinks into its centre (after a tiny puff) and is gone ([done] frees it).
// animateIn: the spawn's drop-in (grow with overshoot while falling, squash on landing) for any Object3D with matrixAutoUpdate off.
const poofs = [] // { obj, base: Matrix4, start, kind: 'in' | 'out', pivot (parent space), lift / height, done }
const OUT_MS = 340
const easeInBack = (t) => {
  const c1 = 1.70158, c3 = c1 + 1
  return c3 * t * t * t - c1 * t * t
}

function poofOf(obj, kind, done) {
  obj.updateMatrixWorld(true)
  const box = new THREE.Box3().setFromObject(obj)
  if (box.isEmpty()) return null
  const size = box.getSize(new THREE.Vector3())
  const pivot = box.getCenter(new THREE.Vector3())
  if (kind === 'in') pivot.z = box.min.z
  obj.parent?.worldToLocal(pivot)
  return { obj, base: obj.matrix.clone(), start: performance.now(), kind, pivot, lift: Math.min(12, Math.max(4, size.z * 0.25)), height: Math.max(25, size.z * 1.5) / 3, done }
}

function animateOut(obj, done) {
  const p = reducedMotion?.matches ? null : poofOf(obj, 'out', done)
  if (!p) return done()
  poofs.push(p)
  requestRender()
}

function animateIn(obj, delay = 0) {
  const p = poofOf(obj, 'in', () => {})
  if (!p) return
  p.start += delay
  poofs.push(p)
  applyPoofs()
  requestRender()
}

function applyPoofs() {
  if (poofs.length === 0) return
  const now = performance.now()
  const { m, t } = spawnScratch
  for (const p of [...poofs]) {
    const elapsed = now - p.start
    p.obj.visible = elapsed >= 0 // a delayed drop-in waits hidden
    if (elapsed < 0) continue
    const end = p.kind === 'out' ? OUT_MS : SPAWN_FALL_MS + SPAWN_SETTLE_MS
    if (elapsed >= end) {
      poofs.splice(poofs.indexOf(p), 1)
      p.obj.matrix.copy(p.base)
      p.done()
      continue
    }
    let sxy, sz, dz
    if (p.kind === 'out') {
      const u = elapsed / OUT_MS
      dz = p.lift * easeOut(u)
      sxy = sz = Math.max(0.001, 1 - easeInBack(u))
    } else if (elapsed < SPAWN_FALL_MS) {
      const u = elapsed / SPAWN_FALL_MS
      sxy = sz = Math.max(0.001, easeOutBack(Math.min(1, u / 0.7)))
      dz = p.height * (1 - u * u)
    } else {
      const v = (elapsed - SPAWN_FALL_MS) / SPAWN_SETTLE_MS
      const k = Math.sin(v * Math.PI) * 0.09 * (1 - v)
      sxy = 1 + k
      sz = 1 - k * 1.4
      dz = 0
    }
    const { pivot } = p
    m.makeTranslation(-pivot.x, -pivot.y, -pivot.z).premultiply(t.makeScale(sxy, sxy, sz)).premultiply(t.makeTranslation(pivot.x, pivot.y, pivot.z + dz))
    p.obj.matrix.multiplyMatrices(m, p.base)
  }
  requestRender()
}

// ---- Transform animation (AC21a) -------------------------------------------------------------------
// After "Lay on this face" the object turns from its old to its new orientation about its bounding-box centre and settles onto the bed;
// Kotlin already holds the final transform (the committed state applies at the end without a jump).
let lastAnimationId = null
let objectAnimation = null
const OBJECT_ANIMATION_MS = 550

const decompose = (t) => ({
  position: new THREE.Vector3(...t.position),
  quaternion: new THREE.Quaternion().setFromEuler(new THREE.Euler(t.rotation[0] * Math.PI / 180, t.rotation[1] * Math.PI / 180, t.rotation[2] * Math.PI / 180, 'ZYX')),
  scale: new THREE.Vector3(...t.scale),
})

function startObjectAnimation(a) {
  const entry = objectMeshes.get(a.objectId)
  if (!entry) return
  const pivot = entry.mesh.geometry.boundingBox.getCenter(new THREE.Vector3())
  // A new step while the last one still runs (hold-to-repeat scale) continues from what is on screen, not from the old target.
  const running = objectAnimation && objectAnimation.entry === entry
  let from = decompose(a.from)
  if (running) {
    const position = new THREE.Vector3(), quaternion = new THREE.Quaternion(), scale = new THREE.Vector3()
    entry.mesh.matrix.decompose(position, quaternion, scale)
    from = { position, quaternion, scale }
  }
  const to = decompose(a.to)
  const centre = (d) => pivot.clone().multiply(d.scale).applyQuaternion(d.quaternion).add(d.position)
  from.centre = centre(from)
  to.centre = centre(to)
  const duration = a.durationMs || OBJECT_ANIMATION_MS
  // With the mesh's hull the footprint follows every frame (turn, scale, move); without it only a pure move slides and a turn / scale hides it.
  const hull = hulls.get(entry.data.mesh) ?? null
  const shapeChanges = from.quaternion.angleTo(to.quaternion) > 1e-4 || from.scale.distanceTo(to.scale) > 1e-6
  const hideFootprint = !hull && (shapeChanges || (running && objectAnimation.hideFootprint))
  objectAnimation = { id: a.objectId, entry, pivot, from, to, start: performance.now(), duration, easeOutOnly: running || duration < OBJECT_ANIMATION_MS, spring: !!a.spring, hideFootprint, hull, footprintMaxMs: running ? objectAnimation.footprintMaxMs : 0, footprintSumMs: running ? objectAnimation.footprintSumMs : 0, footprintFrames: running ? objectAnimation.footprintFrames : 0 }
  applyObjectAnimation()
  requestRender()
}

/** Damped spring 0 -> 1 with a small overshoot (about 8 % at t = 0.27), settled by t = 1 (error < 0.03 %). */
const springEase = (t) => (t >= 1 ? 1 : 1 - Math.exp(-8.5 * t) * Math.cos(9 * t))

function applyObjectAnimation() {
  if (!objectAnimation) return
  const { entry, pivot, from, to, start, duration, easeOutOnly, spring } = objectAnimation
  const t = Math.min(1, (performance.now() - start) / duration)
  // Short steps ease out (they start at speed); the lay on face turn eases in and out; moves spring slightly past the target.
  const e = easeOutOnly ? 1 - Math.pow(1 - t, 3) : t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2
  const quaternion = from.quaternion.clone().slerp(to.quaternion, e)
  const scale = from.scale.clone().lerp(to.scale, e)
  const centre = from.centre.clone().lerp(to.centre, spring ? springEase(t) : e)
  const position = centre.sub(pivot.clone().multiply(scale).applyQuaternion(quaternion))
  entry.mesh.matrix.compose(position, quaternion, scale)
  const followsFootprint = objectAnimation.id === selectedId && !dragging
  if (followsFootprint && objectAnimation.hull) {
    const t0 = performance.now()
    footprintFollows = true
    footprintGroup.position.set(0, 0, 0)
    const hull = objectAnimation.hull
    if (projected.length < hull.count * 2) {
      projected = new Float64Array(hull.count * 2)
      projectedHull = new Float64Array(hull.count * 2 + 2)
    }
    projectXY(hull.xyz, hull.count, entry.mesh.matrix.elements, projected)
    const n = convexHull2D(projected, hull.count, projectedHull)
    if (n >= 3) drawFootprint(projectedHull, n)
    const took = performance.now() - t0
    objectAnimation.footprintMaxMs = Math.max(objectAnimation.footprintMaxMs, took)
    objectAnimation.footprintSumMs = (objectAnimation.footprintSumMs ?? 0) + took
    objectAnimation.footprintFrames = (objectAnimation.footprintFrames ?? 0) + 1
  } else if (followsFootprint) {
    // No hull yet: Kotlin's final footprint slides with the object.
    footprintGroup.position.set(centre.x - to.centre.x, centre.y - to.centre.y, 0)
  }
  if (t >= 1) {
    if (followsFootprint) footprintGroup.position.set(0, 0, 0)
    if (footprintFollows) {
      console.log(`[pk-perf] footprint ms max ${objectAnimation.footprintMaxMs.toFixed(2)}, avg ${((objectAnimation.footprintSumMs ?? 0) / Math.max(1, objectAnimation.footprintFrames ?? 1)).toFixed(2)} over ${objectAnimation.footprintFrames} frames (${objectAnimation.hull.count} hull points)`)
      footprintFollows = false
      // Kotlin's polygon takes over (matches the last frame within rounding).
      const fp = objectMeshes.get(selectedId)?.data.footprint
      if (fp && fp.length >= 3) {
        const flat = new Float64Array(fp.length * 2)
        fp.forEach((q, i) => { flat[i * 2] = q[0]; flat[i * 2 + 1] = q[1] })
        drawFootprint(flat, fp.length)
      }
    }
    objectAnimation = null
    applyTransform(entry.mesh, entry.data)
  } else {
    requestRender()
  }
}

// ---- Toolpaths ---------------------------------------------------------------------------------
let toolpaths = null
let toolpathsKey = null
let targetVisible = null // moves Kotlin wants drawn (null = all)
let reveal = null // { start } while the model fades out after slicing
let awaitingCount = false
// Layer window (preview-performance AC3 / AC4): null = all layers as toolpaths; a number = window mode, moves before it are drawn as the
// model (0 = the slider is still inside the first window: no model).
let windowFrom = null
let windowModel = false // the objects are drawn with windowModelMaterial (below a window)
const MODEL_FADE_MS = 700
const easeOut = (t) => 1 - Math.pow(1 - t, 3)

// Slice → preview: the model fades out while Kotlin builds the toolpaths up layer by layer (visibleMoves).
function applyReveal() {
  if (!toolpaths) return
  const total = toolpaths.userData.total
  // Fresh toolpaths: draw nothing until Kotlin sends the first move count (no flash before the build-up).
  const count = targetVisible == null ? (awaitingCount ? 0 : total) : Math.max(0, Math.min(targetVisible, total))
  if (windowFrom != null) {
    // Window mode: no fade; the model shows below the window, cut at the bottom of its lowest layer.
    if (reveal) reveal = null
    if (modelTransparent) setModelTransparent(false)
    const from = Math.min(windowFrom, count)
    modelGroup.visible = from > 0
    modelCut.constant = from > 0 ? windowCutZ(from) : NO_CUT
    windowModel = from > 0
    windowModelMaterial.uniforms.uFaded.value = focusFrom == null ? 0 : 1
    setVisibleMoves(toolpaths, count, from, focusFrom)
  } else {
    modelCut.constant = NO_CUT
    windowModel = false
    if (reveal) {
      const t = Math.min(1, (performance.now() - reveal.start) / MODEL_FADE_MS)
      modelGroup.visible = t < 1
      for (const material of allMaterials()) material.opacity = 1 - easeOut(t)
      if (t >= 1) {
        reveal = null
        setModelTransparent(false)
      } else {
        requestRender()
      }
    } else {
      modelGroup.visible = false
    }
    setVisibleMoves(toolpaths, count, 0, focusFrom)
  }
  setOpacity(toolpaths, gcodeOpacity)
  // Nozzle tip at the end of the last visible move.
  nozzle.visible = showNozzle && count > 0
  if (nozzle.visible) {
    moveEnd(toolpaths, count - 1, nozzle.position)
    // Constant screen size at any zoom (tip is the group origin).
    nozzle.scale.setScalar(camera.position.distanceTo(nozzle.position) / 500)
  }
}

/** Z of the bottom of the layer that starts with move [from] (its nozzle Z minus its layer height). */
function windowCutZ(from) {
  return layerCutZ(toolpaths, from)
}

// ---- Nozzle (shown while scrubbing moves) ------------------------------------------------------
let focusFrom = null
let showNozzle = false
let gcodeOpacity = 1
const nozzle = (() => {
  // Group origin = nozzle tip.
  const brass = new THREE.MeshStandardMaterial({ color: 0xe0b23c, metalness: 0.15, roughness: 0.4 })
  const group = new THREE.Group()
  // Brass cone, mm (tip at the origin).
  const tip = new THREE.Mesh(new THREE.CylinderGeometry(3, 0.3, 6, 32), brass)
  tip.rotation.x = Math.PI / 2
  tip.position.z = 3
  group.add(tip)
  group.visible = false
  group.renderOrder = 1
  scene.add(group)
  return group
})()

let modelTransparent = false

function setModelTransparent(transparent) {
  modelTransparent = transparent
  for (const material of allMaterials()) {
    material.transparent = transparent
    material.depthWrite = !transparent
    if (!transparent) material.opacity = 1
    material.needsUpdate = true
  }
}

function clearToolpaths() {
  if (toolpaths) {
    scene.remove(toolpaths)
    disposeToolpaths(toolpaths)
  }
  toolpaths = null
  windowFrom = null
  windowModel = false
  modelCut.constant = NO_CUT
  toolpathsKey = null
  reveal = null
  if (typeof nozzle !== 'undefined') nozzle.visible = false
  setModelTransparent(false)
  modelGroup.visible = true
  requestRender()
}

/** Fetches and parses the G-code at [url]; null when another G-code was asked for meanwhile. */
async function fetchParsed(url) {
  const response = await fetch(url)
  if (!response.ok) throw new Error(`HTTP ${response.status} for ${url}`)
  const bytes = new Uint8Array(await response.arrayBuffer())
  if (toolpathsKey !== url) return null
  const t0 = performance.now()
  const parsed = parseGcode(bytes)
  return { parsed, parseMs: performance.now() - t0 }
}

/**
 * Removes the toolpaths from the scene and disposes their GPU buffers while keeping everything that says what to show
 * (toolpathsKey, wanted moves, window, colours). The buffers cannot be uploaded again (no CPU array), so [reloadToolpaths] rebuilds them.
 */
function detachToolpaths() {
  if (!toolpaths) return
  scene.remove(toolpaths)
  disposeToolpaths(toolpaths)
  toolpaths = null
}

/** Parses [url] again and puts the toolpaths back as they were (no camera move, no reveal, no event to Kotlin). */
async function reloadToolpaths(url) {
  console.info('Rebuilding toolpaths from the G-code')
  try {
    const result = await fetchParsed(url)
    if (!result || toolpathsKey !== url || toolpaths) return
    toolpaths = createToolpathMesh(result.parsed)
    toolColorsKey = null
    applyToolColors()
    scene.add(toolpaths)
    scheduleMemoryLog('toolpaths rebuilt')
    requestRender()
  } catch (e) {
    console.error(e)
  }
}

async function showGcode(url) {
  if (toolpathsKey === url) return
  clearToolpaths()
  toolpathsKey = url
  const result = await fetchParsed(url)
  if (!result) return
  const { parsed, parseMs } = result
  toolpaths = createToolpathMesh(parsed)
  toolColorsKey = null
  applyToolColors()
  scene.add(toolpaths)
  // Zoom to fit the whole print (keeping the view direction) while Kotlin builds the layers up.
  const forward = controls.target.clone().sub(camera.position).normalize()
  const fit = fitBox(toolpathBox(), forward, 1, 1.08)
  const frameMs = timeFullFrame(fit)
  console.log(`[pk-perf] gcode ${parsed.count} moves (${parsed.alwaysCount} always shown), ${parsed.layerEnds.length} layers, parse ${Math.round(parseMs)} ms, full frame ${frameMs?.toFixed(1)} ms`)
  if (modelGroup.children.length > 0) setModelTransparent(true)
  reveal = { start: performance.now() }
  awaitingCount = true
  animateCamera(fit.position, fit.target, 1350)
  requestRender()
  scheduleMemoryLog('toolpaths loaded')
  send('gcode', { layerEnds: parsed.layerEnds, layerZ: parsed.layerZ, roles: parsed.roles, tools: parsed.toolsUsed, alwaysMoves: parsed.alwaysCount, fullFrameMs: frameMs })
}

// Multi-color AC29: Kotlin sends toolColors ('#rrggbb' per tool) to colour the paths by filament, null = by feature.
let wantedToolColors = null
let toolColorsKey = null
function applyToolColors() {
  if (!toolpaths) return
  const key = JSON.stringify(wantedToolColors)
  if (key === toolColorsKey) return
  toolColorsKey = key
  recolorToolpaths(toolpaths, wantedToolColors)
  requestRender()
}

/**
 * Preview-performance AC2: GPU time of one frame with every move drawn, from the camera the preview is about to fly to, at the real
 * canvas size. Drawn into the canvas and read back (1 px) so the GPU has to finish; the real frame is drawn over it in the same task, so
 * the measuring frame never shows. Null when it cannot be measured.
 * AC12: only a sample of TIMING_SAMPLE_MOVES moves from the middle of the print is drawn and scaled up: one draw of every move can take
 * seconds on a slow GPU and trip its watchdog (context lost). A lost context reads back instantly, so it reports null, never a fast time.
 */
const TIMING_SAMPLE_MOVES = 150000
function timeFullFrame(fit) {
  try {
    const cam = camera.clone()
    cam.position.copy(fit.position)
    cam.lookAt(fit.target)
    cam.updateMatrixWorld(true)
    const gl = renderer.getContext()
    const pixel = new Uint8Array(4)
    const total = toolpaths.userData.total
    const modelShown = modelGroup.visible
    modelGroup.visible = false
    const sample = Math.min(total, TIMING_SAMPLE_MOVES)
    const from = Math.floor((total - sample) / 2)
    setVisibleMoves(toolpaths, from + sample, from, null)
    if (toolpaths.userData.always) toolpaths.userData.always.visible = false
    renderer.render(scene, cam) // warm-up: shader compile and buffer upload
    gl.readPixels(0, 0, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, pixel)
    let best = Infinity
    for (let i = 0; i < 2; i++) {
      const t0 = performance.now()
      renderer.render(scene, cam)
      gl.readPixels(0, 0, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, pixel)
      best = Math.min(best, performance.now() - t0)
      if (best > 100) break // clearly slow; no need to wait for a second one
    }
    modelGroup.visible = modelShown
    setVisibleMoves(toolpaths, 0, 0, null)
    renderer.clear()
    renderFrame()
    if (gl.isContextLost() || !Number.isFinite(best) || sample === 0) return null
    return best * total / sample
  } catch (e) {
    console.warn(e)
    return null
  }
}

function setVisible(count) {
  if (count != null) awaitingCount = false
  targetVisible = count
  requestRender()
}

// ---- Public API --------------------------------------------------------------------------------
let sceneVersion = 0

/**
 * Declarative entry point; Kotlin sends the full scene and the page diffs it.
 * @param {{
 *   bed: {width:number, depth:number, height:number, polygon?:number[][]|null, excluded?:{x:number,y:number,w:number,d:number}[], excludedHot?:number[]},
 *   objects: {id:string, mesh:string, position:number[], rotation:number[], scale:number[], color:string, selected:boolean, error:boolean, footprint?:number[][]|null}[],
 *   gcode: string|null, visibleMoves: number|null,
 *   dragEnabled?: boolean, layOnFace?: string|null, resetViewRequestId?: number, focusObjectId?: string, focusRequestId?: number, focusIfNeeded?: boolean, focusReframe?: boolean,
 *   animation?: {objectId:string, id:number, from:object, to:object, durationMs?:number},
 * }} s
 */
async function setScene(s) {
  scenesRunning++
  try {
    await applyScene(s)
  } finally {
    scenesRunning--
    if (scenesRunning === 0 && queuedSelection) {
      const queued = queuedSelection
      queuedSelection = null
      applySelection(queued)
    }
  }
}

async function applyScene(s) {
  const version = ++sceneVersion
  const timed = !!s.paint && !paint
  const tm = timed ? (label) => pageTime(`scene ${label}`) : () => {}
  tm(`begin ready=${s.paint?.ready}`)
  try {
    setDark(!!s.dark)
    if (s.insets) {
      UI_INSETS = s.insets // before any camera fit below
      updateViewShift(insetsSeen)
      insetsSeen = true
    }
    dragEnabled = !!s.dragEnabled
    if (s.selectionColor) selectionColor = s.selectionColor
    const workspaceId = s.layOnFace ?? s.paint?.objectId ?? null
    layScene = !!workspaceId
    paintScene = !!s.paint?.objectId
    ghost.setVisible(!!s.ghost && !workspaceId)
    requestRender()
    setBed(s.bed.width, s.bed.depth, s.bed.height, s.bed.polygon ?? null, s.bed.excluded ?? [], s.bed.excludedHot ?? [])
    if (lastTowerToggle === null) lastTowerToggle = s.towerToggle ?? 0
    else if ((s.towerToggle ?? 0) !== lastTowerToggle) {
      lastTowerToggle = s.towerToggle ?? 0
      towerTogglePending = performance.now() + 4000 // the estimate for a switched-on tower takes a moment
    }
    if (lastRemoveId === null) {
      lastRemoveId = s.remove?.id ?? 0 // first scene of this page: a remove from before it loaded is not replayed
    } else if (s.remove && s.remove.id !== lastRemoveId) {
      lastRemoveId = s.remove.id
      removingIds = new Set(s.remove.objectIds)
    }
    await syncObjects(s.objects ?? [], version)
    if (version !== sceneVersion) return
    setTower(workspaceId || s.gcode ? null : (s.tower ?? null))
    setLayMode(workspaceId, s.paint ? 'paint' : 'lay')
    syncPaint(s.paint ?? null, s.paintPreview ?? null, s.paintPreviews ?? null, s.paintPalette ?? null)
    if (s.focusRequestId != null && s.focusRequestId !== lastFocusId) {
      lastFocusId = s.focusRequestId
      if (s.focusObjectId) focusObject(s.focusObjectId, !!s.focusIfNeeded, !!s.focusReframe)
      else recentrePlate()
    }
    if (s.animation && s.animation.id !== lastAnimationId) {
      lastAnimationId = s.animation.id
      startObjectAnimation(s.animation)
    }
    if (lastSpawnId === null) {
      lastSpawnId = s.spawn?.id ?? 0 // first scene of this page: a spawn from before it loaded is not replayed
    } else if (s.spawn && s.spawn.id !== lastSpawnId) {
      lastSpawnId = s.spawn.id
      startSpawn(s.spawn.objectIds)
    }
    if (s.resetViewRequestId !== undefined && s.resetViewRequestId !== lastResetViewId) {
      if (lastResetViewId !== null) resetView()
      lastResetViewId = s.resetViewRequestId
    }
    wantedToolColors = s.toolColors ?? null
    if (s.gcode) await showGcode(s.gcode)
    else clearToolpaths()
    if (version !== sceneVersion) return
    applyToolColors()
    const startsScrubbing = focusFrom == null && s.focusFrom != null
    focusFrom = s.focusFrom ?? null
    if (startsScrubbing && s.focusTo != null) zoomToMoves(focusFrom, s.focusTo)
    if (s.cameraRequestId != null && s.cameraRequestId !== cameraRequestId) {
      cameraRequestId = s.cameraRequestId
      showView(s.cameraView)
    }
    showNozzle = !!s.nozzle
    gcodeOpacity = s.gcodeOpacity ?? 1
    windowFrom = s.gcode ? (s.windowFrom ?? null) : null
    setVisible(s.visibleMoves)
    hostRevealed = s.revealed !== false
    armRevealFallback()
    revealCanvas()
    tm('end')
  } catch (e) {
    console.error(e)
    send('error', { message: String(e.message ?? e) })
    revealCanvas()
  }
}

/** Renders the plate from the fixed thumbnail camera and sends it as PNG data URL ("snapshot" event) for project thumbnails. */
function snapshot() {
  if (tornDown) return null // teardown(): nothing left to draw
  modelCut.constant = NO_CUT // whole objects; the next frame restores the layer window cut
  const shown = footprintGroup.visible
  const towerShown = towerGroup.visible
  towerGroup.visible = false // the thumbnail shows the models only
  const ghostShown = ghost.visible
  ghost.setVisible(false) // no empty-plate decoration in thumbnails
  footprintGroup.visible = false // no selection marks in thumbnails: plain materials for every object
  const drawn = [...objectMeshes.values()].map((entry) => [entry, entry.mesh.material])
  for (const [entry] of drawn) entry.mesh.material = carrierMaterial(entry, materialOf({ ...entry.data, selected: false }, false))
  plainParts(true)
  // Models still spawning in are drawn where they end up (a thumbnail taken right after Fill bed showed them tiny or missing).
  const spawning = [...spawns.values()].map((sp) => [sp, sp.entry.mesh.matrix.clone(), sp.entry.mesh.visible])
  for (const [sp] of spawning) {
    sp.entry.mesh.matrix.copy(sp.final)
    sp.entry.mesh.visible = true
  }
  // Every thumbnail shows the plate from the same angle, centred (not whatever the user's camera shows). A separate
  // camera fits the bed only, without UI insets, in the default 3/4 direction; the card crops the centre of the image.
  const insets = UI_INSETS
  UI_INSETS = { top: 0, bottom: 0, left: 0, right: 0 }
  const bedBox = new THREE.Box3(new THREE.Vector3(0, 0, 0), new THREE.Vector3(bed.width, bed.depth, 0))
  const { position, target } = fitBox(bedBox, DEFAULT_DIRECTION, 1, 1.08)
  UI_INSETS = insets
  const thumbCamera = camera.clone()
  thumbCamera.clearViewOffset() // centred, without the free-area shift
  thumbCamera.position.copy(position)
  thumbCamera.lookAt(target)
  thumbCamera.updateMatrixWorld(true)
  // The thumbnail is the same in both appearances: it always has the light floor grid.
  const gridColor = floorGridColor.value.clone()
  floorGridColor.value.setScalar(0)
  renderer.render(scene, thumbCamera)
  floorGridColor.value.copy(gridColor)
  for (const [entry, material] of drawn) entry.mesh.material = material
  plainParts(false)
  for (const [sp, matrix, visible] of spawning) {
    sp.entry.mesh.matrix.copy(matrix)
    sp.entry.mesh.visible = visible
  }
  footprintGroup.visible = shown
  towerGroup.visible = towerShown
  ghost.setVisible(ghostShown)
  send('snapshot', { dataUrl: renderer.domElement.toDataURL('image/png') })
  // Thumbnails are also taken while the user edits (AC20): draw the user's view again in this task, so the thumbnail framing never
  // reaches the screen.
  renderFrame()
  requestRender()
}

/** Thumbnail fit: projects up to ~20k vertices of the plate objects, centres them and moves [cam] along its view axis so they fill 90 %. */
function fitToVertices(cam, target) {
  cam.near = 0.1
  cam.far = 100000
  cam.updateProjectionMatrix()
  const v = new THREE.Vector3()
  for (let pass = 0; pass < 4; pass++) {
    let minX = Infinity, maxX = -Infinity, minY = Infinity, maxY = -Infinity
    // Multi-part objects carry no vertices of their own (empty carrier): sample their parts instead.
    const sampled = [...objectMeshes.values()].flatMap((e) => (e.hasParts ? e.partMeshes : [e.mesh]))
    for (const mesh of sampled) {
      const pos = mesh.geometry?.attributes?.position
      if (!pos) continue
      mesh.updateMatrixWorld(true)
      const stride = Math.max(1, Math.ceil(pos.count / (20000 / Math.max(1, sampled.length))))
      for (let i = 0; i < pos.count; i += stride) {
        v.fromBufferAttribute(pos, i).applyMatrix4(mesh.matrixWorld).project(cam)
        minX = Math.min(minX, v.x); maxX = Math.max(maxX, v.x)
        minY = Math.min(minY, v.y); maxY = Math.max(maxY, v.y)
      }
    }
    if (!isFinite(minX)) return
    // Re-centre: the point of the target plane that shows at the centre of the outline becomes the new target.
    const centre = new THREE.Vector3((minX + maxX) / 2, (minY + maxY) / 2, target.clone().project(cam).z).unproject(cam)
    const shift = centre.sub(target)
    target.add(shift)
    cam.position.add(shift)
    const extent = Math.max((maxX - minX) / 2, (maxY - minY) / 2)
    if (extent > 0) {
      const offset = cam.position.clone().sub(target).multiplyScalar(extent / 0.9)
      cam.position.copy(target).add(offset)
    }
    cam.updateMatrixWorld(true)
    if (Math.abs(extent - 0.9) < 0.01 && Math.abs(shift.length()) < 0.01) return
  }
}

/**
 * G-code thumbnails (gcode-thumbnails spec AC2): the plate's objects only (no bed, toolpaths, selection marks or ghost cube) in
 * plain materials, transparent background, default 3/4 direction, fitted to the objects. One PNG per [width, height]; each is rendered at
 * up to 4x into the main canvas and scaled down on a 2D canvas, so small sizes are smooth. The main canvas gets its size back and the user's
 * view is drawn again before this returns (nothing of it reaches the screen). Sends "thumbnails" { id, images: [{ width, height, dataUrl }] }.
 */
function thumbnails(id, sizes) {
  modelCut.constant = NO_CUT // whole objects; the next frame restores the layer window cut
  const images = []
  const box = modelBox()
  if (box && !box.isEmpty()) {
    const hidden = [bedGroup, footprintGroup, towerGroup, toolpaths].filter((o) => o && o.visible)
    for (const o of hidden) o.visible = false
    const ghostShown = ghost.visible
    ghost.setVisible(false)
    const modelShown = modelGroup.visible
    modelGroup.visible = true // the slice may already fade the model out
    const drawn = [...objectMeshes.values()].map((entry) => [entry, entry.mesh.material])
    for (const [entry] of drawn) entry.mesh.material = carrierMaterial(entry, materialOf({ ...entry.data, selected: false }, false))
  plainParts(true)
    const ratio = renderer.getPixelRatio()
    const cssW = window.innerWidth, cssH = window.innerHeight
    const insets = UI_INSETS
    UI_INSETS = { top: 0, bottom: 0, left: 0, right: 0 }
    const aspect = camera.aspect
    try {
      renderer.setPixelRatio(1)
      for (const [width, height] of sizes) {
        const scale = Math.max(1, Math.min(4, Math.floor(1024 / Math.max(width, height))))
        const w = width * scale, h = height * scale
        renderer.setSize(w, h, false)
        camera.aspect = w / h // fitBox measures with the main camera's fov and aspect
        const { position, target } = fitBox(box, DEFAULT_DIRECTION, 1, 1.08)
        const thumbCamera = camera.clone() // carries the headlight
        thumbCamera.clearViewOffset() // centred, without the free-area shift
        thumbCamera.position.copy(position)
        thumbCamera.lookAt(target)
        thumbCamera.updateProjectionMatrix()
        thumbCamera.updateMatrixWorld(true)
        // fitBox is conservative (depth margin, minimum extent, box corners); fit the real outline instead: project sampled mesh
        // vertices, re-centre on them and move closer until they fill ~90 % of the frame
        fitToVertices(thumbCamera, target)
        // The clone carries the main camera's adaptive near / far planes; set them for this distance or the model gets clipped
        const distance = thumbCamera.position.distanceTo(target)
        thumbCamera.near = Math.max(0.1, distance * 0.01)
        thumbCamera.far = distance * 10 + 5000
        thumbCamera.updateProjectionMatrix()
        renderer.render(scene, thumbCamera)
        const out = document.createElement('canvas')
        out.width = width
        out.height = height
        const ctx = out.getContext('2d')
        ctx.imageSmoothingEnabled = true
        ctx.imageSmoothingQuality = 'high'
        ctx.drawImage(renderer.domElement, 0, 0, w, h, 0, 0, width, height)
        images.push({ width, height, dataUrl: out.toDataURL('image/png') })
      }
    } catch (e) {
      console.error(e)
    } finally {
      UI_INSETS = insets
      camera.aspect = aspect
      camera.updateProjectionMatrix()
      renderer.setPixelRatio(ratio)
      renderer.setSize(cssW, cssH, false)
      for (const [entry, material] of drawn) entry.mesh.material = material
      plainParts(false)
      for (const o of hidden) o.visible = true
      ghost.setVisible(ghostShown)
      modelGroup.visible = modelShown
      renderFrame() // the user's view again before the browser composites
    }
  }
  send('thumbnails', { id, images })
}

let projected = new Float64Array(0)
let projectedHull = new Float64Array(0)
const IDENTITY_ELEMENTS = new THREE.Matrix4().elements

/** Mesh-space convex hull (xyz triples) of the mesh at [url]; sent once per mesh before the scenes that use it. */
function setHull(url, xyz) {
  const arr = Float64Array.from(xyz)
  const hull = { xyz: arr, count: Math.floor(arr.length / 3) }
  hulls.set(url, hull)
  // Allocate the scratch buffers and warm the JIT now so the first animation frame is as fast as the rest.
  if (projected.length < hull.count * 2) {
    projected = new Float64Array(hull.count * 2)
    projectedHull = new Float64Array(hull.count * 2 + 2)
  }
  projectXY(arr, hull.count, IDENTITY_ELEMENTS, projected)
  for (let i = 0; i < 3; i++) convexHull2D(projected, hull.count, projectedHull)
}

// ---- GPU memory lifecycle ------------------------------------------------------------------------
// Crash POCKETKNIFE-ANDROID-4 (Adreno 642L, Android 15): SIGSEGV in the GL driver on the render thread when a GL context is set up
// again (new WebView right after the old one was destroyed, or the surface coming back after screen off) while millions of
// toolpath vertices were still in GPU memory. So the page frees its GPU buffers whenever it is hidden (app in the background,
// screen off) and gives the context back explicitly before the host destroys the WebView.

/** Frees the GPU copies of all geometries, textures and render targets. The CPU arrays stay; three uploads them again on the
 *  next frame. Shader programs are kept (small, and recompiling them would slow down the resume). */
function releaseGpuBuffers() {
  const geometries = new Set()
  const textures = new Set()
  const collect = (root) => root.traverse((o) => {
    if (o.geometry) geometries.add(o.geometry)
    const materials = Array.isArray(o.material) ? o.material : (o.material ? [o.material] : [])
    for (const m of materials) for (const v of Object.values(m)) if (v?.isTexture) textures.add(v)
  })
  collect(scene)
  collect(pickScene)
  for (const g of geometries) g.dispose()
  for (const t of textures) t.dispose()
  pickTarget.dispose()
  renderer.renderLists.dispose()
  return geometries.size
}

let toolpathsToReload = null // the G-code to parse again when the page is visible again

document.addEventListener('visibilitychange', () => {
  if (tornDown) return
  if (document.hidden) {
    toolpathsToReload = toolpaths ? toolpathsKey : null
    detachToolpaths()
    const count = releaseGpuBuffers()
    gpuReleased = true
    console.info(`Canvas hidden: GPU buffers of ${count} geometries released`)
  } else if (gpuReleased) {
    gpuReleased = false
    console.info('Canvas visible again: GPU buffers re-uploaded on the next frame')
    if (toolpathsToReload && toolpathsKey === toolpathsToReload) reloadToolpaths(toolpathsToReload)
    toolpathsToReload = null
    requestRender()
  }
})

/** Called by the host right before it destroys the WebView: frees everything and loses the context on purpose, so the driver
 *  does not tear down a full context while the next WebView sets up its own. The page draws nothing afterwards. */
function teardown() {
  if (tornDown) return
  tornDown = true
  try {
    releaseGpuBuffers()
    scene.traverse((o) => {
      const materials = Array.isArray(o.material) ? o.material : (o.material ? [o.material] : [])
      for (const m of materials) m.dispose()
    })
    renderer.dispose()
    renderer.forceContextLoss()
  } catch (e) {
    console.warn(`Canvas teardown failed: ${e}`)
  }
}

// ---- Selection-only updates --------------------------------------------------------------------
// Kotlin sends a change of only the selection as pk.setSelection (not the whole scene): only what the selection decides; applied like syncObjects does, without loading or rebuilding anything.
let scenesRunning = 0
let queuedSelection = null

function applySelection(sel) {
  if (sel.selectionColor) selectionColor = sel.selectionColor
  const byId = new Map(sel.objects.map((o) => [o.id, o]))
  for (const entry of objectMeshes.values()) {
    const change = byId.get(entry.id)
    if (!change) continue
    entry.data = {
      ...entry.data,
      selected: change.selected,
      footprint: change.footprint ?? null,
      parts: (entry.data.parts ?? []).map((p, i) => ({ ...p, outlined: change.parts[i]?.outlined ?? false, dimmed: change.parts[i]?.dimmed ?? false })),
    }
  }
  const list = [...objectMeshes.values()].map((entry) => entry.data)
  const anySelected = list.some((o) => o.selected)
  for (const entry of objectMeshes.values()) {
    entry.selected = entry.data.selected
    entry.base = materialOf(entry.data, anySelected)
    syncParts(entry, entry.data, new Map()) // same part meshes: only materials and outlines change
    entry.mesh.material = carrierMaterial(entry, entry.base)
    syncObjectOutline(entry, entry.data)
  }
  selectedId = list.find((o) => o.selected)?.id ?? null
  if (!(dragging && dragging.id === selectedId)) setFootprint(objectMeshes.get(selectedId)?.data.footprint ?? null)
  requestRender()
}

function setSelection(sel) {
  // A full scene still loading would overwrite the selection when it lands: apply after the last one.
  if (scenesRunning > 0) {
    queuedSelection = sel
    return
  }
  applySelection(sel)
}

// Debug builds only: GPU object counts from three, triangles drawn last frame, and the typed arrays the CPU still holds (model geometries
// + toolpath buffers). Log only, after the uploads of a model / toolpath load have happened.
let memoryLogTimer = null
const memoryLogLabels = new Set()
function scheduleMemoryLog(label) {
  if (!OPTIONS.debug) return
  memoryLogLabels.add(label)
  clearTimeout(memoryLogTimer)
  memoryLogTimer = setTimeout(() => {
    const labels = [...memoryLogLabels].join(', ')
    memoryLogLabels.clear()
    logMemory(labels)
  }, 900)
}

function logMemory(label) {
  const seen = new Set()
  const bytesOf = (array) => {
    if (!array || seen.has(array)) return 0
    seen.add(array)
    return array.byteLength
  }
  const geometryBytes = (g) => {
    let bytes = bytesOf(g.index?.array)
    for (const a of Object.values(g.attributes)) bytes += bytesOf(a.isInterleavedBufferAttribute ? a.data.array : a.array)
    return bytes
  }
  const models = new Set(loadedGeometries)
  scene.traverse((o) => { if (o.geometry && o !== toolpaths && o.parent !== toolpaths) models.add(o.geometry) })
  let modelBytes = 0
  for (const g of models) modelBytes += geometryBytes(g)
  const toolpathBytes = toolpaths ? toolpathCpuBytes(toolpaths) : 0
  const mb = (n) => (n / 1048576).toFixed(1)
  const { memory, render } = renderer.info
  console.info(`[pk-mem] ${label}: gpu geometries=${memory.geometries} textures=${memory.textures} triangles=${render.triangles} | cpu typed arrays ${mb(modelBytes + toolpathBytes)} MB (models ${mb(modelBytes)}, toolpaths ${mb(toolpathBytes)})`)
}

window.pk = {
  setScene,
  setSelection,
  teardown,
  setHull,
  paintApply,
  paintStepApply,
  snapshot,
  thumbnails,
  resetCamera,
  hostWheel,
  hostPinch,
  hostPan,
  paintDebug,
  /** Debug: which paint overlays exist and what the scene asks for. */
  paintState: () => ({
    target: paintTarget,
    overlay: overlay && { epoch: overlay.epoch, objectId: overlay.objectId, chunks: overlay.chunks.size, attached: !!overlay.group.parent },
    extraTargets: [...extraTargets],
    extras: [...extraOverlays.values()].map((o) => ({ epoch: o.epoch, objectId: o.objectId, chunks: o.chunks.size, attached: !!o.group.parent })),
    gate: { active: renderGate.active, waiting: renderGate.waiting },
    objects: [...objectMeshes.keys()],
  }),
  debug: () => ({
    camera: camera.position.toArray(),
    target: controls.target.toArray(),
    distance: camera.position.distanceTo(controls.target),
    layMode,
    layMix: layMixValue,
    animating: !!objectAnimation,
    ghost: { visible: ghost.visible, reducedMotion: !!reducedMotion?.matches, z: ghost.object.children[0].position.z },
    selectedId,
    perf,
  }),
  /** Debug / perf: pick at canvas px (x, y) as a tap would; in lay on face this also grows the region. */
  pickAt: (x, y) => {
    const hit = pickAt(x, y)
    if (layMode) tapFace(hit)
    return hit ? { id: hit.id, triangle: hit.triangle, pickMs: perf.pickMs } : null
  },
}
setBed(220, 220, 250)
send('ready')
