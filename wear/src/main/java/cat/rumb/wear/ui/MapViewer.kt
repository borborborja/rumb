package cat.rumb.wear.ui

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import cat.rumb.app.data.opentracks.model.GeoPoint
import cat.rumb.app.data.recording.GpsSource
import cat.rumb.wear.R
import cat.rumb.wear.map.Layer
import cat.rumb.wear.map.MapViewport
import cat.rumb.wear.map.WorldPoint
import cat.rumb.wear.map.focus
import cat.rumb.wear.recording.Access
import cat.rumb.wear.recording.Readings
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun Readings.track() = MapTrack(trail, route, routeBreaks, trail.lastOrNull()?.position, bearing)

/** Browse a stored area, inspect a saved course, or follow the live GPS without leaving the workout. */
@Composable
internal fun MapViewer(
    model: WatchModel,
    live: Readings? = null,
    preview: MapTrack? = null,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val packs by model.maps.packs.collectAsStateWithLifecycle()
    val selection = model.profile.mapLayer
    val browsing = live == null && preview == null
    val stored = remember(selection, packs) {
        packs.firstOrNull { it.info.key == selection }
            ?: packs.firstOrNull()?.takeIf { selection == Layer.OFFLINE || selection == Layer.AUTO }
    }
    val start = remember(stored) { stored?.focus() }
    val initialFit = remember(preview) {
        preview?.let { MapViewport.fit((it.route + it.trail.map { p -> p.position }).map(::WorldPoint), .77) }
    }
    var menu by rememberSaveable { mutableStateOf(false) }
    var controls by rememberSaveable { mutableStateOf(true) }
    var follow by rememberSaveable { mutableStateOf(live != null || browsing && start == null) }
    var gps by remember { mutableStateOf<GeoPoint?>(null) }
    var locate by rememberSaveable { mutableStateOf(browsing && start == null && Access.gps(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        locate = Access.gps(context)
        if (!locate) Toast.makeText(context, R.string.gps_required, Toast.LENGTH_SHORT).show()
    }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val observing = browsing && locate && !menu && lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    DisposableEffect(observing) {
        val source = if (observing) GpsSource(context) else null
        source?.start(2500) { gps = GeoPoint(it.latitude, it.longitude) }
        onDispose { source?.stop() }
    }
    val track = live?.track() ?: preview ?: MapTrack(position = gps)
    val anchor = track.anchor?.let(::WorldPoint)
    val initial = initialFit?.first ?: anchor ?: start ?: WorldPoint(GeoPoint(41.8, 1.8))
    var x by rememberSaveable { mutableDoubleStateOf(initial.x) }
    var y by rememberSaveable { mutableDoubleStateOf(initial.y) }
    var zoom by rememberSaveable {
        val savedZoom = stored?.levels?.last()?.coerceAtLeast(1)?.takeIf { browsing }
        mutableIntStateOf(initialFit?.second ?: savedZoom ?: model.profile.mapZoom)
    }
    val center = if (follow && anchor != null) anchor else WorldPoint(x, y)
    val displayZoom = if (follow && anchor == null && start == null) 7 else zoom
    fun moveTo(world: WorldPoint) {
        follow = false
        x = world.x
        y = world.y
    }
    fun focus() {
        if (browsing) {
            when {
                !Access.gps(context) -> permission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                !Access.locationEnabled(context) -> Toast.makeText(context, R.string.gps_required, Toast.LENGTH_SHORT).show()
                else -> locate = true
            }
        }
        follow = true
        zoom = model.profile.mapZoom
    }
    fun setLevel(delta: Int) {
        if (follow && anchor == null) moveTo(center)
        zoom = (displayZoom + delta).coerceIn(1, 22)
        if (follow && zoom >= 7) model.update(model.profile.copy(mapZoom = zoom))
    }
    BackHandler(onBack = onBack)
    if (menu) {
        MapMenu(model, onBack = { menu = false }) { id ->
            if (browsing) packs.find { it.info.key == id }?.let {
                moveTo(it.focus())
                zoom = it.levels.last().coerceAtLeast(1)
            }
            menu = false
        }
        return
    }

    val density = LocalDensity.current
    val tileWidth = with(density) { TileWidth.toPx() }
    val focusRequester = remember { FocusRequester() }
    var rotary by remember { mutableFloatStateOf(0f) }
    val currentCenter by rememberUpdatedState(center)
    val currentZoom by rememberUpdatedState(displayZoom)
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black)
            .onRotaryScrollEvent {
                rotary += it.verticalScrollPixels
                if (abs(rotary) >= tileWidth / 5) {
                    setLevel(if (rotary > 0) 1 else -1)
                    rotary = 0f
                }
                true
            }
            .focusRequester(focusRequester).focusable(),
    ) {
        LaunchedEffect(Unit) { focusRequester.requestFocus() }
        val span = minOf(maxWidth, maxHeight)
        RasterMap(
            center, displayZoom, selection, packs, track,
            Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { controls = !controls },
                        onDoubleTap = {
                            val view = MapViewport(currentCenter, currentZoom, size.width.toFloat(), size.height.toFloat(), tileWidth)
                            moveTo(view.pan(size.width / 2f - it.x, size.height / 2f - it.y))
                            zoom = (currentZoom + 1).coerceAtMost(22)
                        },
                    )
                }
                .pointerInput(tileWidth) {
                    detectDragGestures(
                        onDragStart = { moveTo(currentCenter) },
                        onDrag = { change, amount ->
                            change.consume()
                            val view = MapViewport(WorldPoint(x, y), currentZoom, size.width.toFloat(), size.height.toFloat(), tileWidth)
                            moveTo(view.pan(amount.x, amount.y))
                        },
                    )
                },
        )
        if (controls) {
            @Composable
            fun control(dx: Float, dy: Float, icon: ImageVector, label: Int, active: Boolean = false, click: () -> Unit) {
                Box(
                    Modifier.align(Alignment.Center).offset(span * dx, span * dy).size(42.dp)
                        .clip(CircleShape).clickable(role = Role.Button, onClick = click),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(31.dp).background(if (active) Mint else Color(0xDB0C1C25), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, stringResource(label), Modifier.size(19.dp), tint = if (active) Color.Black else Snow)
                    }
                }
            }
            control(-.18f, -.31f, Icons.AutoMirrored.Filled.ArrowBack, R.string.back, click = onBack)
            control(.18f, -.31f, Icons.Default.Layers, R.string.map_layers) { menu = true }
            control(-.375f, 0f, Icons.Default.Remove, R.string.map_minus) { setLevel(-1) }
            control(.375f, 0f, Icons.Default.Add, R.string.map_plus) { setLevel(1) }
            val fitPossible = track.trail.size > 1 || track.route.isNotEmpty() || start != null
            if (preview == null) {
                control(
                    if (fitPossible) .16f else 0f, .24f, Icons.Default.MyLocation, R.string.map_center, follow && anchor != null,
                ) { focus() }
            }
            if (fitPossible) {
                control(if (preview == null) -.16f else 0f, .24f, Icons.Default.CenterFocusStrong, R.string.map_fit) {
                    val fit = MapViewport.fit((track.route + track.trail.map { it.position }).map(::WorldPoint), .77)
                    if (fit != null) {
                        moveTo(fit.first)
                        zoom = fit.second
                    } else if (start != null) {
                        moveTo(start)
                        zoom = stored?.levels?.last()?.coerceAtLeast(1) ?: zoom
                    }
                }
            }
        }
        val next = live?.follow?.nextTurn
        Row(
            Modifier.align(Alignment.TopCenter).padding(top = span * .044f)
                .background(Color(0xD0000000), CircleShape).padding(horizontal = 6.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val label = when {
                live?.offRoute == true -> stringResource(R.string.off_route)
                next != null -> {
                    Icon(turnIcon(next.uTurn, next.left), null, Modifier.size(13.dp), tint = Sun)
                    next.distanceM.roundToInt().toString() + " " + stringResource(R.string.unit_m)
                }
                follow && anchor == null && (locate || live != null) -> stringResource(R.string.waiting_gps)
                else -> stringResource(R.string.map_level, displayZoom)
            }
            val description = if (label == stringResource(R.string.map_level, displayZoom)) {
                stringResource(R.string.zoom) + " " + displayZoom
            } else label
            Text(
                label, color = if (live?.offRoute == true) Coral else Snow, fontSize = 11.sp, lineHeight = 12.sp,
                modifier = Modifier.semantics { contentDescription = description },
            )
        }
    }
}
