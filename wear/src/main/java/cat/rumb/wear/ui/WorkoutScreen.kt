package cat.rumb.wear.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cat.rumb.wear.map.Layer
import cat.rumb.wear.map.WorldPoint
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsNotFixed
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.TurnLeft
import androidx.compose.material.icons.filled.TurnRight
import androidx.compose.material.icons.filled.UTurnLeft
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import cat.rumb.wear.R
import cat.rumb.wear.data.Metric
import cat.rumb.wear.data.Outing
import cat.rumb.wear.data.Stage
import cat.rumb.wear.data.duration
import cat.rumb.wear.data.km
import cat.rumb.wear.data.label
import cat.rumb.wear.data.value
import cat.rumb.wear.recording.Command
import cat.rumb.wear.recording.Cue
import cat.rumb.wear.recording.LiveWorkout
import cat.rumb.wear.recording.Readings
import cat.rumb.wear.recording.Recorder
import cat.rumb.wear.recording.caption
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun WorkoutScreen(live: LiveWorkout, model: WatchModel) {
    val context = LocalContext.current
    val data = live.readings
    val entry = data.outing
    val pages = live.profile.pages
    val pager = rememberPagerState { pages.size + 1 }
    var expanded by rememberSaveable(entry.id) { mutableStateOf(false) }
    if (entry.stage == Stage.PAUSED) {
        PausedScreen(
            entry, automatic = data.automaticPause,
            resume = { Recorder.send(context, Command.RESUME) },
            save = { Recorder.send(context, Command.SAVE) },
            discard = { Recorder.send(context, Command.DISCARD) },
        )
        return
    }
    if (expanded) {
        MapViewer(model, live = data) { expanded = false }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val width = maxWidth
        val face = maxHeight
        val progress = data.follow?.let {
            val total = it.progressMeters + it.remainingKm * 1000
            if (total > 0) it.progressMeters / total else 0.0
        } ?: ((entry.distanceM % 1000) / 1000)
        Rim(progress.toFloat(), if (data.offRoute) Coral else Mint)
        Box(Modifier.align(Alignment.TopCenter).padding(top = face * 0.048f).height(face * 0.13f)) {
            Status(live)
        }
        HorizontalPager(
            state = pager, modifier = Modifier.fillMaxSize().padding(top = face * 0.18f, bottom = 65.dp),
            rotaryScrollableBehavior = RotaryScrollableDefaults.snapBehavior(pager),
        ) { index ->
            if (index == pages.size) {
                NavigationPage(data, model, pager.currentPage == index) { expanded = true }
            } else Fields(pages[index], data)
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 57.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            repeat(pager.pageCount) {
                val current = pager.currentPage == it
                Box(Modifier.size(if (current) 12.dp else 4.dp, 4.dp).background(if (current) Mint else Muted.copy(alpha = 0.45f), CircleShape))
            }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(if (width > 210.dp) 12.dp else 5.dp),
        ) {
            RoundAction(Icons.Default.Flag, stringResource(R.string.lap), Pine, Mint) { Recorder.send(context, Command.LAP) }
            RoundAction(Icons.Default.Pause, stringResource(R.string.pause), Sun, Color.Black) { Recorder.send(context, Command.PAUSE) }
        }
    }
}

@Composable
private fun Status(live: LiveWorkout) {
    val data = live.readings
    val cue = live.alert
    var notice by rememberSaveable(data.outing.id) { mutableStateOf<Int?>(null) }
    val missingPulse = live.profile.heartRate && !live.pulseAvailable
    val missingVoice = live.profile.voice && live.speechAvailable == false
    LaunchedEffect(missingPulse, missingVoice) {
        if (missingPulse) {
            notice = R.string.no_pulse
            delay(3000)
        }
        if (missingVoice) {
            notice = R.string.no_voice
            delay(3000)
        }
        notice = null
    }
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth(0.53f), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (cue != null || (data.offRoute && data.gpsReady)) {
            val message = (cue ?: Cue.OffRoute).caption(context, data)
            val color = if (data.offRoute) Coral else Sun
            if (cue is Cue.Turn) {
                Icon(turnIcon(cue.uTurn, cue.left), message, Modifier.size(23.dp), tint = color)
                Text(
                    if (cue.meters > 0) cue.meters.toString() + " " + stringResource(R.string.unit_m) else stringResource(R.string.now),
                    color = color, fontSize = 12.sp, lineHeight = 12.sp, maxLines = 2, fontWeight = FontWeight.Bold,
                )
            } else if (cue == Cue.Finish) {
                Icon(Icons.Default.Flag, message, Modifier.size(20.dp), tint = Sun)
                Text(stringResource(R.string.finish), color = Sun, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            } else {
                Text(
                    message, color = color, fontSize = 12.sp, lineHeight = 12.sp,
                    fontWeight = FontWeight.Bold, maxLines = 2, textAlign = TextAlign.Center,
                )
            }
        } else if (notice != null) {
            Text(
                stringResource(requireNotNull(notice)), color = Sun, fontSize = 12.sp, lineHeight = 12.sp,
                maxLines = 2, textAlign = TextAlign.Center,
            )
        } else {
            Icon(
                if (data.gpsReady) Icons.Default.GpsFixed else Icons.Default.GpsNotFixed,
                stringResource(if (data.gpsReady) R.string.gps else R.string.wait_for_gps),
                Modifier.size(14.dp), tint = if (data.gpsReady) Mint else Sun,
            )
            Spacer(Modifier.width(5.dp))
            Text(
                if (data.gpsReady) duration(data.outing.elapsedMs) else stringResource(R.string.waiting_gps) + " " + duration(data.outing.elapsedMs),
                color = if (data.gpsReady) Snow else Sun, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun Rim(progress: Float, color: Color) {
    Canvas(Modifier.fillMaxSize()) {
        val inset = 2.5.dp.toPx()
        val arc = Size(size.width - 2 * inset, size.height - 2 * inset)
        val corner = Offset(inset, inset)
        val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
        drawArc(Slate, 131f, 278f, false, corner, arc, style = stroke)
        drawArc(color, 131f, 278f * progress.coerceIn(0f, 1f), false, corner, arc, style = stroke)
    }
}

@Composable
private fun Fields(fields: List<Metric>, data: Readings) {
    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val rows = when (fields.size) {
            1 -> listOf(fields)
            2 -> fields.map { listOf(it) }
            3 -> listOf(fields.take(1), fields.drop(1))
            else -> fields.chunked(2)
        }
        for ((i, row) in rows.withIndex()) {
            val first = i == 0
            Row(
                Modifier.fillMaxWidth().weight(if (fields.size == 3 && first) 1.15f else 1f),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
            ) {
                row.forEachIndexed { index, metric ->
                    if (index == 1) Box(Modifier.size(1.dp, 27.dp).background(Slate))
                    val accent = when (metric) {
                        Metric.PULSE, Metric.AVG_PULSE, Metric.MAX_PULSE -> Coral
                        else -> if (first) Mint else Snow
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Field(metric, data, accent, row.size == 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun Field(metric: Metric, data: Readings, color: Color, wide: Boolean) {
    val value = data.value(metric)
    val label = stringResource(metric.label)
    val unit = value.unit?.let { stringResource(it) }
    val caption = listOfNotNull(label, unit).joinToString(" · ")
    val pulse = metric == Metric.PULSE
    val description = label + " " + value.number + " " + unit.orEmpty()
    BoxWithConstraints(Modifier.fillMaxSize().semantics(mergeDescendants = true) { contentDescription = description }) {
        val fontSize = minOf(
            if (wide) 54.dp else 31.dp,
            (maxHeight - 14.dp) * 0.95f,
            (maxWidth - 4.dp) / (value.number.length * 0.58f),
        ).coerceAtLeast(11.dp)
        val numberSize = with(LocalDensity.current) { fontSize.toSp() }
        val labelSize = with(LocalDensity.current) { 11.dp.toSp() }
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                value.number, color = color, fontSize = numberSize, lineHeight = numberSize,
                fontWeight = FontWeight.Bold, style = TextStyle(fontFeatureSettings = "tnum"), maxLines = 1,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                if (pulse) Icon(Icons.Default.Favorite, null, Modifier.size(12.dp).padding(end = 2.dp), tint = Coral)
                Text(
                    if (pulse) unit ?: label else if (!wide && caption.length > 14) label else caption, color = Muted, fontSize = labelSize,
                    lineHeight = labelSize * 1.1f, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

internal fun turnIcon(uTurn: Boolean, left: Boolean) = when {
    uTurn -> Icons.Default.UTurnLeft
    left -> Icons.Default.TurnLeft
    else -> Icons.Default.TurnRight
}

@Composable
private fun NavigationPage(data: Readings, model: WatchModel, visible: Boolean, expand: () -> Unit) {
    val packs by model.maps.packs.collectAsStateWithLifecycle()
    val track = data.track()
    val anchor = track.anchor
    val profile = model.profile
    val status = data.follow?.takeIf { data.gpsReady }
    val turn = status?.nextTurn
    Column(
        Modifier.fillMaxSize().padding(horizontal = 14.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(18.dp))
                .clickable(onClickLabel = stringResource(R.string.map_open), onClick = expand),
            contentAlignment = Alignment.Center,
        ) {
            if (anchor == null) {
                Note(stringResource(if (data.gpsReady) R.string.need_points else R.string.wait_for_gps), Sun)
            } else if (visible && profile.mapLayer != Layer.TRAIL) {
                RasterMap(
                    WorldPoint(anchor), profile.mapZoom, profile.mapLayer, packs, track, Modifier.fillMaxSize(), compact = true,
                )
            } else {
                TrailPlot(data.trail, Modifier.fillMaxSize(), data.route, data.bearing, false, data.routeBreaks)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val back = status?.returnBearingDeg
            if (data.offRoute && back != null) {
                Icon(
                    Icons.Default.Navigation, stringResource(R.string.toward_route),
                    Modifier.size(17.dp).rotate(back.toFloat()), tint = Coral,
                )
                Text((back.roundToInt() % 360).toString() + "°", color = Snow, fontSize = 13.sp)
            } else if (turn != null && !data.offRoute) {
                Icon(
                    turnIcon(turn.uTurn, turn.left),
                    stringResource(if (turn.uTurn) cat.rumb.core.R.string.nav_turn_around else if (turn.left) R.string.left else R.string.right),
                    Modifier.size(17.dp), tint = Sun,
                )
                Text(turn.distanceM.roundToInt().toString() + " " + stringResource(R.string.unit_m), color = Sun, fontSize = 13.sp)
            }
            val label = when {
                !data.gpsReady -> stringResource(R.string.waiting_gps)
                data.offRoute && status != null -> status.offRouteMeters.roundToInt().toString() + " " + stringResource(R.string.unit_m)
                status != null -> km(status.remainingKm * 1000) + " " + stringResource(R.string.unit_km)
                else -> km(data.outing.distanceM) + " " + stringResource(R.string.unit_km)
            }
            Text(label, color = if (data.offRoute) Coral else Mint, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun PausedScreen(
    entry: Outing,
    automatic: Boolean = false,
    interrupted: Boolean = false,
    resume: () -> Unit,
    save: () -> Unit,
    discard: () -> Unit,
) {
    var confirm by rememberSaveable(entry.id) { mutableStateOf(false) }
    if (confirm) {
        BackHandler { confirm = false }
        Confirmation(stringResource(R.string.discard_question), stringResource(R.string.discard), { confirm = false }, discard)
        return
    }
    val title = when {
        interrupted -> R.string.interrupted
        automatic -> R.string.auto_pause
        else -> R.string.paused
    }
    WatchList {
        item { Heading(stringResource(title), Sun) }
        item { Note(km(entry.distanceM) + " " + stringResource(R.string.unit_km) + " · " + duration(entry.elapsedMs), Snow) }
        item { Action(stringResource(R.string.resume), Icons.Default.PlayArrow, background = Mint, onClick = resume) }
        if (entry.count >= 2) {
            item { Action(stringResource(R.string.save), Icons.Default.Check, background = Pine, tint = Mint, onClick = save) }
        } else item {
            Note(stringResource(R.string.need_points))
        }
        item { Action(stringResource(R.string.discard), Icons.Default.DeleteOutline, background = Danger, tint = Coral) { confirm = true } }
    }
}
