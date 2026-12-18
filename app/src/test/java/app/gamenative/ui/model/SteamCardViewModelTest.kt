package app.gamenative.ui.model

import app.gamenative.data.SteamApp
import app.gamenative.db.dao.SteamAppDao
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class SteamCardViewModelTest {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun rapidSelectionDropsSlowCardAndDeduplicatesUpdates() = runBlocking {
        val dao = mock<SteamAppDao>()
        val firstStarted = CompletableDeferred<Thread>()
        val selected = MutableStateFlow(1)
        whenever(dao.observeApp(1)).thenReturn(flow {
            firstStarted.complete(Thread.currentThread())
            kotlinx.coroutines.awaitCancellation()
        })
        whenever(dao.observeApp(2)).thenReturn(flowOf(SteamApp(2), SteamApp(2), SteamApp(2, name = "new")))
        val model = SteamCardViewModel(dao, mock(), mock())
        val result = async { selected.flatMapLatest(model::observeApp).take(2).toList() }
        withTimeout(5000) {
            assertNotSame(Thread.currentThread(), firstStarted.await())
            selected.value = 2
            assertEquals(listOf("", "new"), result.await().map { it?.name })
        }
    }
}
