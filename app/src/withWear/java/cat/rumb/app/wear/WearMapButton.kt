package cat.rumb.app.wear

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cat.rumb.app.R
import cat.rumb.app.RumbApplication
import cat.rumb.app.data.gpx.GpxPoint
import cat.rumb.app.data.map.OfflineMap
import cat.rumb.app.data.map.OfflineSector
import cat.rumb.app.data.premium.PremiumFeature
import cat.rumb.app.data.premium.PremiumFeaturePolicy
import cat.rumb.app.data.tracks.FollowTrackEntity
import cat.rumb.wearlink.MapPack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import kotlin.math.roundToInt

@Composable
fun WearOfflineButton(map: OfflineMap, sector: OfflineSector? = null, label: String? = null) {
    if (map.canSend()) WearMapButton(listOf(map), sector, label)
}

@Composable
internal fun WearMapButton(
    maps: List<OfflineMap>,
    sector: OfflineSector? = null,
    sectorLabel: String? = null,
    route: FollowTrackEntity? = null,
    points: List<GpxPoint> = emptyList(),
    onUpgrade: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val revision by MapDelivery.revision.collectAsStateWithLifecycle()
    var open by remember(maps, sector, route?.id) { mutableStateOf(false) }
    var selected by remember(maps) { mutableIntStateOf(0) }
    val map = maps[selected]
    val key = remember(map, sector, route?.id) { map.watchKey(sector?.id, route?.id) }
    val status = remember(key, revision) { MapDelivery.status(context, key) }
    val title = stringResource(if (route == null) R.string.wmap_send else R.string.wmap_route)
    fun allowed(): Boolean {
        val premium = RumbApplication.from(context).premiumManager.state.value.hasPremium
        if (PremiumFeaturePolicy.allows(PremiumFeature.OFFLINE_MAPS, premium) &&
            (route == null || PremiumFeaturePolicy.allows(PremiumFeature.ROUTE_FOLLOWING, premium))) return true
        if (onUpgrade != null) onUpgrade()
        else Toast.makeText(context, R.string.premium_required, Toast.LENGTH_LONG).show()
        return false
    }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        OutlinedButton(onClick = { if (allowed()) open = true }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Watch, null)
            Text(title, Modifier.padding(start = 8.dp))
        }
        DeliveryStatus(status)
    }
    if (!open) return

    var choices by remember(key) { mutableStateOf<List<ZoomChoice>?>(null) }
    var limited by remember(key) { mutableStateOf(false) }
    var zoomIndex by remember(key) { mutableIntStateOf(0) }
    LaunchedEffect(key) {
        try {
            val result = withContext(Dispatchers.IO) {
                val window = when {
                    sector != null -> MapWindow.sector(sector)
                    route != null -> MapWindow.route(points.map { it.toGeoPoint() })
                    else -> MapWindow()
                }
                MapExport(map, window).plan { ensureActive() }
            }
            choices = result.choices
            limited = result.limited
            zoomIndex = result.choices.lastIndex.coerceAtLeast(0)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            choices = emptyList()
        }
    }
    val choice = choices?.getOrNull(zoomIndex)
    val label = listOfNotNull(sectorLabel ?: route?.name?.take(64), map.name).joinToString(" · ")
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (maps.size == 1) Text(label, style = MaterialTheme.typography.titleMedium)
                else maps.forEachIndexed { index, item ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected == index) { selected = index }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected == index, onClick = null)
                        Text(item.name, Modifier.padding(start = 8.dp))
                    }
                }
                if (route != null) Text(stringResource(R.string.wmap_corridor))
                if (map.sourceId == null) Text(stringResource(R.string.wmap_import))
                when {
                    choices == null -> Text(stringResource(R.string.debug_loading))
                    choice == null && !limited -> Text(stringResource(R.string.wmap_empty))
                    choice != null -> {
                        Text(
                            stringResource(R.string.maps_zoom_range, choice.min, choice.max) +
                                " · " + stringResource(R.string.wmap_size, choice.bytes / 1048576.0),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        val last = choices.orEmpty().lastIndex
                        if (last > 0) Slider(
                            value = zoomIndex.toFloat(),
                            onValueChange = { zoomIndex = it.roundToInt().coerceIn(0, last) },
                            valueRange = 0f..last.toFloat(),
                            steps = last - 1,
                        )
                    }
                }
                if (limited) {
                    val count = NumberFormat.getIntegerInstance().format(MapPack.MAX_TILES)
                    Text(stringResource(R.string.wmap_limit, MapPack.MAX_MB, count))
                }
                DeliveryStatus(status)
            }
        },
        confirmButton = {
            TextButton(
                enabled = choice != null,
                onClick = {
                    if (choice != null && allowed()) {
                        MapSendWorker.queue(context, map, sector?.id, route?.id, choice.max, label)
                        open = false
                    }
                },
            ) { Text(stringResource(R.string.routes_send_wear)) }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.maps_cancel)) } },
    )
}

@Composable
private fun DeliveryStatus(status: String?) {
    val message = when (status) {
        "packing" -> R.string.wmap_packing
        "queued" -> R.string.wmap_queued
        "installed" -> R.string.wmap_installed
        "rejected" -> R.string.wmap_space
        "failed" -> R.string.wmap_failed
        else -> return
    }
    Text(
        stringResource(message),
        style = MaterialTheme.typography.bodySmall,
        color = if (status == "failed" || status == "rejected") MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(vertical = 4.dp),
    )
}
