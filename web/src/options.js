// Page options from the URL (set by Kotlin once, when the WebView is created; antialias is a WebGL context attribute, so it is fixed at load):
// `?aa=0` smooth edges off, `debug=1` debug build (memory log).
export function parseOptions(search) {
  const params = new URLSearchParams(search)
  return { smoothEdges: params.get('aa') !== '0', debug: params.get('debug') === '1' }
}

export const OPTIONS = parseOptions(typeof location === 'undefined' ? '' : location.search)
