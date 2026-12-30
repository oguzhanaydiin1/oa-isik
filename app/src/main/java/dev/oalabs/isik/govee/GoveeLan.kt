package dev.oalabs.isik.govee

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Ağda bulunan bir Govee ışığı. */
data class GoveeDevice(val ip: String, val id: String, val sku: String)

/** Işığın o anki durumu (devStatus cevabı). */
data class GoveeStatus(val on: Boolean, val brightness: Int, val r: Int, val g: Int, val b: Int)

/** Bağlantı testi ekranında gösterilen kayıt satırları. */
object LanLog {
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.ROOT)
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    fun add(text: String) {
        val line = fmt.format(Date()) + "  " + text
        _lines.update { (listOf(line) + it).take(80) }
    }

    fun clear() = _lines.update { emptyList() }

    fun all(): String = _lines.value.reversed().joinToString("\n")
}

/**
 * Govee'nin yerel ağ (LAN) API'si.
 * - Keşif: 239.255.255.250:4001 adresine "scan" gönderilir, cihazlar 4002 portuna cevap verir.
 * - Komutlar: cihazın IP'sine, 4003 portuna JSON gönderilir.
 * Govee Home uygulamasında ışığın ayarlarından "LAN Control" açık olmalı.
 *
 * Bütün soketler Wi-Fi ağına bağlanır: telefon mobil veri ya da VPN kullanıyorsa
 * paketler aksi halde ev ağına değil oraya gidebilir.
 */
object GoveeLan {
    private const val MULTICAST = "239.255.255.250"
    private const val SCAN_PORT = 4001
    private const val LISTEN_PORT = 4002
    private const val CMD_PORT = 4003

    private lateinit var app: Context

    // 4002 portunu aynı anda tek bir iş dinlesin.
    private val listenLock = Mutex()

    fun init(context: Context) {
        app = context.applicationContext
    }

    @Suppress("DEPRECATION")
    private fun wifiNetwork(): Network? {
        if (!::app.isInitialized) return null
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return null
        return cm.allNetworks.firstOrNull {
            cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }

    /** Wi-Fi ağına bağlı bir UDP soketi. */
    private fun socket(bindPort: Int? = null): DatagramSocket {
        val s = DatagramSocket(null)
        s.reuseAddress = true
        s.bind(if (bindPort != null) InetSocketAddress(bindPort) else null)
        wifiNetwork()?.let { net ->
            try {
                net.bindSocket(s)
            } catch (e: Exception) {
                LanLog.add("Uyarı: soket Wi-Fi'a bağlanamadı (${e.javaClass.simpleName})")
            }
        }
        return s
    }

    fun networkInfo(): String {
        val wifi = wifiNetwork()
        return if (wifi != null) "Wi-Fi ağı bulundu" else "Wi-Fi ağı bulunamadı!"
    }

    suspend fun scan(timeoutMs: Long = 3000): List<GoveeDevice> =
        listenLock.withLock {
            withContext(Dispatchers.IO) {
                val wifi = app.getSystemService(WifiManager::class.java)
                val lock = wifi?.createMulticastLock("oa-isik")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
                val found = LinkedHashMap<String, GoveeDevice>()
                LanLog.add("Tarama başladı (${networkInfo()})")
                try {
                    socket(LISTEN_PORT).use { recv ->
                        recv.soTimeout = 400
                        val msg = cmd("scan", JSONObject().put("account_topic", "reserve"))
                        socket().use { send ->
                            val addr = InetAddress.getByName(MULTICAST)
                            repeat(2) {
                                send.send(DatagramPacket(msg, msg.size, addr, SCAN_PORT))
                            }
                        }
                        val end = System.currentTimeMillis() + timeoutMs
                        val buf = ByteArray(4096)
                        while (System.currentTimeMillis() < end) {
                            val p = DatagramPacket(buf, buf.size)
                            try {
                                recv.receive(p)
                            } catch (e: SocketTimeoutException) {
                                continue
                            }
                            val data = parse(p)?.takeIf { it.optString("cmd") == "scan" }
                                ?.optJSONObject("data") ?: continue
                            val ip = data.optString("ip").ifEmpty { p.address.hostAddress ?: "" }
                            val id = data.optString("device")
                            if (ip.isNotEmpty()) {
                                val dev = GoveeDevice(ip, id, data.optString("sku", "Govee"))
                                if (found.put(id.ifEmpty { ip }, dev) == null) {
                                    LanLog.add("Bulundu: ${dev.sku} · $ip (cevap ${p.address.hostAddress} adresinden)")
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    LanLog.add("Tarama hatası: ${e.javaClass.simpleName}: ${e.message}")
                } finally {
                    lock?.release()
                }
                if (found.isEmpty()) LanLog.add("Tarama bitti: cihaz cevap vermedi")
                found.values.toList()
            }
        }

    suspend fun status(ip: String, timeoutMs: Long = 1500): GoveeStatus? =
        listenLock.withLock {
            withContext(Dispatchers.IO) {
                try {
                    socket(LISTEN_PORT).use { recv ->
                        recv.soTimeout = 300
                        sendRaw(ip, cmd("devStatus", JSONObject()))
                        val end = System.currentTimeMillis() + timeoutMs
                        val buf = ByteArray(4096)
                        while (System.currentTimeMillis() < end) {
                            val p = DatagramPacket(buf, buf.size)
                            try {
                                recv.receive(p)
                            } catch (e: SocketTimeoutException) {
                                continue
                            }
                            val msg = parse(p) ?: continue
                            if (msg.optString("cmd") != "devStatus") continue
                            val d = msg.optJSONObject("data") ?: continue
                            val c = d.optJSONObject("color")
                            val st = GoveeStatus(
                                on = d.optInt("onOff", 1) == 1,
                                brightness = d.optInt("brightness", 100),
                                r = c?.optInt("r") ?: 255,
                                g = c?.optInt("g") ?: 255,
                                b = c?.optInt("b") ?: 255,
                            )
                            LanLog.add(
                                "Durum: ${if (st.on) "açık" else "kapalı"}, %${st.brightness}, " +
                                    "renk ${st.r},${st.g},${st.b}",
                            )
                            return@withContext st
                        }
                        LanLog.add("Durum sorusuna cevap gelmedi ($ip)")
                        null
                    }
                } catch (e: Exception) {
                    LanLog.add("Durum hatası: ${e.javaClass.simpleName}: ${e.message}")
                    null
                }
            }
        }

    suspend fun turn(ip: String, on: Boolean) =
        send(ip, cmd("turn", JSONObject().put("value", if (on) 1 else 0)), "turn ${if (on) 1 else 0}")

    suspend fun brightness(ip: String, value: Int) =
        send(ip, cmd("brightness", JSONObject().put("value", value.coerceIn(1, 100))), null)

    suspend fun color(ip: String, r: Int, g: Int, b: Int) =
        send(
            ip,
            cmd(
                "colorwc",
                JSONObject()
                    .put("color", JSONObject().put("r", r).put("g", g).put("b", b))
                    .put("colorTemInKelvin", 0),
            ),
            null,
        )

    /** label != null ise kayda yazılır (kaydırıcıdan gelen sık komutlar yazılmaz). */
    private suspend fun send(ip: String, bytes: ByteArray, label: String?): Boolean =
        withContext(Dispatchers.IO) {
            try {
                // UDP paketi kaybolabilir: iki kez gönder.
                sendRaw(ip, bytes)
                delay(25)
                sendRaw(ip, bytes)
                if (label != null) LanLog.add("Gönderildi → $ip:$CMD_PORT  $label")
                true
            } catch (e: Exception) {
                LanLog.add("Gönderme hatası → $ip: ${e.javaClass.simpleName}: ${e.message}")
                false
            }
        }

    /** Bağlantı testi için: komutu olduğu gibi kayda yazarak gönderir. */
    suspend fun sendLogged(ip: String, name: String, data: JSONObject): Boolean =
        send(ip, cmd(name, data), JSONObject().put("cmd", name).put("data", data).toString())

    private fun sendRaw(ip: String, bytes: ByteArray) {
        socket().use { s ->
            s.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(ip), CMD_PORT))
        }
    }

    private fun cmd(name: String, data: JSONObject): ByteArray =
        JSONObject()
            .put("msg", JSONObject().put("cmd", name).put("data", data))
            .toString()
            .toByteArray()

    private fun parse(p: DatagramPacket): JSONObject? =
        try {
            JSONObject(String(p.data, p.offset, p.length)).optJSONObject("msg")
        } catch (e: Exception) {
            null
        }
}
