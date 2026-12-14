package com.fabledsword.minstrel.settings.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fabledsword.minstrel.settings.data.NormalizationBoost
import com.fabledsword.minstrel.settings.data.NormalizationMode
import com.fabledsword.minstrel.settings.data.NormalizationPrefs
import com.fabledsword.minstrel.theme.ChoiceRow
import com.fabledsword.minstrel.theme.Section
import com.fabledsword.minstrel.theme.SwitchRow

/**
 * Volume leveling. The choice is stored on the server, so the
 * web player and casts follow it too.
 */
@Composable
fun NormalizationCard(viewModel: NormalizationViewModel = hiltViewModel()) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    NormalizationCardContent(prefs = prefs, onChange = viewModel::update)
}

@Composable
internal fun NormalizationCardContent(
    prefs: NormalizationPrefs,
    onChange: (NormalizationPrefs) -> Unit,
) {
    Section("Volume leveling") {
        ChoiceRow(
            title = "Leveling",
            summary = modeHint(prefs.mode),
            options = NormalizationMode.entries.map { it to modeLabel(it) },
            selected = prefs.mode,
            onSelect = { onChange(prefs.copy(mode = it)) },
        )
        if (prefs.mode != NormalizationMode.OFF) {
            ChoiceRow(
                title = "Target loudness",
                options = NormalizationPrefs.TARGETS.map { it to "$it LUFS" },
                selected = prefs.targetLufs,
                onSelect = { onChange(prefs.copy(targetLufs = it)) },
            )
            SwitchRow(
                title = "Boost quiet tracks fully",
                summary = "A limiter catches the peaks",
                checked = prefs.boost == NormalizationBoost.LIMITER,
                onCheckedChange = { on ->
                    val boost = if (on) NormalizationBoost.LIMITER else NormalizationBoost.HEADROOM
                    onChange(prefs.copy(boost = boost))
                },
            )
        }
    }
}

private fun modeLabel(mode: NormalizationMode): String =
    when (mode) {
        NormalizationMode.OFF -> "Off"
        NormalizationMode.AUTO -> "Auto"
        NormalizationMode.TRACK -> "Track"
        NormalizationMode.ALBUM -> "Album"
    }

private fun modeHint(mode: NormalizationMode): String =
    when (mode) {
        NormalizationMode.OFF -> "Tracks play at their mastered volume."
        NormalizationMode.AUTO -> "Album gain for whole albums, track gain otherwise."
        NormalizationMode.TRACK -> "Every track at the same loudness."
        NormalizationMode.ALBUM -> "Albums keep their own quiet and loud tracks."
    }
