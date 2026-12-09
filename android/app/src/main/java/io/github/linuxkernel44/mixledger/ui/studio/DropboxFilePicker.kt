package io.github.linuxkernel44.mixledger.ui.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.ui.components.Eyebrow
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxCard
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.components.MxTextField
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme
import io.github.linuxkernel44.mixledger.ui.util.sizeLabel

/** Browse Dropbox for one audio file (a mix or a reference), then confirm with an optional (or required) label. */
@Composable
fun DropboxFilePicker(
    heading: String,
    confirmText: String,
    labelRequired: Boolean,
    onConfirm: (path: String, label: String) -> Unit,
    onClose: () -> Unit,
) {
    val env = LocalStudio.current
    var path by rememberSaveable { mutableStateOf("") }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var label by rememberSaveable { mutableStateOf("") }
    val listing = rememberResource("browse", path) { env.repo.dropboxBrowse(path) }
    MxCard {
        Eyebrow(heading)
        MxText(path.ifEmpty { "/" }, style = MixTheme.type.mono)
        Loaded(listing) { l ->
            if (l.entries.isEmpty()) Muted("No folders or audio files here.")
            else FlushCardInline {
                l.entries.forEachIndexed { i, e ->
                    ListRow(
                        (if (e.isFolder) "📁 " else "") + e.name,
                        sub = if (e.isFolder) null else sizeLabel(e.size),
                        first = i == 0,
                        onClick = {
                            if (e.isFolder) { path = e.path; picked = null }
                            else { picked = e.path; if (label.isBlank()) label = e.name.substringBeforeLast('.') }
                        },
                    )
                }
            }
        }
        picked?.let { p ->
            MxText("Selected: ${p.substringAfterLast('/')}", style = MixTheme.type.bodyStrong)
            MxTextField(label, { label = it }, label = if (labelRequired) "Label" else "Label (optional)", placeholder = if (labelRequired) "For example: Reference mix" else "For example: Warmer low end")
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MxButton("Up", { path = path.substringBeforeLast('/', ""); picked = null }, style = MxButtonStyle.Ghost, small = true, enabled = path.isNotEmpty())
            MxButton(confirmText, { onConfirm(picked!!, label.trim()) }, small = true, enabled = picked != null && (!labelRequired || label.isNotBlank()))
            MxButton("Cancel", onClose, style = MxButtonStyle.Ghost, small = true)
        }
    }
}
