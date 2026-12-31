import * as THREE from 'three'
import { LineSegments2 } from 'three/addons/lines/LineSegments2.js'
import { LineSegmentsGeometry } from 'three/addons/lines/LineSegmentsGeometry.js'
import { LineMaterial } from 'three/addons/lines/LineMaterial.js'

// Empty plate (specs/empty-plate.md AC4 / AC5): a ghost cube bobbing above the centre of the bed. Decorative: never picked,
// not part of the model group. Kotlin switches it on while the plate is empty (`ghost` in setScene).
// Look and timing: ghostBob / ghostShadow, 2.8 s ease-in-out loop.

export const GHOST_COLOR = 0xff9a4d
export const GHOST_PERIOD_MS = 2800
const SIZE_FRACTION = 0.2 // cube edge = 20 % of the bed's shorter side
const LIFT_LOW = 0.18 // translateY -18 px of a ~70 px cube
const LIFT_HIGH = 0.43 // -30 px

/** Bob progress 0..1..0 over one period, ease-in-out per half (CSS keyframes at 0 / 50 / 100 %). */
export function bobPhase(timeMs) {
  const t = (((timeMs % GHOST_PERIOD_MS) + GHOST_PERIOD_MS) % GHOST_PERIOD_MS) / GHOST_PERIOD_MS
  const p = t < 0.5 ? t * 2 : (1 - t) * 2
  return p * p * (3 - 2 * p)
}

/** Index pairs of the 12 cube edges over the 8 corners (bit 0 = x, bit 1 = y, bit 2 = z). */
const EDGES = []
for (let a = 0; a < 8; a++) for (let bit = 1; bit < 8; bit <<= 1) if (!(a & bit)) EDGES.push([a, a | bit])

function shadowTexture() {
  const canvas = document.createElement('canvas')
  canvas.width = canvas.height = 128
  const ctx = canvas.getContext('2d')
  const gradient = ctx.createRadialGradient(64, 64, 4, 64, 64, 62)
  gradient.addColorStop(0, 'rgba(0,0,0,0.38)')
  gradient.addColorStop(0.6, 'rgba(0,0,0,0.2)')
  gradient.addColorStop(1, 'rgba(0,0,0,0)')
  ctx.fillStyle = gradient
  ctx.fillRect(0, 0, 128, 128)
  const texture = new THREE.CanvasTexture(canvas)
  texture.colorSpace = THREE.SRGBColorSpace
  return texture
}

export function createGhost() {
  const root = new THREE.Group() // at the bed centre, Z 0
  const cube = new THREE.Group() // bobs
  root.add(cube)
  root.visible = false

  const solid = new LineSegments2(new LineSegmentsGeometry(), new LineMaterial({ color: GHOST_COLOR, linewidth: 2.2, transparent: true, depthWrite: false }))
  const dashed = new LineSegments2(
    new LineSegmentsGeometry(),
    new LineMaterial({ color: GHOST_COLOR, linewidth: 2, dashed: true, dashSize: 0.1, gapSize: 0.08, transparent: true, opacity: 0.85, depthWrite: false }),
  )
  for (const line of [solid, dashed]) { line.frustumCulled = false; line.renderOrder = 12; cube.add(line) }

  const fillMaterial = new THREE.MeshBasicMaterial({ color: GHOST_COLOR, transparent: true, opacity: 0.2, depthWrite: false, side: THREE.DoubleSide })
  const top = new THREE.Mesh(new THREE.PlaneGeometry(1, 1), fillMaterial)
  top.renderOrder = 10
  cube.add(top)

  const plusMaterial = new THREE.MeshBasicMaterial({ color: 0xffffff, side: THREE.DoubleSide, depthWrite: false })
  const plusH = new THREE.Mesh(new THREE.PlaneGeometry(1, 1), plusMaterial)
  const plusV = new THREE.Mesh(new THREE.PlaneGeometry(1, 1), plusMaterial)
  for (const bar of [plusH, plusV]) { bar.renderOrder = 11; cube.add(bar) }

  const shadowMaterial = new THREE.MeshBasicMaterial({
    map: shadowTexture(), transparent: true, depthWrite: false,
    polygonOffset: true, polygonOffsetFactor: -2, polygonOffsetUnits: -2,
  })
  const shadow = new THREE.Mesh(new THREE.PlaneGeometry(1, 1), shadowMaterial)
  shadow.renderOrder = 9
  root.add(shadow)

  let size = 0
  let lastCorner = -1
  const corner = new THREE.Vector3()
  const local = new THREE.Vector3()

  function layout(bedWidth, bedDepth) {
    size = Math.min(bedWidth, bedDepth) * SIZE_FRACTION
    root.position.set(bedWidth / 2, bedDepth / 2, 0)
    const s = size
    top.scale.set(s, s, 1)
    top.position.set(0, 0, s)
    const bar = s * 0.09, len = s * 0.4
    plusH.scale.set(len, bar, 1)
    plusV.scale.set(bar, len, 1)
    plusH.position.set(0, 0, s + s * 0.004)
    plusV.position.set(0, 0, s + s * 0.004)
    shadow.scale.set(s * 1.7, s * 1.25, 1)
    shadow.position.set(0, 0, 0.2)
    solid.material.linewidth = 2.2
    // Dash lengths are in world units (mm): scale with the cube so it reads the same on every bed.
    dashed.material.dashSize = s * 0.1
    dashed.material.gapSize = s * 0.07
    lastCorner = -1
  }

  /** Splits the 12 edges: the three meeting at the corner farthest from the camera are the hidden (dashed) ones. */
  function splitEdges(camera) {
    local.copy(camera.position).sub(root.position)
    local.z -= cube.position.z
    let far = 0
    let best = -1
    for (let i = 0; i < 8; i++) {
      corner.set(i & 1 ? size / 2 : -size / 2, i & 2 ? size / 2 : -size / 2, i & 4 ? size : 0)
      const d = corner.distanceToSquared(local)
      if (d > best) { best = d; far = i }
    }
    if (far === lastCorner) return
    lastCorner = far
    const a = [], b = []
    const point = (i, out) => out.push(i & 1 ? size / 2 : -size / 2, i & 2 ? size / 2 : -size / 2, i & 4 ? size : 0)
    for (const [p, q] of EDGES) {
      const target = p === far || q === far ? b : a
      point(p, target)
      point(q, target)
    }
    solid.geometry.setPositions(a)
    dashed.geometry.setPositions(b)
    dashed.computeLineDistances()
  }

  return {
    object: root,
    /** Bed centre + size from the bed (mm). */
    setBed: layout,
    setVisible(on) { root.visible = on },
    get visible() { return root.visible },
    setResolution(w, h) {
      solid.material.resolution.set(w, h)
      dashed.material.resolution.set(w, h)
    },
    /** Poses the cube for [timeMs] (null = still, mid-way pose). Returns true while it keeps moving. */
    update(camera, timeMs) {
      if (!root.visible || size === 0) return false
      const phase = timeMs == null ? 0.5 : bobPhase(timeMs)
      cube.position.z = size * (LIFT_LOW + (LIFT_HIGH - LIFT_LOW) * phase)
      const k = timeMs == null ? 0.93 : 1 - 0.14 * phase // shadow scale 1 -> .86, opacity 1 -> .7
      shadow.scale.set(size * 1.7 * k, size * 1.25 * k, 1)
      shadowMaterial.opacity = timeMs == null ? 0.85 : 1 - 0.3 * phase
      splitEdges(camera)
      return timeMs != null
    },
  }
}
