package dev.oalabs.isik

import android.app.Application
import android.content.Context
import android.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.oalabs.isik.govee.GoveeDevice
import dev.oalabs.isik.govee.GoveeLan
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

enum class SearchStatus { Searching, Ready, NotFound }

enum class Effect(val label: String) {
    None("Sabit"),
    Breath("Nefes"),
    Rainbow("Gökkuşağı"),
}

data class LightState(
    val status: SearchStatus = SearchStatus.Searching,
    val device: GoveeDevice? = null,
    val on: Boolean = true,
    val brightness: Int = 80,
    /** ARGB renk */
    val color: Int = 0xFFC45AF0.toInt(),
    val effect: Effect = Effect.None,
)

class LightViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("oa_isik", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(LightState())
    val state: StateFlow<LightState> = _state.asStateFlow()

    // Kaydırıcı hareket ederken ışığı komuta boğmamak için son değer kuyruğu.
    private val colorQueue = Channel<Int>(Channel.CONFLATED)
    private val brightQueue = Channel<Int>(Channel.CONFLATED)
    private var effectJob: Job? = null

    init {
        viewModelScope.launch {
            for (c in colorQueue) {
                val ip = _state.value.device?.ip ?: continue
                GoveeLan.color(ip, Color.red(c), Color.green(c), Color.blue(c))
                delay(70)
            }
        }
        viewModelScope.launch {
            for (b in brightQueue) {
                val ip = _state.value.device?.ip ?: continue
                GoveeLan.brightness(ip, b)
                delay(70)
            }
        }

        val savedIp = prefs.getString("ip", null)
        if (savedIp != null) {
            val saved = GoveeDevice(
                ip = savedIp,
                id = prefs.getString("id", "") ?: "",
                sku = prefs.getString("sku", "Govee") ?: "Govee",
            )
            _state.update { it.copy(status = SearchStatus.Ready, device = saved) }
            refresh()
        }
        scan()
    }

    fun scan() {
        viewModelScope.launch {
            if (_state.value.device == null) {
                _state.update { it.copy(status = SearchStatus.Searching) }
            }
            val list = GoveeLan.scan(getApplication())
            val savedId = prefs.getString("id", null)
            val pick = list.firstOrNull { it.id == savedId } ?: list.firstOrNull()
            if (pick != null) {
                save(pick)
                _state.update { it.copy(status = SearchStatus.Ready, device = pick) }
                refresh()
            } else if (_state.value.device == null) {
                _state.update { it.copy(status = SearchStatus.NotFound) }
            }
        }
    }

    fun useManualIp(ip: String) {
        val clean = ip.trim()
        if (clean.isEmpty()) return
        val dev = GoveeDevice(clean, prefs.getString("id", "") ?: "", "Govee")
        save(dev)
        _state.update { it.copy(status = SearchStatus.Ready, device = dev) }
        refresh()
    }

    fun refresh() {
        val ip = _state.value.device?.ip ?: return
        viewModelScope.launch {
            val s = GoveeLan.status(ip) ?: return@launch
            _state.update {
                it.copy(
                    on = s.on,
                    brightness = s.brightness.coerceIn(1, 100),
                    color = Color.rgb(s.r, s.g, s.b),
                )
            }
        }
    }

    fun setOn(on: Boolean) {
        if (!on) stopEffect()
        _state.update { it.copy(on = on) }
        val ip = _state.value.device?.ip ?: return
        viewModelScope.launch { GoveeLan.turn(ip, on) }
    }

    fun setBrightness(value: Int) {
        if (_state.value.effect == Effect.Breath) stopEffect()
        _state.update { it.copy(brightness = value) }
        brightQueue.trySend(value)
    }

    fun setColor(argb: Int) {
        stopEffect()
        ensureOn()
        _state.update { it.copy(color = argb) }
        colorQueue.trySend(argb)
    }

    fun setHue(hue: Float) = setColor(Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))

    fun setEffect(effect: Effect) {
        stopEffect()
        _state.update { it.copy(effect = effect) }
        if (effect == Effect.None) {
            colorQueue.trySend(_state.value.color)
            brightQueue.trySend(_state.value.brightness)
            return
        }
        ensureOn()
        effectJob = viewModelScope.launch {
            var t = 0.0
            while (isActive) {
                when (effect) {
                    Effect.Rainbow -> {
                        val c = Color.HSVToColor(floatArrayOf(((t * 40) % 360).toFloat(), 1f, 1f))
                        _state.update { it.copy(color = c) }
                        colorQueue.trySend(c)
                    }
                    Effect.Breath -> {
                        // 8 saniyelik nefes: 4 sn açıl, 4 sn kısıl.
                        val v = (10 + 90 * (0.5 - 0.5 * sin(t * 2 * PI / 8 + PI / 2))).roundToInt()
                        brightQueue.trySend(v.coerceIn(1, 100))
                    }
                    Effect.None -> Unit
                }
                delay(150)
                t += 0.15
            }
        }
    }

    private fun stopEffect() {
        effectJob?.cancel()
        effectJob = null
        if (_state.value.effect != Effect.None) {
            _state.update { it.copy(effect = Effect.None) }
        }
    }

    private fun ensureOn() {
        if (!_state.value.on) setOn(true)
    }

    private fun save(d: GoveeDevice) {
        prefs.edit().putString("ip", d.ip).putString("id", d.id).putString("sku", d.sku).apply()
    }
}
