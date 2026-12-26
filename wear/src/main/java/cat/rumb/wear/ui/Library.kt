package cat.rumb.wear.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Route
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Text
import cat.rumb.wear.R
import cat.rumb.wear.data.Delivery
import cat.rumb.wear.data.Metric
import cat.rumb.wear.data.Outing
import cat.rumb.wear.data.Profile
import cat.rumb.wear.data.Stage
import cat.rumb.wear.data.clock
import cat.rumb.wear.data.duration
import cat.rumb.wear.data.km
import cat.rumb.wear.data.label
import cat.rumb.wear.data.sportLabel
import cat.rumb.wear.data.value
import cat.rumb.wear.recording.Breadcrumb
import cat.rumb.wear.recording.Readings

@Composable
fun Library(model: WatchModel, items: List<Outing>) {
    if (model.page == Page.DETAIL || model.page == Page.DELETE) {
        val selected = items.firstOrNull { it.id == model.detailId }
        if (selected == null) {
            WatchList(back = model::home) { item { Note(stringResource(R.string.route_missing)) } }
        } else if (model.page == Page.DELETE) {
            val pending = selected.delivery !in listOf(Delivery.SENT, Delivery.LOCAL)
            Confirmation(
                if (pending) stringResource(R.string.delete_local) else stringResource(R.string.delete_confirm, selected.title),
                stringResource(R.string.delete), model::back,
            ) { model.remove(selected) }
        } else {
            Detail(model, selected)
        }
        return
    }
    val routes = model.page == Page.ROUTES
    val entries = items.filter { it.stage == if (routes) Stage.ROUTE else Stage.SAVED }
    WatchList(stringResource(if (routes) R.string.routes else R.string.history), model::back) {
        if (entries.isEmpty()) item {
            Note(stringResource(if (routes) R.string.no_routes else R.string.no_history))
        }
        if (routes && model.routeId != null) item {
            Action(stringResource(R.string.remove) + " · " + stringResource(R.string.route)) { model.follow(null) }
        }
        for (entry in entries) item(key = entry.id) {
            val distance = km(entry.distanceM) + " " + stringResource(R.string.unit_km)
            val date = clock(entry.startedAt, "dd/MM · HH:mm")
            Action(
                if (routes) entry.title else distance + " · " + stringResource(sportLabel(entry.sport)),
                if (routes) Icons.Default.Route else sportIcon(entry.sport),
                if (routes) distance else date, selected = model.routeId == entry.id,
            ) { model.detail(entry.id) }
        }
        if (routes) item {
            Action(stringResource(R.string.history)) { model.move(Page.HISTORY) }
        }
    }
}

@Composable
private fun Detail(model: WatchModel, entry: Outing) {
    val route = entry.stage == Stage.ROUTE
    val trace by produceState<List<Breadcrumb>>(emptyList(), entry.id) { value = model.preview(entry) }
    var viewer by rememberSaveable(entry.id) { mutableStateOf(false) }
    if (viewer && trace.isNotEmpty()) {
        val track = remember(trace) {
            if (route) MapTrack(
                route = trace.map { it.position },
                breaks = trace.indices.filter { trace[it].newSegment }.toSet(),
            ) else MapTrack(trail = trace)
        }
        MapViewer(model, preview = track) { viewer = false }
        return
    }
    val data = remember(entry) { Readings(entry) }
    val laps = remember(entry.marks) { entry.lapMarks() }
    val usesPace = remember(entry.id) { Profile.decode(entry.sport, entry.profile).usesPace }
    WatchList(if (route) entry.title else stringResource(sportLabel(entry.sport)), model::back) {
        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    km(entry.distanceM) + " " + stringResource(R.string.unit_km),
                    fontWeight = FontWeight.Bold, color = Snow, fontSize = 25.sp,
                )
                if (!route) {
                    Text(duration(entry.elapsedMs), fontWeight = FontWeight.SemiBold, color = Sun, fontSize = 18.sp)
                    Note(clock(entry.startedAt, "dd/MM/yyyy · HH:mm"))
                }
            }
        }
        if (!route) item {
            val status = when (entry.delivery) {
                Delivery.LOCAL -> R.string.local_only
                Delivery.QUEUED -> R.string.queued
                Delivery.SENDING -> R.string.sending
                Delivery.SENT -> R.string.received
                Delivery.FAILED -> R.string.failed
            }
            when (entry.delivery) {
                Delivery.SENT -> Note(stringResource(status), Mint)
                Delivery.SENDING -> Note(stringResource(status), Sun)
                else -> Action(
                    stringResource(if (entry.delivery == Delivery.LOCAL) R.string.send else R.string.retry),
                    Icons.Default.PhoneAndroid, stringResource(status), background = Pine, tint = Mint,
                ) { model.send(entry.id) }
            }
        }
        if (trace.isNotEmpty()) item {
            TrailPlot(trace, Modifier.fillMaxWidth(0.9f).height(90.dp)
                .clickable(onClickLabel = stringResource(R.string.map_open)) { viewer = true })
        }
        item {
            Action(
                stringResource(R.string.follow), if (model.routeId == entry.id) Icons.Default.Check else Icons.Default.Route,
                background = if (route) Mint else Slate,
            ) { model.follow(entry) }
        }
        val fields = if (route) listOf(Metric.ASCENT) else buildList {
            add(if (usesPace) Metric.AVG_PACE else Metric.AVG_SPEED)
            add(Metric.MOVING_TIME)
            if (entry.averagePulse != null) {
                add(Metric.AVG_PULSE)
                add(Metric.MAX_PULSE)
            }
            add(Metric.ASCENT)
            add(Metric.DESCENT)
            add(Metric.MAX_SPEED)
        }
        for (field in fields) item {
            val value = data.value(field)
            Stat(stringResource(field.label), value.number + (value.unit?.let { " " + stringResource(it) } ?: ""))
        }
        if (!route && laps.size > 1) {
            item { Heading(stringResource(R.string.laps)) }
            laps.forEachIndexed { index, mark ->
                val next = laps.getOrNull(index + 1)
                val distance = (next?.distanceM ?: entry.distanceM) - mark.distanceM
                val elapsed = (next?.totalMs ?: entry.elapsedMs) - mark.totalMs
                if (distance > 0) item {
                    Stat(
                        stringResource(R.string.lap_number, index + 1),
                        duration(elapsed) + " · " + km(distance) + " " + stringResource(R.string.unit_km),
                    )
                }
            }
        }
        item {
            Action(stringResource(R.string.delete), Icons.Default.DeleteOutline, background = Danger, tint = Coral) {
                model.move(Page.DELETE)
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().background(Slate, RoundedCornerShape(18.dp)).padding(horizontal = 13.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Muted, fontSize = 12.sp, lineHeight = 14.sp, modifier = Modifier.weight(1f))
        Text(value, color = Snow, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}
