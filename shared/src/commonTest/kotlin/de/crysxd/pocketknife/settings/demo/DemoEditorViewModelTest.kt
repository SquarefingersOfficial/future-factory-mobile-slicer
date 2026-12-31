package de.crysxd.pocketknife.settings.demo

import de.crysxd.pocketknife.settings.editor.EditMode
import de.crysxd.pocketknife.settings.editor.EditNavigation
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DemoEditorViewModelTest {
    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `large schema has 390 valid rows with Pages navigation and help on every row`() {
        val compiled = CompiledSchema(DemoSchema.large())
        assertEquals(390, compiled.fields.size)
        assertTrue(compiled.fields.all { it.help != null })
        val vm = DemoEditorViewModel(large = true)
        assertEquals(EditNavigation.Pages, vm.state.value.navigation)
        assertEquals(13, vm.state.value.menu.size)
        vm.close()
    }

    @Test
    fun `debug commands drive the editor`() {
        val vm = DemoEditorViewModel(large = false)
        vm.runDebugCommands("editorMode:advanced,editorText:height:300,editorSave")
        assertEquals(EditMode.Advanced, vm.state.value.mode)
        val height = vm.state.value.sections.flatMap { it.rows }.first { it.id == "height" }
        assertEquals("300", height.value)
        vm.close()
    }

    @Test
    fun `demo request is detected from the first command only`() {
        assertEquals(false, DemoEditorViewModel.demoLarge("settingsDemo,editorMode:advanced"))
        assertEquals(true, DemoEditorViewModel.demoLarge("settingsDemoLarge"))
        assertNull(DemoEditorViewModel.demoLarge("slice,settingsDemo"))
        assertFalse(DemoEditorViewModel.isDemoRequest(null))
    }
}
