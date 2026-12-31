package de.crysxd.pocketknife.feature.editor

import de.crysxd.pocketknife.TestFiles
import de.crysxd.pocketknife.core.Files
import de.crysxd.pocketknife.feature.arrange.FakePlateArranger
import de.crysxd.pocketknife.feature.project.FakeThreeMf
import de.crysxd.pocketknife.feature.project.FileFilament
import de.crysxd.pocketknife.feature.project.FileProjectRepository
import de.crysxd.pocketknife.feature.project.ImportedObject
import de.crysxd.pocketknife.feature.project.ImportedPart
import de.crysxd.pocketknife.feature.project.ProjectFile
import de.crysxd.pocketknife.feature.project.ThreeMfInfo
import de.crysxd.pocketknife.feature.project.ThreeMfSource
import de.crysxd.pocketknife.feature.pro.ProFeature
import de.crysxd.pocketknife.feature.pro.ProTier
import de.crysxd.pocketknife.feature.pro.TestPro
import de.crysxd.pocketknife.profiles.library.Library
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import de.crysxd.pocketknife.core.BlockingLoaderState
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration

/** 3MF parts import + Match filaments (multi-color spec AC37 to AC41, AC42 for the picks). */
@OptIn(ExperimentalCoroutinesApi::class)
class MatchFilamentsTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dir = TestFiles.newDir()
    private var repoClock = 1L
    private val repository = FileProjectRepository(dir = "$dir/projects", clock = { repoClock++ })
    private val viewModels = mutableListOf<EditorViewModel>()
    private val profiles = de.crysxd.pocketknife.profiles.testProjectProfiles(root = "$dir/profile-root", io = dispatcher)
    private val threeMf = FakeThreeMf()
    private val engine = object : de.crysxd.pocketknife.engine.SlicingEngine {
        override val version = "test"
        override fun slice(request: de.crysxd.pocketknife.engine.SliceRequest) = kotlinx.coroutines.flow.flow<de.crysxd.pocketknife.engine.SliceEvent> { kotlinx.coroutines.awaitCancellation() }
    }

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        viewModels.forEach { it.close() }
        Dispatchers.resetMain()
    }

    private fun viewModel(projectId: String? = null, pro: TestPro? = null) = EditorViewModel(
        threeMf = threeMf,
        projectId = projectId,
        repository = repository,
        profiles = profiles,
        engine = engine,
        arranger = FakePlateArranger(),
        importFile = Files::copy,
        workDir = "$dir/work",
        ioDispatcher = dispatcher,
        revealDuration = Duration.ZERO,
        pro = pro?.access,
    ).also { viewModels += it }

    private val EditorViewModel.s get() = state.value

    private fun stl(name: String, x: Float = 10f): String = "$dir/$name".also { TestFiles.write(it, TestFiles.boxStl(x = x, y = 10f, z = 10f)) }

    private fun part(name: String, extruder: Int, file: String = "$name.stl") = ImportedPart(name = name, meshPath = stl(file), extruder = extruder)

    /** Dragon (Body slot 1, Eyes slot 3), Wings (parts on 2 and 2), Base (one part, filament 2): 3 filaments, 5 parts. */
    private fun dragonFile(painted: Boolean = false, source: ThreeMfSource = ThreeMfSource.Bambu, origin: String = "MakerWorld", names: List<String> = listOf("Generic PLA @System", "PLA Matte", "PETG HF")) {
        threeMf.objects = listOf(
            ImportedObject(name = "Dragon", meshPath = stl("dragon.stl"), transform = de.crysxd.pocketknife.feature.project.Transform(position = listOf(100.0, 100.0, 0.0)), parts = listOf(part("Body", 1), part("Eyes", 3))),
            ImportedObject(name = "Wings", meshPath = stl("wings.stl"), transform = de.crysxd.pocketknife.feature.project.Transform(position = listOf(140.0, 100.0, 0.0)), parts = listOf(part("Left", 2), part("Right", 2))),
            ImportedObject(name = "Base", meshPath = stl("base.stl"), transform = de.crysxd.pocketknife.feature.project.Transform(position = listOf(180.0, 100.0, 0.0)), parts = listOf(part("Base", 2))),
        )
        threeMf.info = ThreeMfInfo(
            source = source,
            origin = origin,
            painted = painted,
            filaments = listOf(
                FileFilament(color = 0xFFF3F4F6, name = names[0], orcaId = "GFA00", type = "PLA"),
                FileFilament(color = 0xFF15803D, name = names[1], orcaId = "GFA01", type = "PLA"),
                FileFilament(color = 0xFFFACC15, name = names[2], orcaId = "GFG99", type = "PETG"),
            ),
        )
    }

    private fun EditorViewModel.open(name: String = "Dragon.3mf") {
        TestFiles.write("$dir/$name", ByteArray(4))
        onFilePicked(source = "$dir/$name", fileName = name)
    }

    private fun stored(id: String): ProjectFile {
        dispatcher.scheduler.advanceTimeBy(1_000)
        dispatcher.scheduler.runCurrent()
        return repository.load(id)!!
    }

    private fun EditorViewModel.storedProject() = stored(repository.list().single().id)

    private fun EditorViewModel.recordLoader(): MutableList<BlockingLoaderState?> {
        val seen = mutableListOf<BlockingLoaderState?>()
        kotlinx.coroutines.CoroutineScope(dispatcher).launch { state.collect { seen += it.blockingLoader } }
        return seen
    }

    @Test
    fun loaderNamesTheFileBeforeTheMatchSheetAndTheModelsAfterIt() {
        dragonFile()
        val vm = viewModel()
        val seen = vm.recordLoader()
        vm.open()
        assertNotNull(vm.s.matchFilaments)
        assertNull(vm.s.blockingLoader)
        assertTrue(BlockingLoaderState(title = "Opening Dragon.3mf", subtitle = "Reading models and colors") in seen)
        vm.onMatchImportClicked()
        assertTrue(BlockingLoaderState(title = "Opening Dragon.3mf", subtitle = "Adding models to the plate") in seen)
        assertNull(vm.s.blockingLoader)
    }

    // AC37
    @Test
    fun AC37ImportKeepsThePartsAndTheirFilamentsAndTheMergedMeshStaysTheObjectMesh() {
        dragonFile()
        val vm = viewModel()
        vm.open()
        vm.onMatchImportClicked()
        val project = vm.storedProject()
        assertEquals(listOf("Dragon", "Wings", "Base"), project.objects.map { it.name })
        val dragon = project.objects[0]
        assertEquals(listOf("Body", "Eyes"), dragon.parts.map { it.name })
        assertEquals(listOf(0, 1), dragon.parts.map { it.filamentSlot }.let { slots -> slots.map { s -> slots.distinct().indexOf(s) } }.map { it }, "two different slots")
        assertEquals(listOf("Left", "Right"), project.objects[1].parts.map { it.name })
        assertEquals(1, project.objects[1].parts.map { it.filamentSlot }.distinct().size)
        assertTrue(project.objects[2].parts.isEmpty(), "one part = a plain object")
        assertTrue(project.objects[2].filamentSlot > 0, "its filament is the object's slot")
        assertTrue(Files.exists(repository.meshPath(id = project.id, obj = dragon)), "the merged mesh stays")
        dragon.parts.forEach { assertTrue(Files.exists(repository.partPath(id = project.id, part = it)), "part mesh ${it.meshFile}") }
        assertEquals(3, project.filamentIds.size)
        assertEquals(project.filamentIds.size, project.slotColors.size)
    }

    @Test
    fun AC37AFileWithOneFilamentImportsExactlyAsBeforeWithoutTheSheet() {
        dragonFile()
        threeMf.objects = threeMf.objects.map { o -> o.copy(parts = o.parts.map { it.copy(extruder = 1) }) }
        val vm = viewModel()
        vm.open()
        assertNull(vm.s.matchFilaments)
        val project = vm.storedProject()
        assertEquals(3, project.objects.size)
        assertTrue(project.objects.all { it.parts.isEmpty() && it.filamentSlot == 0 })
        assertEquals(1, project.filamentIds.size)
    }

    // AC38
    @Test
    fun AC38TheSheetShowsTheFileAndOneRowPerFilamentWithPartsAndSlot() {
        dragonFile()
        val vm = viewModel()
        vm.open()
        val sheet = assertNotNull(vm.s.matchFilaments)
        assertEquals("Match filaments", sheet.title)
        assertEquals("Dragon.3mf", sheet.fileName)
        assertEquals("From MakerWorld · 3 filaments · 5 parts", sheet.sub)
        assertEquals("Import", sheet.importLabel)
        assertEquals(listOf("Generic PLA", "PLA Matte", "PETG HF"), sheet.rows.map { it.name })
        assertEquals(listOf("used by Body", "used by Left, Right, Base", "used by Eyes"), sheet.rows.map { it.sub })
        assertEquals(listOf("1", "2", "3"), sheet.rows.map { it.slotNumber })
        assertEquals(listOf(0xFFF3F4F6, 0xFF15803D, 0xFFFACC15), sheet.rows.map { it.fileColor })
        assertTrue(sheet.rows.all { it.tag == null }, "no user filament matches: all fall back, no tag")
        assertTrue(sheet.notes.isEmpty())
        assertEquals(0, repository.list().size, "nothing is imported before Import")
    }

    @Test
    fun AC38TappingTheSlotOpensThePickerAndAPickRetargetsTheRowAndDropsTheTag() {
        runBlocking { profiles.filaments.createFromLibrary(Library.SEED_FILAMENT).getOrThrow() }
        dragonFile(names = listOf("Generic PLA @System", "PLA Matte", "PETG HF"))
        val vm = viewModel()
        vm.open()
        vm.onMatchSlotTapped(2)
        val picker = assertNotNull(vm.s.matchFilaments!!.picker)
        assertEquals("PETG HF", picker.title)
        assertEquals(listOf(0, 1), picker.same.map { it.slot }, "the other slots, not the row's own")
        assertEquals(listOf("Same as slot 1", "Same as slot 2"), picker.same.map { it.title })
        vm.onMatchSlotPicked(0)
        val sheet = vm.s.matchFilaments!!
        assertNull(sheet.picker)
        assertEquals("1", sheet.rows[2].slotNumber)
        assertNull(sheet.rows[2].tag, "a pick is no longer the automatic match")
        assertEquals("Matched", sheet.rows[0].tag)
        vm.onMatchImportClicked()
        val project = vm.storedProject()
        assertEquals(2, project.filamentIds.size, "the slot nobody uses any more is not created")
        assertEquals(setOf(0), project.objects[0].parts.map { it.filamentSlot }.toSet().minus(1), "Body and Eyes: slot 1")
    }

    @Test
    fun AC38CancelImportsNothing() {
        dragonFile()
        var finished = 0
        val vm = viewModel()
        TestFiles.write("$dir/Dragon.3mf", ByteArray(4))
        vm.onFilePicked(source = "$dir/Dragon.3mf", fileName = "Dragon.3mf", onFinished = { finished++ })
        assertEquals(0, finished, "the source is kept while the sheet is open")
        vm.onMatchCancelled()
        assertNull(vm.s.matchFilaments)
        assertEquals(1, finished)
        assertEquals(0, repository.list().size)
        assertTrue(vm.s.canvas.objects.isEmpty())
    }

    @Test
    fun AC38TheSourceNameComesFromTheFileAndFallsBackToTheGenericWording() {
        dragonFile(source = ThreeMfSource.Prusa, origin = "")
        val prusa = viewModel()
        prusa.open()
        assertEquals("From PrusaSlicer · 3 filaments · 5 parts", prusa.s.matchFilaments!!.sub)
        threeMf.info = threeMf.info.copy(source = ThreeMfSource.Other, origin = "")
        val other = viewModel()
        other.open()
        assertEquals("From a 3MF file · 3 filaments · 5 parts", other.s.matchFilaments!!.sub)
    }

    // AC39
    @Test
    fun AC39ProfileComesFromTheUsersFilamentsByPresetNameThenFilamentIdThenType() {
        val named = runBlocking { profiles.filaments.createFromLibrary(Library.SEED_FILAMENT).getOrThrow() }
        dragonFile(names = listOf("Generic PLA @System", "Does not exist", "Unknown"))
        val vm = viewModel()
        vm.open()
        vm.onMatchImportClicked()
        val project = vm.storedProject()
        assertEquals(named.id, project.filamentIds[0], "slot 1: the user's filament of that preset name")
        assertEquals(3, project.filamentIds.size)
        assertTrue(project.filamentIds.all { it.isNotEmpty() })
        assertEquals(listOf(0xFFF3F4F6, 0xFF15803D, 0xFFFACC15), project.slotColors, "the file's colours")
    }

    @Test
    fun `AC39 fallback filament shows no matched tag`() {
        runBlocking { profiles.filaments.createFromLibrary(Library.SEED_FILAMENT).getOrThrow() }
        dragonFile(names = listOf("Generic PLA @System", "Bambu PLA Matte", "Unknown"))
        threeMf.info = threeMf.info.copy(filaments = threeMf.info.filaments.mapIndexed { i, f -> if (i == 0) f else f.copy(orcaId = "", type = "") })
        val vm = viewModel()
        vm.open()
        val rows = vm.s.matchFilaments!!.rows
        assertEquals("Matched", rows[0].tag, "found by preset name")
        assertNull(rows[1].tag, "fallback")
        assertNull(rows[2].tag, "fallback")
        assertEquals(listOf(0xFF15803D, 0xFFFACC15), rows.drop(1).map { it.fileColor }, "a fallback keeps the file colour")
        assertEquals("Generic PLA", rows[1].slotName, "the profile actually used, not the file's preset name")
    }

    @Test
    fun `AC39 import before the profiles are resolved still names the fallback slot`() {
        // Main and IO run on one queue: the editor's profile loading is still pending when the import reaches the match.
        val scheduler = kotlinx.coroutines.test.TestCoroutineScheduler()
        val main = kotlinx.coroutines.test.StandardTestDispatcher(scheduler)
        val io = kotlinx.coroutines.test.StandardTestDispatcher(scheduler)
        Dispatchers.setMain(main)
        dragonFile(names = listOf("Bambu PLA Matte", "Bambu PLA Basic", "Bambu PETG"))
        val vm = EditorViewModel(
            threeMf = threeMf,
            projectId = null,
            repository = repository,
            profiles = de.crysxd.pocketknife.profiles.testProjectProfiles(root = "$dir/profile-root-race", io = io),
            engine = engine,
            arranger = FakePlateArranger(),
            importFile = Files::copy,
            workDir = "$dir/work",
            ioDispatcher = io,
            revealDuration = Duration.ZERO,
        ).also { viewModels += it }
        TestFiles.write("$dir/Race.3mf", ByteArray(4))
        vm.onFilePicked(source = "$dir/Race.3mf", fileName = "Race.3mf")
        scheduler.advanceTimeBy(2_000)
        scheduler.runCurrent()
        val rows = assertNotNull(vm.s.matchFilaments).rows
        assertTrue(rows.all { it.slotName == "Generic PLA" }, "never blank: ${rows.map { it.slotName }}")
    }

    @Test
    fun AC39IdenticalFilamentsAreMergedIntoOneSlot() {
        dragonFile(names = listOf("Generic PLA", "Generic PLA", "Generic PLA"))
        threeMf.info = threeMf.info.copy(filaments = threeMf.info.filaments.map { it.copy(color = 0xFFFF0000) })
        val vm = viewModel()
        vm.open()
        val sheet = vm.s.matchFilaments!!
        assertEquals(listOf("1", "1", "1"), sheet.rows.map { it.slotNumber }, "same profile and colour: one slot")
        vm.onMatchImportClicked()
        assertEquals(1, vm.storedProject().filamentIds.size)
    }

    @Test
    fun AC39IntoAnExistingProjectASlotWithTheSameFilamentAndACloseColourIsReused() {
        runBlocking { profiles.filaments.createFromLibrary(Library.SEED_FILAMENT).getOrThrow() }
        val vm = viewModel()
        TestFiles.write("$dir/cube.stl", TestFiles.boxStl(x = 20f, y = 20f, z = 20f))
        vm.onFilePicked(source = "$dir/cube.stl", fileName = "cube.stl")
        val slotColor = vm.filaments.state.value.tray!!.pills[0].color
        dragonFile(names = listOf("Generic PLA", "Generic PLA", "Generic PLA"))
        // Slot 1 is the same filament and nearly the same colour, slot 2 the same filament and a far colour, slot 3 nearly slot 2's.
        threeMf.info = threeMf.info.copy(filaments = listOf(
            FileFilament(color = slotColor - 0x050505, name = "Generic PLA", orcaId = "", type = ""),
            FileFilament(color = 0xFF0000FF, name = "Generic PLA", orcaId = "", type = ""),
            FileFilament(color = 0xFF0505FA, name = "Generic PLA", orcaId = "", type = ""),
        ))
        vm.open()
        val sheet = vm.s.matchFilaments!!
        assertEquals("1", sheet.rows[0].slotNumber, "close colour: reuse the project's slot 1")
        assertEquals("2", sheet.rows[1].slotNumber, "far colour: a new slot")
        assertEquals("3", sheet.rows[2].slotNumber, "two new slots are only merged when identical")
        vm.onMatchImportClicked()
        assertEquals(3, vm.storedProject().filamentIds.size)
    }

    // AC40
    @Test
    fun AC40MoreThan24FilamentsShowTheNoteAndTheRestUseTheLastSlot() {
        val parts = (1..27).map { part("P$it", extruder = it) }
        threeMf.objects = listOf(ImportedObject(name = "Rainbow", meshPath = stl("rainbow.stl"), transform = de.crysxd.pocketknife.feature.project.Transform(), parts = parts))
        threeMf.info = ThreeMfInfo(source = ThreeMfSource.Bambu, filaments = (1..27).map { FileFilament(color = 0xFF000000 or (it * 9L shl 16) or (it * 5L shl 8) or (255L - it * 7), name = "", orcaId = "", type = "PLA") })
        val vm = viewModel()
        vm.open()
        val sheet = vm.s.matchFilaments!!
        assertEquals("This file uses 27 filaments and a plate holds up to 24. Filaments 25 to 27 print with slot 24; change any match below.", sheet.notes.single().text)
        assertTrue(sheet.notes.single().warning)
        assertEquals(27, sheet.rows.size)
        assertEquals((1..24).map { "$it" } + listOf("24", "24", "24"), sheet.rows.map { it.slotNumber })
        vm.onMatchImportClicked()
        val project = vm.storedProject()
        assertEquals(24, project.filamentIds.size)
        assertEquals(listOf(23, 23, 23), project.objects.single().parts.takeLast(3).map { it.filamentSlot })
    }

    // AC41
    @Test
    fun `AC39 tag is Matched for a preset name match`() {
        runBlocking { profiles.filaments.createFromLibrary(Library.SEED_FILAMENT).getOrThrow() }
        dragonFile(names = listOf("Generic PLA @System", "Nope", "Nope"))
        threeMf.info = threeMf.info.copy(filaments = threeMf.info.filaments.map { it.copy(orcaId = "", type = "") })
        val vm = viewModel()
        vm.open()
        assertEquals(listOf("Matched", null, null), vm.s.matchFilaments!!.rows.map { it.tag })
    }

    @Test
    fun `AC39 tag is Matched for an Orca filament id match`() {
        runBlocking { profiles.filaments.createFromSnapshot(name = "My PLA", values = mapOf("filament_id" to "GFX42", "filament_type" to "PLA", "compatible_printers" to "")).getOrThrow() }
        dragonFile(names = listOf("Other name", "Nope", "Nope"))
        threeMf.info = threeMf.info.copy(filaments = threeMf.info.filaments.mapIndexed { i, f -> f.copy(orcaId = if (i == 0) "GFX42" else "", type = "") })
        val vm = viewModel()
        vm.open()
        assertEquals(listOf("Matched", null, null), vm.s.matchFilaments!!.rows.map { it.tag })
        assertEquals("My PLA", vm.s.matchFilaments!!.rows[0].slotName)
    }

    @Test
    fun `AC39 tag is Same material when only the type matched`() {
        runBlocking { profiles.filaments.createFromLibrary(Library.SEED_FILAMENT).getOrThrow() }
        dragonFile(names = listOf("Nope", "Nope", "Nope"))
        threeMf.info = threeMf.info.copy(filaments = threeMf.info.filaments.map { it.copy(orcaId = "", type = if (it.type == "PLA") "PLA" else "PETG") })
        val vm = viewModel()
        vm.open()
        assertEquals(listOf("Same material", "Same material", null), vm.s.matchFilaments!!.rows.map { it.tag }, "PETG: no user PETG, fallback")
    }

    @Test
    fun `AC39 picking a filament changes only that row's profile and keeps its colour and slot`() {
        runBlocking { profiles.filaments.createFromLibrary(Library.SEED_FILAMENT).getOrThrow() }
        dragonFile(names = listOf("Generic PLA @System", "PLA Matte", "PETG HF"))
        val vm = viewModel()
        vm.open()
        vm.onMatchSlotTapped(1)
        val picker = vm.s.matchFilaments!!.picker!!
        assertTrue(picker.yours.isNotEmpty(), "your filaments")
        assertTrue(picker.library.isNotEmpty(), "library filaments compatible with the printer")
        val choice = picker.library.first { it.name != "Generic PLA" && it.subtitle != "PLA" && it.subtitle.isNotEmpty() }
        vm.onMatchFilamentPicked(ref = choice.ref)
        val sheet = vm.s.matchFilaments!!
        assertNull(sheet.picker)
        assertEquals(choice.name, sheet.rows[1].slotName)
        assertEquals("2", sheet.rows[1].slotNumber, "own slot")
        assertEquals(0xFF15803D, sheet.rows[1].slotColor, "file colour")
        assertNull(sheet.rows[1].tag, "a different material: no tag")
        assertEquals("Matched", sheet.rows[0].tag, "other rows untouched")
        assertEquals("Generic PLA", sheet.rows[0].slotName)
        vm.onMatchImportClicked()
        val project = vm.storedProject()
        assertEquals(3, project.filamentIds.size)
        assertEquals(choice.ref, project.filamentIds[1])
        assertEquals(listOf(0xFFF3F4F6, 0xFF15803D, 0xFFFACC15), project.slotColors)
    }

    @Test
    fun `AC39 picking another filament of the file's material keeps Same material and the picker tags every one of them`() {
        runBlocking { profiles.filaments.createFromLibrary(Library.SEED_FILAMENT).getOrThrow() }
        dragonFile(names = listOf("Generic PLA @System", "PLA Matte", "PETG HF"))
        val vm = viewModel()
        vm.open()
        vm.onMatchSlotTapped(1)
        val picker = vm.s.matchFilaments!!.picker!!
        val pla = picker.library.filter { it.subtitle == "PLA" }
        assertTrue(pla.isNotEmpty())
        assertTrue(pla.all { it.tag == "Same material" || it.tag == "Matched" }, "every PLA carries a badge")
        assertTrue(picker.library.filter { it.subtitle.isNotEmpty() && it.subtitle != "PLA" }.all { it.tag == null }, "other materials do not")
        val choice = pla.first { it.name != "Generic PLA" && it.tag == "Same material" }
        vm.onMatchFilamentPicked(ref = choice.ref)
        assertEquals("Same material", vm.s.matchFilaments!!.rows[1].tag, "the tag follows the picked filament")
    }

    @Test
    fun `AC39 the picker shows a check on the current filament and search filters without a log of the query`() {
        runBlocking { profiles.filaments.createFromLibrary(Library.SEED_FILAMENT).getOrThrow() }
        dragonFile(names = listOf("Generic PLA @System", "PLA Matte", "PETG HF"))
        val vm = viewModel()
        vm.open()
        vm.onMatchSlotTapped(0)
        val picker = vm.s.matchFilaments!!.picker!!
        assertEquals(1, picker.yours.count { it.current }, "the matched user filament")
        vm.onMatchSearchChanged("zzzz-no-such-filament")
        val none = vm.s.matchFilaments!!.picker!!
        assertTrue(none.yours.isEmpty() && none.library.isEmpty() && none.same.isEmpty())
        assertEquals("No filaments found", none.noResults)
        vm.onMatchSearchChanged("")
        assertEquals(picker.library.size, vm.s.matchFilaments!!.picker!!.library.size)
    }

    @Test
    fun `AC39 picking a filament for a merged row gives it a slot of its own`() {
        dragonFile()
        val vm = viewModel()
        vm.open()
        vm.onMatchSlotTapped(2)
        vm.onMatchSlotPicked(0)
        assertEquals("1", vm.s.matchFilaments!!.rows[2].slotNumber)
        vm.onMatchSlotTapped(2)
        assertEquals(listOf(0), vm.s.matchFilaments!!.picker!!.same.filter { it.current }.map { it.slot }, "merged: the slot is checked")
        vm.onMatchFilamentPicked(ref = vm.s.matchFilaments!!.picker!!.library.first().ref)
        assertEquals("3", vm.s.matchFilaments!!.rows[2].slotNumber, "the orphaned slot 3 is reused")
        assertEquals(0xFFFACC15, vm.s.matchFilaments!!.rows[2].slotColor, "file colour")
    }

    @Test
    fun AC41IsReplacedByColorPaintingAC26TheOldNoteIsGone() {
        // The "painting isn't supported" note is gone: a painted flag alone shows nothing, the paint notes come with colour paint files
        // (ColorPaintImportTest).
        dragonFile(painted = true)
        val vm = viewModel()
        vm.open()
        assertTrue(vm.s.matchFilaments!!.notes.isEmpty())
    }

    // AC42 / AC43
    @Test
    fun AC42FreeUsersPickingAnotherSlotThanOneSeeThePaywallAndKeepAllSlotsOfTheFile() {
        val pro = TestPro(ProTier.Free)
        dragonFile()
        val vm = viewModel(pro = pro)
        vm.open()
        assertEquals(3, vm.s.matchFilaments!!.rows.map { it.slotNumber }.distinct().size, "AC43: a free user keeps every slot of the file")
        vm.onMatchSlotTapped(1)
        assertEquals(listOf(null, "Pro"), vm.s.matchFilaments!!.picker!!.same.map { it.badge })
        vm.onMatchSlotPicked(0)
        assertNull(pro.pending, "slot 1 stays free")
        assertEquals("1", vm.s.matchFilaments!!.rows[1].slotNumber)
        vm.onMatchSlotTapped(1)
        vm.onMatchSlotPicked(2)
        assertEquals(ProFeature.MultiColor, pro.pending?.feature)
        assertEquals("1", vm.s.matchFilaments!!.rows[1].slotNumber, "nothing changed yet")
        pro.gate.grant()
        assertEquals("3", vm.s.matchFilaments!!.rows[1].slotNumber, "granted: the pick is applied")
    }

    // AC54: empty plate
    private fun newFilament() = runBlocking { profiles.filaments.createCustom().getOrThrow().id }

    private fun EditorViewModel.addScratchSlot(id: String) {
        filaments.onAddSlotClicked()
        filaments.onFilamentPicked(id)
    }

    private val EditorViewModel.pills get() = filaments.state.value.tray!!.pills

    @Test
    fun `AC54 the empty plate offers Add color - free users get the paywall and Pro adds the slot`() {
        val free = TestPro(ProTier.Free)
        val vm = viewModel(pro = free)
        assertEquals("Add color", vm.filaments.state.value.tray!!.addLabel)
        vm.filaments.onAddSlotClicked()
        assertEquals(ProFeature.MultiColor, free.pending?.feature, "the paywall is requested")
        assertEquals(1, vm.pills.size)

        val pro = TestPro(ProTier.Pro)
        val vm2 = viewModel(pro = pro)
        val id = newFilament()
        vm2.addScratchSlot(id)
        assertEquals(2, vm2.pills.size)
        assertTrue(vm2.pills.none { it.empty })
    }

    @Test
    fun `AC54 adding colouring moving and removing slots work on the empty plate`() {
        val vm = viewModel(pro = TestPro(ProTier.Pro))
        val a = newFilament()
        val b = newFilament()
        vm.filaments.onFilamentPicked(a)
        vm.addScratchSlot(b)
        assertEquals(listOf("1", "2"), vm.pills.map { it.number })
        vm.filaments.onActiveSlotColorClicked()
        vm.filaments.onSlotColorPicked(0xFFE5484DL)
        assertEquals(0xFFE5484DL, vm.pills[1].color)
        vm.filaments.onActiveSlotMoved(-1)
        assertEquals(0xFFE5484DL, vm.pills[0].color, "the colour moved with its slot")
        assertEquals(0, vm.pills.single { it.active }.index)
        vm.filaments.onActiveSlotRemoveClicked()
        assertEquals(1, vm.pills.size)
        // The empty plate goes on with the remaining slot; the removal can be undone while the toast is up.
        vm.filaments.onUndoDelete()
        assertEquals(2, vm.pills.size)
    }

    @Test
    fun `AC54 an STL after adding scratch slots makes a project with all of them and the object on slot 1`() {
        val vm = viewModel(pro = TestPro(ProTier.Pro))
        val a = newFilament()
        val b = newFilament()
        vm.filaments.onFilamentPicked(a)
        vm.addScratchSlot(b)
        vm.filaments.onSlotPillTapped(1)
        vm.filaments.onActiveSlotColorClicked()
        vm.filaments.onSlotColorPicked(0xFF123456L)
        vm.onFilePicked(source = stl("cube.stl"), fileName = "cube.stl")
        val project = vm.storedProject()
        assertEquals(listOf(a, b), project.filamentIds)
        assertEquals(0xFF123456L, project.slotColors[1])
        assertTrue(project.objects.all { it.filamentSlot == 0 })
    }

    @Test
    fun `AC54 a multi-filament 3MF is matched into the scratch slots and a single scratch slot is replaced`() {
        val green = newFilament()
        val extra = newFilament()
        dragonFile()
        val vm = viewModel(pro = TestPro(ProTier.Pro))
        vm.filaments.onFilamentPicked(green)
        vm.addScratchSlot(extra)
        vm.open()
        val sheet = assertNotNull(vm.s.matchFilaments)
        assertEquals(3, sheet.rows.size)
        vm.onMatchImportClicked()
        val project = vm.storedProject()
        assertTrue(project.filamentIds.size >= 4, "the two scratch slots stay, the file's filaments are added or reused: ${project.filamentIds}")
        assertEquals(green, project.filamentIds[0])
        assertEquals(extra, project.filamentIds[1])

        // One scratch slot: the file's filaments replace it (as before).
        val single = viewModel()
        single.open()
        single.onMatchImportClicked()
        assertEquals(3, single.storedProjectOf(project.id).filamentIds.size)
    }

    @Test
    fun `AC54 flush values set on the empty plate carry into the project`() {
        val vm = viewModel(pro = TestPro(ProTier.Pro))
        vm.filaments.onFilamentPicked(newFilament())
        vm.addScratchSlot(newFilament())
        vm.filaments.onFlushMultiplierStepped(1)
        vm.onFilePicked(source = stl("cube.stl"), fileName = "cube.stl")
        val project = vm.storedProject()
        assertEquals(listOf(1.1), project.flush?.multiplier)
    }

    private fun EditorViewModel.storedProjectOf(excluding: String) = stored(repository.list().first { it.id != excluding }.id)
}
