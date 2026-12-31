// Minimal, allocation-light G-code toolpath parser for Orca/Prusa style output.
// Only extrusion moves are kept; travels are dropped. Arcs (G2/G3, I/J or R form) become short segments along the arc (arc fitting).
// Works on the raw bytes (preview-performance AC11): no UTF-16 copy of the whole file. Consecutive moves along a (nearly)
// straight line are merged into one (AC9), which removes most of the tiny segments of curves and gap fill.

const ROLE_COLORS = {
  'Inner wall': 0xffe64d,
  'Outer wall': 0xff7d38,
  'Overhang wall': 0x1f1fff,
  'Sparse infill': 0xb03029,
  'Internal solid infill': 0x9654cc,
  'Top surface': 0xf04040,
  'Bottom surface': 0x6680ff,
  'Ironing': 0xff8c69,
  'Bridge': 0x4d80ba,
  'Internal Bridge': 0x7aa1cc,
  'Gap infill': 0xffffff,
  'Skirt': 0x00876e,
  'Brim': 0x00876e,
  'Support': 0x00ff00,
  'Support interface': 0x008000,
  'Support transition': 0x004000,
  'Prime tower': 0xc2c2c2,
  'Custom': 0x5ed194,
}
const FALLBACK_COLOR = 0xe6b3b3

/** The model below a layer window takes this colour (preview-performance AC4). */
export const OUTER_WALL_COLOR = ROLE_COLORS['Outer wall']

/** Roles the model cannot show: always drawn as toolpaths, also below a layer window (preview-performance AC5). */
export const ALWAYS_ROLES = new Set(['Support', 'Support interface', 'Support transition', 'Brim', 'Skirt', 'Prime tower', 'Custom'])

/** Max distance (mm) of a joint from the merged line, and joints per merged move. */
export const MERGE_TOLERANCE = 0.03
const MAX_JOINTS = 32

/** Max distance (mm) of an arc's segments from the true arc, and segments per arc. */
export const ARC_TOLERANCE = 0.03
const MAX_ARC_SEGMENTS = 128

const MAX_TOOLS = 32
const T_CODE = 84
const G = 71, M = 77, SEMI = 59, SPACE = 32, CR = 13, LF = 10, TAB = 9, X = 88, Y = 89, Z = 90, E = 69, I = 73, J = 74, R = 82

const codes = (s) => Array.from(s, (c) => c.charCodeAt(0))
const TYPE = codes(';TYPE:')
const FEATURE = codes('; FEATURE:')
const WIDTH = codes(';WIDTH:')
const LINE_WIDTH = codes('; LINE_WIDTH:')
const HEIGHT = codes(';HEIGHT:')
const LAYER_HEIGHT = codes('; LAYER_HEIGHT:')
const LAYER_CHANGE = codes(';LAYER_CHANGE')
const CHANGE_LAYER = codes('; CHANGE_LAYER')
const Z_COMMENT = codes(';Z:')
const Z_HEIGHT = codes('; Z_HEIGHT:')
const M83 = codes('M83')
const M82 = codes('M82')

function startsWith(bytes, i, pattern) {
  if (i + pattern.length > bytes.length) return false
  for (let k = 0; k < pattern.length; k++) if (bytes[i + k] !== pattern[k]) return false
  return true
}

/** Decimal number at bytes[from, to) (sign, digits, point; no exponent in G-code). NaN when there is no digit. */
export function parseNumber(bytes, from, to) {
  let k = from
  let sign = 1
  if (bytes[k] === 45) { sign = -1; k++ } else if (bytes[k] === 43) k++
  let value = 0
  let digits = 0
  while (k < to) {
    const d = bytes[k] - 48
    if (d < 0 || d > 9) break
    value = value * 10 + d
    digits++
    k++
  }
  if (k < to && bytes[k] === 46) {
    k++
    let scale = 0.1
    while (k < to) {
      const d = bytes[k] - 48
      if (d < 0 || d > 9) break
      value += d * scale
      scale *= 0.1
      digits++
      k++
    }
  }
  return digits > 0 ? sign * value : NaN
}

const decoder = new TextDecoder()

function textOf(bytes, from, to) {
  return decoder.decode(bytes.subarray(from, to)).trim()
}

/** sRGB 0xRRGGBB → linear 0..255 bytes (three.js colour management: vertex colours are linear). */
function linearBytes(hex) {
  const lin = (c) => {
    const v = c / 255
    return Math.round((v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4)) * 255)
  }
  return [lin((hex >> 16) & 255), lin((hex >> 8) & 255), lin(hex & 255)]
}

/**
 * @param {Uint8Array|string} input full G-code (bytes, or a string for tests)
 * @returns {{segments: Float32Array, sizes: Float32Array, colors: Uint8Array, always: Uint8Array, tools: Uint8Array, count: number, alwaysCount: number,
 *   layerEnds: number[], layerZ: number[], roles: {name: string, color: string}[], toolsUsed: number[]}}
 *   Per extrusion move: segments = start xyz + end xyz, sizes = width + height (mm), colors = linear RGB, always = 1 for ALWAYS_ROLES,
 *   tools = the 0-based tool / filament the move prints with (last `T<n>` before it; multi-color AC29).
 *   layerEnds[i] = move count at end of layer i (use as instance count); layerZ[i] = print Z of layer i (mm; `;Z:` / `; Z_HEIGHT:`, else the first extrusion).
 */
export function parseGcode(input) {
  const bytes = typeof input === 'string' ? new TextEncoder().encode(input) : input
  let capacity = 1 << 16
  let segments = new Float32Array(capacity * 6)
  let sizes = new Float32Array(capacity * 2)
  let colors = new Uint8Array(capacity * 3)
  let always = new Uint8Array(capacity)
  let tools = new Uint8Array(capacity)
  let tool = 0
  const toolsSeen = new Set()
  const layerZ = []
  let v = 0 // moves written
  let alwaysCount = 0
  let width = 0.45, height = 0.2
  const layerEnds = []
  const roleCache = new Map()
  const roles = [] // feature types in order of first extrusion, for the legend
  let roleName = null
  let roleUsed = false
  let roleAlways = 0
  let r = 0, g = 0, b = 0
  // Merging (AC9): the last move can be extended while nothing but straight-on extrusion follows it.
  let mergeOpen = false
  const joints = new Float64Array(MAX_JOINTS * 2)
  let jointCount = 0

  const setRole = (name) => {
    roleName = name
    roleUsed = roles.some((it) => it.name === name)
    roleAlways = ALWAYS_ROLES.has(name) ? 1 : 0
    let c = roleCache.get(name)
    if (c === undefined) {
      c = linearBytes(ROLE_COLORS[name] ?? FALLBACK_COLOR)
      roleCache.set(name, c)
    }
    r = c[0]
    g = c[1]
    b = c[2]
    mergeOpen = false
  }
  setRole('Custom')

  let x = 0, y = 0, z = 0, e = 0
  let relativeE = false
  let sawLayerChange = false
  const n = bytes.length
  let i = 0

  const grow = () => {
    capacity *= 2
    const sg = new Float32Array(capacity * 6)
    sg.set(segments)
    segments = sg
    const sz = new Float32Array(capacity * 2)
    sz.set(sizes)
    sizes = sz
    const c = new Uint8Array(capacity * 3)
    c.set(colors)
    colors = c
    const a = new Uint8Array(capacity)
    a.set(always)
    always = a
    const t = new Uint8Array(capacity)
    t.set(tools)
    tools = t
  }

  /** Extends the last move to (nx, ny) when every joint stays within MERGE_TOLERANCE of the new line. */
  const tryMerge = (nx, ny, nz) => {
    if (!mergeOpen || v === 0 || nz !== z || jointCount >= MAX_JOINTS) return false
    const p = (v - 1) * 6
    if (segments[p + 2] !== segments[p + 5]) return false // the last move is flat (not a spiral step)
    const sx = segments[p], sy = segments[p + 1]
    const dx = nx - sx, dy = ny - sy
    const l2 = dx * dx + dy * dy
    if (l2 < 1e-12) return false
    const limit = MERGE_TOLERANCE * MERGE_TOLERANCE * l2
    const fits = (jx, jy) => {
      const ox = jx - sx, oy = jy - sy
      const cross = dx * oy - dy * ox
      const t = (ox * dx + oy * dy) / l2
      return cross * cross <= limit && t > 0 && t < 1
    }
    if (!fits(x, y)) return false
    for (let k = 0; k < jointCount; k++) if (!fits(joints[k * 2], joints[k * 2 + 1])) return false
    joints[jointCount * 2] = x
    joints[jointCount * 2 + 1] = y
    jointCount++
    segments[p + 3] = nx
    segments[p + 4] = ny
    return true
  }

  /** Writes one extrusion move from the current position to (nx, ny, nz) (or extends the last one) and moves there. */
  const emit = (nx, ny, nz) => {
    if (!tryMerge(nx, ny, nz)) {
      if (v >= capacity) grow()
      const p = v * 6
      segments[p] = x; segments[p + 1] = y; segments[p + 2] = z
      segments[p + 3] = nx; segments[p + 4] = ny; segments[p + 5] = nz
      sizes[v * 2] = width
      sizes[v * 2 + 1] = height
      colors[v * 3] = r; colors[v * 3 + 1] = g; colors[v * 3 + 2] = b
      always[v] = roleAlways
      tools[v] = tool
      toolsSeen.add(tool)
      alwaysCount += roleAlways
      v++
      mergeOpen = true
      jointCount = 0
    }
    x = nx; y = ny; z = nz
  }

  /**
   * G2 ([clockwise]) / G3 to (nx, ny, nz): centre = start + (ci, cj), or from [radius] (R form: negative = more than half a turn).
   * Same start and end = a full circle. Written as segments within ARC_TOLERANCE of the arc; Z changes linearly (helix).
   */
  const emitArc = (nx, ny, nz, clockwise, ci, cj, radius) => {
    let cx, cy
    if (Number.isNaN(radius)) {
      cx = x + ci
      cy = y + cj
    } else {
      const dx = nx - x, dy = ny - y
      const d = Math.hypot(dx, dy)
      if (d < 1e-9) { emit(nx, ny, nz); return }
      const h2 = (radius - d / 2) * (radius + d / 2)
      const h = h2 > 0 ? Math.sqrt(h2) : 0
      const side = clockwise !== radius < 0 ? -1 : 1
      cx = (x + nx) / 2 - side * h * dy / d
      cy = (y + ny) / 2 + side * h * dx / d
    }
    const rad = Math.hypot(x - cx, y - cy)
    if (!(rad > 1e-6)) { emit(nx, ny, nz); return }
    const a0 = Math.atan2(y - cy, x - cx)
    let sweep = Math.atan2(ny - cy, nx - cx) - a0
    if (clockwise) { if (sweep >= -1e-9) sweep -= 2 * Math.PI } else if (sweep <= 1e-9) sweep += 2 * Math.PI
    const step = ARC_TOLERANCE < rad ? 2 * Math.acos(1 - ARC_TOLERANCE / rad) : Math.PI / 2
    const pieces = Math.min(MAX_ARC_SEGMENTS, Math.max(1, Math.ceil(Math.abs(sweep) / step)))
    const z0 = z
    for (let s = 1; s < pieces; s++) {
      const a = a0 + (sweep * s) / pieces
      emit(cx + rad * Math.cos(a), cy + rad * Math.sin(a), z0 + ((nz - z0) * s) / pieces)
    }
    emit(nx, ny, nz)
  }

  while (i < n) {
    let end = bytes.indexOf(LF, i)
    if (end < 0) end = n
    const c0 = bytes[i]
    if (c0 === G) {
      const c1 = bytes[i + 1]
      const c2 = bytes[i + 2]
      const isMove = (c1 === 48 || c1 === 49 || c1 === 50 || c1 === 51) && (c2 === SPACE || c2 === TAB) // G0..G3
      const isReset = c1 === 57 && c2 === 50 // G92
      if (isMove || isReset) {
        let nx = x, ny = y, nz = z, ev = NaN
        let ci = 0, cj = 0, radius = NaN, hasCenter = false
        let k = i + 3
        while (k < end) {
          const ch = bytes[k]
          if (ch === SEMI) break
          if (ch === SPACE || ch === CR || ch === TAB) { k++; continue }
          let m = k + 1
          while (m < end) {
            const d = bytes[m]
            if (d === SPACE || d === SEMI || d === CR || d === TAB) break
            m++
          }
          if (ch === X || ch === Y || ch === Z || ch === E) {
            const val = parseNumber(bytes, k + 1, m)
            if (ch === X) nx = val
            else if (ch === Y) ny = val
            else if (ch === Z) nz = val
            else ev = val
          } else if (ch === I || ch === J || ch === R) {
            const val = parseNumber(bytes, k + 1, m)
            if (!Number.isNaN(val)) {
              if (ch === I) { ci = val; hasCenter = true } else if (ch === J) { cj = val; hasCenter = true } else radius = val
            }
          }
          k = m
        }
        if (isReset) {
          if (!Number.isNaN(ev)) e = ev
        } else {
          const extruding = !Number.isNaN(ev) && (relativeE ? ev > 0 : ev > e)
          const moved = nx !== x || ny !== y || nz !== z
          const arc = (c1 === 50 || c1 === 51) && (hasCenter || !Number.isNaN(radius))
          if (extruding && (moved || arc)) {
            if (layerZ.length > 0 && Number.isNaN(layerZ[layerZ.length - 1])) layerZ[layerZ.length - 1] = nz
            if (arc) emitArc(nx, ny, nz, c1 === 50, ci, cj, radius)
            else emit(nx, ny, nz)
            if (!roleUsed) {
              roleUsed = true
              roles.push({ name: roleName, color: '#' + (ROLE_COLORS[roleName] ?? FALLBACK_COLOR).toString(16).padStart(6, '0') })
            }
          } else if (moved) {
            mergeOpen = false // travel: the next extrusion starts a new move
          }
          if (!Number.isNaN(ev) && !relativeE) e = ev
          x = nx; y = ny; z = nz
        }
      }
    } else if (c0 === SEMI) {
      // Orca's default dialect (;TYPE: ;WIDTH: ;HEIGHT: ;LAYER_CHANGE) and its Bambu Lab dialect (; FEATURE: ; LINE_WIDTH: ; LAYER_HEIGHT:
      // ; CHANGE_LAYER), which pk_slice produces for Bambu printers (pk_is_bbl_printer).
      if (startsWith(bytes, i, TYPE)) {
        setRole(textOf(bytes, i + TYPE.length, end))
      } else if (startsWith(bytes, i, FEATURE)) {
        setRole(textOf(bytes, i + FEATURE.length, end))
      } else if (startsWith(bytes, i, WIDTH)) {
        width = parseNumber(bytes, skipSpaces(bytes, i + WIDTH.length, end), end) || width
        mergeOpen = false
      } else if (startsWith(bytes, i, LINE_WIDTH)) {
        width = parseNumber(bytes, skipSpaces(bytes, i + LINE_WIDTH.length, end), end) || width
        mergeOpen = false
      } else if (startsWith(bytes, i, HEIGHT)) {
        height = parseNumber(bytes, skipSpaces(bytes, i + HEIGHT.length, end), end) || height
        mergeOpen = false
      } else if (startsWith(bytes, i, LAYER_HEIGHT)) {
        height = parseNumber(bytes, skipSpaces(bytes, i + LAYER_HEIGHT.length, end), end) || height
        mergeOpen = false
      } else if (startsWith(bytes, i, LAYER_CHANGE) || startsWith(bytes, i, CHANGE_LAYER)) {
        if (sawLayerChange) layerEnds.push(v)
        sawLayerChange = true
        layerZ.push(NaN)
        mergeOpen = false
      } else if (startsWith(bytes, i, Z_COMMENT)) {
        const zv = parseNumber(bytes, skipSpaces(bytes, i + Z_COMMENT.length, end), end)
        if (layerZ.length > 0 && !Number.isNaN(zv)) layerZ[layerZ.length - 1] = zv
      } else if (startsWith(bytes, i, Z_HEIGHT)) {
        const zv = parseNumber(bytes, skipSpaces(bytes, i + Z_HEIGHT.length, end), end)
        if (layerZ.length > 0 && !Number.isNaN(zv)) layerZ[layerZ.length - 1] = zv
      }
    } else if (c0 === M) {
      if (startsWith(bytes, i, M83)) relativeE = true
      else if (startsWith(bytes, i, M82)) relativeE = false
    } else if (c0 === T_CODE) {
      // Tool change `T<n>` (Orca: `T1 S1 L0 D0`, Klipper / Prusa: `T1`, Bambu: `T1` inside the M620 block). Bambu also uses T255 / T1000 /
      // T65535 for "none" and unload: only plausible slot numbers count.
      const d1 = bytes[i + 1] - 48
      if (d1 >= 0 && d1 <= 9) {
        let n2 = d1
        let k = i + 2
        const d2 = bytes[k] - 48
        if (d2 >= 0 && d2 <= 9) { n2 = d1 * 10 + d2; k++ }
        const after = bytes[k]
        if (n2 < MAX_TOOLS && (k >= end || after === SPACE || after === CR || after === SEMI || after === TAB)) {
          tool = n2
          mergeOpen = false
        }
      }
    }
    i = end + 1
  }
  layerEnds.push(v)

  return {
    segments: segments.subarray(0, v * 6),
    sizes: sizes.subarray(0, v * 2),
    colors: colors.subarray(0, v * 3),
    always: always.subarray(0, v),
    tools: tools.subarray(0, v),
    toolsUsed: [...toolsSeen].sort((a, b) => a - b),
    layerZ: layerZ.map((z) => (Number.isNaN(z) ? 0 : Math.round(z * 1000) / 1000)),
    count: v,
    alwaysCount,
    layerEnds,
    roles,
  }
}

function skipSpaces(bytes, k, end) {
  while (k < end && (bytes[k] === SPACE || bytes[k] === TAB)) k++
  return k
}
