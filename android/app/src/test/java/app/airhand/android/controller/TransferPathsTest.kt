package app.airhand.android.controller

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferPathsTest {
    @Test
    fun rejectsTraversalAbsoluteAndUnsafePathComponents() {
        for (name in listOf("", ".", "..", "/tmp", "x/y", "x\\y", "x\u0000y", "x\ny")) {
            assertFalse(name, TransferPaths.validPart(name))
        }
        assertTrue(TransferPaths.validPart("文档.pdf"))
        assertFalse(TransferPaths.validPart("文".repeat(86)))
        assertFalse(TransferPaths.valid(List(65) { "x" }))
    }

    @Test
    fun relativeListingsCannotEscapeTheirOfferedDirectory() {
        assertEquals(listOf("offer", "sub", "a.txt"),
            TransferPaths.child(listOf("offer", "sub"), listOf("a.txt"), immediate = true))
        assertNull(TransferPaths.child(listOf("offer"), listOf("..", "private.txt"), immediate = false))
        assertNull(TransferPaths.child(listOf("offer"), listOf("sub", "a.txt"), immediate = true))
        assertEquals(listOf("offer", "sub", "a.txt"),
            TransferPaths.child(listOf("offer"), listOf("sub", "a.txt"), immediate = false))
        assertEquals(TransferPaths.destinationKey(listOf("A.TXT")), TransferPaths.destinationKey(listOf("a.txt")))
    }

    @Test
    fun collisionNamesKeepTheExtensionAndRemainSafe() {
        assertEquals("a.txt", TransferPaths.numberedName("a.txt", 0))
        assertEquals("a (2).txt", TransferPaths.numberedName("a.txt", 1))
        assertEquals(".env (3)", TransferPaths.numberedName(".env", 2))
        assertTrue(TransferPaths.validPart(TransferPaths.numberedName("a".repeat(255), 1)))
    }

    @Test
    fun remoteEntriesRequireValidUniquePathsAndNonNegativeSizes() {
        fun entry(path: List<String>, size: Long = 12) = JSONObject()
            .put("path", JSONArray(path)).put("size", size).put("kind", "file")
        val valid = MobileFileTransfers.entries(JSONArray().put(entry(listOf("doc.txt"))), listOf("offered"))
        assertEquals(listOf("offered", "doc.txt"), valid.single().path)
        assertEquals(12L, valid.single().size)
        for (bad in listOf(
            JSONArray().put(entry(listOf("..", "secret"))),
            JSONArray().put(entry(listOf("a"), -1)),
            JSONArray().put(entry(listOf("a"))).put(entry(listOf("a"))),
        )) {
            assertTrue(runCatching { MobileFileTransfers.entries(bad) }.isFailure)
        }
    }
}
