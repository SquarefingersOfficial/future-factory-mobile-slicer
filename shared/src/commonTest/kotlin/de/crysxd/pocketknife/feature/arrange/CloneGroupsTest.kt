package de.crysxd.pocketknife.feature.arrange

import de.crysxd.pocketknife.feature.project.ProjectObject
import kotlin.test.Test
import kotlin.test.assertEquals

class CloneGroupsTest {

    @Test
    fun `nextName numbers on from the base name and skips taken names`() {
        assertEquals("3DBenchy (2).stl", CloneGroups.nextName("3DBenchy.stl", setOf("3DBenchy.stl")))
        assertEquals("3DBenchy (3).stl", CloneGroups.nextName("3DBenchy (2).stl", setOf("3DBenchy.stl", "3DBenchy (2).stl")))
        assertEquals("part (2)", CloneGroups.nextName("part", setOf("part")))
        assertEquals("v1.2 bracket (2)", CloneGroups.nextName("v1.2 bracket", emptySet()))
    }

    @Test
    fun `groups keep plate order and a group of one is a normal model`() {
        fun o(id: String, group: String? = null) = ProjectObject(id = id, name = id, meshFile = "objects/$id.stl", cloneGroup = group)
        val objects = listOf(o("a", "g"), o("b"), o("c", "g"), o("d", "h"))
        assertEquals(listOf(listOf("a", "c"), listOf("b"), listOf("d")), CloneGroups.groups(objects).map { g -> g.map { it.id } })
        assertEquals(false, CloneGroups.isClone(objects, objects[3]))
        assertEquals(true, CloneGroups.isClone(objects, objects[2]))
    }
}
