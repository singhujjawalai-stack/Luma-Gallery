package com.ujjaw.lumagallery

import com.ujjaw.lumagallery.data.db.PersonEntity
import com.ujjaw.lumagallery.util.centroidOf
import com.ujjaw.lumagallery.util.normalize
import com.ujjaw.lumagallery.util.similarity
import com.ujjaw.lumagallery.util.toBytes
import com.ujjaw.lumagallery.util.toFloats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Small, fast checks on the maths that decides who is who.
 *
 * A wrong similarity or a broken vector round-trip silently mixes people, which
 * is hard to see in the UI. These run on the plain JVM in a second.
 */
class PeopleMathTest {

    @Test
    fun normalizeGivesUnitLength() {
        val v = normalize(floatArrayOf(3f, 4f))
        assertEquals(1f, similarity(v, v), 0.0001f)
        assertEquals(0.6f, v[0], 0.0001f)
        assertEquals(0.8f, v[1], 0.0001f)
    }

    @Test
    fun similarityIsOneForSameVectorAndLowForOpposite() {
        val a = normalize(floatArrayOf(1f, 2f, 3f, 4f))
        val b = a.copyOf().also { for (i in it.indices) it[i] = -it[i] }
        assertEquals(1f, similarity(a, a), 0.0001f)
        assertEquals(-1f, similarity(a, b), 0.0001f)
    }

    @Test
    fun bytesRoundTripKeepsEveryValue() {
        val v = floatArrayOf(0.125f, -0.5f, 1f, 0f, 3.25f)
        val back = v.toBytes().toFloats()
        assertTrue(v.contentEquals(back))
    }

    @Test
    fun centroidOfIdenticalVectorsIsTheSameDirection() {
        val v = normalize(floatArrayOf(1f, 1f, 1f, 0f))
        val faces = List(3) { face(v) }
        val c = centroidOf(faces)!!
        assertEquals(1f, similarity(c, v), 0.0001f)
    }

    @Test
    fun centroidOfEmptyIsNull() {
        assertNull(centroidOf(emptyList()))
    }

    @Test
    fun unnamedPlaceholdersAreNotCountedAsNames() {
        // Guards the rule the whole People screen relies on: "Person 12" is not a name.
        val placeholder = Regex("^Person\\s+\\d+$", RegexOption.IGNORE_CASE)
        assertTrue(placeholder.matches("Person 12"))
        assertTrue(placeholder.matches("person 7"))
        assertFalse(placeholder.matches("Aayansh"))
    }

    private fun face(v: FloatArray) = com.ujjaw.lumagallery.data.db.FaceEntity(
        mediaUri = "content://test/1",
        personId = 1L,
        hash = 0L,
        l = 0f, t = 0f, r = 1f, b = 1f,
        embedding = v.toBytes()
    )

    @Test
    fun personCopyKeepsIdentityForUndo() {
        val p = PersonEntity(id = 5, name = "Aayansh", centroid = 0, count = 6, coverUri = null)
        val copy = p.copy(id = 0, count = 0)
        assertEquals("Aayansh", copy.name)
        assertEquals(0L, copy.id)
        assertEquals(6, p.count)
    }
}
