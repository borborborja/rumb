package cat.rumb.wear

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cat.rumb.app.viewer.audio.AnnounceLang
import cat.rumb.app.viewer.audio.turnAround
import cat.rumb.wear.data.Delivery
import cat.rumb.wear.data.Fix
import cat.rumb.wear.data.Outing
import cat.rumb.wear.data.Profile
import cat.rumb.wear.data.Stage
import cat.rumb.wear.data.WatchDatabase
import cat.rumb.wearlink.Sample
import cat.rumb.wearlink.Transfer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WatchDatabaseTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, WatchDatabase::class.java).build()
    private val dao = db.workouts()
    private val workout = Outing(
        UUID.randomUUID().toString(), "Rumb", "run", 12000, Profile.defaults("run").encode(),
    )
    private val route = Transfer(
        UUID.randomUUID().toString(), "Girona", listOf(Sample(42.0, 2.8), Sample(42.001, 2.8)), routeId = 8,
    )

    @After fun close() = db.close()

    @Test fun travelInstructionsUseTheChosenVoiceLocale() {
        fun voice(language: AnnounceLang) = context.createConfigurationContext(
            android.content.res.Configuration(context.resources.configuration).apply { setLocale(language.locale) },
        )
        assertEquals("Da la vuelta", voice(AnnounceLang.ES).turnAround(0))
        assertEquals("Dentro de 50 metros, da la vuelta", voice(AnnounceLang.ES).turnAround(50))
        assertEquals("Turn around in 1 meter", voice(AnnounceLang.EN).turnAround(1))
        for (language in AnnounceLang.entries) assertTrue(voice(language).turnAround(45).contains("45"))
    }

    @Test fun onlyOneOpenWorkoutAndAtomicCheckpoints() = runBlocking {
        dao.start(workout)
        assertTrue(runCatching { dao.start(workout.copy(id = "2")) }.isFailure)
        val fix = Fix(workout.id, 0, 42.0, 2.8, 50.0, 13000, 127, 2.0, false)
        val paused = workout.copy(stage = Stage.PAUSED, count = 1, elapsedMs = 1000)
        dao.checkpoint(paused, listOf(fix))
        assertTrue(runCatching { dao.checkpoint(paused.copy(count = 2), listOf(fix.copy(seq = 1), fix)) }.isFailure)
        assertEquals(paused, dao.active())
        assertEquals(listOf(fix), dao.points(workout.id))
        dao.delete(workout.id)
        assertTrue(dao.points(workout.id).isEmpty())
        assertNull(dao.active())
    }

    @Test fun interruptedSendSurvivesSavingButManualAndQueuedCopiesAreLeftAlone() = runBlocking {
        dao.insert(workout.saved())
        val automatic = workout.copy(id = "automatic", profile = Profile.defaults("run").copy(autoSend = true).encode())
        dao.insert(automatic.saved())
        assertEquals(listOf(automatic.id), dao.pendingSends())
        dao.setDelivery(automatic.id, Delivery.QUEUED)
        assertTrue(dao.pendingSends().isEmpty())
        dao.setDelivery(workout.id, Delivery.SENDING)
        assertEquals(listOf(workout.id), dao.pendingSends())
        dao.setDelivery(workout.id, Delivery.SENT)
        assertTrue(dao.pendingSends().isEmpty())
    }

    @Test fun onlyAPhoneReceiptMarksDeliveryAndCannotRegress() = runBlocking {
        dao.insert(workout.copy(stage = Stage.SAVED))
        dao.setDelivery(workout.id, Delivery.QUEUED)
        assertEquals(Delivery.QUEUED, dao.get(workout.id)?.delivery)
        dao.setDelivery(workout.id, Delivery.SENT)
        dao.setDelivery(workout.id, Delivery.QUEUED)
        dao.setDelivery(workout.id, Delivery.FAILED)
        assertEquals(Delivery.SENT, dao.get(workout.id)?.delivery)
    }

    @Test fun repeatedRoutesReplaceOnlyUnusedCopies() = runBlocking {
        dao.importRoute(route)
        dao.importRoute(route)
        assertEquals(1, dao.observe().first().size)
        assertEquals(2, dao.points(route.id).size)
        val revision = route.copy(id = UUID.randomUUID().toString())
        dao.importRoute(revision)
        assertNull(dao.get(route.id))
        dao.start(workout.copy(route = revision.id))
        dao.importRoute(route)
        assertEquals(2, dao.points(revision.id).size)
        assertEquals(2, dao.points(route.id).size)
    }
}
