// Forwards console.log / info / warn / error, window.onerror and unhandled promise rejections to the app log (Kotlin
// CanvasLog, tag "Canvas") as "log|{level, text}" messages over the same bridge as the canvas events. Must be the first
// import of main.js. The original console still works (devtools). Levels: log -> d, info -> i, warn -> w, errors -> e.
// Rate limit: MAX_PER_SECOND messages per second, the rest is counted and reported once as "<n> console messages dropped",
// so an error inside the render loop (60 per second) cannot flood the bridge. Kotlin limits again as a second line of defence.

const MAX_PER_SECOND = 20
const MAX_TEXT = 1000
const WINDOW_MS = 1000

let windowStart = 0
let sent = 0
let dropped = 0
let forwarding = false

function post(level, text) {
  const message = `log|${JSON.stringify({ level, text })}`
  if (window.PocketKnifeAndroid) window.PocketKnifeAndroid.postMessage(message)
  else if (window.webkit?.messageHandlers?.pk) window.webkit.messageHandlers.pk.postMessage(message)
}

function startWindow(now) {
  windowStart = now
  sent = 0
  if (dropped > 0) {
    post('w', `${dropped} console messages dropped`)
    dropped = 0
  }
}

function reportDropped() {
  if (dropped === 0 || forwarding) return
  forwarding = true
  try {
    startWindow(performance.now())
  } catch (e) {
    // no bridge
  } finally {
    forwarding = false
  }
}

function forward(level, text) {
  if (forwarding) return // a failing bridge call must not log about itself forever
  forwarding = true
  try {
    const now = performance.now()
    if (now - windowStart >= WINDOW_MS) startWindow(now)
    if (sent >= MAX_PER_SECOND) {
      // The dropped count is reported when the next window starts, even if nothing else is logged by then.
      if (dropped++ === 0) setTimeout(reportDropped, WINDOW_MS)
      return
    }
    sent++
    post(level, text.length > MAX_TEXT ? `${text.slice(0, MAX_TEXT)}...` : text)
  } catch (e) {
    // no bridge (desktop browser): nothing to forward to
  } finally {
    forwarding = false
  }
}

function describe(value) {
  if (value instanceof Error) {
    // Safari's stack has no message line, Chrome's has.
    const stack = value.stack || ''
    return stack.includes(value.message) ? stack : `${value.name}: ${value.message}${stack ? `\n${stack}` : ''}`
  }
  if (typeof value === 'string') return value
  try {
    return JSON.stringify(value) ?? String(value)
  } catch (e) {
    return String(value)
  }
}

for (const [method, level] of [['log', 'd'], ['info', 'i'], ['warn', 'w'], ['error', 'e']]) {
  const original = console[method].bind(console)
  console[method] = (...args) => {
    original(...args)
    forward(level, args.map(describe).join(' '))
  }
}

window.addEventListener('error', (event) => {
  const where = event.filename ? ` (${event.filename.split('/').pop()}:${event.lineno}:${event.colno})` : ''
  forward('e', `Uncaught ${event.error ? describe(event.error) : event.message}${where}`)
})

window.addEventListener('unhandledrejection', (event) => {
  forward('e', `Unhandled rejection: ${describe(event.reason)}`)
})
