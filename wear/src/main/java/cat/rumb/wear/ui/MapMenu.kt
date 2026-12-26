package cat.rumb.wear.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Route
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cat.rumb.wear.R
import cat.rumb.wear.data.sportLabel
import cat.rumb.wear.map.Layer
import cat.rumb.wear.map.TileLoader
import cat.rumb.wear.map.WatchMaps
import cat.rumb.wearlink.MapPack
import kotlinx.coroutines.launch

@Composable
internal fun MapsHome(model: WatchModel) {
    var viewer by rememberSaveable { mutableStateOf(false) }
    if (viewer) {
        MapViewer(model, onBack = { viewer = false })
    } else {
        MapMenu(model, onBack = model::back, showMap = { viewer = true })
    }
}

@Composable
private fun layerTitle(id: String, packs: List<MapPack>) = when (id) {
    Layer.AUTO -> stringResource(R.string.map_auto)
    Layer.OFFLINE -> stringResource(R.string.map_saved)
    Layer.TRAIL -> stringResource(R.string.map_trace)
    else -> Layer.sources.firstOrNull { it.id == id }?.displayName
        ?: packs.firstOrNull { it.info.key == id }?.info?.name ?: stringResource(R.string.map_saved)
}

@Composable
internal fun MapMenu(model: WatchModel, onBack: () -> Unit, showMap: (String) -> Unit) {
    val context = LocalContext.current
    val packs by model.maps.packs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val profile = model.profile
    val selected = profile.mapLayer
    var deleting by remember { mutableStateOf<MapPack?>(null) }
    var manage by rememberSaveable { mutableStateOf(false) }
    var credits by rememberSaveable { mutableStateOf(false) }
    fun choose(id: String) {
        model.update(profile.copy(mapLayer = id))
        showMap(id)
    }
    fun close() {
        when {
            deleting != null -> deleting = null
            credits -> credits = false
            manage -> manage = false
            else -> onBack()
        }
    }
    BackHandler { close() }
    val delete = deleting
    if (delete != null) {
        Confirmation(stringResource(R.string.delete_confirm, delete.info.name), stringResource(R.string.delete), ::close) {
            scope.launch {
                if (model.maps.delete(delete)) {
                    if (model.profile.mapLayer == delete.info.key) {
                        model.update(model.profile.copy(mapLayer = Layer.OFFLINE))
                    }
                } else Toast.makeText(context, R.string.map_problem, Toast.LENGTH_LONG).show()
                deleting = null
            }
        }
        return
    }
    if (credits) {
        WatchList(stringResource(R.string.map_credits), ::close) {
            for (credit in (Layer.sources.map { it.attribution } + packs.map { it.info.attribution }).distinct()) {
                if (credit.isNotBlank()) item { Note(credit, Snow) }
            }
            item { Note("OpenStreetMap · ODbL\nopenstreetmap.org/copyright") }
            item { Note("ICGC · CC BY 4.0\nwww.icgc.cat") }
            item { Note("MTN © IGN · CC BY 4.0\nwww.ign.es") }
        }
        return
    }
    if (manage) {
        WatchList(stringResource(R.string.map_offline), ::close) {
            item { Note(stringResource(R.string.map_storage, packs.sumOf { it.size } / 1048576.0, WatchMaps.CAPACITY_MB)) }
            for (pack in packs) item(key = pack.info.transfer) {
                Action(
                    pack.info.name, Icons.Default.DeleteOutline,
                    stringResource(R.string.map_bytes, pack.size / 1048576.0), background = Danger, tint = Coral,
                ) { deleting = pack }
            }
            item { Note(stringResource(R.string.map_instructions)) }
        }
        return
    }
    WatchList(stringResource(R.string.maps) + " · " + stringResource(sportLabel(profile.sport)), ::close) {
        item {
            Action(
                stringResource(R.string.map_open), Icons.Default.Map, layerTitle(selected, packs),
                background = Pine, tint = Mint,
            ) { showMap(selected) }
        }
        item {
            Action(
                stringResource(R.string.map_auto), Icons.Default.Layers,
                selected = selected == Layer.AUTO,
            ) { choose(Layer.AUTO) }
        }
        item { Note(stringResource(R.string.map_auto_hint)) }
        item {
            Action(stringResource(R.string.map_saved), Icons.Default.CloudOff, selected = selected == Layer.OFFLINE) {
                choose(Layer.OFFLINE)
            }
        }
        item {
            Action(stringResource(R.string.map_trace), Icons.Default.Route, selected = selected == Layer.TRAIL) {
                choose(Layer.TRAIL)
            }
        }
        item { Heading(stringResource(R.string.map_offline)) }
        if (packs.isEmpty()) item { Note(stringResource(R.string.map_instructions)) }
        for (pack in packs) item(key = pack.info.transfer) {
            Action(
                pack.info.name, Icons.Default.Map,
                stringResource(R.string.map_zoom, pack.levels.first(), pack.levels.last()) +
                    " · " + stringResource(R.string.map_bytes, pack.size / 1048576.0),
                selected = selected == pack.info.key,
            ) { choose(pack.info.key) }
        }
        if (packs.isNotEmpty()) item {
            Action(
                stringResource(R.string.delete), Icons.Default.DeleteOutline,
                stringResource(R.string.map_storage, packs.sumOf { it.size } / 1048576.0, WatchMaps.CAPACITY_MB),
            ) { manage = true }
        }
        item { Heading(stringResource(R.string.map_online)) }
        for (source in Layer.sources) item(key = source.id) {
            Action(source.displayName, selected = selected == source.id) { choose(source.id) }
        }
        item {
            Action(stringResource(R.string.map_clear), Icons.Default.DeleteOutline) {
                scope.launch {
                    val message = if (TileLoader.get(context).clear()) R.string.map_cleared else R.string.map_problem
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
        }
        item { Action(stringResource(R.string.map_credits), Icons.Default.Info) { credits = true } }
    }
}
