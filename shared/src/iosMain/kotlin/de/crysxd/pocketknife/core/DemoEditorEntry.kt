package de.crysxd.pocketknife.core

import de.crysxd.pocketknife.settings.demo.DemoEditorViewModel
import platform.Foundation.NSProcessInfo

/**
 * Swift entry point for the debug settings editor: non-null only in debug binaries when `PK_DEBUG` starts with
 * `settingsDemo` or `settingsDemoLarge` (remaining commands drive the editor, see [DemoEditorViewModel.runDebugCommands]).
 */
@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
fun createDemoEditorViewModel(): DemoEditorViewModel? {
    if (!kotlin.native.Platform.isDebugBinary) return null
    return DemoEditorViewModel.fromCommands(NSProcessInfo.processInfo.environment["PK_DEBUG"] as? String)
}
