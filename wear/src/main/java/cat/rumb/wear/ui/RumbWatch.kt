package cat.rumb.wear.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.wear.compose.foundation.BasicSwipeToDismissBox
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.Text
import cat.rumb.wear.R
import cat.rumb.wear.data.Outing
import cat.rumb.wear.data.Profile
import cat.rumb.wear.data.Stage
import cat.rumb.wear.data.clock
import cat.rumb.wear.data.duration
import cat.rumb.wear.data.km
import cat.rumb.wear.data.sportLabel
import cat.rumb.wear.recording.Access
import cat.rumb.wear.recording.Command
import cat.rumb.wear.recording.Recorder
import kotlinx.coroutines.delay

@Composable
fun RumbWatch(ambient: Boolean, minute: Long, model: WatchModel = viewModel()) {
    val activeState = rememberSaveableStateHolder()
    // Don't animate or invalidate the face at sensor frequency in low-power mode.
    if (ambient) {
        var snapshot by remember { mutableStateOf<Outing?>(null) }
        LaunchedEffect(minute) { snapshot = Recorder.live.value?.readings?.outing }
        Ambient(minute, snapshot)
    } else {
        // Keep the selected metrics page and scroll position across wrist-down transitions.
        activeState.SaveableStateProvider("interactive") { InteractiveWatch(model) }
    }
}

@Composable
private fun InteractiveWatch(model: WatchModel) {
    val context = LocalContext.current
    val library by model.library.collectAsStateWithLifecycle()
    val live by Recorder.live.collectAsStateWithLifecycle()
    val starting by Recorder.opening.collectAsStateWithLifecycle()
    val saved by Recorder.saved.collectAsStateWithLifecycle()
    val error by Recorder.error.collectAsStateWithLifecycle()
    val items = library.orEmpty()
    val interrupted = items.firstOrNull { it.stage == Stage.RECORDING || it.stage == Stage.PAUSED }
    val workoutProfile = remember(interrupted?.id, model.profile) {
        interrupted?.let { Profile.decode(it.sport, it.profile) } ?: model.profile
    }
    var recovering by rememberSaveable { mutableStateOf(false) }
    var waiting by rememberSaveable { mutableStateOf(false) }
    val start: () -> Unit = {
        waiting = false
        model.home()
        Recorder.send(
            context, if (recovering) Command.RECOVER else Command.START,
            if (recovering) null else model.routeId, workoutProfile,
        )
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        waiting = false
        when {
            !Access.gps(context) || !Access.locationEnabled(context) -> model.move(Page.GPS)
            workoutProfile.heartRate && !Access.pulse(context) -> model.move(Page.PULSE)
            else -> start()
        }
    }
    val request: () -> Unit = {
        if (!waiting && !starting) {
            recovering = interrupted != null
            val needed = buildList {
                if (!Access.gps(context)) {
                    add(Manifest.permission.ACCESS_COARSE_LOCATION)
                    add(Manifest.permission.ACCESS_FINE_LOCATION)
                }
                if (workoutProfile.heartRate && !Access.pulse(context)) add(Access.pulsePermission)
                if (Build.VERSION.SDK_INT >= 33 && !Access.granted(context, Manifest.permission.POST_NOTIFICATIONS)) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            when {
                needed.isNotEmpty() -> {
                    waiting = true
                    permissions.launch(needed.toTypedArray())
                }
                !Access.locationEnabled(context) -> model.move(Page.GPS)
                else -> start()
            }
        }
    }
    LaunchedEffect(saved, library) {
        saved?.takeIf { id -> items.any { it.id == id && it.stage == Stage.SAVED } }?.let(model::showSaved)
    }
    val stateHolder = rememberSaveableStateHolder()
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        val message = error
        val current = live
        when {
            message != null -> {
                BackHandler { Recorder.error.value = null }
                WatchList {
                    item { Heading(stringResource(message), Sun) }
                    if (message == R.string.gps_required || message == R.string.record_failed) item {
                        Action(stringResource(R.string.settings), Icons.Default.Settings) { openSettings(context) }
                    }
                    item { Action(stringResource(R.string.back)) { Recorder.error.value = null } }
                }
            }
            current != null -> WorkoutScreen(current, model)
            library == null || waiting || starting || model.resolving || saved != null ->
                CircularProgressIndicator(modifier = Modifier.size(42.dp))
            model.page == Page.GPS || model.page == Page.PULSE -> {
                BackHandler { model.home() }
                WatchList(back = model::home) {
                    val gps = model.page == Page.GPS
                    item { Heading(stringResource(if (gps) R.string.gps_required else R.string.no_pulse), Sun) }
                    if (gps && !Access.gps(context)) item { Note(stringResource(R.string.permission)) }
                    if (!gps) item {
                        Action(stringResource(R.string.continue_anyway), background = Mint, onClick = start)
                    }
                    item { Action(stringResource(R.string.retry), onClick = request) }
                    item {
                        Action(stringResource(R.string.settings), Icons.Default.Settings) { openSettings(context) }
                    }
                }
            }
            interrupted != null -> PausedScreen(
                interrupted, interrupted = true, resume = request,
                save = { model.resolveInterrupted(interrupted, true) },
                discard = { model.resolveInterrupted(interrupted, false) },
            )
            else -> {
                val page = model.page
                BackHandler(page != Page.HOME, onBack = model::back)
                BasicSwipeToDismissBox(onDismissed = model::back, userSwipeEnabled = page != Page.HOME && page != Page.MAPS) { background ->
                    if (background) {
                        Image(painterResource(R.drawable.ic_rumb), null, Modifier.align(Alignment.Center))
                    } else {
                        val key = when (page) {
                            Page.PAGE -> "page-${model.pageIndex}"
                            Page.CHOICE -> "option-${model.option}"
                            Page.HOME -> "home-${model.routeId}"
                            Page.DETAIL -> "detail-${model.detailId}"
                            else -> page.name
                        }
                        stateHolder.SaveableStateProvider(key) {
                            when (page) {
                                Page.HOME -> Home(model, items.firstOrNull { it.id == model.routeId }, request)
                                Page.MAPS -> MapsHome(model)
                                Page.HISTORY, Page.ROUTES, Page.DETAIL, Page.DELETE -> Library(model, items)
                                else -> ProfileScreen(model)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun openSettings(context: Context) {
    val intent = if (!Access.locationEnabled(context)) Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
    else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    runCatching { context.startActivity(intent) }.onFailure {
        runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }
}

@Composable
private fun Home(model: WatchModel, route: Outing?, request: () -> Unit) {
    val sport = model.profile.sport
    WatchList {
        item {
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(Unit) {
                while (true) {
                    delay(60_000 - now % 60_000)
                    now = System.currentTimeMillis()
                }
            }
            Row(
                Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(painterResource(R.drawable.ic_rumb), null, Modifier.size(21.dp))
                Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold, color = Snow, fontSize = 17.sp)
                Text(clock(now), color = Muted, fontSize = 13.sp)
            }
        }
        item {
            Action(
                stringResource(sportLabel(sport)), sportIcon(sport), detail = route?.title,
                background = Pine, tint = Mint, trailing = Icons.Default.KeyboardArrowDown,
            ) {
                model.move(Page.SPORTS)
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.weight(1f)) {
                    Action(stringResource(R.string.start), Icons.Default.PlayArrow, background = Mint, compact = true, onClick = request)
                }
                RoundAction(Icons.Default.Tune, stringResource(R.string.configure), Slate, Snow) { model.move(Page.SETTINGS) }
            }
        }
        if (route != null) item {
            Action(route.title, Icons.Default.Close, stringResource(R.string.remove)) { model.follow(null) }
        }
        item { Action(stringResource(R.string.routes), Icons.Default.Route) { model.move(Page.ROUTES) } }
        item { Action(stringResource(R.string.maps), Icons.Default.Map) { model.move(Page.MAPS) } }
        item { Action(stringResource(R.string.history), Icons.Default.History) { model.move(Page.HISTORY) } }
    }
}

@Composable
private fun Ambient(minute: Long, outing: Outing?) {
    val shift = ((minute / 60_000) % 7 - 3).toInt()
    Column(
        Modifier.fillMaxSize().background(Color.Black).offset(shift.dp, (-shift).dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Text(clock(minute), color = Color.White, fontSize = 16.sp)
        if (outing != null) {
            Text(km(outing.distanceM) + " " + stringResource(R.string.unit_km), color = Color.White, fontSize = 25.sp)
            Text(
                if (outing.stage == Stage.PAUSED) stringResource(R.string.paused) else duration(outing.elapsedMs),
                color = Color.White, fontSize = 14.sp,
            )
        }
    }
}
