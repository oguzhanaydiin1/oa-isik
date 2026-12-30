"""Işıkları, efektleri ve modları yöneten merkez."""

import asyncio
import colorsys
import json
import logging
import math
import os
import time
from collections import deque
from pathlib import Path

from govee_ble import GoveeBle, discover
from govee_lan import GoveeLan, local_ipv4s

log = logging.getLogger("oa")

EFFECTS = {"none": "Sabit", "breath": "Nefes", "rainbow": "Gökkuşağı"}


class RingLog(logging.Handler):
    def __init__(self, size=200):
        super().__init__()
        self.lines: deque[str] = deque(maxlen=size)

    def emit(self, record):
        self.lines.append(time.strftime("%H:%M:%S ", time.localtime(record.created)) + record.getMessage())


def config_dir() -> Path:
    base = os.environ.get("APPDATA") or str(Path.home() / ".config")
    d = Path(base) / "OA Isik"
    d.mkdir(parents=True, exist_ok=True)
    return d


class Light:
    """Ortak ışık durumu. Alt sınıflar push_* ile ışığa gönderir."""

    controllable = True

    def __init__(self, id: str, name: str, conn: str):
        self.id = id
        self.name = name
        self.conn = conn
        self.on = True
        self.brightness = 80
        self.color = (196, 90, 240)
        self.effect = "none"
        self.online = False
        self.detail = ""
        self.touched = 0.0  # son elle değişiklik zamanı
        self._dirty = {"power": False, "brightness": False, "color": False}
        self._wake = asyncio.Event()

    def mark(self, *what):
        for w in what:
            self._dirty[w] = True
        self._wake.set()

    async def run_sender(self):
        """Kaydırıcı hareket ederken ışığı komuta boğmamak için en son değeri ~12/sn gönderir."""
        while True:
            await self._wake.wait()
            self._wake.clear()
            for key in ("power", "brightness", "color"):
                if not self._dirty[key]:
                    continue
                self._dirty[key] = False
                try:
                    if key == "power":
                        ok = await self.push_power(self.on)
                    elif key == "brightness":
                        ok = await self.push_brightness(self.brightness)
                    else:
                        ok = await self.push_color(*self.color)
                    if ok is False:
                        self.online = False
                except Exception as e:
                    log.warning("%s: komut hatası: %s", self.name, e)
                    self.online = False
            await asyncio.sleep(0.08)

    async def push_power(self, on): ...
    async def push_brightness(self, v): ...
    async def push_color(self, r, g, b): ...
    async def poll(self): ...

    def to_json(self):
        return {
            "id": self.id,
            "name": self.name,
            "conn": self.conn,
            "controllable": self.controllable,
            "online": self.online,
            "detail": self.detail,
            "on": self.on,
            "brightness": self.brightness,
            "color": "#%02x%02x%02x" % self.color,
            "effect": self.effect,
            "tag": getattr(self, "tag", ""),
        }


class LanLight(Light):
    def __init__(self, lan: GoveeLan, ip: str, sku: str):
        super().__init__("neon", "Neon İp", "Wi-Fi · yerel")
        self.lan = lan
        self.ip = ip
        self.sku = sku
        self.detail = f"{sku} · {ip}"

    def set_ip(self, ip, sku=None):
        self.ip = ip
        if sku:
            self.sku = sku
        self.detail = f"{self.sku} · {ip}"

    async def push_power(self, on):
        ok = self.lan.turn(self.ip, on)
        await asyncio.sleep(0.03)
        self.lan.turn(self.ip, on)
        return ok

    async def push_brightness(self, v):
        return self.lan.brightness(self.ip, v)

    async def push_color(self, r, g, b):
        return self.lan.color(self.ip, r, g, b)

    async def poll(self):
        d = await self.lan.query(self.ip)
        if d is None:
            if self.online:
                log.info("Neon İp cevap vermiyor (%s)", self.ip)
            self.online = False
            return
        if not self.online:
            log.info("Neon İp bağlı (%s)", self.ip)
        self.online = True
        if time.time() - self.touched > 4 and self.effect == "none":
            self.on = d.get("onOff", 1) == 1
            self.brightness = max(1, min(100, int(d.get("brightness", self.brightness))))
            c = d.get("color") or {}
            if c:
                self.color = (int(c.get("r", 0)), int(c.get("g", 0)), int(c.get("b", 0)))


class BleLight(Light):
    def __init__(self, address: str, name: str, color_mode: str, bright_max: int):
        super().__init__("serit", "Govee Şerit", "Bluetooth")
        self.ble = GoveeBle(address, color_mode, bright_max)
        self.detail = f"{name} · {address}"
        self.color = (45, 212, 191)

    async def push_power(self, on):
        ok = await self.ble.turn(on)
        self.online = ok
        return ok

    async def push_brightness(self, v):
        ok = await self.ble.brightness(v)
        self.online = ok
        return ok

    async def push_color(self, r, g, b):
        ok = await self.ble.color(r, g, b)
        self.online = ok
        return ok

    async def poll(self):
        self.online = self.ble.connected or self.online


class Placeholder(Light):
    controllable = False

    def __init__(self, id, name, conn, detail, tag="YAKINDA"):
        super().__init__(id, name, conn)
        self.detail = detail
        self.tag = tag
        self.on = False


class Hub:
    def __init__(self, ringlog: RingLog):
        self.ringlog = ringlog
        self.lan = GoveeLan()
        self.cfg_path = config_dir() / "ayarlar.json"
        self.cfg = self._load()
        self.lights: dict[str, Light] = {}
        self._tasks: dict[str, asyncio.Task] = {}
        self._effect_task: asyncio.Task | None = None
        self._mode_task: asyncio.Task | None = None
        self.busy = ""
        self.t0 = time.time()

    # ---------- ayarlar ----------
    def _load(self) -> dict:
        try:
            return json.loads(self.cfg_path.read_text("utf-8"))
        except (OSError, ValueError):
            return {"ble_color_mode": "0d", "ble_bright_max": 255}

    def save(self):
        try:
            self.cfg_path.write_text(json.dumps(self.cfg, ensure_ascii=False, indent=2), "utf-8")
        except OSError as e:
            log.warning("Ayarlar kaydedilemedi: %s", e)

    # ---------- başlatma ----------
    async def start(self):
        await self.lan.start()
        if self.cfg.get("neon_ip"):
            self._add(LanLight(self.lan, self.cfg["neon_ip"], self.cfg.get("neon_sku", "Govee")))
        if self.cfg.get("ble_address"):
            self._add_ble(self.cfg["ble_address"], self.cfg.get("ble_name", "Govee"))
        self.lights.setdefault(
            "serit",
            Placeholder("serit", "Govee Şerit", "Bluetooth", "Bluetooth'ta aranıyor · Govee Home kapalı olsun", "ARANIYOR"),
        )
        self.lights.setdefault(
            "tuya", Placeholder("tuya", "Tuya Şerit", "Wi-Fi · yerel", "local key gerekli · sonraki sürümde")
        )
        asyncio.create_task(self._poller())
        asyncio.create_task(self.scan_lan())
        if not self.cfg.get("ble_address"):
            asyncio.create_task(self.scan_ble())

    def _add(self, light: Light):
        old = self._tasks.pop(light.id, None)
        if old:
            old.cancel()
        self.lights[light.id] = light
        self._tasks[light.id] = asyncio.create_task(light.run_sender())
        # sıralama: neon, serit, tuya
        order = {"neon": 0, "serit": 1, "tuya": 2}
        self.lights = dict(sorted(self.lights.items(), key=lambda kv: order.get(kv[0], 9)))

    def _add_ble(self, address, name):
        self._add(
            BleLight(address, name, self.cfg.get("ble_color_mode", "0d"), int(self.cfg.get("ble_bright_max", 255)))
        )

    async def _poller(self):
        while True:
            for l in list(self.lights.values()):
                if l.controllable:
                    try:
                        await l.poll()
                    except Exception as e:
                        log.warning("%s durum hatası: %s", l.name, e)
            await asyncio.sleep(8)

    # ---------- tarama ----------
    async def scan_lan(self):
        self.busy = "Wi-Fi taranıyor"
        try:
            self.lan.found.clear()
            found = await self.lan.scan()
            if not found:
                return
            saved_id = self.cfg.get("neon_id")
            pick = next((f for f in found if saved_id and f["id"] == saved_id), None)
            pick = pick or next((f for f in found if f["sku"].upper().startswith("H61")), None) or found[0]
            self.cfg.update(neon_ip=pick["ip"], neon_id=pick["id"], neon_sku=pick["sku"])
            self.save()
            neon = self.lights.get("neon")
            if isinstance(neon, LanLight):
                neon.set_ip(pick["ip"], pick["sku"])
            else:
                self._add(LanLight(self.lan, pick["ip"], pick["sku"]))
            await self.lights["neon"].poll()
        finally:
            self.busy = ""

    async def scan_ble(self):
        self.busy = "Bluetooth taranıyor"
        try:
            found = await discover()
            if not found:
                l = self.lights.get("serit")
                if isinstance(l, Placeholder):
                    l.detail = "Bluetooth'ta bulunamadı · Ayarlar'dan tekrar ara"
                    l.tag = "YOK"
                return
            pick = found[0]
            if self.cfg.get("ble_address") != pick["address"]:
                self.cfg.update(ble_address=pick["address"], ble_name=pick["name"])
                self.save()
                self._add_ble(pick["address"], pick["name"])
        finally:
            self.busy = ""

    def set_neon_ip(self, ip: str):
        self.cfg.update(neon_ip=ip, neon_id="", neon_sku="Govee")
        self.save()
        self._add(LanLight(self.lan, ip, "Govee"))
        asyncio.create_task(self.lights["neon"].poll())

    def set_ble_options(self, color_mode=None, bright_max=None):
        if color_mode in ("02", "0d", "15"):
            self.cfg["ble_color_mode"] = color_mode
        if bright_max in (100, 255):
            self.cfg["ble_bright_max"] = bright_max
        self.save()
        l = self.lights.get("serit")
        if isinstance(l, BleLight):
            l.ble.color_mode = self.cfg.get("ble_color_mode", "0d")
            l.ble.bright_max = int(self.cfg.get("ble_bright_max", 255))
            l.mark("color", "brightness")

    # ---------- kontrol ----------
    def controllable(self):
        return [l for l in self.lights.values() if l.controllable]

    def apply(self, ids: list[str], on=None, brightness=None, color=None, effect=None, from_mode=False):
        if not from_mode:
            self._cancel_mode()
        targets = [self.lights[i] for i in ids if i in self.lights and self.lights[i].controllable]
        for l in targets:
            l.touched = time.time()
            if color is not None:
                l.color = color
                if l.effect == "rainbow":
                    l.effect = "none"
                if not l.on:
                    l.on = True
                    l.mark("power")
                l.mark("color")
            if brightness is not None:
                l.brightness = max(1, min(100, int(brightness)))
                if l.effect == "breath":
                    l.effect = "none"
                l.mark("brightness")
            if on is not None:
                l.on = bool(on)
                if not l.on:
                    l.effect = "none"
                l.mark("power")
            if effect is not None and effect in EFFECTS:
                l.effect = effect
                if effect != "none" and not l.on:
                    l.on = True
                    l.mark("power")
                if effect == "none":
                    l.mark("color", "brightness")
        self._ensure_effects()

    def _ensure_effects(self):
        running = any(l.effect != "none" for l in self.controllable())
        if running and (self._effect_task is None or self._effect_task.done()):
            self._effect_task = asyncio.create_task(self._effects())

    async def _effects(self):
        while any(l.effect != "none" for l in self.controllable()):
            t = time.time() - self.t0
            for l in self.controllable():
                if l.effect == "rainbow":
                    r, g, b = colorsys.hsv_to_rgb((t * 40 % 360) / 360, 1, 1)
                    l.color = (int(r * 255), int(g * 255), int(b * 255))
                    l.mark("color")
                elif l.effect == "breath":
                    # 8 saniyelik nefes: 4 sn açıl, 4 sn kısıl
                    l.brightness = int(10 + 90 * (0.5 - 0.5 * math.cos(t * 2 * math.pi / 8)))
                    l.mark("brightness")
            await asyncio.sleep(0.15)

    # ---------- modlar (NFC adresleri bunları çağırır) ----------
    MODES = {
        "ac": "Tümünü aç",
        "kapat": "Tümünü kapat",
        "odak": "Odak",
        "aksam": "Akşam",
        "senkron": "Senkron gökkuşağı",
        "uyku": "Uyku",
    }

    def _cancel_mode(self):
        if self._mode_task and not self._mode_task.done():
            self._mode_task.cancel()
        self._mode_task = None

    def run_mode(self, name: str) -> bool:
        if name not in self.MODES:
            return False
        self._cancel_mode()
        ids = [l.id for l in self.controllable()]
        log.info("Mod: %s", self.MODES[name])
        if name == "ac":
            self.apply(ids, on=True, from_mode=True)
        elif name == "kapat":
            self.apply(ids, on=False, from_mode=True)
        elif name == "odak":
            self.apply(ids, effect="none", color=(255, 244, 229), brightness=100, from_mode=True)
        elif name == "aksam":
            self.apply(ids, effect="none", color=(255, 140, 50), brightness=40, from_mode=True)
        elif name == "senkron":
            self.apply(ids, effect="rainbow", from_mode=True)
        elif name == "uyku":
            self._mode_task = asyncio.create_task(self._sleep_mode(ids))
        return True

    async def _sleep_mode(self, ids):
        # Sıcak turuncuya geç, 30 saniyede kısıl, sonra kapat.
        self.apply(ids, effect="none", color=(255, 110, 30), from_mode=True)
        start = {i: self.lights[i].brightness for i in ids}
        steps = 30
        for k in range(1, steps + 1):
            await asyncio.sleep(1)
            for i in ids:
                v = int(start[i] * (1 - k / steps))
                self.apply([i], brightness=max(1, v), from_mode=True)
        self.apply(ids, on=False, from_mode=True)

    # ---------- panel için ----------
    def state(self, port: int):
        return {
            "lights": [l.to_json() for l in self.lights.values()],
            "addresses": [f"http://{ip}:{port}" for ip in local_ipv4s()],
            "modes": self.MODES,
            "effects": EFFECTS,
            "busy": self.busy,
            "ble": {
                "color_mode": self.cfg.get("ble_color_mode", "0d"),
                "bright_max": int(self.cfg.get("ble_bright_max", 255)),
            },
            "log": list(self.ringlog.lines)[-60:],
        }
