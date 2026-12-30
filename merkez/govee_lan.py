"""Govee yerel ağ (LAN) API'si.

- Keşif: 239.255.255.250:4001 adresine "scan" gönderilir, ışıklar 4002 portuna cevap verir.
- Komut: ışığın IP'sine, 4003 portuna JSON gönderilir.
- Durum: "devStatus" komutunun cevabı yine 4002 portuna gelir.

Windows'ta duyuru paketi yalnız varsayılan ağ kartından çıkar. Bu yüzden tarama
bilgisayarın her ağ kartından (Mobil etkin nokta dahil) ayrı ayrı gönderilir.
"""

import asyncio
import ipaddress
import json
import logging
import socket
import time

log = logging.getLogger("oa")

MCAST = ("239.255.255.250", 4001)
LISTEN_PORT = 4002
CMD_PORT = 4003


def local_ipv4s() -> list[str]:
    """Bilgisayarın IPv4 adresleri (127.x hariç)."""
    ips: set[str] = set()
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ips.add(info[4][0])
    except OSError:
        pass
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("10.255.255.255", 1))
        ips.add(s.getsockname()[0])
        s.close()
    except OSError:
        pass
    return sorted(ip for ip in ips if not ip.startswith("127.") and not ip.startswith("169.254."))


def _payload(cmd: str, data: dict) -> bytes:
    return json.dumps({"msg": {"cmd": cmd, "data": data}}).encode()


class _Proto(asyncio.DatagramProtocol):
    def __init__(self, owner: "GoveeLan"):
        self.owner = owner

    def datagram_received(self, data, addr):
        self.owner._on_packet(data, addr)


class GoveeLan:
    def __init__(self):
        self.transport = None
        self.found: dict[str, dict] = {}
        # ip -> (zaman, devStatus verisi)
        self.status: dict[str, tuple[float, dict]] = {}

    async def start(self):
        loop = asyncio.get_running_loop()
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        try:
            sock.bind(("", LISTEN_PORT))
        except OSError as e:
            log.error("4002 portu açılamadı (%s). Başka bir Govee programı açık olabilir.", e)
            sock.close()
            return
        self.transport, _ = await loop.create_datagram_endpoint(lambda: _Proto(self), sock=sock)

    def _on_packet(self, data: bytes, addr):
        try:
            msg = json.loads(data.decode("utf-8", "replace")).get("msg", {})
        except ValueError:
            return
        cmd = msg.get("cmd")
        d = msg.get("data") or {}
        src = addr[0]
        if cmd == "scan":
            ip = d.get("ip") or src
            if ip not in self.found:
                log.info("Govee bulundu: %s · %s", d.get("sku", "?"), ip)
            self.found[ip] = {"ip": ip, "id": d.get("device", ""), "sku": d.get("sku", "Govee")}
        elif cmd == "devStatus":
            self.status[src] = (time.time(), d)

    def send(self, ip: str, cmd: str, data: dict) -> bool:
        try:
            with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
                s.sendto(_payload(cmd, data), (ip, CMD_PORT))
            return True
        except OSError as e:
            log.warning("Gönderilemedi → %s: %s", ip, e)
            return False

    async def scan(self, wait: float = 3.0) -> list[dict]:
        payload = _payload("scan", {"account_topic": "reserve"})
        ips = local_ipv4s()
        log.info("Wi-Fi taraması: %s", ", ".join(ips) or "ağ kartı yok")
        for lip in ips:
            try:
                with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
                    s.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_IF, socket.inet_aton(lip))
                    s.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_TTL, 2)
                    s.bind((lip, 0))
                    s.sendto(payload, MCAST)
                    s.sendto(payload, MCAST)
            except OSError as e:
                log.warning("Tarama %s kartından gönderilemedi: %s", lip, e)
        await asyncio.sleep(wait)
        if not self.found:
            await self.sweep()
        if not self.found:
            log.info("Wi-Fi'da Govee ışığı cevap vermedi")
        return list(self.found.values())

    async def sweep(self, wait: float = 2.5):
        """Duyuru engelli ağlar için: her adrese tek tek devStatus gönder."""
        payload = _payload("devStatus", {})
        start = time.time()
        for lip in local_ipv4s():
            net = ipaddress.ip_network(lip + "/24", strict=False)
            log.info("Adres taraması: %s", net)
            try:
                with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
                    s.bind((lip, 0))
                    for host in net.hosts():
                        h = str(host)
                        if h == lip:
                            continue
                        try:
                            s.sendto(payload, (h, CMD_PORT))
                        except OSError:
                            pass
            except OSError as e:
                log.warning("Adres taraması %s: %s", lip, e)
            await asyncio.sleep(0)
        await asyncio.sleep(wait)
        for ip, (t, _) in self.status.items():
            if t >= start and ip not in self.found:
                log.info("Adres taramasında cevap veren ışık: %s", ip)
                self.found[ip] = {"ip": ip, "id": "", "sku": "Govee"}

    async def query(self, ip: str, wait: float = 1.2) -> dict | None:
        before = self.status.get(ip, (0, None))[0]
        self.send(ip, "devStatus", {})
        end = time.time() + wait
        while time.time() < end:
            await asyncio.sleep(0.1)
            t, d = self.status.get(ip, (0, None))
            if t > before:
                return d
        return None

    # Komutlar
    def turn(self, ip: str, on: bool):
        return self.send(ip, "turn", {"value": 1 if on else 0})

    def brightness(self, ip: str, value: int):
        return self.send(ip, "brightness", {"value": max(1, min(100, int(value)))})

    def color(self, ip: str, r: int, g: int, b: int):
        return self.send(ip, "colorwc", {"color": {"r": r, "g": g, "b": b}, "colorTemInKelvin": 0})
