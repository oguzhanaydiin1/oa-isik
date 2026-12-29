package dev.oalabs.isik.govee

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

/** Ağda bulunan bir Govee ışığı. */
data class GoveeDevice(val ip: String, val id: String, val sku: String)

/** Işığın o anki durumu (devStatus cevabı). */
data class GoveeStatus(val on: Boolean, val brightness: Int, val r: Int, val g: Int, val b: Int)

/**
 * Govee'nin yerel ağ (LAN) API'si.
 * - Keşif: 239.255.255.250:4001 adresine "scan" gönderilir, cihazlar 4002 portuna cevap verir.
 * - Komutlar: cihazın IP'sine, 4003 portuna JSON gönderilir.
 * Govee Home uygulamasında ışığın ayarlarından "LAN Control" açık olmalı.
 */
object GoveeLan {
    private const val MULTICAST = "239.255.255.250"
    private const val SCAN_PORT = 4001
    private const val LISTEN_PORT = 4002
    private const val CMD_PORT = 4003

    // 4002 portunu aynı anda tek bir iş dinlesin.
    private val listenLock = Mutex()

    suspend fun scan(context: Context, timeoutMs: Long = 3000): List<GoveeDevice> =
        listenLock.withLock {
            withContext(Dispatchers.IO) {
                val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
                val lock = wifi?.createMulticastLock("oa-isik")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
                val found = LinkedHashMap<String, GoveeDevice>()
                try {
                    openListener().use { recv ->
                        val msg = cmd("scan", JSONObject().put("account_topic", "reserve"))
                        DatagramSocket().use { send ->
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
                                found[id.ifEmpty { ip }] =
                                    GoveeDevice(ip, id, data.optString("sku", "Govee"))
                            }
                        }
                    }
                } catch (e: Exception) {
                    // Ağ hatası: bulunanları döndür.
                } finally {
                    lock?.release()
                }
                found.values.toList()
            }
        }

    suspend fun status(ip: String, timeoutMs: Long = 1500): GoveeStatus? =
        listenLock.withLock {
            withContext(Dispatchers.IO) {
                try {
                    openListener().use { recv ->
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
                            return@withContext GoveeStatus(
                                on = d.optInt("onOff", 1) == 1,
                                brightness = d.optInt("brightness", 100),
                                r = c?.optInt("r") ?: 255,
                                g = c?.optInt("g") ?: 255,
                                b = c?.optInt("b") ?: 255,
                            )
                        }
                        null
                    }
                } catch (e: Exception) {
                    null
                }
            }
        }

    suspend fun turn(ip: String, on: Boolean) =
        send(ip, cmd("turn", JSONObject().put("value", if (on) 1 else 0)))

    suspend fun brightness(ip: String, value: Int) =
        send(ip, cmd("brightness", JSONObject().put("value", value.coerceIn(1, 100))))

    suspend fun color(ip: String, r: Int, g: Int, b: Int) =
        send(
            ip,
            cmd(
                "colorwc",
                JSONObject()
                    .put("color", JSONObject().put("r", r).put("g", g).put("b", b))
                    .put("colorTemInKelvin", 0),
            ),
        )

    private suspend fun send(ip: String, bytes: ByteArray): Boolean =
        withContext(Dispatchers.IO) {
            try {
                sendRaw(ip, bytes)
                true
            } catch (e: Exception) {
                false
            }
        }

    private fun sendRaw(ip: String, bytes: ByteArray) {
        DatagramSocket().use { s ->
            s.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(ip), CMD_PORT))
        }
    }

    private fun openListener(): DatagramSocket =
        DatagramSocket(null).apply {
            reuseAddress = true
            soTimeout = 400
            bind(InetSocketAddress(LISTEN_PORT))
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
