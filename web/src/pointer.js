// What a mouse or trackpad does on the canvas (mac spec AC1 to AC13). Pure, so it runs under node (web/test/pointer.test.mjs);
// main.js applies the answers. Touch and pen are 'finger': they take the touch paths unchanged.

/** The kind of pointer behind an event: 'mouse', 'pen' or 'touch'. The one place to change if a host reports mouse clicks as something else. */
export function pointerKind(e) {
  return e.pointerType
}

/** The bit of `event.buttons` that belongs to `event.button` (0 left, 1 middle, 2 right). */
export function buttonBit(button) {
  return [1, 4, 2, 8, 16][button] ?? 0
}

/**
 * What a press does:
 * - 'finger': not a mouse, the touch / pen handling.
 * - 'paint' / 'fill': the brush stroke / a possible fill tap (paint workspace, left button on the model).
 * - 'plate': the left button outside painting, like one finger: select, move the selected object, pick a face, or turn.
 * - 'turn' / 'pan': the camera only; nothing is selected, moved, picked or painted.
 * - 'ignore': any other button.
 * `menu` marks a plain right click: if it is released within the tap slop, that is where the right-click menu opens.
 * `onModel`: the pointer is on the painted object (only read while painting).
 */
export function pointerAction({ pointerType, button, ctrlKey = false, shiftKey = false, spaceHeld = false, painting = false, fillTool = false, onModel = false }) {
  const act = (action, menu = false) => ({ action, menu })
  if (pointerType !== 'mouse') return act('finger')
  // Ctrl + click is a right click on macOS.
  if (button === 2 || (button === 0 && ctrlKey)) return shiftKey ? act('pan') : act('turn', true)
  if (button === 1) return act('pan')
  if (button !== 0) return act('ignore')
  if (spaceHeld) return act('turn')
  if (!painting) return act('plate')
  if (!onModel) return act('turn')
  return act(fillTool ? 'fill' : 'paint')
}

/** How far (CSS px) the held [press] has been from where it went down, at its farthest, with the pointer now at ([x], [y]). */
export function pressTravel(press, x, y) {
  return Math.max(press.travel ?? 0, Math.hypot(x - press.x, y - press.y))
}

/**
 * The release of [press] at ([x], [y]) opens the right-click menu (mac spec AC19): a plain right click that never left the tap slop. A right
 * drag opens nothing, also when it ends where it began.
 */
export function opensMenu(press, x, y, slop) {
  return press.menu && pressTravel(press, x, y) <= slop
}

/**
 * What OrbitControls' mouse mapping of the pressed button has to be for [action]: 'rotate' or 'pan'. OrbitControls swaps the two while
 * Ctrl, Meta or Shift is held, so a held modifier asks for the opposite one.
 */
export function orbitMode(action, { ctrlKey = false, metaKey = false, shiftKey = false } = {}) {
  const rotate = action !== 'pan'
  return rotate !== (ctrlKey || metaKey || shiftKey) ? 'rotate' : 'pan'
}

/**
 * A pointerdown while [press] is held: true = a second button, to be ignored. The same button again can only mean that the release of
 * [press] never arrived, as does a `buttons` value without it.
 */
export function isSecondButton(press, { button, buttons }) {
  return button !== press.button && (buttons & press.bit) !== 0
}

/**
 * A pointermove while [press] is held: true = its button was let go while another one is still down (the browser sends no pointerup
 * before the last one). `buttons` 0 is left to pointerup.
 */
export function releasedWhileOthersHeld(press, buttons) {
  return buttons !== 0 && (buttons & press.bit) === 0
}

/**
 * How far the camera moves (world units along its right and up axes) so that a point [depth] in front of it follows a screen movement
 * of ([dx], [dy]) CSS px.
 */
export function screenPan({ dx, dy, depth, fovDeg, zoom = 1, viewHeight }) {
  const perPixel = (2 * depth * Math.tan((fovDeg * Math.PI) / 360)) / (zoom * viewHeight)
  return { right: -dx * perPixel, up: dy * perPixel }
}

/** The depth a pan follows: the plate point under the pointer, kept near the orbit target's depth (a point near the horizon is far away). */
export function panDepth(under, target) {
  return under > 0 ? Math.min(Math.max(under, target / 4), target * 3) : target
}

/** Scroll does not move the view while two fingers pinch: their drift would fight the zoom. */
export function createPanGate(pauseMs = 150) {
  let pinchedAt = -Infinity
  return {
    pinched(now) {
      pinchedAt = now
    },
    allows(now) {
      return now - pinchedAt > pauseMs
    },
  }
}

/**
 * Trackpad pinch as WebKit reports it (gesturestart / gesturechange / gestureend with `scale`). Chromium sends a wheel event with
 * `ctrlKey` instead, which OrbitControls zooms with. A touch pinch fires gesture events too: with fingers down nothing is taken.
 */
export function createPinchGate() {
  let owned = false
  let scale = 1
  return {
    /** Returns true if this gesture is a trackpad pinch and zooms. */
    start(fingersDown) {
      owned = !fingersDown
      scale = 1
      return owned
    },
    /** The zoom factor since the last change (> 1 = closer), or null if the gesture is not ours. */
    change(next) {
      if (!owned || !(next > 0)) return null
      const factor = next / scale
      scale = next
      return factor
    },
    end() {
      owned = false
    },
    /** A `ctrlKey` wheel event of the same pinch must not zoom a second time. */
    blocksWheel(ctrlKey) {
      return owned && ctrlKey
    },
  }
}

/** The wheel `deltaY` with which OrbitControls zooms by [factor] (its distance scale is 0.95 ^ (zoomSpeed * |deltaY| / 100)). */
export function wheelDeltaForScale(factor, zoomSpeed) {
  return (Math.log(factor) * 100) / (zoomSpeed * Math.log(0.95))
}
