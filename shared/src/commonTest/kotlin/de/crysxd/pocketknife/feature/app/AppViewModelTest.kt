package de.crysxd.pocketknife.feature.app

import de.crysxd.pocketknife.core.Appearance
import de.crysxd.pocketknife.core.AppearanceSetting
import de.crysxd.pocketknife.core.InMemoryPreferences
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
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModelTest {
    private lateinit var app: AppViewModel

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        app = AppViewModel()
    }

    @AfterTest
    fun tearDown() {
        app.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `dark-mode AC3 a new choice reaches the app state and keeps the navigation`() {
        val setting = AppearanceSetting(InMemoryPreferences())
        val vm = AppViewModel(appearance = setting)
        vm.onOpenSettings()
        assertEquals(Appearance.System, vm.state.value.appearance)
        setting.select(Appearance.Dark)
        assertEquals(Appearance.Dark, vm.state.value.appearance)
        assertEquals(Screen.Settings, vm.state.value.top)
        vm.onSettingsClosed()
        vm.onOpenProject("a")
        assertEquals(Appearance.Dark, vm.state.value.appearance)
        vm.close()
    }

    @Test
    fun `dark-mode AC13 the resolved appearance is reported to the setting`() {
        val setting = AppearanceSetting(InMemoryPreferences())
        val vm = AppViewModel(appearance = setting)
        assertFalse(setting.dark.value)
        vm.onAppearanceResolved(dark = true)
        assertTrue(setting.dark.value)
        vm.close()
    }

    @Test
    fun ac1LaunchOpensProjects() {
        assertEquals(listOf<Screen>(Screen.Projects), app.state.value.stack)
    }

    @Test
    fun openProjectAndNewProjectPushTheEditorAndClosePopsIt() {
        app.onOpenProject("a")
        assertEquals(Screen.Editor("a"), app.state.value.top)
        app.onEditorClosed()
        assertEquals(Screen.Projects, app.state.value.top)
        app.onNewProject()
        assertEquals(Screen.Editor(null), app.state.value.top)
    }

    @Test
    fun doubleOpenDoesNotStackEditorsAndCloseNeverPopsProjects() {
        app.onOpenProject("a")
        app.onOpenProject("b")
        assertEquals(2, app.state.value.stack.size)
        app.onEditorClosed()
        app.onEditorClosed()
        assertEquals(listOf<Screen>(Screen.Projects), app.state.value.stack)
    }

    @Test
    fun `AC1 settings opens over Projects and closes back to it`() {
        app.onOpenSettings()
        assertEquals(Screen.Settings, app.state.value.top)
        assertEquals(true, app.state.value.settingsOpen)
        app.onSettingsClosed()
        assertEquals(listOf<Screen>(Screen.Projects), app.state.value.stack)
    }

    @Test
    fun `AC1 a file opened while settings is up replaces settings by the editor`() {
        app.onOpenSettings()
        app.onOpenProject("a")
        assertEquals(listOf(Screen.Projects, Screen.Editor("a")), app.state.value.stack)
    }
}
