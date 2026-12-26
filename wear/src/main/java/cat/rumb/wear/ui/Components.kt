package cat.rumb.wear.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.DownhillSkiing
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.IceSkating
import androidx.compose.material.icons.filled.Kayaking
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.Pool
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyColumnDefaults
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.Text
import cat.rumb.app.data.tracks.ActivityTypes
import cat.rumb.wear.R

val Mint = Color(0xFF75F4BB)
val Pine = Color(0xFF12392D)
val Slate = Color(0xFF1A2222)
val Muted = Color(0xFFB3C4BE)
val Snow = Color(0xFFF2F8F5)
val Sun = Color(0xFFFFD166)
val Coral = Color(0xFFFF827B)
val Sky = Color(0xFF8FD5FF)
val Danger = Color(0xFF512321)

fun sportIcon(sport: String): ImageVector = when (sport) {
    ActivityTypes.WALK -> Icons.AutoMirrored.Filled.DirectionsWalk
    ActivityTypes.RUN -> Icons.AutoMirrored.Filled.DirectionsRun
    ActivityTypes.HIKE -> Icons.Default.Hiking
    ActivityTypes.TRAIL_RUN -> Icons.Default.Terrain
    ActivityTypes.ROAD_BIKE -> Icons.AutoMirrored.Filled.DirectionsBike
    ActivityTypes.MTB -> Icons.Default.Landscape
    ActivityTypes.SKI -> Icons.Default.DownhillSkiing
    ActivityTypes.SKATE -> Icons.Default.IceSkating
    ActivityTypes.KAYAK -> Icons.Default.Kayaking
    ActivityTypes.SWIM -> Icons.Default.Pool
    else -> Icons.Default.Route
}

@Composable
fun WatchList(
    title: String? = null,
    back: (() -> Unit)? = null,
    content: ScalingLazyListScope.() -> Unit,
) {
    val state = rememberScalingLazyListState(initialCenterItemIndex = 0)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        ScalingLazyColumn(
            state = state, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 36.dp),
            autoCentering = null,
            scalingParams = ScalingLazyColumnDefaults.scalingParams(edgeScale = 0.79f, edgeAlpha = 0.65f),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (title != null) item { Heading(title) }
            content()
            if (back != null) item {
                RoundAction(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), onClick = back)
            }
        }
        ScrollIndicator(state, modifier = Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
fun Heading(text: String, color: Color = Mint) {
    Text(
        text, color = color, fontSize = 16.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(0.82f).padding(vertical = 5.dp),
    )
}

@Composable
fun Note(text: String, color: Color = Muted) {
    Text(
        text, color = color, fontSize = 13.sp, lineHeight = 16.sp, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(0.9f).padding(vertical = 4.dp),
    )
}

@Composable
fun Action(
    label: String,
    icon: ImageVector? = null,
    detail: String? = null,
    background: Color = Slate,
    tint: Color = if (background == Mint || background == Sun) Color.Black else Snow,
    selected: Boolean = false,
    trailing: ImageVector? = null,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
            .background(if (selected) Pine else background)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = if (compact) 5.dp else 13.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null && (!compact || label.length <= 8)) {
            Icon(icon, null, Modifier.size(if (compact) 17.dp else 21.dp), tint = if (background == Slate) Mint else tint)
            Spacer(Modifier.width(if (compact) 3.dp else 7.dp))
        }
        val centered = icon == null && !selected || background == Mint || background == Sun
        Column(
            modifier = Modifier.weight(1f, fill = !centered),
            horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        ) {
            Text(
                label, color = if (selected) Mint else tint, fontSize = 14.sp, lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold, textAlign = if (centered) TextAlign.Center else TextAlign.Start,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            if (!detail.isNullOrBlank()) {
                Text(
                    detail, color = Muted, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 2,
                    textAlign = if (centered) TextAlign.Center else TextAlign.Start, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = Mint)
        if (trailing != null) Icon(trailing, null, Modifier.size(19.dp), tint = tint)
    }
}

@Composable
fun RoundAction(
    icon: ImageVector,
    label: String,
    background: Color = Slate,
    tint: Color = Snow,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(background).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, Modifier.size(23.dp), tint = tint)
    }
}

@Composable
fun Toggle(text: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(25.dp)).background(if (checked) Pine else Slate)
            .toggleable(checked, role = Role.Switch, onValueChange = change)
            .heightIn(min = 48.dp).padding(horizontal = 13.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text, color = Snow, fontSize = 14.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f).padding(end = 4.dp),
        )
        Box(
            Modifier.size(32.dp, 20.dp).clip(CircleShape).background(if (checked) Mint else Muted).padding(3.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(Modifier.size(14.dp).background(Color.Black, CircleShape))
        }
    }
}

@Composable
fun Confirmation(question: String, action: String, cancel: () -> Unit, confirm: () -> Unit) {
    WatchList {
        item { Heading(question, Snow) }
        item { Action(action, background = Danger, tint = Coral, onClick = confirm) }
        item { Action(stringResource(R.string.cancel), onClick = cancel) }
    }
}
