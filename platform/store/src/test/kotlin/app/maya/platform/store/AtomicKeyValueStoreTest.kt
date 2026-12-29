package app.maya.platform.store

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AtomicKeyValueStoreTest {
    private fun withDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("atomic-kv-test").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun putGetAndMissing() = withDir { dir ->
        val store = AtomicKeyValueStore(dir)
        assertNull(store.get("absent"))
        store.put("greeting", "hello")
        assertEquals("hello", store.get("greeting"))
    }

    @Test fun putNullDeletesKey() = withDir { dir ->
        val store = AtomicKeyValueStore(dir)
        store.put("k", "v")
        store.put("k", null)
        assertNull(store.get("k"))
    }

    @Test fun overwriteReplacesValue() = withDir { dir ->
        val store = AtomicKeyValueStore(dir)
        store.put("k", "one")
        store.put("k", "two")
        assertEquals("two", store.get("k"))
    }

    @Test fun unsafeKeysRejected() = withDir { dir ->
        val store = AtomicKeyValueStore(dir)
        val bad = listOf("", "../x", "a/b", "a\\b", "..")
        for (k in bad) {
            var threw = false
            try { store.put(k, "v") } catch (_: IllegalArgumentException) { threw = true }
            assertTrue("key '$k' should be rejected", threw)
        }
        assertTrue(dir.listFiles()!!.all { it.parentFile == dir })
        assertTrue(store.get("safe") == null)
    }

    @Test fun tempFileDeletedWhenMoveFailsAndTargetKeepsOldContent() = withDir { dir ->
        val target = File(dir, "value")
        target.writeText("old")
        val failMove = { _: java.nio.file.Path, _: java.nio.file.Path ->
            throw java.nio.file.AtomicMoveNotSupportedException(".tmp", target.name, "forced")
        }
        val restore = AtomicFiles.moveFile
        AtomicFiles.moveFile = failMove
        try {
            var threw = false
            try {
                AtomicFiles.writeTextAtomically(target, "new")
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                threw = true
            }
            assertTrue("move failure should propagate", threw)
            assertEquals("old", target.readText())
            val leftovers = dir.listFiles()!!.filter { it.name.startsWith(".tmp") }
            assertTrue("temp file should be deleted: $leftovers", leftovers.isEmpty())
        } finally {
            AtomicFiles.moveFile = restore
        }
    }

    @Test fun noTempFileLeftAfterPut() = withDir { dir ->
        val store = AtomicKeyValueStore(dir)
        store.put("k", "v")
        val files = dir.listFiles()!!.map { it.name }
        assertTrue("no temp files expected: $files", files.none { it.startsWith(".tmp") })
    }

    @Test fun directoryCreatedWhenMissing() = withDir { dir ->
        val nested = File(dir, "a/b/c")
        assertFalse(nested.exists())
        val store = AtomicKeyValueStore(nested)
        store.put("k", "v")
        assertEquals("v", store.get("k"))
        assertTrue(nested.isDirectory)
    }

    @Test fun concurrentPutGetNeverTorn() = withDir { dir ->
        val store = AtomicKeyValueStore(dir)
        val values = (0 until 8).map { "value-$it-${"x".repeat(2000)}" }.toSet()
        val pool = Executors.newFixedThreadPool(8)
        val barrier = CyclicBarrier(8)
        val errors = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
        val futures = (0 until 8).map { t ->
            pool.submit {
                try {
                    barrier.await(5, TimeUnit.SECONDS)
                    repeat(200) { i ->
                        if (i % 2 == 0) store.put("shared", values.elementAt((t + i) % values.size))
                        else {
                            val v = store.get("shared")
                            if (v != null && v !in values) throw AssertionError("torn value: ${v.length}")
                        }
                    }
                } catch (e: Throwable) { errors.add(e) }
            }
        }
        futures.forEach { it.get(30, TimeUnit.SECONDS) }
        pool.shutdown()
        assertTrue("errors: ${errors.toList()}", errors.isEmpty())
        assertTrue(store.get("shared") in values)
    }
}
