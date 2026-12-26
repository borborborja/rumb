@file:Suppress("UNUSED_PARAMETER")

package cat.rumb.app.wear

import android.content.Context
import androidx.compose.runtime.Composable
import cat.rumb.app.data.gpx.GpxPoint
import cat.rumb.app.data.map.OfflineMap
import cat.rumb.app.data.map.OfflineSector
import cat.rumb.app.data.tracks.FollowTrackEntity

// No Play Services, Data Layer receiver or watch affordances in the free store build.
suspend fun recoverWearTransfers(context: Context) = Unit

@Composable
fun WearRouteButton(route: FollowTrackEntity, points: List<GpxPoint>, onUpgrade: () -> Unit) = Unit

@Composable
fun WearOfflineButton(map: OfflineMap, sector: OfflineSector? = null, label: String? = null) = Unit
