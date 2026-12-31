package app.ajimi.ui.appearance

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.data.appearance.AppearanceStore
import app.ajimi.ui.map.MapFace
import app.ajimi.ui.map.MapFaceIcon
import app.ajimi.ui.theme.Palette
import app.ajimi.ui.theme.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class AppearanceViewModel @Inject constructor(private val store: AppearanceStore) : ViewModel() {
    val appearance = store.appearance
    fun palette(palette: Palette) = store.set(appearance.value.copy(palette = palette))
    fun mode(mode: ThemeMode) = store.set(appearance.value.copy(mode = mode))
    fun mapFace(face: MapFace) = store.set(appearance.value.copy(mapFace = face))
}

@Composable
fun AppearanceScreen(viewModel: AppearanceViewModel = hiltViewModel()) {
    val current by viewModel.appearance.collectAsStateWithLifecycle()
    val systemDark = isSystemInDarkTheme()

    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.appearance_mode), style = MaterialTheme.typography.titleMedium)
        val modes = listOf(
            ThemeMode.SYSTEM to R.string.appearance_mode_system,
            ThemeMode.LIGHT to R.string.appearance_mode_light,
            ThemeMode.DARK to R.string.appearance_mode_dark,
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            modes.forEachIndexed { index, (mode, label) ->
                SegmentedButton(
                    selected = current.mode == mode,
                    onClick = { viewModel.mode(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                ) { Text(stringResource(label), maxLines = 1) }
            }
        }
        if (current.palette.hasOneMode) {
            Text(
                stringResource(R.string.appearance_one_mode),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Text(stringResource(R.string.appearance_map_face), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.appearance_map_face_explain),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MapFace.entries.forEach { face -> FaceTile(face, face == current.mapFace) { viewModel.mapFace(face) } }
        }

        Text(stringResource(R.string.appearance_palette), style = MaterialTheme.typography.titleMedium)
        Palette.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { palette ->
                    PaletteTile(
                        palette = palette,
                        dark = palette.isDark(current.mode, systemDark),
                        selected = palette == current.palette,
                        onClick = { viewModel.palette(palette) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
        Text(
            stringResource(R.string.appearance_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FaceTile(face: MapFace, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val border = if (selected) {
        BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }
    Column(
        Modifier
            .clip(shape)
            .border(border, shape)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .widthIn(min = 96.dp)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MapFaceIcon(face, 48.dp)
        Text(stringResource(face.label), style = MaterialTheme.typography.labelLarge)
    }
}

/** Une vignette : le fond, deux cartes et l'accent de la palette, dans le mode où elle s'affichera. */
@Composable
private fun PaletteTile(palette: Palette, dark: Boolean, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val scheme = palette.scheme(dark)
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .clip(shape)
            .border(
                if (selected) {
                    BorderStroke(
                        3.dp,
                        MaterialTheme.colorScheme.primary,
                    )
                } else {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                },
                shape,
            )
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(scheme.background)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(scheme.primary))
                Box(Modifier.padding(start = 6.dp).height(6.dp).width(40.dp).clip(CircleShape).background(scheme.onSurface))
            }
            repeat(2) { i ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(18.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (i == 0) scheme.primaryContainer else scheme.surfaceContainerHighest),
                )
            }
        }
        Text(
            stringResource(palette.label),
            fontFamily = if (palette.monospace) FontFamily.Monospace else null,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}
