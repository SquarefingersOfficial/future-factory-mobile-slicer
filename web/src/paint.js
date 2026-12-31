// Pure helpers of the paint workspace: decoding the engine's renders and the one-step-in-flight stepper. No
// three.js here so it runs under node (web/test/paint.test.mjs). The brush itself is Orca's TriangleSelector in the engine (Kotlin
// forwards each step); the canvas only sends steps and draws what comes back.

/** Paint modes, the index the engine and the overlay use. */
export const SUPPORTS = 0
export const SEAM = 1
export const COLOR = 2

/** Colour paint states are filament slots 1..24 (state 0 = unpainted is never sent). */
export const COLOR_STATES = 24

/** The mode index of the host's mode name ('supports' | 'seam' | 'color'). */
export function modeIndexOf(name) {
  return name === 'seam' ? SEAM : name === 'color' ? COLOR : SUPPORTS
}

export function modeNameOf(index) {
  return index === SEAM ? 'seam' : index === COLOR ? 'color' : 'supports'
}

/** Fallback colours for colour states the scene's `paintPalette` does not cover (it carries the project's slot colours). */
export const COLOR_PALETTE = [
  '#E6194B', '#3CB44B', '#4363D8', '#F58231', '#911EB4', '#42D4F4', '#F032E6', '#BFEF45', '#FABED4', '#469990', '#DCBEFF', '#9A6324',
  '#FFE119', '#800000', '#AAFFC3', '#808000', '#FFD8B1', '#000075', '#A9A9A9', '#1B1B1B', '#00A86B', '#C2185B', '#6D4C41', '#0097A7',
]

/** The slot colour of colour state [state] (1..24): the project's palette (index 0 = slot 1), else the fallback palette above. */
export function slotColor(palette, state) {
  return palette?.[state - 1] ?? COLOR_PALETTE[(state - 1) % COLOR_PALETTE.length]
}

/** Base64 text -> bytes (a render of the engine). */
export function decodeBase64(text) {
  if (!text) return new Uint8Array(0)
  const binary = atob(text)
  const bytes = new Uint8Array(binary.length)
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i)
  return bytes
}

/**
 * The render format v2 of native/pocketknife/pocketknife.h (little endian): uint32 blocks; per block uint8 mesh, uint8 mode, uint8 full,
 * uint32 chunks; per chunk uint16 id, uint8 group count, per group uint8 state + uint32 triangles, then float32 x y z * 3 per triangle, the
 * groups in that order. Supports / seam send state 1 (enforcer) and 2 (blocker); colour one group per painted state 1..24.
 * Returns [{ mesh, mode, full, chunks: [{ id, groups: [{ state, soup: Float32Array }] }] }] (a chunk without groups removes the chunk).
 */
export function parseRender(bytes) {
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength)
  let at = 0
  const blocks = []
  const count = view.getUint32(at, true)
  at += 4
  for (let b = 0; b < count; b++) {
    const mesh = view.getUint8(at)
    const mode = view.getUint8(at + 1)
    const full = view.getUint8(at + 2) === 1
    const chunkCount = view.getUint32(at + 3, true)
    at += 7
    const chunks = []
    for (let c = 0; c < chunkCount; c++) {
      const id = view.getUint16(at, true)
      const groupCount = view.getUint8(at + 2)
      at += 3
      const sizes = []
      for (let g = 0; g < groupCount; g++) {
        sizes.push({ state: view.getUint8(at), triangles: view.getUint32(at + 1, true) })
        at += 5
      }
      // Float32Array needs 4 byte alignment: copy the floats out.
      const take = (triangles) => {
        const floats = new Float32Array(triangles * 9)
        const source = new Uint8Array(floats.buffer)
        source.set(bytes.subarray(at, at + triangles * 36))
        at += triangles * 36
        return floats
      }
      chunks.push({ id, groups: sizes.map(({ state, triangles }) => ({ state, soup: take(triangles) })) })
    }
    blocks.push({ mesh, mode, full, chunks })
  }
  return blocks
}

/**
 * Orders the renders of the engine by epoch: a render of an active epoch is applied, an older one dropped, a newer one waits until the
 * scene activates that epoch (the hosts send renders before the scene that announces it). The scene may activate several epochs at once
 * (the workspace or the selected object's preview plus the colour preview of every other painted object, color-painting AC14): [activate]
 * takes one epoch, an array or -1 (none). Kotlin hands out epochs in the order the renders are sent, so a render older than the newest
 * active epoch that is not active itself belongs to a scene that is gone.
 */
export function createRenderGate() {
  let active = new Set()
  let waiting = []
  const newest = () => (active.size === 0 ? -1 : Math.max(...active))
  return {
    /** A render arrived: returns the renders to apply now (this one, or none). */
    push(render) {
      if (active.has(render.epoch)) return [render]
      if (render.epoch > newest()) waiting.push(render)
      return []
    },
    /** The scene announces [epochs] (one epoch, an array, or -1 = none): returns the waiting renders of those epochs, in order; everything older is dropped. */
    activate(epochs) {
      const next = new Set((Array.isArray(epochs) ? epochs : [epochs]).filter((e) => e >= 0))
      if (next.size === active.size && [...next].every((e) => active.has(e))) return []
      active = next
      const ready = waiting.filter((r) => active.has(r.epoch))
      const top = newest()
      waiting = waiting.filter((r) => r.epoch > top)
      return ready
    },
    /** The newest active epoch (-1 = none). */
    get active() {
      return newest()
    },
    get waiting() {
      return waiting.length
    },
  }
}

/**
 * One brush step in flight at a time (the next is sent when the engine's render of the previous one arrived), pointer moves that come in
 * meanwhile are coalesced into the newest one. A coalesced step keeps `first` of the one it replaces, so a stroke never starts as a long
 * capsule from the end of the previous stroke. Fill steps are never coalesced away (each fills another area): they queue. [send] gets
 * `{ seq, ...step }`.
 */
export function createStepper(send) {
  let seq = 0
  let inFlight = 0
  let next = null
  const fills = [] // fill steps waiting their turn
  let last = null // the last step sent
  // A step at the point of the one before it paints nothing new, and the engine must not get it: its brush is a tube between the two
  // points, and a tube of no length takes in the whole model. A mouse does report moves without movement.
  const repeats = (step) => !step.first && !step.fill && last !== null && step.x !== undefined && step.x === last.x && step.y === last.y
  const dispatch = (step) => {
    if (repeats(step)) return
    last = step
    inFlight = ++seq
    send({ ...step, seq: inFlight })
  }
  return {
    /** A pointer move / down: send it, or keep it as the next step. */
    move(step) {
      if (inFlight === 0) {
        dispatch(step)
        return
      }
      if (step.fill) fills.push(step)
      else next = next ? { ...step, first: next.first || step.first } : step
    },
    /** The engine answered step [answers]; sends the coalesced step, if any. */
    answered(answers) {
      if (answers !== inFlight) return
      inFlight = 0
      if (fills.length > 0) {
        dispatch(fills.shift())
      } else if (next) {
        const step = next
        next = null
        dispatch(step)
      }
    },
    /** The step in flight was never answered: give up on it and go on with what waits. */
    unstick() {
      this.answered(inFlight)
    },
    /** Sends the waiting step now, even with one in flight (the stroke is over; the engine handles them in order). */
    flush() {
      for (const step of fills.splice(0)) {
        last = step
        send({ ...step, seq: ++seq })
      }
      if (!next) return
      const step = next
      next = null
      if (repeats(step)) return
      last = step
      send({ ...step, seq: ++seq })
    },
    /** Drops the waiting step and forgets the one in flight (stroke ended, page restarted, timeout). */
    reset() {
      inFlight = 0
      next = null
      fills.length = 0
    },
    /** The sequence number of the last step sent. */
    get lastSeq() {
      return seq
    },
    get inFlight() {
      return inFlight
    },
    get waiting() {
      return next !== null || fills.length > 0
    },
  }
}

/** The Fill tool (painting spec AC38): a press that ends within this many CSS px of where it started is a tap. */
export const TAP_PX = 10

/**
 * A press with the Fill tool, until it is a drag or ends: a tap fills on release, a drag fills every area it passes (AC38a), and a
 * second finger (the start of a turn / zoom) or a cancelled pointer takes it back. Nothing is sent to the engine before the press is
 * one or the other, so a stray touch never needs undoing.
 */
export function createTap(x, y) {
  let travel = 0
  let dropped = false
  return {
    move(nx, ny) {
      travel = Math.max(travel, Math.hypot(nx - x, ny - y))
    },
    /** A second finger landed or the pointer was cancelled. */
    drop() {
      dropped = true
    },
    /** The press may be released as a fill. */
    get isTap() {
      return !dropped && travel <= TAP_PX
    },
    /** The press moved on: it paints along its way. */
    get isDrag() {
      return !dropped && travel > TAP_PX
    },
  }
}

/** A Fill drag looks at a point every so many CSS px, so nothing between two pointer events is skipped. */
export const FILL_SAMPLE_PX = 3

/** The points after (x0, y0) up to and including (x1, y1), at most [spacing] apart. */
export function segmentSamples(x0, y0, x1, y1, spacing = FILL_SAMPLE_PX) {
  const count = Math.max(1, Math.ceil(Math.hypot(x1 - x0, y1 - y0) / spacing))
  return Array.from({ length: count }, (_, i) => [x0 + ((x1 - x0) * (i + 1)) / count, y0 + ((y1 - y0) * (i + 1)) / count])
}

/** The vertex index of a triangle soup that draws just [triangles], written into [into] (3 per triangle); returns how many. */
export function triangleIndex(triangles, into) {
  let at = 0
  for (const t of triangles) {
    into[at++] = t * 3
    into[at++] = t * 3 + 1
    into[at++] = t * 3 + 2
  }
  return at
}

/** The areas one Fill drag has filled; [take] is true the first time an area of a part is passed. */
export function createFilledAreas() {
  const filled = new Set()
  return {
    take(part, area) {
      const key = `${part}:${area}`
      if (filled.has(key)) return false
      filled.add(key)
      return true
    },
  }
}
