package net.igng.bbs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BbsReaderStoreTest {
    private class Resource : ViewModel() {
        var cleared = false
        override fun onCleared() {
            cleared = true
        }
    }

    private val entry = object : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }
    private val factory = viewModelFactory {
        initializer { Resource() }
        initializer { BbsReaderStore() }
    }

    private fun reader() = ViewModelProvider(entry, factory)[BbsReaderStore::class.java]
    private fun resource(owner: ViewModelStoreOwner) = ViewModelProvider(owner, factory)[Resource::class.java]

    @Test
    fun replacementAndCloseClearOnlyTheReader() {
        val list = resource(entry)
        val store = reader()
        val first = BbsRoute.PostDetail("post_1")
        val second = BbsRoute.PostDetail("post_2")
        store.changeSelection(null, first)
        val article = resource(store)
        assertNotSame(list, article)

        // Recreated composition and comment jumps reuse the article's state.
        assertSame(store, reader())
        store.changeSelection(first, first.copy(openComments = true, targetCommentId = "cmt_1"))
        assertSame(article, resource(reader()))

        store.changeSelection(first, second)
        assertTrue(article.cleared)
        val next = resource(store)
        assertNotSame(article, next)
        store.changeSelection(second, null)
        assertTrue(next.cleared)
        assertFalse(list.cleared)
        assertSame(list, resource(entry))
    }

    @Test
    fun poppingTheListAlsoReleasesItsOpenReader() {
        val article = resource(reader())
        entry.viewModelStore.clear()
        assertTrue(article.cleared)
    }
}
