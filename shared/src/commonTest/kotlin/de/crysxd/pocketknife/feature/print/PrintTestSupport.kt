package de.crysxd.pocketknife.feature.print

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.TestPaths
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.feature.pro.RawOwner
import de.crysxd.pocketknife.feature.project.GcodeThreeMfExporter
import de.crysxd.pocketknife.feature.project.GcodeThreeMfRequest

internal val handoffFixtureDir = "${TestPaths.REPO_ROOT}/shared/src/commonTest/resources/octoapp-handoff"

internal fun fixture(name: String): String = Files.readText("$handoffFixtureDir/$name") ?: error("missing fixture $name")

/** Scriptable platform bridge. */
internal class FakeOctoApp(
    var raw: RawOctoApp = RawOctoApp(installed = true, supported = true, document = fixture("printers-v1.json")),
    val dir: String = TestFiles.newDir(),
) : OctoAppBridge {
    var stored: String? = null
    var cleanups = 0
    var onRead: () -> Unit = {}
    override fun read(): RawOctoApp {
        onRead()
        return raw
    }

    override fun handoffDir() = dir
    override fun cleanupHandoffDir() {
        cleanups++
    }

    override fun takeStoredResult(): String? = stored.also { stored = null }

    /** Cross-app discount: what [readOwner] answers, and what [writeOwnerStatus] got. */
    var owner: RawOwner = RawOwner(installed = false, document = null)
    var ownerReads = 0
    var ownerFailure: Throwable? = null
    val ownerWrites = mutableListOf<String>()
    override fun readOwner(): RawOwner {
        ownerReads++
        ownerFailure?.let { throw it }
        return owner
    }

    override fun writeOwnerStatus(document: String) {
        ownerWrites += document
    }

    override val storeUrl = "https://store.example/octoapp"
}

internal class FakeExporter : GcodeThreeMfExporter {
    val requests = mutableListOf<GcodeThreeMfRequest>()
    var fail = false
    override fun export(request: GcodeThreeMfRequest, outPath: String) {
        if (fail) error("engine failed")
        requests += request
        Files.writeText(outPath, "3mf")
    }
}

internal fun voronPrinter() = PkPrinter(
    id = "pk-voron",
    name = "Voron 2.4 350",
    printerModel = "Voron 2.4 350",
    gcodeFlavor = "klipper",
    volume = Volume(350.0, 350.0, 325.0),
)

internal fun p2sPrinter() = PkPrinter(
    id = "pk-p2s",
    name = "Bambu Lab P2S",
    printerModel = "Bambu Lab P2S",
    gcodeFlavor = "marlin2",
    volume = Volume(256.0, 256.0, 256.0),
)

internal fun job(dir: String, printer: PkPrinter = voronPrinter(), base: String = "Benchy test plate"): PrintJob {
    val gcode = "$dir/slice.gcode"
    Files.writeText(gcode, "G1 X1\n")
    return PrintJob(
        gcodePath = gcode,
        fileBaseName = base,
        timeSeconds = 6120,
        grams = 18.4,
        filamentMillimetres = 6000.0,
        printer = printer,
        plate = de.crysxd.pocketknife.engine.Plate(objects = emptyList()),
        configPath = "$dir/config.json",
        overrides = mapOf("pk_is_bbl_printer" to "1"),
        thumbnailPath = null,
    )
}
