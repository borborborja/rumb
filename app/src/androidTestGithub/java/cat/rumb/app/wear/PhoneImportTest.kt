package cat.rumb.app.wear

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cat.rumb.app.data.gpx.Gpx
import cat.rumb.app.data.tracks.LapKind
import cat.rumb.app.data.tracks.LapRange
import cat.rumb.app.data.tracks.Laps
import cat.rumb.app.data.tracks.RecordedMetrics
import cat.rumb.app.data.tracks.RumbDatabase
import cat.rumb.app.data.tracks.TrackKind
import cat.rumb.app.data.tracks.TrackSource
import cat.rumb.wearlink.Sample
import cat.rumb.wearlink.Transfer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
class PhoneImportTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, RumbDatabase::class.java).build()
    private val dao = db.followTrackDao()

    @After fun close() = db.close()

    private fun workout(count: Int): Transfer {
        val start = 1_780_000_000_000L
        return Transfer(
            UUID.randomUUID().toString(), "Girona 🏃 & riu",
            List(count) { i ->
                Sample(41.9 + i * 0.00001, 2.8, 75.0, start + i * 1000L, 120 + i % 20, i == count / 2)
            },
            "run", start, count * 1000L, count * 1.1, 50.0,
            listOf(LapRange(1, 0, count / 2, LapKind.LAP), LapRange(2, count / 2, count, LapKind.LAP)), 42,
            RecordedMetrics(count * 900L, 7.0, 3.5, 135, 170),
        )
    }

    @Test fun upgradingLegacyTracksKeepsTheirGpxAndExistingTransferReceipts() = runBlocking {
        // Only the two tables touched by these migrations need an older schema in this private
        // in-memory database. Existing DAO reads also check the final column names and converters.
        val sqlite = db.openHelper.writableDatabase
        sqlite.execSQL("DROP TABLE wear_receipts")
        sqlite.execSQL("DROP TABLE follow_tracks")
        sqlite.execSQL(
            """CREATE TABLE follow_tracks (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, collection TEXT NOT NULL,
                source TEXT NOT NULL, distance_meters REAL NOT NULL, point_count INTEGER NOT NULL,
                created_at INTEGER NOT NULL, gpx TEXT NOT NULL, remote_id INTEGER, kind TEXT NOT NULL,
                activity_type TEXT, municipality TEXT, ascent_m REAL NOT NULL, start_lat REAL, start_lon REAL,
                meta_done INTEGER NOT NULL, is_competition INTEGER NOT NULL, competition_ref_id INTEGER,
                duration_ms INTEGER, archived INTEGER NOT NULL, competition_archived INTEGER NOT NULL, laps TEXT,
                followed_route_id INTEGER
            )""",
        )
        sqlite.execSQL(
            """INSERT INTO follow_tracks (id, name, collection, source, distance_meters, point_count, created_at,
                gpx, kind, ascent_m, meta_done, is_competition, archived, competition_archived)
                VALUES (8, 'Girona', 'General', 'RECORDED', 50.3, 10, 100000, '<gpx/>', 'TRAINING', 3.2, 1, 0, 0, 0)""",
        )
        RumbDatabase.MIGRATION_12_13.migrate(sqlite)
        val previous = UUID.randomUUID().toString()
        sqlite.execSQL("INSERT INTO wear_receipts VALUES (?, 8)", arrayOf(previous))
        RumbDatabase.MIGRATION_13_14.migrate(sqlite)
        val legacy = requireNotNull(dao.getById(8))
        assertEquals("Girona", legacy.name)
        assertEquals("<gpx/>", legacy.gpx)
        assertNull(legacy.recordedMetrics)
        assertEquals(8L, dao.receivedTrack(previous))
        val current = workout(40)
        val id = importWorkout(db, current)
        assertEquals(current.metrics, dao.getById(id)?.recordedMetrics)
        assertEquals(legacy, dao.getById(8))
    }

    @Test fun concurrentRetriesAndUserDeletionAreIdempotent() = runBlocking {
        val track = workout(40)
        val ids = List(3) { async(Dispatchers.IO) { importWorkout(db, track) } }.awaitAll()
        assertEquals(1, ids.distinct().size)
        assertEquals(1, dao.observeSummaries().first().size)
        val id = ids.first()
        assertEquals(id, dao.receivedTrack(track.id))
        dao.delete(id)
        assertEquals(id, importWorkout(db, track))
        assertTrue(dao.observeSummaries().first().isEmpty())
    }

    @Test fun largeTrainingSurvivesCursorWindowAndGpxRoundTrip() = runBlocking {
        val track = workout(25_000)
        val id = importWorkout(db, Transfer.decode(track.encode().inputStream()))
        val row = requireNotNull(dao.getById(id))
        assertTrue(row.gpx.length > 2_000_000)
        assertEquals(TrackKind.TRAINING, row.kind)
        assertEquals(TrackSource.RECORDED, row.source)
        assertEquals(track.startedAt, row.createdAt)
        assertEquals(track.activeMs, row.durationMs)
        assertEquals(track.distanceM, row.distanceMeters, 0.01)
        assertEquals(track.ascentM, row.ascentM, 0.01)
        assertEquals(track.routeId, row.followedRouteId)
        assertEquals(track.metrics, row.recordedMetrics)
        assertEquals(track.laps, Laps.decode(row.laps))
        val decoded = Gpx.read(row.gpx.byteInputStream())
        assertEquals(track.title, decoded.name)
        assertEquals(track.samples.size, decoded.points.size)
        assertEquals(1, decoded.points.count { it.segmentStart })
        assertTrue(decoded.points[12_500].segmentStart)
        assertEquals(139.0, requireNotNull(decoded.points.last().heartRate), 0.0)
        assertEquals(track.samples.last().timeMs, decoded.points.last().time?.toEpochMilli())
        val summary = dao.observeSummaries().first().single()
        assertTrue(summary.gpx.isEmpty())
        assertEquals(row.recordedMetrics, summary.recordedMetrics)
    }
}
