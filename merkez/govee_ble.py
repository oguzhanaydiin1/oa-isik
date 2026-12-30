"""Govee ışıklarını Bluetooth (BLE) ile kontrol.

Govee'nin BLE komutları belgelenmemiş; burada topluluk projelerinin çözdüğü biçim kullanılır:
20 baytlık paket = komut baytları + sıfır dolgu (19 bayta kadar) + XOR sağlama baytı.
Renk komutu modele göre değiştiği için üç biçim seçilebilir:
  "02": 33 05 02 R G B            (eski şeritler)
  "0d": 33 05 0D R G B            (H6xxx'lerin çoğu)
  "15": 33 05 15 01 R G B ... FF 7F  (RGBIC şeritler, tüm bölgeler)

Not: Govee Home uygulaması telefonda açıkken ışığa Bluetooth'tan bağlıysa
bilgisayar bağlanamaz; Govee Home'u kapatmak gerekir.
"""

import asyncio
import logging

log = logging.getLogger("oa")

WRITE_UUID = "00010203-0405-0607-0809-0a0b0c0d2b11"
NAME_PREFIXES = ("ihoment_", "Govee_", "GBK_", "Minger_", "GVH")


def packet(cmd: list[int]) -> bytes:
    body = (cmd + [0] * 19)[:19]
    x = 0
    for b in body:
        x ^= b
    return bytes(body + [x])


def color_cmd(mode: str, r: int, g: int, b: int) -> list[int]:
    if mode == "0d":
        return [0x33, 0x05, 0x0D, r, g, b]
    if mode == "15":
        return [0x33, 0x05, 0x15, 0x01, r, g, b, 0, 0, 0, 0, 0, 0xFF, 0x7F]
    return [0x33, 0x05, 0x02, r, g, b]


async def discover(timeout: float = 6.0) -> list[dict]:
    try:
        from bleak import BleakScanner
    except ImportError:
        log.error("Bluetooth kütüphanesi (bleak) yok")
        return []
    try:
        devices = await BleakScanner.discover(timeout=timeout)
    except Exception as e:  # Bluetooth kapalı vb.
        log.error("Bluetooth taraması yapılamadı: %s", e)
        return []
    out = []
    for d in devices:
        name = d.name or ""
        if name.startswith(NAME_PREFIXES):
            out.append({"address": d.address, "name": name})
            log.info("Bluetooth'ta Govee bulundu: %s (%s)", name, d.address)
    if not out:
        log.info("Bluetooth'ta Govee ışığı bulunamadı (%d cihaz görüldü)", len(devices))
    return out


class GoveeBle:
    def __init__(self, address: str, color_mode: str = "0d", bright_max: int = 255):
        self.address = address
        self.color_mode = color_mode
        self.bright_max = bright_max
        self.client = None
        self.lock = asyncio.Lock()
        self._ka: asyncio.Task | None = None

    @property
    def connected(self) -> bool:
        return bool(self.client and self.client.is_connected)

    async def _ensure(self):
        if self.connected:
            return
        from bleak import BleakClient

        log.info("Bluetooth bağlanıyor: %s", self.address)
        self.client = BleakClient(self.address, timeout=12)
        await self.client.connect()
        log.info("Bluetooth bağlandı")
        if self._ka is None or self._ka.done():
            self._ka = asyncio.create_task(self._keepalive())

    async def _keepalive(self):
        # Govee bağlantıyı açık tutmak için birkaç saniyede bir "aa 01" bekler.
        while True:
            await asyncio.sleep(2)
            if not self.connected:
                continue
            try:
                async with self.lock:
                    await self.client.write_gatt_char(WRITE_UUID, packet([0xAA, 0x01]), response=False)
            except Exception:
                pass

    async def write(self, cmd: list[int]) -> bool:
        async with self.lock:
            for attempt in (1, 2):
                try:
                    await self._ensure()
                    await self.client.write_gatt_char(WRITE_UUID, packet(cmd), response=False)
                    return True
                except Exception as e:
                    log.warning("Bluetooth yazılamadı (%d. deneme): %s", attempt, e)
                    try:
                        if self.client:
                            await self.client.disconnect()
                    except Exception:
                        pass
                    self.client = None
            return False

    async def turn(self, on: bool):
        return await self.write([0x33, 0x01, 0x01 if on else 0x00])

    async def brightness(self, value: int):
        v = round(max(1, min(100, value)) / 100 * self.bright_max)
        return await self.write([0x33, 0x04, v])

    async def color(self, r: int, g: int, b: int):
        return await self.write(color_cmd(self.color_mode, r, g, b))

    async def close(self):
        if self._ka:
            self._ka.cancel()
        try:
            if self.client:
                await self.client.disconnect()
        except Exception:
            pass
