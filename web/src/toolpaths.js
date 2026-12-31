import * as THREE from 'three'

// One rounded "tube" per extrusion move, expanded on the GPU from per-instance start/end/width/height.
// Unit profile: hexagonal ellipse across the move (y -0.5..0.5, z -1..0 below the nozzle) with smooth normals,
// so every line gets a highlight in the middle and darker edges — neighbouring lines stay distinct.
// A 3-sided profile for far zoom was tried and removed: it showed artifacts zoomed out.
const PROFILE_SIDES = 6

function unitTube(sides) {
  const positions = []
  const normals = []
  const indices = []
  for (let x = 0; x <= 1; x++) {
    for (let k = 0; k < sides; k++) {
      const a = (k / sides) * Math.PI * 2
      const c = Math.cos(a), s = Math.sin(a)
      positions.push(x, 0.5 * c, -0.5 + 0.5 * s)
      normals.push(0, c, s)
    }
  }
  for (let k = 0; k < sides; k++) {
    const k2 = (k + 1) % sides
    const a = k, b = k2, c = sides + k2, d = sides + k
    indices.push(a, b, c, a, c, d) // counter-clockwise from outside
  }
  return {
    index: new THREE.Uint16BufferAttribute(indices, 1),
    position: new THREE.Float32BufferAttribute(positions, 3),
    normal: new THREE.Float32BufferAttribute(normals, 3),
  }
}

const vertexShader = /* glsl */ `
  attribute vec3 iStart;
  attribute vec3 iEnd;
  attribute vec2 iSize; // width, height
  attribute vec3 iColor;
  uniform vec2 uScale; // drawn width/height relative to the real extrusion
  uniform float uFocusFrom; // moves before this index are faded (scrubbing a layer), < 0 = off
  uniform float uFirst; // index of the first drawn move (layer window: the attribute pointers start there)
  uniform float uViewportH; // drawing buffer height in pixels
  uniform vec3 uCamLocal; // camera position in the mesh's own space
  varying vec3 vColor;
  varying vec3 vNormal;
  varying float vFaded;

  void main() {
    vec3 d = iEnd - iStart;
    float len = length(d);
    vec3 fwd = len > 1e-6 ? d / len : vec3(1.0, 0.0, 0.0);
    vec3 side = vec3(-fwd.y, fwd.x, 0.0);
    float sideLen = length(side);
    side = sideLen > 1e-6 ? side / sideLen : vec3(0.0, 1.0, 0.0);
    vec3 up = cross(fwd, side);
    // Anti-moire: how tall the line is on screen. Below ~3.5 px the tube's light/dark profile and the gaps between layers are finer
    // than a pixel and alias into rings, so the shading flattens to one tone per tube and the gaps close (detail 0 = flat).
    vec4 centerClip = projectionMatrix * modelViewMatrix * vec4(iStart, 1.0);
    float linePx = iSize.y * uScale.y * projectionMatrix[1][1] * 0.5 * uViewportH / max(centerClip.w, 1e-6);
    float detail = smoothstep(0.7, 3.5, linePx);
    float w = iSize.x * mix(1.0, uScale.x, detail);
    float h = iSize.y * mix(1.0, uScale.y, detail);
    // Extend both ends by half a width so consecutive moves join without gaps.
    float along = position.x * len + (position.x - 0.5) * w;
    vec3 p = iStart + fwd * along + side * (position.y * w) + up * (position.z * h);
    // Profile normals are for a unit circle; correct for the w x h ellipse.
    vec3 tubeNormal = side * (normal.y / w) + up * (normal.z / h);
    // Flat tone: lit like the wall surface the stacked tubes form (sideways, toward the camera, tilted up a bit), so the shape
    // still reads from the light while the per-tube stripes are gone.
    float facing = dot(uCamLocal - p, side) >= 0.0 ? 1.0 : -1.0;
    vec3 flatNormal = normalize(side * facing + up * 0.35);
    // The profile never goes fully round: softer dark edges (like Orca) keep the stripes faint while they are still small.
    vNormal = normalize(normalMatrix * mix(flatNormal, normalize(tubeNormal), 0.8 * detail));
    vColor = iColor;
    vFaded = (uFocusFrom >= 0.0 && uFirst + float(gl_InstanceID) < uFocusFrom) ? 1.0 : 0.0;
    gl_Position = projectionMatrix * modelViewMatrix * vec4(p, 1.0);
  }
`

const fragmentShader = /* glsl */ `
  uniform float uOpacity; // 1, or 0.35 for a stale result (printers AC24)
  varying vec3 vColor;
  varying vec3 vNormal;
  varying float vFaded;

  void main() {
    // Headlight from the camera plus a fixed key light from above (view space).
    vec3 n = normalize(vNormal);
    float head = max(dot(n, normalize(vec3(0.3, 0.4, 1.0))), 0.0);
    float key = max(dot(n, normalize((viewMatrix * vec4(0.2, -0.3, 1.0, 0.0)).xyz)), 0.0);
    float light = 0.22 + 0.62 * head + 0.3 * key;
    // Faded layers: washed out toward light grey (linear) so the current layer stands out.
    vec3 color = mix(vColor * light, vec3(0.62, 0.64, 0.68) * (0.75 + 0.25 * light), vFaded * 0.8);
    gl_FragColor = vec4(color, uOpacity);
    #include <colorspace_fragment>
  }
`

const PROFILE = unitTube(PROFILE_SIDES)

/**
 * The CPU array of [buffer] goes away right after three uploaded it (colours stay: recolouring rewrites them). The toolpath then keeps 16 B
 * per move on the CPU instead of 32 B (segments + sizes); a lost GPU buffer is rebuilt from the G-code (main.js).
 */
function freeAfterUpload(buffer) {
  // An empty array of the same type, not null: setFirst makes new InterleavedBufferAttributes, which read the array's type.
  buffer.onUpload(function () { this.array = new this.array.constructor(0) })
}

function tubeMesh(segments, sizes, colors, count) {
  const geometry = new THREE.InstancedBufferGeometry()
  geometry.setIndex(PROFILE.index)
  geometry.setAttribute('position', PROFILE.position)
  geometry.setAttribute('normal', PROFILE.normal)
  // Interleaved (also width/height and colour) so a layer window can start the attribute pointers at any move without a re-upload.
  const buffers = {
    segments: new THREE.InstancedInterleavedBuffer(segments, 6),
    sizes: new THREE.InstancedInterleavedBuffer(sizes, 2),
    colors: new THREE.InstancedInterleavedBuffer(colors, 3),
  }
  freeAfterUpload(buffers.segments)
  freeAfterUpload(buffers.sizes)
  const material = new THREE.ShaderMaterial({
    vertexShader,
    fragmentShader,
    uniforms: {
      uScale: { value: new THREE.Vector2(0.85, 0.9) },
      uFocusFrom: { value: -1 },
      uOpacity: { value: 1 },
      uFirst: { value: 0 },
      uViewportH: { value: 1000 },
      uCamLocal: { value: new THREE.Vector3() },
    },
  })
  const mesh = new THREE.Mesh(geometry, material)
  const bufferSize = new THREE.Vector2()
  mesh.onBeforeRender = (renderer, scene, camera) => {
    material.uniforms.uViewportH.value = renderer.getDrawingBufferSize(bufferSize).y
    mesh.worldToLocal(material.uniforms.uCamLocal.value.setFromMatrixPosition(camera.matrixWorld))
  }
  mesh.frustumCulled = false
  mesh.userData.buffers = buffers
  mesh.userData.total = count
  mesh.userData.first = -1
  setFirst(mesh, 0)
  geometry.instanceCount = count
  return mesh
}

function setFirst(mesh, first) {
  if (mesh.userData.first === first) return
  mesh.userData.first = first
  const { segments, sizes, colors } = mesh.userData.buffers
  const geometry = mesh.geometry
  // New attribute objects on the same buffers: three re-binds the pointers (offset * element size), the data stays on the GPU.
  geometry.setAttribute('iStart', new THREE.InterleavedBufferAttribute(segments, 3, first * 6))
  geometry.setAttribute('iEnd', new THREE.InterleavedBufferAttribute(segments, 3, first * 6 + 3))
  geometry.setAttribute('iSize', new THREE.InterleavedBufferAttribute(sizes, 2, first * 2))
  geometry.setAttribute('iColor', new THREE.InterleavedBufferAttribute(colors, 3, first * 3, true))
  mesh.material.uniforms.uFirst.value = first
}

/**
 * @param {{segments: Float32Array, sizes: Float32Array, colors: Uint8Array, count: number, always: Uint8Array}} parsed
 * The main mesh draws every move (or a window of them); its child draws the always-shown roles (supports, brim, ...) below a window.
 */
export function createToolpathMesh(parsed) {
  const mesh = tubeMesh(parsed.segments, parsed.sizes, parsed.colors, parsed.count)
  mesh.userData.tools = parsed.tools // 0-based tool per move (colour by filament, multi-color AC29)
  mesh.userData.featureColors = null // backup of the by-feature colours while the paths are coloured by filament
  // The segment / size arrays are freed after the upload: keep only what the page reads later (box, nozzle, layer cut, layer zoom).
  Object.assign(mesh.userData, compactMoves(parsed))

  // Moves of the always-shown roles, copied out with their index in the full list (sorted, for the window's binary search).
  let n = 0
  for (let i = 0; i < parsed.count; i++) n += parsed.always[i]
  const segments = new Float32Array(n * 6)
  const sizes = new Float32Array(n * 2)
  const colors = new Uint8Array(n * 3)
  const index = new Int32Array(n)
  for (let i = 0, j = 0; i < parsed.count; i++) {
    if (!parsed.always[i]) continue
    segments.set(parsed.segments.subarray(i * 6, i * 6 + 6), j * 6)
    sizes.set(parsed.sizes.subarray(i * 2, i * 2 + 2), j * 2)
    colors.set(parsed.colors.subarray(i * 3, i * 3 + 3), j * 3)
    index[j++] = i
  }
  if (n > 0) {
    const always = tubeMesh(segments, sizes, colors, n)
    always.userData.index = index
    always.visible = false
    mesh.add(always)
    mesh.userData.always = always
  }
  mesh.userData.alwaysCount = n
  return mesh
}

/** End point (xyz) and layer-window cut height per move, plus the box of all moves. 16 bytes per move instead of 32. */
function compactMoves(parsed) {
  const { segments, sizes, count } = parsed
  const ends = new Float32Array(count * 3)
  const cutZ = new Float32Array(count)
  const box = new THREE.Box3()
  const p = new THREE.Vector3()
  for (let i = 0; i < count; i++) {
    const a = i * 6
    ends[i * 3] = segments[a + 3]; ends[i * 3 + 1] = segments[a + 4]; ends[i * 3 + 2] = segments[a + 5]
    cutZ[i] = Math.min(segments[a + 2], segments[a + 5]) - sizes[i * 2 + 1]
    box.expandByPoint(p.set(segments[a], segments[a + 1], segments[a + 2]))
    box.expandByPoint(p.set(segments[a + 3], segments[a + 4], segments[a + 5]))
  }
  return { ends, cutZ, box }
}

/** End point of move [i] into [target] (the nozzle tip). */
export function moveEnd(mesh, i, target) {
  const { ends } = mesh.userData
  return target.set(ends[i * 3], ends[i * 3 + 1], ends[i * 3 + 2])
}

/** Z of the bottom of the layer that starts with move [from] (its nozzle Z minus its layer height). */
export function layerCutZ(mesh, from) {
  return mesh.userData.cutZ[from]
}

/** Box of moves [from, to), from the end points: the same outline as with the starts, minus the first start of each chain. */
export function movesBox(mesh, from, to) {
  const box = new THREE.Box3()
  const p = new THREE.Vector3()
  for (let i = from; i < to; i++) box.expandByPoint(moveEnd(mesh, i, p))
  return box
}

/** Box of every move (computed at creation). */
export function toolpathBounds(mesh) {
  return mesh.userData.box.clone()
}

/** Bytes of CPU typed arrays the toolpath mesh still holds (debug memory log). */
export function toolpathCpuBytes(mesh) {
  let bytes = 0
  const seen = new Set()
  const add = (a) => {
    if (a && a.buffer && !seen.has(a.buffer)) {
      seen.add(a.buffer)
      bytes += a.buffer.byteLength
    }
  }
  for (const m of [mesh, mesh.userData.always].filter(Boolean)) {
    for (const b of Object.values(m.userData.buffers)) add(b.array)
    for (const key of ['tools', 'featureColors', 'ends', 'cutZ', 'index']) add(m.userData[key])
  }
  return bytes
}

/** sRGB '#rrggbb' -> linear 0..255 bytes (vertex colours are linear, see gcode.js). */
function linearOf(hex) {
  const n = parseInt(hex.slice(1, 7), 16)
  const lin = (c) => {
    const v = c / 255
    return Math.round((v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4)) * 255)
  }
  return [lin((n >> 16) & 255), lin((n >> 8) & 255), lin(n & 255)]
}

/**
 * Multi-color AC29: colours every move by its tool (`toolColors[tool]` = '#rrggbb', tools past the list use the last colour), or back by
 * feature when [toolColors] is null. Rewrites the colour buffers in place (no re-parse, no re-upload of the geometry).
 */
export function recolorToolpaths(mesh, toolColors) {
  const { tools, always } = mesh.userData
  const live = mesh.userData.buffers.colors.array
  if (toolColors && toolColors.length > 0) {
    if (!mesh.userData.featureColors) mesh.userData.featureColors = live.slice()
    const linear = toolColors.map(linearOf)
    for (let i = 0; i < tools.length; i++) {
      const c = linear[Math.min(tools[i], linear.length - 1)]
      live[i * 3] = c[0]; live[i * 3 + 1] = c[1]; live[i * 3 + 2] = c[2]
    }
  } else if (mesh.userData.featureColors) {
    live.set(mesh.userData.featureColors)
    mesh.userData.featureColors = null
  } else {
    return
  }
  mesh.userData.buffers.colors.needsUpdate = true
  if (always) {
    const index = always.userData.index
    const copy = always.userData.buffers.colors.array
    for (let j = 0; j < index.length; j++) {
      const i = index[j]
      copy[j * 3] = live[i * 3]; copy[j * 3 + 1] = live[i * 3 + 1]; copy[j * 3 + 2] = live[i * 3 + 2]
    }
    always.userData.buffers.colors.needsUpdate = true
  }
}

/** Number of always-shown moves with an index below [move] (binary search). */
function alwaysBelow(index, move) {
  let lo = 0, hi = index.length
  while (lo < hi) {
    const mid = (lo + hi) >> 1
    if (index[mid] < move) lo = mid + 1
    else hi = mid
  }
  return lo
}

/**
 * Draws moves [from, count): from > 0 = layer window (preview-performance AC3); the always-shown roles below it are drawn too (AC5).
 * [focusFrom] fades moves before that index (scrubbing), null = no fading.
 */
export function setVisibleMoves(mesh, count, from = 0, focusFrom = null) {
  const first = Math.max(0, Math.min(from, count))
  setFirst(mesh, first)
  mesh.geometry.instanceCount = count - first
  mesh.material.uniforms.uFocusFrom.value = focusFrom == null ? -1 : focusFrom
  const always = mesh.userData.always
  if (always) {
    const below = first > 0 ? alwaysBelow(always.userData.index, first) : 0
    always.visible = below > 0
    always.geometry.instanceCount = below
    // Everything below the window is below the scrubbed layer: all of it fades while scrubbing.
    always.material.uniforms.uFocusFrom.value = focusFrom == null ? -1 : below + 1
  }
}

/** Stale result (printer changed): paths drawn at [opacity]. */
export function setOpacity(mesh, opacity) {
  for (const m of [mesh, mesh.userData.always].filter(Boolean)) {
    m.material.uniforms.uOpacity.value = opacity
    const transparent = opacity < 1
    if (m.material.transparent !== transparent) {
      m.material.transparent = transparent
      m.material.depthWrite = !transparent
      m.material.needsUpdate = true
    }
  }
}

export function disposeToolpaths(mesh) {
  for (const m of [mesh, mesh.userData.always].filter(Boolean)) {
    m.geometry.dispose()
    m.material.dispose()
  }
}
