package cat.rumb.wear.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import cat.rumb.app.data.opentracks.model.GeoPoint
import cat.rumb.app.data.tracks.ActivityTypes
import cat.rumb.wear.R
import cat.rumb.wear.data.Delivery
import cat.rumb.wear.data.Outing
import cat.rumb.wear.data.Profile
import cat.rumb.wear.data.Profiles
import cat.rumb.wear.data.Stage
import cat.rumb.wear.data.WatchDatabase
import cat.rumb.wear.map.WatchMaps
import cat.rumb.wear.recording.Recorder
import cat.rumb.wear.recording.Breadcrumb
import cat.rumb.wear.sync.SendWorker
import cat.rumb.wear.sync.WatchReceiveWorker
import cat.rumb.wearlink.Channel
import cat.rumb.wearlink.WearLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Page {
    HOME, SPORTS, SETTINGS, SCREENS, PAGE, FIELDS, ALERTS, SPOKEN, RECORD, RESET,
    HISTORY, ROUTES, DETAIL, DELETE, CHOICE, GPS, PULSE, MAPS,
}

enum class Option { LAPS, DISTANCE, TIME, DEVIATION, LANGUAGE }

class WatchModel(private val app: Application, private val state: SavedStateHandle) : AndroidViewModel(app) {
    private val dao = WatchDatabase.get(app).workouts()
    val library = dao.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    private val profiles = Profiles(app)
    val maps = WatchMaps.get(app)
    var profile by mutableStateOf(profiles.load(profiles.selected))
        private set
    var page by mutableStateOf(Page.HOME)
        private set
    var pageIndex by mutableIntStateOf(0)
    var slot by mutableIntStateOf(0)
    var option by mutableStateOf(Option.LAPS)
    var detailId by mutableStateOf<String?>(null)
        private set
    var routeId by mutableStateOf(state.get<String>("course"))
        private set
    var resolving by mutableStateOf(false)
        private set
    private val stack = mutableListOf<Page>()

    init {
        viewModelScope.launch { maps.load() }
        viewModelScope.launch(Dispatchers.IO) {
            // A process kill after Room commits but before WorkManager enqueues must not lose a send.
            dao.pendingSends().forEach { SendWorker.queue(app, it) }
            WearLink.recover(app, WatchReceiveWorker::class.java, Channel.ROUTE, Channel.RECEIPT, Channel.MAP)
        }
    }

    fun move(destination: Page) {
        if (destination == page) return
        stack.add(page)
        page = destination
    }

    fun home() {
        stack.clear()
        page = Page.HOME
    }

    fun back() {
        page = stack.removeLastOrNull() ?: Page.HOME
    }

    fun update(value: Profile) {
        profiles.save(value)
        profile = value
    }

    fun selectSport(sport: String) {
        update(profiles.load(sport))
        back()
    }

    fun detail(id: String) {
        detailId = id
        move(Page.DETAIL)
    }

    fun showSaved(id: String) {
        follow(null)
        move(Page.HISTORY)
        detail(id)
        Recorder.saved.value = null
    }

    fun follow(entry: Outing?) {
        routeId = entry?.id
        state["course"] = routeId
        if (entry?.sport in ActivityTypes.PREDEFINED) update(profiles.load(requireNotNull(entry).sport))
        home()
    }

    fun choose(value: Option) {
        option = value
        move(Page.CHOICE)
    }

    fun send(id: String) = resolve {
        dao.setDelivery(id, Delivery.SENDING)
        SendWorker.queue(app, id, retry = true)
    }

    fun remove(entry: Outing) = resolve {
        if (entry.stage != Stage.ROUTE && entry.stage != Stage.SAVED) return@resolve
        if (dao.active()?.route == entry.id) return@resolve
        SendWorker.cancel(app, entry.id)
        dao.delete(entry.id)
        if (entry.id == routeId) follow(null)
        else {
            home()
            move(if (entry.stage == Stage.ROUTE) Page.ROUTES else Page.HISTORY)
        }
    }

    /** Interrupted recordings can be saved or discarded even without new sensor permissions. */
    fun resolveInterrupted(entry: Outing, save: Boolean) = resolve {
        if (Recorder.live.value != null || Recorder.opening.value) return@resolve
        val current = dao.active()?.takeIf { it.id == entry.id } ?: return@resolve
        if (save && current.count >= 2) {
            val saved = current.saved()
            dao.update(saved)
            Recorder.saved.value = saved.id
            if (saved.delivery == Delivery.SENDING) SendWorker.queue(app, saved.id)
        } else if (!save) {
            dao.delete(current.id)
            follow(null)
        }
    }

    private fun resolve(block: suspend () -> Unit) {
        if (resolving) return
        resolving = true
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Recorder.error.value = R.string.record_failed
            } finally {
                resolving = false
            }
        }
    }

    /** A few hundred points are sufficient to render the full course on a watch face. */
    suspend fun preview(entry: Outing): List<Breadcrumb> = withContext(Dispatchers.Default) {
        val points = dao.points(entry.id)
        val step = (points.size / 500).coerceAtLeast(1)
        points.mapIndexedNotNull { i, p ->
            if (i % step == 0 || i == points.lastIndex || p.newSegment) Breadcrumb(GeoPoint(p.lat, p.lon), p.newSegment) else null
        }
    }
}
