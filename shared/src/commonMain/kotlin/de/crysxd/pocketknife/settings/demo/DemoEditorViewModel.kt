package de.crysxd.pocketknife.settings.demo

import de.crysxd.pocketknife.core.ViewModel
import de.crysxd.pocketknife.settings.editor.EditMode
import de.crysxd.pocketknife.settings.editor.EditState
import de.crysxd.pocketknife.settings.editor.SettingsEditor
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.Navigation
import de.crysxd.pocketknife.settings.schema.ProfileFacts
import de.crysxd.pocketknife.settings.schema.ProfileSource
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Debug host of one [SettingsEditor] over [DemoSchema] (opened by `PK_DEBUG=settingsDemo[Large]` on iOS and the
 * `pk_debug` intent extra on Android). Not part of any release screen: it exists to build and measure the renderers.
 * After the editor closes the UI shows a stub with a button that calls [onReopen].
 */
class DemoEditorViewModel(
    private val large: Boolean,
    private val scroll: Boolean = false,
    /** Demo schema with section menu + group jump menu (Pages), the tablet two-pane layout shows it. */
    private val pages: Boolean = false,
    /** Demo schema with a 10k line start G-code (G-code editor performance). */
    private val bigGcode: Boolean = false,
) : ViewModel() {
    /** Current editor; the UIs call its intents directly. */
    var editor: SettingsEditor = newEditor()
        private set

    private val mutableState = MutableStateFlow(editor.state.value)
    val state: StateFlow<EditState> = mutableState

    private var forwarding: Job = forward(editor)

    private fun newEditor(): SettingsEditor =
        if (large) {
            val schema = DemoSchema.large(navigation = if (scroll) Navigation.Scroll else Navigation.Pages)
            val base = DemoSchema.largeBase(schema)
            SettingsEditor(
                scope = scope,
                schema = CompiledSchema(schema),
                session = InMemoryEditSession(
                    title = "Large print profile",
                    caption = "390 settings",
                    name = "Large print profile",
                    base = base,
                    current = base,
                    facts = ProfileFacts(source = ProfileSource.Library, nozzleDiameter = 0.4, activePlate = null, extra = emptyMap()),
                ),
            )
        } else {
            val base = if (bigGcode) InMemoryEditSession.libraryBase + ("machine_start_gcode" to bigGcodeText()) else InMemoryEditSession.libraryBase
            SettingsEditor(
                scope = scope,
                schema = if (pages) DemoSchema.compiledPages else DemoSchema.compiled,
                session = InMemoryEditSession.library(overrides = mapOf("layer_height" to "0.3", "machine_max_speed_x" to "500,150"), base = base),
            )
        }

    private fun bigGcodeText(): String = buildString {
        for (i in 0 until BIG_GCODE_LINES) {
            append("G1 X").append(i % 220).append('.').append(i % 97).append(" Y").append(i % 210).append(".").append(i % 89)
            append(" E0.0").append(i % 999).append(" F").append(1200 + i % 300).append(" ; layer ").append(i / 40).append('\n')
        }
    }

    private fun forward(source: SettingsEditor): Job = scope.launch {
        source.state.collect { mutableState.value = it }
    }

    /** The UI answered the `closed` state: start a fresh session. */
    fun onReopen() {
        Napier.i(tag = TAG, message = "onReopen")
        forwarding.cancel()
        editor = newEditor()
        mutableState.value = editor.state.value
        forwarding = forward(editor)
    }

    /**
     * Debug-only driver (iOS simulator has no touch injection), comma separated, run in order:
     *   editorText:rowId:value   type into a row (onTextChanged)      editorCommit:rowId   blur / Done
     *   editorMode:advanced|simple   editorSection:id   editorMenu   editorJump:id   editorToggle:rowId:on|off
     *   editorPick:rowId   editorOption:id   editorPickQuery:text   editorReset:rowId   editorResetSection:id   editorResetAll
     *   editorBench:rowId:count   editorCancel   editorSave   editorPrompt:confirm|dismiss   wait:MS
     *   editorChoose:rowId:optionId   editorAreaAdd:rowId   editorAreaCell:rowId:index:cell:text   editorAreaRemove:rowId:index
     *   editorAuto:rowId   editorColour:rowId:hex   editorUnit:rowId   editorHelp:rowId   editorHelpClose
     *   editorSearchOpen   editorSearch:query   editorSearchPick:rowId   editorSearchClose   editorSearchBench:count
     *   editorGcodeEdit:rowId   editorGcodeInsert:text   editorGcodeInfo   editorGcodeSave   editorWide:on|off
     */
    fun runDebugCommands(commands: String?) {
        val list = commands?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        if (list.isEmpty()) return
        CoroutineScope(Dispatchers.Main).launch {
            list.forEach { command ->
                if (!runEditorDebugCommand(editor = editor, command = command)) {
                    val parts = command.split(':', limit = 3)
                    if (parts[0] == "wait") delay(parts.getOrElse(1) { "0" }.toLong())
                }
            }
        }
    }

    override fun close() {
        forwarding.cancel()
        super.close()
    }

    companion object {
        private const val TAG = "DemoEditorViewModel"

        /** True when [commands] starts a demo session (first command `settingsDemo` or `settingsDemoLarge`). */
        fun isDemoRequest(commands: String?): Boolean = demoLarge(commands) != null || demoName(commands) in EXTRA_DEMOS

        private fun demoName(commands: String?) = commands?.split(',')?.firstOrNull()?.trim()

        /** null = no demo requested; true = large schema. */
        fun demoLarge(commands: String?): Boolean? {
            val first = commands?.split(',')?.firstOrNull()?.trim()
            return when (first) {
                "settingsDemo" -> false
                "settingsDemoLarge" -> true
                else -> null
            }
        }

        /** Creates the view model for [commands] and runs the commands after the opening one; null when not a demo request. */
        fun fromCommands(commands: String?): DemoEditorViewModel? {
            val name = demoName(commands)
            val scroll = name == "settingsDemoLargeScroll"
            val large = demoLarge(commands) ?: if (scroll) true else if (name in EXTRA_DEMOS) false else return null
            return DemoEditorViewModel(large = large, scroll = scroll, pages = name == "settingsDemoPages", bigGcode = name == "settingsDemoGcode10k")
                .also { it.runDebugCommands(commands?.substringAfter(',', "")) }
        }

        private const val BIG_GCODE_LINES = 10_000
        private val EXTRA_DEMOS = setOf("settingsDemoLargeScroll", "settingsDemoPages", "settingsDemoGcode10k")
    }
}
