# Third-party notices (Android app)

MixLedger for Android is built from the following open-source components.

## AndroidLiquidGlass (`com.kyant.backdrop`)

- Copyright Kyant0, licensed under the Apache License 2.0: <https://github.com/Kyant0/AndroidLiquidGlass>
- Vendored in [`liquidglass/`](liquidglass/src/main/kotlin/com/kyant/backdrop) (version 2.0.1 sources, Compose Multiplatform `commonMain` and `androidMain` merged).
- Modified, first for OpenLiquidLauncher and reused here: a render-resolution scale (`BackdropRendering.scale`) that powers the *Effects resolution* setting, and the `nativePaint` call updated for Compose 1.13.
- The original license text is kept in `liquidglass/src/main/kotlin/com/kyant/backdrop/LICENSE.txt`.

## Shapes (`io.github.kyant0:shapes`)

Copyright Kyant0, Apache License 2.0: <https://github.com/Kyant0/Shapes>

## Fonts (SIL Open Font License 1.1)

| Font | Use | License text |
|---|---|---|
| Figtree | Interface text and headlines | `app/src/main/assets/licenses/OFL-Figtree.txt` |
| JetBrains Mono | Timecodes, tokens | `app/src/main/assets/licenses/OFL-JetBrainsMono.txt` |

The web app uses its own fonts (Inter, Instrument Serif, JetBrains Mono).

## AndroidX, Jetpack Compose, Kotlin, kotlinx.coroutines

Apache License 2.0.
