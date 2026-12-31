// Pure camera maths for the selection focus (arrange-objects AC11a). No three.js: runs under node (web/test/camera.test.mjs).

/** The object's bounding sphere should fill this much of the free viewport (above the sheet, below the top bar). */
export const FOCUS_FILL = 0.7
/** Share of the way from the current distance to the fit distance that a focus zooms in (a gentle zoom, not a full fit). */
export const FOCUS_ZOOM_FACTOR = 0.35
/** A re-check after a sheet height change moves the camera only if the object centre is further than this (NDC, 2 = viewport height) from the free area centre. */
export const REFOCUS_OFF_CENTRE = 0.3

/** Distance at which a sphere of [radius] fills [fill] of the free viewport (the smaller of the two free extents decides). */
export function fitDistance({ radius, tanV, tanH, freeV, freeH, fill = FOCUS_FILL }) {
  return radius / (fill * Math.min(tanV * freeV, tanH * freeH))
}

/**
 * New camera distance for a focus: zooms in by [factor] of the way to the fit distance when the object is smaller than [FOCUS_FILL]
 * of the free viewport (fit < current); zooms out all the way to the fit when it does not fit (fit > current).
 */
export function focusDistance({ current, fit, factor = FOCUS_ZOOM_FACTOR }) {
  return fit < current ? current + (fit - current) * factor : fit
}

/** After a scale the object counts as small when its fit distance is below this share of the current distance (then the camera zooms in a bit). */
export const REFRAME_SMALL = 0.6

/**
 * Camera distance after the selected object was scaled: zooms out to the fit when it no longer fits, zooms in by
 * [factor] of the way when it became small, otherwise keeps the distance (so the size change stays visible).
 */
export function reframeDistance({ current, fit, factor = FOCUS_ZOOM_FACTOR, small = REFRAME_SMALL }) {
  if (fit > current) return fit
  if (fit < current * small) return current + (fit - current) * factor
  return current
}

/**
 * Does a sheet height change force a move? [ndcX], [ndcY] = object centre in NDC (-1..1, y up), [ndcRadius] = bounding sphere radius in
 * NDC (vertical); [insets] as in ViewportInsets. True when the object reaches under the sheet / top bar or its centre is more than
 * [threshold] off the centre of the free area.
 */
export function needsRefocus({ ndcX, ndcY, ndcRadius, insets, threshold = REFOCUS_OFF_CENTRE }) {
  const freeBottom = -1 + 2 * insets.bottom
  const freeTop = 1 - 2 * insets.top
  const centreY = (freeBottom + freeTop) / 2
  const centreX = insets.left - insets.right
  const hidden = ndcY - ndcRadius < freeBottom - 0.02 || ndcY + ndcRadius > freeTop + 0.02
  const off = Math.hypot(ndcX - centreX, ndcY - centreY) > threshold
  return hidden || off
}
