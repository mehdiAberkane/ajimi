package app.ajimi.ui.screens

import app.ajimi.domain.meta.AppMetaRepository
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.notebook.ObserveNotebookStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    private class FakeMeta : AppMetaRepository {
        val values = MutableStateFlow<Map<MetaKey, String>>(emptyMap())
        override fun observe(key: MetaKey): Flow<String?> = values.map { it[key] }
        override suspend fun set(key: MetaKey, value: String?) {
            values.value = if (value == null) values.value - key else values.value + (key to value)
        }
    }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `shows the notebook as configured once it is set up`() = runTest {
        val meta = FakeMeta()
        val viewModel = SettingsViewModel(ObserveNotebookStatus(meta))
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }

        assertFalse(viewModel.state.value.notebookConfigured)

        meta.set(MetaKey.NOTEBOOK_ID, "nb-1")
        meta.set(MetaKey.MEMBER_ID, "member-1")
        assertTrue(viewModel.state.value.notebookConfigured)

        collector.cancel()
    }
}
