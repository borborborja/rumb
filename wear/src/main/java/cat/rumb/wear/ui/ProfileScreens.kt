package cat.rumb.wear.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SettingsInputAntenna
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.WrongLocation
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Text
import cat.rumb.app.data.tracks.ActivityTypes
import cat.rumb.app.viewer.audio.AnnounceLang
import cat.rumb.wear.R
import cat.rumb.wear.data.Metric
import cat.rumb.wear.data.Profile
import cat.rumb.wear.data.label
import cat.rumb.wear.data.sportLabel

@Composable
fun ProfileScreen(model: WatchModel) {
    val profile = model.profile
    val sport = stringResource(sportLabel(profile.sport))
    val index = model.pageIndex.coerceIn(profile.pages.indices)
    when (model.page) {
        Page.SPORTS -> WatchList(stringResource(R.string.activity), model::back) {
            for (id in ActivityTypes.PREDEFINED) item {
                Action(stringResource(sportLabel(id)), sportIcon(id), selected = profile.sport == id) { model.selectSport(id) }
            }
        }
        Page.SETTINGS -> WatchList(sport, model::back) {
            item {
                Action(stringResource(R.string.screens), Icons.Default.Dashboard) { model.move(Page.SCREENS) }
            }
            item {
                Action(stringResource(R.string.maps), Icons.Default.Map) { model.move(Page.MAPS) }
            }
            item {
                Action(stringResource(R.string.alerts), Icons.Default.GraphicEq) { model.move(Page.ALERTS) }
            }
            item {
                Action(stringResource(R.string.record_settings), Icons.Default.SettingsInputAntenna) { model.move(Page.RECORD) }
            }
            item {
                Action(stringResource(R.string.reset), Icons.Default.RestartAlt) { model.move(Page.RESET) }
            }
            item { Action(stringResource(R.string.done), Icons.Default.Check, background = Mint) { model.home() } }
        }
        Page.SCREENS -> WatchList(stringResource(R.string.screens), model::back) {
            profile.pages.forEachIndexed { i, fields ->
                item {
                    val names = fields.map { stringResource(it.label) }
                    Action(stringResource(R.string.screen_n, i + 1), detail = names.joinToString(" · ")) {
                        model.pageIndex = i
                        model.move(Page.PAGE)
                    }
                }
            }
            if (profile.pages.size < 3) item {
                Action(stringResource(R.string.add_screen), Icons.Default.Add, background = Pine, tint = Mint) {
                    model.pageIndex = profile.pages.size
                    model.update(profile.addPage())
                    model.move(Page.PAGE)
                }
            }
        }
        Page.PAGE -> WatchList(stringResource(R.string.screen_n, index + 1), model::back) {
            val fields = profile.pages[index]
            item {
                Note(stringResource(R.string.fields))
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    for (n in 1..4) {
                        val active = n == fields.size
                        Box(
                            Modifier.weight(1f).height(48.dp).clip(CircleShape)
                                .selectable(active, role = Role.RadioButton) { model.update(profile.resize(index, n)) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.size(34.dp).background(if (active) Mint else Slate, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) { Text(n.toString(), color = if (active) Color.Black else Snow) }
                        }
                    }
                }
            }
            fields.forEachIndexed { slot, metric ->
                item {
                    Action((slot + 1).toString() + "  ·  " + stringResource(metric.label)) {
                        model.slot = slot
                        model.move(Page.FIELDS)
                    }
                }
            }
            item { Action(stringResource(R.string.done), background = Mint, onClick = model::back) }
            if (profile.pages.size > 1) item {
                Action(stringResource(R.string.remove_screen), background = Danger, tint = Coral) {
                    model.update(profile.removePage(index))
                    model.back()
                }
            }
        }
        Page.FIELDS -> WatchList(stringResource(R.string.metrics), model::back) {
            for (metric in Metric.entries) item {
                Action(
                    stringResource(if (metric == Metric.PULSE) R.string.heart_rate else metric.label),
                    selected = profile.pages[index].getOrNull(model.slot) == metric,
                ) {
                    model.update(profile.setField(index, model.slot, metric))
                    model.back()
                }
            }
        }
        Page.ALERTS -> WatchList(stringResource(R.string.alerts), model::back) {
            item { Toggle(stringResource(R.string.voice), profile.voice) { model.update(profile.copy(voice = it)) } }
            if (profile.voice) item {
                Action(
                    stringResource(R.string.language), Icons.Default.Translate,
                    profile.voiceLanguage?.label ?: stringResource(R.string.device),
                ) { model.choose(Option.LANGUAGE) }
            }
            if (profile.voice) item {
                Action(stringResource(R.string.announce_what), Icons.AutoMirrored.Filled.VolumeUp) { model.move(Page.SPOKEN) }
            }
            item { Toggle(stringResource(R.string.vibration), profile.haptics) { model.update(profile.copy(haptics = it)) } }
            item { Toggle(stringResource(R.string.turns), profile.turnWarnings) { model.update(profile.copy(turnWarnings = it)) } }
            item {
                Action(stringResource(R.string.distance), Icons.Default.Straighten, interval(profile.everyMeters)) {
                    model.choose(Option.DISTANCE)
                }
            }
            item {
                Action(stringResource(R.string.duration), Icons.Default.Timer, interval(profile.everyMinutes, true)) {
                    model.choose(Option.TIME)
                }
            }
            item {
                Action(stringResource(R.string.off_route_alert), Icons.Default.WrongLocation, interval(profile.deviationMeters)) {
                    model.choose(Option.DEVIATION)
                }
            }
        }
        Page.SPOKEN -> WatchList(stringResource(R.string.announce_what), model::back) {
            val fields = profile.voiceFields
            item {
                Toggle(stringResource(R.string.distance_time), fields.distanceTime) {
                    model.update(profile.copy(voiceFields = fields.copy(distanceTime = it)))
                }
            }
            item {
                Toggle(stringResource(if (profile.usesPace) R.string.pace else R.string.speed), fields.pace) {
                    model.update(profile.copy(voiceFields = fields.copy(pace = it)))
                }
            }
            if (profile.usesPace && fields.pace && profile.everyMeters == 1000) item {
                Toggle(stringResource(R.string.split_pace), fields.splitPace) {
                    model.update(profile.copy(voiceFields = fields.copy(splitPace = it)))
                }
            }
            if (profile.heartRate) item {
                Toggle(stringResource(R.string.heart_rate), fields.heartRate) {
                    model.update(profile.copy(voiceFields = fields.copy(heartRate = it)))
                }
            }
            item {
                Toggle(stringResource(R.string.ascent), fields.elevation) {
                    model.update(profile.copy(voiceFields = fields.copy(elevation = it)))
                }
            }
        }
        Page.RECORD -> WatchList(stringResource(R.string.record_settings), model::back) {
            item { Toggle(stringResource(R.string.heart_rate), profile.heartRate) { model.update(profile.copy(heartRate = it)) } }
            item { Toggle(stringResource(R.string.auto_pause), profile.autoPause) { model.update(profile.copy(autoPause = it)) } }
            item {
                Action(stringResource(R.string.auto_lap), Icons.Default.Flag, interval(profile.lapMeters)) {
                    model.choose(Option.LAPS)
                }
            }
            item { Toggle(stringResource(R.string.auto_send), profile.autoSend) { model.update(profile.copy(autoSend = it)) } }
        }
        Page.CHOICE -> Choices(model, profile)
        Page.RESET -> Confirmation(
            stringResource(R.string.reset_sport, sport), stringResource(R.string.reset), model::back,
        ) {
            model.update(Profile.defaults(profile.sport))
            model.back()
        }
        else -> Unit
    }
}

@Composable
private fun interval(value: Int, time: Boolean = false): String = when {
    value == 0 -> stringResource(R.string.off)
    time -> "$value " + stringResource(R.string.unit_min)
    value % 1000 == 0 -> (value / 1000).toString() + " " + stringResource(R.string.unit_km)
    else -> "$value " + stringResource(R.string.unit_m)
}

@Composable
private fun Choices(model: WatchModel, profile: Profile) {
    if (model.option == Option.LANGUAGE) {
        WatchList(stringResource(R.string.language), model::back) {
            for (lang in listOf(null) + AnnounceLang.entries) item {
                Action(lang?.label ?: stringResource(R.string.device), selected = profile.voiceLanguage == lang) {
                    model.update(profile.copy(voiceLanguage = lang))
                    model.back()
                }
            }
        }
        return
    }
    val (title, values, current) = when (model.option) {
        Option.LAPS -> Triple(R.string.auto_lap, Profile.lapOptions, profile.lapMeters)
        Option.DISTANCE -> Triple(R.string.distance, Profile.distanceOptions, profile.everyMeters)
        Option.TIME -> Triple(R.string.duration, Profile.timeOptions, profile.everyMinutes)
        Option.DEVIATION -> Triple(R.string.off_route_alert, Profile.deviationOptions, profile.deviationMeters)
        Option.LANGUAGE -> return
    }
    WatchList(stringResource(title), model::back) {
        for (number in values) item {
            Action(interval(number, model.option == Option.TIME), selected = number == current) {
                val changed = when (model.option) {
                    Option.LAPS -> profile.copy(lapMeters = number)
                    Option.DISTANCE -> profile.copy(everyMeters = number)
                    Option.TIME -> profile.copy(everyMinutes = number)
                    Option.DEVIATION -> profile.copy(deviationMeters = number)
                    Option.LANGUAGE -> profile
                }
                model.update(changed)
                model.back()
            }
        }
    }
}
