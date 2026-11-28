package com.dukansaathi.app.ui.feature.voice

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dukansaathi.app.DukanSaathiApp
import com.dukansaathi.app.data.prefs.VoiceEngine
import com.dukansaathi.app.data.repository.EntryRequest
import com.dukansaathi.app.data.repository.ShopSnapshot
import com.dukansaathi.app.domain.ledger.Ledger
import com.dukansaathi.app.domain.model.Customer
import com.dukansaathi.app.domain.model.EntrySource
import com.dukansaathi.app.domain.model.LineItem
import com.dukansaathi.app.domain.model.Product
import com.dukansaathi.app.domain.model.TxnType
import com.dukansaathi.app.domain.nlu.FollowUp
import com.dukansaathi.app.domain.nlu.Proposal
import com.dukansaathi.app.domain.nlu.VoiceParser
import com.dukansaathi.app.voice.AudioPlayer
import com.dukansaathi.app.voice.SpeechCapture
import com.dukansaathi.app.voice.SpeechEvent
import com.dukansaathi.app.voice.WavRecorder
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

enum class VoicePhase { Idle, Listening, Processing, FollowUp, Proposal, Error }
enum class VoiceError { NoMatch, NoRecognizer, Network }

data class VoiceState(
    val phase: VoicePhase = VoicePhase.Idle,
    val partial: String = "",
    val levels: List<Float> = emptyList(),
    val seconds: Int = 0,
    val proposal: Proposal? = null,
    val error: VoiceError? = null,
    val answering: Boolean = false,
    val confirmOpen: Boolean = false,
    val saving: Boolean = false,
    val weakSignal: Boolean = false,
    val promiseDay: Long? = null,
    val snap: ShopSnapshot? = null,
) {
    val customers: List<Customer> get() = snap?.customers ?: emptyList()
    val products: List<Product> get() = snap?.products ?: emptyList()
    fun balanceOf(id: Long?): Long = if (id == null || snap == null) 0 else Ledger.balance(snap.txns.filter { it.customerId == id })
}

class VoiceViewModel(private val app: DukanSaathiApp) : ViewModel() {
    private val c = app.container
    private val capture = SpeechCapture(app)
    private val recorder = WavRecorder(File(app.filesDir, "recordings"))
    private val player = AudioPlayer(app)
    private val _state = MutableStateFlow(VoiceState())
    val state: StateFlow<VoiceState> = _state
    private var timer: Job? = null
    private var startedAt = 0L

    init {
        viewModelScope.launch { c.snapshotRepository.snapshot.collect { s -> _state.update { it.copy(snap = s) } } }
        viewModelScope.launch {
            capture.events.collect { e ->
                when (e) {
                    is SpeechEvent.Partial -> _state.update { it.copy(partial = e.text) }
                    is SpeechEvent.Level -> _state.update { it.copy(levels = (it.levels + e.value).takeLast(40)) }
                    is SpeechEvent.Final -> onTranscript(e.text)
                    is SpeechEvent.Error -> onError(if (e.noMatch) VoiceError.NoMatch else VoiceError.Network)
                    SpeechEvent.Ready -> Unit
                }
            }
        }
    }

    private val engine: VoiceEngine get() = c.prefs.voiceEngine

    fun start(answering: Boolean = false) {
        if (_state.value.phase == VoicePhase.Listening) return
        player.stop()
        startedAt = System.currentTimeMillis()
        _state.update { it.copy(phase = VoicePhase.Listening, partial = "", levels = emptyList(), seconds = 0, error = null, answering = answering, weakSignal = false) }
        timer?.cancel()
        timer = viewModelScope.launch { while (true) { delay(1000); _state.update { it.copy(seconds = it.seconds + 1) } } }
        if (engine == VoiceEngine.RECORD) {
            recorder.start(viewModelScope) { lvl -> _state.update { it.copy(levels = (it.levels + lvl).takeLast(40)) } }
        } else {
            if (!capture.isAvailable) { onError(VoiceError.NoRecognizer); return }
            capture.start(languageTag())
        }
    }

    /** Push-to-talk release. Very short presses are treated as "tap to keep listening". */
    fun stop() {
        if (_state.value.phase != VoicePhase.Listening) return
        if (System.currentTimeMillis() - startedAt < 400) return
        timer?.cancel()
        _state.update { it.copy(phase = VoicePhase.Processing) }
        if (engine == VoiceEngine.RECORD) viewModelScope.launch { transcribeRecording() } else capture.stop()
    }

    fun cancel() {
        timer?.cancel()
        capture.cancel()
        viewModelScope.launch { recorder.stop() }
        _state.update { it.copy(phase = if (it.proposal != null) VoicePhase.Proposal else VoicePhase.Idle) }
    }

    private fun languageTag(): String {
        val langs = _state.value.snap?.shop?.voiceLanguages ?: "ur"
        return if (langs.startsWith("en")) "en-PK" else "ur-PK"
    }

    private suspend fun transcribeRecording() {
        val wav = recorder.stop()
        if (wav == null) { onError(VoiceError.NoMatch); return }
        c.prefs.lastRecordingPath = wav.absolutePath
        transcribeFile(wav, recorder.lastPcm)
    }

    private suspend fun transcribeFile(wav: File, pcm: File?) {
        val api = c.remoteApi
        if (api != null) {
            try {
                val part = MultipartBody.Part.createFormData("audio", wav.name, wav.asRequestBody("audio/wav".toMediaType()))
                val result = api.transcribe(part, "ur".toRequestBody("text/plain".toMediaType()))
                onTranscript(result.text); return
            } catch (_: Exception) { /* fall through to on-device */ }
        }
        if (pcm != null && capture.recognizeFile(pcm, languageTag())) return // result arrives via events
        onError(if (api == null) VoiceError.NoRecognizer else VoiceError.Network)
    }

    /** Demo control "Replay Audio File": plays the last recording (or a picked WAV) and runs it through the pipeline. */
    fun replay(uri: Uri?) {
        viewModelScope.launch {
            val file: File? = when {
                uri != null -> copyToCache(uri)
                else -> c.prefs.lastRecordingPath?.let { File(it) }?.takeIf { it.exists() }
            }
            if (file == null) { onError(VoiceError.NoMatch); return@launch }
            _state.update { it.copy(phase = VoicePhase.Processing, partial = "") }
            runCatching { player.play(Uri.fromFile(file)) }
            val pcm = File(file.parentFile, file.nameWithoutExtension + ".pcm").takeIf { it.exists() }
                ?: File(app.cacheDir, "replay.pcm").takeIf { recorder.wavToPcm(file, it) }
            transcribeFile(file, pcm)
        }
    }

    private fun copyToCache(uri: Uri): File? = runCatching {
        val out = File(app.cacheDir, "replay.wav")
        app.contentResolver.openInputStream(uri)?.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
        out
    }.getOrNull()

    private fun onTranscript(text: String) {
        timer?.cancel()
        val s = _state.value
        val p = if (s.answering && s.proposal != null) VoiceParser.answer(s.proposal, text, s.customers)
        else VoiceParser.parse(text, s.products, s.customers)
        _state.update {
            it.copy(
                partial = if (it.answering) it.proposal?.transcript ?: text else text,
                proposal = p, answering = false,
                phase = if (p.followUp != null) VoicePhase.FollowUp else VoicePhase.Proposal,
            )
        }
    }

    private fun onError(e: VoiceError) {
        timer?.cancel()
        _state.update { it.copy(phase = if (it.answering && it.proposal != null) VoicePhase.FollowUp else VoicePhase.Error, error = e, answering = false, weakSignal = e == VoiceError.Network) }
    }

    // ---- follow-up & edits
    fun answerText(text: String) { _state.update { it.copy(answering = true) }; onTranscript(text) }
    fun pickCustomer(cu: Customer) = editProposal { it.copy(customer = cu, newCustomerName = null) }
    fun newCustomer(name: String) = editProposal { it.copy(customer = null, newCustomerName = name.trim()) }
    fun setType(t: TxnType) = editProposal { it.copy(type = t) }
    fun setAmount(text: String) = editProposal { it.copy(explicitAmount = text.filter(Char::isDigit).toLongOrNull()) }
    fun setPromise(day: Long?) { _state.update { it.copy(promiseDay = day) } }
    fun changeQty(index: Int, delta: Double) = editProposal { p ->
        p.copy(items = p.items.mapIndexed { i, li -> if (i == index) li.copy(quantity = (li.quantity + delta).coerceAtLeast(0.5)) else li }, explicitAmount = null)
    }
    fun removeItem(index: Int) = editProposal { p -> p.copy(items = p.items.filterIndexed { i, _ -> i != index }, explicitAmount = null) }
    fun addItem(prod: Product) = editProposal { p -> p.copy(items = p.items + LineItem(prod.id, prod.name, 1.0, prod.unit, prod.price), explicitAmount = null) }
    fun setProduct(prod: Product?, name: String) = editProposal { it.copy(productId = prod?.id, productName = prod?.name ?: name) }
    fun setQuantity(q: Double) = editProposal { it.copy(quantity = q.coerceAtLeast(0.0)) }

    private fun editProposal(f: (Proposal) -> Proposal) {
        _state.update { s ->
            val p = s.proposal?.let(f) ?: return@update s
            val withFollow = p.copy(followUp = VoiceParser.missing(p))
            s.copy(proposal = withFollow, phase = if (s.phase == VoicePhase.FollowUp && withFollow.followUp == null) VoicePhase.Proposal else s.phase)
        }
    }

    fun openConfirm() { _state.update { it.copy(confirmOpen = true) } }
    fun closeConfirm() { _state.update { it.copy(confirmOpen = false) } }
    fun discard() { _state.update { VoiceState(snap = it.snap) } }

    fun save(onSaved: (customerId: Long?, txnId: Long) -> Unit) {
        val s = _state.value
        val p = s.proposal ?: return
        val type = p.type ?: return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val id = c.entryRepository.record(
                EntryRequest(
                    type = type, amount = p.amount, customerId = p.customer?.id, newCustomerName = p.newCustomerName,
                    items = p.items, productId = p.productId, productName = p.productName, quantity = p.quantity,
                    method = if (type == TxnType.SALE || type == TxnType.PAYMENT) p.method else null,
                    source = EntrySource.VOICE, promiseEpochDay = s.promiseDay,
                )
            )
            _state.update { it.copy(saving = false, confirmOpen = false) }
            onSaved(p.customer?.id, id)
        }
    }

    override fun onCleared() {
        capture.release(); player.stop()
        super.onCleared()
    }
}
