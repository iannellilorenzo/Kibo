package com.iannox.kibo

import com.iannox.kibo.Collage.Cell
import com.iannox.kibo.Collage.Format
import com.iannox.kibo.Collage.Grid
import com.iannox.kibo.Collage.Place
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CollageTest {
    private fun collage(pictures: Int) = Collage(List(pictures) { Cell(LayerPicture(ByteArray(it + 1) { i -> i.toByte() })) })

    @Test
    fun everyGridHasAPlaceForEachPicture() {
        for (count in Collage.SIZES) {
            val grids = Grid.of(count)
            assertTrue("$count", grids.size > 1)
            assertEquals("told apart", grids.size, grids.map { it.places(100f, 100f, 0f, 0f) }.toSet().size)
            for (grid in grids) assertEquals("$grid", count, grid.places(100f, 100f, 0f, 0f).size)
        }
    }

    @Test
    fun picturesFillItAndNeverOverlap() {
        for (count in Collage.SIZES) for (grid in Grid.of(count)) {
            assertEquals("$grid", 100f * 80, grid.places(100f, 80f, 0f, 0f).map { it.width * it.height }.sum(), 1f)
        }
        // With all the space there can be, on the shorter side.
        for (count in Collage.SIZES) for (grid in Grid.of(count)) for (format in Format.entries) {
            val places = collage(count).copy(grid = grid, format = format, gapPct = 10, edgePct = 10).places
            for (place in places) {
                assertTrue("$grid $place", place.width > 20 && place.height > 20)
                assertTrue("$grid $place", place.left > 102 && place.top > 102)
                assertTrue("$grid $place", place.left + place.width < format.width - 102 && place.top + place.height < format.height - 102)
                assertEquals(1, places.count { it.has(place.left + place.width / 2, place.top + place.height / 2) })
            }
        }
    }

    @Test
    fun aPictureNeverLeavesItsPlaceEmpty() {
        val place = Place(0f, 0f, 100f, 100f)
        val wide = Cell(LayerPicture(ByteArray(0)))
        // Twice as wide as it is tall: 100 of its 200 pixels are hidden.
        assertEquals(0.3f, wide.moved(place, 400, 200, 20f, 0f, 1f).x, 0.001f)
        assertEquals(0f, wide.moved(place, 400, 200, 500f, 0f, 1f).x, 0.001f)
        assertEquals("nothing is hidden above", 0.5f, wide.moved(place, 400, 200, 0f, 50f, 1f).y, 0.001f)
        assertEquals("it can not be smaller than its place", 1f, wide.moved(place, 400, 200, 0f, 0f, 0.5f).zoom, 0f)
    }

    @Test
    fun twoTradePlaces() {
        val collage = collage(3)
        assertEquals(listOf(2, 1, 0).map { collage.cells[it] }, collage.swapped(0, 2).cells)
    }

    @Test
    fun onlyOneIsHeard() {
        val collage = collage(3).with(0) { copy(sound = byteArrayOf(1)) }.with(2) { copy(sound = byteArrayOf(2)) }
        assertEquals(null, collage.heard)
        assertArrayEquals(byteArrayOf(2), collage.hearing(0).hearing(2).heard)
        assertEquals(null, collage.hearing(2).hearing(-1).heard)
        assertArrayEquals("it goes with its picture", byteArrayOf(2), collage.hearing(2).swapped(0, 2).heard)
    }

    @Test
    fun aShapeIsAsWideAsTallInTheMiddleOfItsPlace() {
        val collage = collage(2).copy(gapPct = 0, edgePct = 0, shape = StickerCut.FrameShape.HEART, borderPct = 10)
        // Half of the sticker, less a border on each side.
        assertEquals(listOf(Place(51.2f, 307.2f, 409.6f, 409.6f), Place(563.2f, 307.2f, 409.6f, 409.6f)), collage.places)
        assertEquals("also where the shape is not", 0, collage.cellAt(5f, 5f))
    }

    @Test
    fun aFileHasAllOfIt() {
        val sound = byteArrayOf(9, 8, 7)
        val collage = collage(3).with(1) { copy(x = 0.25f, y = 1f, zoom = 2f, sound = sound, isHeard = true) }.copy(
            grid = Grid.of(3)[3], format = Format.TALL, gapPct = 5, edgePct = 0, roundPct = 50, color = 0,
            shape = StickerCut.FrameShape.HEART, borderPct = 7, borderColor = 5
        )
        val file = ByteArrayOutputStream().also(collage::write).toByteArray()
        val read = Collage.read(ByteArrayInputStream(file))
        for ((before, after) in collage.cells zip read.cells) {
            assertArrayEquals(before.picture.file, after.picture.file)
            assertArrayEquals(before.sound, after.sound)
            assertEquals(before, after.copy(picture = before.picture, sound = before.sound))
        }
        assertEquals(collage, read.copy(cells = collage.cells))
    }

    @Test
    fun aFileOfBeforeShapesAndSoundsIsStillRead() {
        val cell = "{\"x\":0.5,\"y\":0.25,\"zoom\":2}"
        val file = ByteArrayOutputStream()
        DataOutputStream(file).run {
            writeUTF(
                "{\"counts\":[1,1],\"areColumns\":true,\"format\":\"WIDE\",\"gapPct\":3,\"edgePct\":1,\"roundPct\":10,\"color\":7,\"cells\":[$cell,$cell]}"
            )
            repeat(2) {
                writeInt(2)
                write(byteArrayOf(4, it.toByte()))
            }
        }
        val read = Collage.read(ByteArrayInputStream(file.toByteArray()))
        assertArrayEquals(byteArrayOf(4, 1), read.cells[1].picture.file)
        assertEquals(List(2) { Cell(read.cells[it].picture, 0.5f, 0.25f, 2f) }, read.cells)
        assertEquals(Collage(read.cells, Grid(listOf(1, 1), areColumns = true), Format.WIDE, 3, 1, 10, 7), read)
    }
}
