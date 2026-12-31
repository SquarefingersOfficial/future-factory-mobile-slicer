package de.crysxd.pocketknife.feature.arrange

import de.crysxd.pocketknife.engine.ArrangeFailure
import de.crysxd.pocketknife.engine.ArrangeRequest
import de.crysxd.pocketknife.engine.ArrangedItem
import de.crysxd.pocketknife.engine.PlateArranger

/**
 * Deterministic stand-in for the engine's arrange: each movable item goes to the first free spot of a 2 mm grid scan (bounding boxes,
 * [ArrangeRequest.spacing] kept to fixed items, placed items and excluded areas). Records the requests.
 */
class FakePlateArranger : PlateArranger {
    var failure: ArrangeFailure? = null
    val requests = mutableListOf<ArrangeRequest>()

    private fun box(points: List<List<Double>>) = doubleArrayOf(points.minOf { it[0] }, points.minOf { it[1] }, points.maxOf { it[0] }, points.maxOf { it[1] })

    override suspend fun arrange(request: ArrangeRequest): List<ArrangedItem> {
        failure?.let { throw it }
        requests += request
        val bed = box(request.bed)
        val obstacles = ArrayList<DoubleArray>()
        request.items.filter { it.fixed }.forEach { obstacles += box(it.hull) }
        request.excluded.forEach { obstacles += box(it) }
        val gap = request.spacing
        val out = ArrayList<ArrangedItem>()
        for (item in request.items.filter { !it.fixed }) {
            val b = box(item.hull)
            val w = b[2] - b[0]
            val d = b[3] - b[1]
            val currentX = (b[0] + b[2]) / 2
            val currentY = (b[1] + b[3]) / 2
            var found: Pair<Double, Double>? = null
            var y = bed[1] + d / 2
            search@ while (y + d / 2 <= bed[3] + 1e-9) {
                var x = bed[0] + w / 2
                while (x + w / 2 <= bed[2] + 1e-9) {
                    val c = doubleArrayOf(x - w / 2, y - d / 2, x + w / 2, y + d / 2)
                    if (obstacles.none { o -> c[0] < o[2] + gap && c[2] > o[0] - gap && c[1] < o[3] + gap && c[3] > o[1] - gap }) {
                        found = x to y
                        break@search
                    }
                    x += 2.0
                }
                y += 2.0
            }
            if (found == null) {
                out += ArrangedItem(id = item.id, placed = false)
            } else {
                obstacles += doubleArrayOf(found.first - w / 2, found.second - d / 2, found.first + w / 2, found.second + d / 2)
                out += ArrangedItem(id = item.id, placed = true, dx = found.first - currentX, dy = found.second - currentY)
            }
        }
        return out
    }
}
