import * as THREE from 'three'
import { featureEdges, overTriangleBudget } from './edges.js'

/** Cached result of "this geometry has no outline" (over the budget); distinct from "not computed yet". */
export const EDGES_SKIPPED = Symbol('outline skipped')

const JOB_TIMEOUT_MS = 20000

/**
 * Edges geometry per source geometry, computed once and shared by every mesh that uses the source (copies of an object share the STL
 * geometry by url). Each mesh keeps its own LineSegments + material; the edges geometry belongs to the cache and is freed by [release]
 * when the source geometry is disposed.
 *
 * [prefetch] computes in a Web Worker, one job at a time, so the first select is instant and the main thread never blocks; [request]
 * moves a job to the front and calls back when it is done. Without a working worker everything falls back to a synchronous, lazy
 * compute in [request]. [createWorker] returns a Worker (or throws / returns null); [compute] is the synchronous fallback.
 */
export class EdgesCache {
  constructor({ createWorker, compute = (geometry) => featureEdges(geometry, 30), log = () => {} } = {}) {
    this.log = log
    this.createWorker = createWorker
    this.compute = compute
    this.entries = new Map() // geometry -> { result, waiters, queued }
    this.queue = []
    this.worker = null
    this.workerFailed = !createWorker
    this.job = null // { geometry, id, timer }
    this.nextId = 1
  }

  /** Started lazily: a worker that cannot start leaves the cache on the synchronous path. */
  ensureWorker() {
    if (this.worker || this.workerFailed) return this.worker
    try {
      const worker = this.createWorker()
      if (!worker) throw new Error('no worker')
      worker.onmessage = (event) => this.onReply(event.data)
      worker.onerror = () => this.failWorker()
      this.worker = worker
    } catch (e) {
      this.log(`edges worker could not start: ${e?.message ?? e}`)
      this.workerFailed = true
    }
    return this.worker
  }

  /** The finished edges (geometry or EDGES_SKIPPED) or undefined while unknown / pending. */
  peek(geometry) {
    return this.entries.get(geometry)?.result
  }

  /** Starts computing in the background (no-op when known, queued, or no worker is available). */
  prefetch(geometry) {
    if (this.entries.has(geometry) || !this.ensureWorker()) return
    this.entries.set(geometry, { result: undefined, waiters: [], queued: true })
    this.queue.push(geometry)
    this.pump()
  }

  /** Calls [done] with the edges (or EDGES_SKIPPED), now when known, otherwise once the background job or the synchronous compute is done. */
  request(geometry, done) {
    let entry = this.entries.get(geometry)
    if (entry?.result !== undefined) return done(entry.result)
    if (entry) {
      entry.waiters.push(done)
      const at = this.queue.indexOf(geometry)
      if (at > 0) { this.queue.splice(at, 1); this.queue.unshift(geometry) }
      return
    }
    if (this.ensureWorker()) {
      this.entries.set(geometry, { result: undefined, waiters: [done], queued: true })
      this.queue.unshift(geometry)
      this.pump()
      return
    }
    entry = { result: undefined, waiters: [done], queued: false }
    this.entries.set(geometry, entry)
    this.finish(geometry, entry, this.compute(geometry))
  }

  /** The source geometry is disposed: frees its edges and drops its pending job. */
  release(geometry) {
    const entry = this.entries.get(geometry)
    if (!entry) return
    this.entries.delete(geometry)
    this.queue = this.queue.filter((g) => g !== geometry)
    if (entry.result && entry.result !== EDGES_SKIPPED) entry.result.dispose()
    // A job in flight for it is dropped when it replies (onReply finds no entry).
  }

  pump() {
    if (this.job || !this.worker) return
    while (this.queue.length) {
      const geometry = this.queue.shift()
      const entry = this.entries.get(geometry)
      if (!entry) continue
      const position = geometry.getAttribute('position').array
      const index = geometry.getIndex()?.array ?? null
      if (overTriangleBudget(position, index)) { this.finish(geometry, entry, null); continue }
      const id = this.nextId++
      const copy = position.slice(), indexCopy = index?.slice() ?? null
      const timer = setTimeout(() => this.failWorker(), JOB_TIMEOUT_MS)
      this.job = { geometry, id, timer }
      this.worker.postMessage({ id, position: copy, index: indexCopy }, [copy.buffer, ...(indexCopy ? [indexCopy.buffer] : [])])
      return
    }
  }

  onReply(data) {
    const job = this.job
    if (!job || job.id !== data.id) return
    clearTimeout(job.timer)
    this.job = null
    const entry = this.entries.get(job.geometry)
    if (entry) {
      let edges = null
      if (data.position) {
        edges = new THREE.BufferGeometry()
        edges.setAttribute('position', new THREE.BufferAttribute(data.position, 3))
        edges.setAttribute('lineDistance', new THREE.BufferAttribute(data.lineDistance, 1))
      }
      this.log(`edges of ${data.position ? data.position.length / 6 : 0} segments from the worker`)
      this.finish(job.geometry, entry, edges)
    }
    this.pump()
  }

  finish(geometry, entry, edges) {
    entry.result = edges ?? EDGES_SKIPPED
    entry.queued = false
    const waiters = entry.waiters
    entry.waiters = []
    for (const done of waiters) done(entry.result)
  }

  /** The worker is gone or stuck: pending jobs somebody waits for are computed synchronously, background-only ones are forgotten. */
  failWorker() {
    if (this.workerFailed) return
    this.workerFailed = true
    this.log('edges worker failed; computing on the main thread')
    this.worker?.terminate?.()
    this.worker = null
    if (this.job) clearTimeout(this.job.timer)
    this.job = null
    this.queue = []
    for (const [geometry, entry] of [...this.entries]) {
      if (entry.result !== undefined) continue
      if (entry.waiters.length === 0) { this.entries.delete(geometry); continue }
      this.finish(geometry, entry, this.compute(geometry))
    }
  }
}
