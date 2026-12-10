package io.github.linuxkernel44.mixledger.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.data.client.LinkKind
import io.github.linuxkernel44.mixledger.data.client.SavedLink
import io.github.linuxkernel44.mixledger.ui.app.FormState
import io.github.linuxkernel44.mixledger.ui.studio.ListRow
import io.github.linuxkernel44.mixledger.ui.components.BrandLine
import io.github.linuxkernel44.mixledger.ui.components.Eyebrow
import io.github.linuxkernel44.mixledger.ui.components.GlassScaffold
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxCard
import io.github.linuxkernel44.mixledger.ui.components.MxIcons
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.components.MxTextField
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme

/** First launch: which MixLedger server should the app talk to? */
@Composable
fun SetupScreen(
    form: FormState,
    onSubmit: (String) -> Unit,
    onDemo: () -> Unit,
    onEdit: () -> Unit,
    linkForm: FormState = FormState(),
    links: List<SavedLink> = emptyList(),
    onOpenLink: (String) -> Unit = {},
    onOpenSaved: (String) -> Unit = {},
    onForgetSaved: (String) -> Unit = {},
    onLinkEdit: () -> Unit = {},
) {
    val c = MixTheme.colors
    var address by rememberSaveable { mutableStateOf("") }
    var link by rememberSaveable { mutableStateOf("") }
    GlassScaffold { _ ->
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            BrandLine()
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Eyebrow("For mixing and mastering engineers")
                MxText("Every mix.\nEvery note.", style = MixTheme.type.display)
                MxText("One ledger.", style = MixTheme.type.display.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic), color = MixTheme.colors.primary)
            }
            MxText(
                "Connect the app to your MixLedger server. It stays private: the app talks only to the address you enter here.",
                color = c.body,
            )
            MxCard {
                MxTextField(
                    value = address,
                    onValueChange = { address = it; onEdit() },
                    label = "Server address",
                    placeholder = "mixledger.example.com",
                    isError = form.error != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onGo = { onSubmit(address) }),
                )
                if (form.error != null) MxText(form.error, color = c.accent, style = MixTheme.type.bodyStrong)
                MxButton(if (form.busy) "Checking..." else "Continue", { onSubmit(address) }, enabled = !form.busy, fullWidth = true)
            }
            if (links.isNotEmpty()) {
                MxCard(padding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)) {
                    Eyebrow("Your links", Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
                    links.forEachIndexed { i, l ->
                        ListRow(
                            l.title, first = i == 0, onClick = { onOpenSaved(l.id) },
                            sub = (if (l.linkKind == LinkKind.Delivery) "Delivery" else "Project") + " · " + (l.serverUrl?.host ?: ""),
                            trailing = { MxButton("Forget", { onForgetSaved(l.id) }, style = MxButtonStyle.Ghost, small = true) },
                        )
                    }
                }
            }
            MxCard {
                MxText("Are you a client?", style = MixTheme.type.bodyStrong)
                MxText("Paste the private link your engineer sent you. You don't need an account.", color = c.body, style = MixTheme.type.meta)
                MxTextField(
                    value = link,
                    onValueChange = { link = it; onLinkEdit() },
                    label = "Private link",
                    placeholder = "https://.../p/...",
                    isError = linkForm.error != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onGo = { onOpenLink(link) }),
                )
                if (linkForm.error != null) MxText(linkForm.error, color = c.accent, style = MixTheme.type.bodyStrong)
                MxButton(if (linkForm.busy) "Opening..." else "Open link", { onOpenLink(link) }, enabled = !linkForm.busy, style = MxButtonStyle.Ghost, icon = MxIcons.Link, fullWidth = true)
            }
            MxCard {
                MxText("Just looking around?", style = MixTheme.type.bodyStrong)
                MxText("Try the demo with sample projects. No server, no account, nothing leaves your phone.", color = c.body, style = MixTheme.type.meta)
                MxButton("Try the demo", onDemo, style = MxButtonStyle.Ghost, icon = MxIcons.Sparkle, fullWidth = true)
            }
        }
    }
}
