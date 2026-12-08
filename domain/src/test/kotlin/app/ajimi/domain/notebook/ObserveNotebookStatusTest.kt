package app.ajimi.domain.notebook

import app.ajimi.domain.meta.AppMetaRepository
import app.ajimi.domain.meta.MetaKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ObserveNotebookStatusTest {

    private class FakeMeta : AppMetaRepository {
        val values = MutableStateFlow<Map<MetaKey, String>>(emptyMap())
        override fun observe(key: MetaKey): Flow<String?> = values.map { it[key] }
        override suspend fun set(key: MetaKey, value: String?) {
            values.value = if (value == null) values.value - key else values.value + (key to value)
        }
    }

    @Test
    fun `not configured when nothing is stored`() = runTest {
        val status = ObserveNotebookStatus(FakeMeta())().first()
        assertEquals(NotebookStatus.NotConfigured, status)
    }

    @Test
    fun `not configured while the member is missing`() = runTest {
        val meta = FakeMeta().apply { set(MetaKey.NOTEBOOK_ID, "nb-1") }
        assertEquals(NotebookStatus.NotConfigured, ObserveNotebookStatus(meta)().first())
    }

    @Test
    fun `blank values count as missing`() = runTest {
        val meta = FakeMeta().apply {
            set(MetaKey.NOTEBOOK_ID, "nb-1")
            set(MetaKey.MEMBER_ID, "  ")
        }
        assertEquals(NotebookStatus.NotConfigured, ObserveNotebookStatus(meta)().first())
    }

    @Test
    fun `configured once notebook and member are known`() = runTest {
        val meta = FakeMeta().apply {
            set(MetaKey.NOTEBOOK_ID, "nb-1")
            set(MetaKey.MEMBER_ID, "member-1")
        }
        assertEquals(
            NotebookStatus.Configured(notebookId = "nb-1", memberId = "member-1"),
            ObserveNotebookStatus(meta)().first(),
        )
    }
}
