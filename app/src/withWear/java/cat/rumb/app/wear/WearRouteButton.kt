package cat.rumb.app.wear

import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import cat.rumb.app.R
import cat.rumb.app.RumbApplication
import cat.rumb.app.data.gpx.GpxPoint
import cat.rumb.app.data.map.OfflineMapStore
import cat.rumb.app.data.map.OfflineMap
import cat.rumb.app.data.premium.PremiumFeature
import cat.rumb.app.data.premium.PremiumFeaturePolicy
import cat.rumb.app.data.tracks.ActivityTypes
import cat.rumb.app.data.tracks.FollowTrackEntity
import cat.rumb.wearlink.Sample
import cat.rumb.wearlink.Transfer
import cat.rumb.wearlink.WearLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable
fun WearRouteButton(route: FollowTrackEntity, points: List<GpxPoint>, onUpgrade: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sending by remember(route.id) { mutableStateOf(false) }
    OutlinedButton(
        modifier = Modifier.fillMaxWidth(),
        enabled = !sending,
        onClick = {
            val premium = RumbApplication.from(context).premiumManager.state.value.hasPremium
            if (!PremiumFeaturePolicy.allows(PremiumFeature.ROUTE_FOLLOWING, premium)) {
                onUpgrade()
            } else {
                sending = true
                scope.launch {
                    val message = try {
                        withContext(Dispatchers.Default) { WearLink.send(context, routeTransfer(route, points)) }
                        R.string.routes_wear_queued
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        R.string.routes_wear_error
                    } finally {
                        sending = false
                    }
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                }
            }
        },
    ) {
        Icon(Icons.Filled.Watch, contentDescription = null)
        Text("  " + stringResource(R.string.routes_send_wear))
    }
    val maps by produceState<List<OfflineMap>>(emptyList(), route.id) {
        value = OfflineMapStore.get(context).forPicker().filter { it.canSend() }
    }
    if (maps.isNotEmpty()) {
        WearMapButton(maps, route = route, points = points, onUpgrade = onUpgrade)
    }
}

internal fun routeTransfer(route: FollowTrackEntity, points: List<GpxPoint>) = Transfer(
    id = UUID.randomUUID().toString(),
    title = route.name.take(256),
    sport = route.activityType?.takeIf { it in ActivityTypes.PREDEFINED },
    routeId = route.id,
    distanceM = route.distanceMeters,
    ascentM = route.ascentM,
    samples = points.map { Sample(it.latitude, it.longitude, it.elevation, segmentStart = it.segmentStart) },
)
