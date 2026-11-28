package com.dukansaathi.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dukansaathi.app.DukanSaathiApp
import com.dukansaathi.app.R
import com.dukansaathi.app.core.designsystem.Ds
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DsIcons
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** App-wide snackbar: "Udhaar save ho gaya · Wapas" (10 s undo) and plain notices. */
object UndoController {
    data class Event(val message: String, val txnId: Long? = null, val id: Long = System.nanoTime())
    private val _event = MutableStateFlow<Event?>(null)
    val event: StateFlow<Event?> = _event
    fun show(message: String, txnId: Long? = null) { _event.value = Event(message, txnId) }
    fun clear(id: Long) { if (_event.value?.id == id) _event.value = null }
}

@Composable
fun BoxScope.GlobalSnackbar() {
    val ev by UndoController.event.collectAsState()
    val app = LocalContext.current.applicationContext as DukanSaathiApp
    val scope = rememberCoroutineScope()
    val e = ev ?: return
    LaunchedEffect(e.id) { delay(if (e.txnId != null) 10_000 else 4_000); UndoController.clear(e.id) }
    Row(
        Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 88.dp)
            .fillMaxWidth().heightIn(min = 52.dp).shadow(6.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp))
            .background(DsColors.Primary).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(DsIcons.Check, null, tint = Color.White, modifier = Modifier.size(20.dp))
        Text(e.message, style = Ds.type.sm.copy(color = Color.White, fontSize = Ds.type.body1.fontSize * 0.95f), modifier = Modifier.weight(1f).padding(start = 10.dp))
        if (e.txnId != null) {
            Box(Modifier.clickable {
                scope.launch { app.container.entryRepository.undo(e.txnId); UndoController.clear(e.id) }
            }.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(stringResource(R.string.undo), style = Ds.type.sm.copy(color = DsColors.GoldOnMaroon, fontWeight = FontWeight.SemiBold))
            }
        }
    }
}
