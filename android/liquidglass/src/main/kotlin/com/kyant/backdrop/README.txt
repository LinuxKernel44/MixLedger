Vendored from https://github.com/Kyant0/AndroidLiquidGlass (backdrop 2.0.1, Apache-2.0).

Local changes (see /android/NOTICE.md):
- DrawBackdropModifier.kt / BackdropEffectScope.kt: a render-resolution scale (BackdropRendering.scale), first added for OpenLiquidLauncher.
- internal/Paint.kt: uses Paint.nativePaint, because asFrameworkPaint() is deprecated as an error in Compose 1.13.
