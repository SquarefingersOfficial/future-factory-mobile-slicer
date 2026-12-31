// Computes feature edges off the main thread (outlines.js posts one part at a time; the 0.3 to 0.9 s run must not block the canvas).
import { handleEdgesMessage } from './edges.js'

self.onmessage = (event) => {
  const { message, transfer } = handleEdgesMessage(event.data)
  self.postMessage(message, transfer)
}
