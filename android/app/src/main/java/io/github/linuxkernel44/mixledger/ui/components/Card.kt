package io.github.linuxkernel44.mixledger.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.linuxkernel44.mixledger.ui.glass.ProvideBackdrop
import io.github.linuxkernel44.mixledger.ui.theme.MixDims
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme

/**
 * The web's `.card`: white panel, hairline border, 16 dp corners. It records its own background into a layer and
 * publishes it as the backdrop for the glass controls inside, so a glass button on a card refracts the card, not the page.
 */
@Composable
fun MxCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = MixTheme.colors
    val shape = RoundedCornerShape(MixDims.cardRadius)
    val backdrop = rememberLayerBackdrop()
    Box(modifier.fillMaxWidth()) {
        Box(
            Modifier.matchParentSize()
                .layerBackdrop(backdrop)
                .background(c.panel, shape)
                .border(1.dp, c.line, shape),
        )
        ProvideBackdrop(backdrop) {
            Column(Modifier.fillMaxWidth().padding(padding), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
    }
}
