package de.crysxd.pocketknife.engine

import de.crysxd.pocketknife.core.Files
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.random.Random

/** A 2D footprint: convex hull in bed coordinates (mm). A fixed item (or an excluded region) is an obstacle and is never moved. */
@Serializable
data class ArrangeItem(
    val id: String,
    val hull: List<List<Double>>,
    val fixed: Boolean = false,
    /** Object height in mm (top above the bed); only used with [ArrangeRequest.tower]. */
    val height: Double = 0.0,
)

/**
 * A prime tower compacted by "No sparse layers" (Orca 2.5.3, from [CompactedTower]): [hull] = its keep-out zone in bed coordinates.
 * The engine grows it by the clearance the movable objects need (toolhead radius, or the nozzle cone when all stay below
 * [nozzleHeight]) and keeps objects taller than [rodHeight] out of its Y span (± [rodDistance]), as desktop Orca's arrange.
 */
@Serializable
data class ArrangeTower(
    val hull: List<List<Double>>,
    @SerialName("body_radius") val bodyRadius: Double,
    @SerialName("nozzle_height") val nozzleHeight: Double,
    @SerialName("rod_height") val rodHeight: Double,
    @SerialName("rod_distance") val rodDistance: Double,
)

@Serializable
data class ArrangeRequest(
    /** Bed outline, any polygon (a circular bed comes as a polygon). */
    val bed: List<List<Double>>,
    val excluded: List<List<List<Double>>> = emptyList(),
    /** Minimum gap between items in mm. */
    val spacing: Double,
    @SerialName("allow_rotation") val allowRotation: Boolean = false,
    val items: List<ArrangeItem>,
    val tower: ArrangeTower? = null,
)

/**
 * Result for a movable item. [dx] / [dy]: translation in mm to add to the item's current placement; [rotation]: degrees about Z added
 * by arrange (0 unless allowed), applied about the centre of the hull's bounding box before the translation. [placed] false = does not fit
 * (leave the item where it was).
 */
@Serializable
data class ArrangedItem(
    val id: String,
    val placed: Boolean,
    val dx: Double = 0.0,
    val dy: Double = 0.0,
    val rotation: Double = 0.0,
)

class ArrangeFailure(message: String) : Exception(message)

/** Packs footprints on the bed (libslic3r arrange). Only movable items are returned. */
interface PlateArranger {
    suspend fun arrange(request: ArrangeRequest): List<ArrangedItem>
}

@Serializable
internal data class ArrangeResultJson(val items: List<ArrangedItem>)

internal object ArrangeJson {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    fun encode(request: ArrangeRequest): String = json.encodeToString(ArrangeRequest.serializer(), request)

    fun decode(text: String): List<ArrangedItem> = json.decodeFromString(ArrangeResultJson.serializer(), text).items
}

/** [PlateArranger] over `pk_arrange` (request / result as temp files below `workDir/tmp`, deleted after the call). */
class NativePlateArranger(
    private val bridge: NativeBridge,
    private val workDir: String,
    private val dispatcher: CoroutineDispatcher,
) : PlateArranger {

    override suspend fun arrange(request: ArrangeRequest): List<ArrangedItem> = withContext(dispatcher) {
        val dir = "$workDir/tmp"
        Files.mkdirs(dir)
        val name = "arrange-${Random.nextLong().toULong().toString(16)}"
        val requestPath = "$dir/$name.request.json"
        val resultPath = "$dir/$name.result.json"
        try {
            Files.writeText(requestPath, ArrangeJson.encode(request))
            val error = bridge.arrange(requestPath = requestPath, resultPath = resultPath)
            if (error != null) throw ArrangeFailure(error)
            val text = Files.readText(resultPath) ?: throw ArrangeFailure("arrange wrote no result")
            ArrangeJson.decode(text)
        } finally {
            Files.delete(requestPath)
            Files.delete(resultPath)
        }
    }
}

/** No arrange engine (tests, previews): every call fails, callers fall back to leaving objects where they are. */
object UnavailablePlateArranger : PlateArranger {
    override suspend fun arrange(request: ArrangeRequest): List<ArrangedItem> = throw ArrangeFailure("arrange engine not available")
}
