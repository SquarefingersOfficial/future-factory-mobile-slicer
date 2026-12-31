package de.crysxd.pocketknife.benchmark

import android.content.Intent
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until

const val PACKAGE = "de.crysxd.pocketknife"

/**
 * The app's debug driver (`pk_debug` intent extra, on in the `benchmark` build type): a comma separated script of commands
 * (see DebugAutomation). Lets the journeys reach screens without brittle taps on dynamic labels.
 */
private fun launchIntent(script: String?) = Intent().apply {
    setClassName(PACKAGE, "$PACKAGE.MainActivity")
    if (script != null) putExtra("pk_debug", script)
}

/** Cold start to the projects list (first frame of the app). */
fun MacrobenchmarkScope.launchApp() {
    pressHome()
    startActivityAndWait(launchIntent(script = null))
}

/**
 * The main editor journey: a new project, then the Printer, Filament and Process sheets one after the other, the last list
 * scrolled, then back to the projects list. On a fresh device (CI emulator) it first adds a printer (`printersEnsure`), once.
 */
fun MacrobenchmarkScope.editorJourney() {
    pressHome()
    startActivityAndWait(
        launchIntent(
            script = listOf(
                "newProject", "wait:2500",
                "printersEnsure:Anker M5C", "wait:1500",
                "sheet:Printer", "wait:1200",
                "sheet:Filaments", "wait:1200",
                "sheet:Settings", "wait:1200",
            ).joinToString(","),
        ),
    )
    // The script runs inside the app after launch: give it time to reach the last sheet.
    Thread.sleep(9_000)
    scrollList()
    // The script is done: close the sheet and leave the editor with Back (the real gestures).
    device.pressBack()
    Thread.sleep(800)
    device.pressBack()
    device.wait(Until.hasObject(By.pkg(PACKAGE).depth(0)), 3_000)
    Thread.sleep(1500)
}

private fun MacrobenchmarkScope.scrollList() {
    val x = device.displayWidth / 2
    val top = device.displayHeight / 3
    val bottom = device.displayHeight * 2 / 3
    repeat(2) {
        device.swipe(x, bottom, x, top, 20)
        Thread.sleep(400)
        device.swipe(x, top, x, bottom, 20)
        Thread.sleep(400)
    }
}
