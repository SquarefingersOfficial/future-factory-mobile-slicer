import { test } from 'node:test'
import assert from 'node:assert/strict'
import * as THREE from 'three'
import { handleEdgesMessage, featureEdges } from '../src/edges.js'
import { EdgesCache, EDGES_SKIPPED } from '../src/outlines.js'

const box = () => new THREE.BoxGeometry(10, 10, 10).toNonIndexed()

/** A worker that answers like edges.worker.js, when [flush] is called. */
function fakeWorker() {
  const worker = {
    posted: [], pending: [], terminated: false,
    postMessage(data) { worker.posted.push(data.id); worker.pending.push(data) },
    terminate() { worker.terminated = true },
    flush() {
      while (worker.pending.length) worker.onmessage({ data: handleEdgesMessage(worker.pending.shift()).message })
    },
  }
  return worker
}

test('worker message handler matches featureEdges and transfers the buffers', () => {
  const g = box()
  const { message, transfer } = handleEdgesMessage({ id: 7, position: g.getAttribute('position').array.slice(), index: null })
  assert.equal(message.id, 7)
  const direct = featureEdges(g, 30)
  assert.deepEqual([...message.position], [...direct.getAttribute('position').array])
  assert.deepEqual([...message.lineDistance], [...direct.getAttribute('lineDistance').array])
  assert.equal(transfer.length, 2)
})

test('computed once, shared by every requester, freed with the source geometry', () => {
  const worker = fakeWorker()
  const cache = new EdgesCache({ createWorker: () => worker })
  const g = box()
  const got = []
  cache.prefetch(g)
  cache.request(g, (e) => got.push(e)) // select before the result arrives: waits, no second job
  cache.request(g, (e) => got.push(e))
  assert.equal(worker.posted.length, 1)
  assert.equal(got.length, 0)
  worker.flush()
  assert.equal(got.length, 2)
  assert.ok(got[0] === got[1] && got[0].isBufferGeometry)
  cache.request(g, (e) => got.push(e)) // known: immediate
  assert.ok(got[2] === got[0])
  let disposed = false
  got[0].addEventListener('dispose', () => { disposed = true })
  cache.release(g)
  assert.ok(disposed)
  assert.equal(cache.peek(g), undefined)
})

test('jobs run one at a time, a request jumps the queue, released geometries are dropped', () => {
  const worker = fakeWorker()
  const cache = new EdgesCache({ createWorker: () => worker })
  const [a, b, c] = [box(), box(), box()]
  cache.prefetch(a); cache.prefetch(b); cache.prefetch(c)
  assert.equal(worker.posted.length, 1) // a runs, b and c wait
  cache.release(b)
  cache.request(c, () => {})
  const first = worker.pending.shift()
  worker.onmessage({ data: handleEdgesMessage(first).message })
  assert.equal(worker.posted.length, 2) // c next (b was released)
  worker.flush()
  assert.ok(cache.peek(a).isBufferGeometry && cache.peek(c).isBufferGeometry)
  assert.equal(worker.posted.length, 2)
})

test('a part over the triangle budget is skipped without posting', () => {
  const worker = fakeWorker()
  const cache = new EdgesCache({ createWorker: () => worker })
  const huge = new THREE.BufferGeometry().setAttribute('position', new THREE.BufferAttribute(new Float32Array(9 * 1_000_001), 3))
  let result
  cache.request(huge, (e) => { result = e })
  assert.equal(result, EDGES_SKIPPED)
  assert.equal(worker.posted.length, 0)
})

test('no worker: lazy synchronous compute, cached', () => {
  const cache = new EdgesCache({ createWorker: () => { throw new Error('nope') } })
  const g = box()
  cache.prefetch(g) // nothing happens
  assert.equal(cache.peek(g), undefined)
  let a, b
  cache.request(g, (e) => { a = e })
  cache.request(g, (e) => { b = e })
  assert.ok(a.isBufferGeometry && a === b)
})

test('a failing worker falls back to the synchronous path for waiters', () => {
  const worker = fakeWorker()
  const cache = new EdgesCache({ createWorker: () => worker })
  const [a, b] = [box(), box()]
  let got
  cache.prefetch(b)
  cache.request(a, (e) => { got = e })
  worker.onerror()
  assert.ok(got.isBufferGeometry)
  assert.ok(worker.terminated)
  assert.equal(cache.peek(b), undefined) // background-only job forgotten, computed lazily later
})
