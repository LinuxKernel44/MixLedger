package io.github.linuxkernel44.mixledger

import android.app.Application
import io.github.linuxkernel44.mixledger.data.GlassSettingsStore

class MixLedgerApp : Application() {
    val glassSettings: GlassSettingsStore by lazy { GlassSettingsStore(this) }
}
