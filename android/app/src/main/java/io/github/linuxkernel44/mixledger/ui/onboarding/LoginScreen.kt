package io.github.linuxkernel44.mixledger.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.linuxkernel44.mixledger.ui.app.FormState
import io.github.linuxkernel44.mixledger.ui.components.BrandLine
import io.github.linuxkernel44.mixledger.ui.components.GlassScaffold
import io.github.linuxkernel44.mixledger.ui.components.MxButton
import io.github.linuxkernel44.mixledger.ui.components.MxButtonStyle
import io.github.linuxkernel44.mixledger.ui.components.MxCard
import io.github.linuxkernel44.mixledger.ui.components.MxIconButton
import io.github.linuxkernel44.mixledger.ui.components.MxIcons
import io.github.linuxkernel44.mixledger.ui.components.MxText
import io.github.linuxkernel44.mixledger.ui.components.MxTextField
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme

/** Studio sign-in: user name, password, and an authenticator or recovery code, like the web. */
@Composable
fun LoginScreen(
    host: String,
    form: FormState,
    onSubmit: (username: String, password: String, code: String) -> Unit,
    onChangeServer: () -> Unit,
    onEdit: () -> Unit,
) {
    val c = MixTheme.colors
    val focus = LocalFocusManager.current
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }

    GlassScaffold { _ ->
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            BrandLine()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MxText("Sign in", style = MixTheme.type.display)
                MxText("Studio access for the engineer.", color = c.body)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MxText(host, style = MixTheme.type.mono, color = c.muted, modifier = Modifier.weight(1f), maxLines = 1)
                    MxButton("Change server", onChangeServer, style = MxButtonStyle.Ghost, small = true)
                }
            }
            MxCard {
                if (form.notice != null) MxText(form.notice, color = c.body, style = MixTheme.type.bodyStrong)
                MxTextField(
                    username, { username = it; onEdit() }, label = "Username",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }),
                )
                MxTextField(
                    password, { password = it; onEdit() }, label = "Password",
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }),
                    trailing = {
                        MxIconButton(MxIcons.Eye, if (showPassword) "Hide password" else "Show password", { showPassword = !showPassword }, size = 36.dp, filled = false)
                    },
                )
                MxTextField(
                    code, { code = it; onEdit() }, label = "Authenticator or recovery code", mono = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onGo = { onSubmit(username, password, code) }),
                )
                if (form.error != null) MxText(form.error, color = c.accent, style = MixTheme.type.bodyStrong)
                MxButton(if (form.busy) "Signing in..." else "Sign in", { onSubmit(username, password, code) }, enabled = !form.busy, fullWidth = true)
            }
            MxText(
                "Are you a client? You don't need an account. Open the private link your engineer sent you.",
                style = MixTheme.type.meta, color = c.muted,
            )
        }
    }
}
