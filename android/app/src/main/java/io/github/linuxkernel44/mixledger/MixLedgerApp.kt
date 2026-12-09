package io.github.linuxkernel44.mixledger

import android.app.Application

class MixLedgerApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
