package app.gamenative.ui.model

import android.os.Bundle
import android.os.SystemClock
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import app.gamenative.data.LibraryItem
import app.gamenative.data.SteamApp
import app.gamenative.db.PluviaDatabase
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Cold means the Room database was closed and is reopened for the first observation. */
class SteamCardAndroidTest {
    @Test fun switchCardsAfterReopeningDatabase() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = "card-test-" + UUID.randomUUID()
        fun open() = Room.databaseBuilder(context, PluviaDatabase::class.java, name).build()
        val ids = (900001..900050).toList()
        try {
            val seed = open()
            try {
                runBlocking { seed.steamAppDao().insertAll(ids.map { SteamApp(it, name = "Test $it") }) }
            } finally { seed.close() }
            val database = open()
            try {
                val model = SteamCardViewModel(database.steamAppDao(), database.appInfoDao(), database.downloadingAppInfoDao())
                val times = runBlocking {
                    ids.map { id ->
                        val item = LibraryItem(appId = "STEAM_$id", name = "Test $id")
                        val start = SystemClock.elapsedRealtimeNanos()
                        val card = model.card(item).first()
                        val micros = (SystemClock.elapsedRealtimeNanos() - start) / 1000
                        assertEquals(id, card?.app?.id)
                        micros
                    }
                }
                val warm = times.drop(1).sorted()
                instrumentation.sendStatus(2, Bundle().apply {
                    putString("card_timings_us", "first=" + times.first() + " median=" + warm[24] + " p95=" + warm[46])
                })
            } finally { database.close() }
        } finally { context.deleteDatabase(name) }
    }
}
