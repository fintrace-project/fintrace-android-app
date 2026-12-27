package com.github.melancholic.fintrace.core.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class IconCatalogTest {
    // The search reads resolved labels; here a name's last part stands in for one.
    private val labels = ICON_CATALOG.associateWith { it.name.substringAfterLast('.') }
    private val chipLabels = IconChip.entries.associateWith { it.name.lowercase() }

    private fun found(query: String, chip: IconChip = IconChip.ALL) = findIcons(query, chip, labels, chipLabels).map { it.name }

    @Test
    fun `every name has a picture and a label of its own`() {
        assertEquals(128, ICON_CATALOG.size)
        assertEquals(ICON_CATALOG.size, ICON_CATALOG.map { it.name }.toSet().size)
        assertEquals(ICON_CATALOG.size, ICON_CATALOG.map { it.label }.toSet().size)
        assertEquals(ICON_CATALOG.size, ICON_CATALOG.map { it.picture }.toSet().size)
        ICON_CATALOG.forEach { assertNotNull(catalogIcon(it.name)) }
    }

    @Test
    fun `every chip but All has icons, and every icon is under one`() {
        IconChip.entries.filterNot { it == IconChip.ALL }.forEach { assertTrue(found("", it).isNotEmpty(), it.name) }
        assertTrue(ICON_CATALOG.none { it.chip == IconChip.ALL })
    }

    @Test
    fun `neighbouring groups share a chip`() {
        val transport = found("", IconChip.TRANSPORT)

        assertTrue("icon.transport.taxi" in transport)
        assertTrue("icon.travel.hotel" in transport)
        assertTrue("icon.food.cafe" !in transport)
    }

    @Test
    fun `all is the whole set in the web's order`() {
        assertEquals(ICON_CATALOG.map { it.name }, found(""))
        assertEquals("icon.general.income", found("").first())
        assertEquals("icon.giving.flowers", found("").last())
    }

    @Test
    fun `a search finds by label and by chip, whatever the case`() {
        assertEquals(listOf("icon.transport.taxi"), found(" TAX ").filter { "taxi" in it })
        assertEquals(found("", IconChip.HEALTH), found("health"))
    }

    @Test
    fun `a search keeps within the chip`() {
        assertEquals(listOf("icon.online.music"), found("music", IconChip.LEISURE))
        assertTrue(found("music", IconChip.FOOD).isEmpty())
    }
}
