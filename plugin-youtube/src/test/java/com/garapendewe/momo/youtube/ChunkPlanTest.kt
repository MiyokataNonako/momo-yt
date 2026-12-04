package com.garapendewe.momo.youtube

import org.junit.Assert.assertEquals
import org.junit.Test

class ChunkPlanTest {

    private val mb = 1024L * 1024L

    @Test
    fun `an open-ended read asks for one chunk at a time`() {
        assertEquals(mb, ChunkPlan.next(position = 0, end = -1, chunk = mb))
        assertEquals(mb, ChunkPlan.next(position = 5 * mb, end = -1, chunk = mb))
    }

    @Test
    fun `the last piece is cut to what is left`() {
        assertEquals(300L, ChunkPlan.next(position = 3 * mb, end = 3 * mb + 300, chunk = mb))
    }

    @Test
    fun `at the end there is nothing more to ask for`() {
        assertEquals(0L, ChunkPlan.next(position = 4 * mb, end = 4 * mb, chunk = mb))
        assertEquals(0L, ChunkPlan.next(position = 5 * mb, end = 4 * mb, chunk = mb))
    }

    @Test
    fun `the whole size is read from the server's Content-Range`() {
        assertEquals(123456L, ChunkPlan.total("bytes 0-1048575/123456"))
        assertEquals(99L, ChunkPlan.total("bytes 10-20/99"))
    }

    @Test
    fun `a Content-Range that does not say the size gives none`() {
        assertEquals(-1L, ChunkPlan.total("bytes 0-10/*"))
        assertEquals(-1L, ChunkPlan.total(null))
        assertEquals(-1L, ChunkPlan.total("garbage"))
    }
}
