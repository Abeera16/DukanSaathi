package com.dukansaathi.app.ui.feature.settings

import android.net.Uri

/** Hand-off from the Demo controls to the voice screen ("Replay Audio File"). */
object DemoBus {
    @Volatile var replayRequested: Boolean = false
    @Volatile var replayUri: Uri? = null
}
