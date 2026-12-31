package de.crysxd.pocketknife.settings.editor

import de.crysxd.pocketknife.settings.demo.DemoSchema
import de.crysxd.pocketknife.settings.demo.InMemoryEditSession
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.Navigation
import de.crysxd.pocketknife.settings.schema.Schema

/** Pure reducer + projector driven like the host does, without flows. */
internal class EditorHarness(
    val session: InMemoryEditSession = InMemoryEditSession.library(),
    val schema: CompiledSchema = DemoSchema.compiled,
    separator: Char = '.',
) {
    val ctx = EditContext(schema = schema, session = session, formatting = Formatting(separator))
    val reducer = Reducer(ctx)
    private val projector = Projector(ctx)
    var m: EditorModel = reducer.initial()

    fun act(f: Reducer.(EditorModel) -> EditorModel): EditorHarness {
        m = reducer.f(m)
        return this
    }

    fun state(): EditState = projector.project(m)

    /** Pages schemas show one section at a time: every section of the menu, rendered one after the other (the model is not changed). */
    fun allSections(): List<EditSection> {
        val first = state()
        if (!ctx.pages) return first.sections
        return first.menu.mapNotNull { item ->
            projector.project(m.copy(nav = Nav.Section(item.id), wide = false)).sections.firstOrNull()?.takeIf { it.rows.isNotEmpty() }
        }
    }

    fun rows(): List<EditRow> = allSections().flatMap { it.rows }

    fun row(id: String): EditRow = rows().first { it.id == id }

    fun type(id: String, text: String) = act { textChanged(it, id, text) }

    fun raw(key: String): String? = m.draft[key]

    companion object {
        val pagesSchema: CompiledSchema by lazy {
            val s = DemoSchema.schema
            CompiledSchema(Schema(kind = s.kind, navigation = Navigation.Pages, jumpMenu = true, tabs = s.tabs))
        }
    }
}
