package app.ajimi.data.sync

import app.ajimi.sync.Sha256
import app.ajimi.sync.folder.FolderSyncBackend
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

class IndexedFileStoreTest {

    /** Un fournisseur en mémoire qui compte ses requêtes, et qui peut refuser une écriture. */
    private class MemoryTree : DocumentTree {
        val docs = LinkedHashMap<String, TreeDocument>()
        val parents = HashMap<String, String>()
        val contents = HashMap<String, ByteArray>()
        var listings = 0
        var requests = 0
        var refuseWrites = false
        private var next = 0

        override val rootId = "root"

        override fun children(dirId: String): List<TreeDocument> {
            listings++
            requests++
            return docs.values.filter { parents[it.id] == dirId }.map { it.copy(size = contents[it.id]?.size?.toLong() ?: 0) }
        }

        override fun create(parentId: String, name: String, directory: Boolean): TreeDocument {
            requests++
            return TreeDocument("d${next++}", name, directory).also {
                docs[it.id] = it
                parents[it.id] = parentId
            }
        }

        override fun rename(document: TreeDocument, name: String): TreeDocument {
            requests++
            // Comme certains fournisseurs : un nouvel identifiant.
            val renamed = TreeDocument("d${next++}", name, document.directory)
            docs.remove(document.id)
            docs[renamed.id] = renamed
            parents[renamed.id] = parents.remove(document.id)!!
            contents.remove(document.id)?.let { contents[renamed.id] = it }
            return renamed
        }

        override fun delete(id: String) {
            requests++
            docs.remove(id) ?: throw IOException("Déjà supprimé")
            contents.remove(id)
        }

        override fun open(id: String): InputStream {
            requests++
            return ByteArrayInputStream(contents.getValue(id))
        }

        override fun overwrite(id: String): OutputStream {
            requests++
            if (refuseWrites) throw IOException("Disque plein")
            return object : ByteArrayOutputStream() {
                override fun close() {
                    contents[id] = toByteArray()
                }
            }
        }

        fun names(dirId: String) = docs.values.filter { parents[it.id] == dirId }.map { it.name }
    }

    private val tree = MemoryTree()
    private val store = IndexedFileStore(tree)

    @Test
    fun `writes, replaces, reads, lists and deletes like a folder`() = runBlocking {
        store.write(listOf("a", "b", "x.bin"), byteArrayOf(1))
        store.write(listOf("a", "b", "x.bin"), byteArrayOf(2, 3))
        assertArrayEquals(byteArrayOf(2, 3), store.read(listOf("a", "b", "x.bin"), 10))
        assertEquals(listOf("x.bin"), store.list(listOf("a", "b")))
        assertTrue(store.exists(listOf("a", "b")))
        assertNull(store.read(listOf("a", "b"), 10))
        assertNull(store.read(listOf("a", "z.bin"), 10))
        assertEquals(emptyList<String>(), store.list(listOf("nope")))

        store.delete(listOf("a", "b", "x.bin"))
        store.delete(listOf("a", "b", "x.bin"))
        assertFalse(store.exists(listOf("a", "b", "x.bin")))

        // Le fournisseur a bien le même état, relu par un store neuf.
        val fresh = IndexedFileStore(tree)
        assertEquals(listOf("a"), fresh.list(emptyList()))
        assertEquals(emptyList<String>(), fresh.list(listOf("a", "b")))
        assertEquals(1, tree.docs.values.count { it.name == "b" })
    }

    @Test
    fun `a file at the top level is written and deleted`() = runBlocking {
        store.write(listOf("top.bin"), byteArrayOf(9))
        assertEquals(listOf("top.bin"), IndexedFileStore(tree).list(emptyList()))
        store.delete(listOf("top.bin"))
        assertEquals(emptyList<String>(), tree.names("root"))
    }

    @Test(expected = IOException::class)
    fun `a file bigger than allowed is refused`(): Unit = runBlocking {
        store.write(listOf("big.bin"), ByteArray(20))
        IndexedFileStore(tree).read(listOf("big.bin"), 10)
    }

    @Test
    fun `a failed write is reread from the provider`() = runBlocking {
        store.write(listOf("p", "x.bin"), byteArrayOf(1))
        tree.refuseWrites = true
        runCatching { store.write(listOf("p", "x.bin"), byteArrayOf(2)) }
        tree.refuseWrites = false
        val before = tree.listings
        store.write(listOf("p", "x.bin"), byteArrayOf(3))
        assertEquals(before + 1, tree.listings)
        // Le fichier caché laissé par l'échec est remplacé, pas multiplié.
        assertEquals(listOf("x.bin"), tree.names(tree.docs.values.single { it.name == "p" }.id).sorted())
        assertArrayEquals(byteArrayOf(3), IndexedFileStore(tree).read(listOf("p", "x.bin"), 10))
    }

    @Test
    fun `of two files with the same name, the first one is used`() = runBlocking {
        val first = tree.create("root", "twin.bin", directory = false)
        tree.overwrite(first.id).use { it.write(byteArrayOf(1)) }
        val second = tree.create("root", "twin.bin", directory = false)
        tree.overwrite(second.id).use { it.write(byteArrayOf(2)) }
        assertArrayEquals(byteArrayOf(1), store.read(listOf("twin.bin"), 10))
    }

    @Test
    fun `a pass over hundreds of photos reads each folder once`() = runBlocking {
        val seed = FolderSyncBackend(IndexedFileStore(tree), NOTEBOOK)
        repeat(500) { seed.putPhoto(hash(photo(it)), photo(it)) }

        // Une passe : la liste, 50 envois, 50 lectures, 10 suppressions.
        tree.listings = 0
        tree.requests = 0
        val pass = FolderSyncBackend(IndexedFileStore(tree), NOTEBOOK)
        assertEquals(500, pass.photos().size)
        repeat(50) { pass.putPhoto(hash(photo(1000 + it)), photo(1000 + it)) }
        repeat(50) { assertArrayEquals(photo(it), pass.getPhoto(hash(photo(it)))) }
        repeat(10) { pass.deletePhoto(hash(photo(it))) }
        assertEquals(540, pass.photos().size)

        // Racine, carnet, photos : chaque dossier lu une fois, quel que soit le nombre de fichiers.
        assertTrue("${tree.listings} lectures de dossier", tree.listings <= 4)
        assertTrue("${tree.requests} requêtes", tree.requests < 500)
    }

    private fun photo(n: Int) = "photo $n".toByteArray()

    private fun hash(bytes: ByteArray) = Sha256.of(bytes)

    private companion object {
        const val NOTEBOOK = "01a282c4-0000-7000-8000-000000000000"
    }
}
