"""OA Işık Merkez: ışıkları bilgisayardan yöneten küçük program.

Çalışınca saatin yanında bir simge çıkar ve http://<bilgisayar>:8642 adresinde panel açılır.
Komut satırından `python main.py --no-tray` ile simgesiz çalıştırılabilir.
"""

import asyncio
import logging
import socket
import sys
import threading
import webbrowser
from pathlib import Path

PORT = 8642
APP_NAME = "OA Isik Merkez"

from aiohttp import web  # noqa: E402

from hub import Hub, RingLog, config_dir  # noqa: E402
from web import make_app  # noqa: E402

log = logging.getLogger("oa")


def resource(name: str) -> Path:
    base = Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent))
    return base / name


def setup_logging() -> RingLog:
    ring = RingLog()
    log.setLevel(logging.INFO)
    log.addHandler(ring)
    try:
        fh = logging.FileHandler(config_dir() / "kayit.txt", encoding="utf-8")
        fh.setFormatter(logging.Formatter("%(asctime)s %(message)s"))
        log.addHandler(fh)
    except OSError:
        pass
    if sys.stdout is not None:
        log.addHandler(logging.StreamHandler(sys.stdout))
    return ring


def port_in_use() -> bool:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
        s.settimeout(0.3)
        return s.connect_ex(("127.0.0.1", PORT)) == 0


async def serve(ring: RingLog, stop: asyncio.Event | None = None):
    hub = Hub(ring)
    await hub.start()
    app = make_app(hub, PORT, resource("panel.html").read_text("utf-8"))
    runner = web.AppRunner(app, access_log=None)
    await runner.setup()
    await web.TCPSite(runner, "0.0.0.0", PORT).start()
    log.info("Panel hazır: http://localhost:%d", PORT)
    await (stop or asyncio.Event()).wait()


# ---------- Windows: açılışta başlatma ----------
RUN_KEY = r"Software\Microsoft\Windows\CurrentVersion\Run"


def autostart_enabled() -> bool:
    try:
        import winreg

        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY) as k:
            winreg.QueryValueEx(k, APP_NAME)
            return True
    except (ImportError, OSError):
        return False


def set_autostart(on: bool):
    try:
        import winreg

        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY, 0, winreg.KEY_SET_VALUE) as k:
            if on:
                winreg.SetValueEx(k, APP_NAME, 0, winreg.REG_SZ, f'"{sys.executable}" --no-browser')
            else:
                winreg.DeleteValue(k, APP_NAME)
    except (ImportError, OSError) as e:
        log.warning("Açılışta başlatma ayarlanamadı: %s", e)


def tray_image():
    from PIL import Image, ImageDraw

    img = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle((2, 2, 62, 62), radius=16, fill=(13, 15, 22, 255))
    d.ellipse((16, 10, 48, 42), fill=(242, 165, 65, 255))
    d.rectangle((25, 40, 39, 47), fill=(242, 165, 65, 255))
    d.rectangle((26, 50, 38, 54), fill=(238, 234, 226, 255))
    return img


def run_tray():
    import pystray

    def open_panel(icon=None, item=None):
        webbrowser.open(f"http://localhost:{PORT}")

    def toggle_autostart(icon, item):
        set_autostart(not autostart_enabled())

    def quit_app(icon, item):
        icon.stop()

    menu = pystray.Menu(
        pystray.MenuItem("Paneli aç", open_panel, default=True),
        pystray.MenuItem("Windows açılınca başlat", toggle_autostart, checked=lambda item: autostart_enabled()),
        pystray.Menu.SEPARATOR,
        pystray.MenuItem("Çıkış", quit_app),
    )
    icon = pystray.Icon("oa-isik", tray_image(), "OA Işık Merkez", menu)
    icon.run()


def main():
    if port_in_use():
        # Zaten çalışıyor: sadece paneli aç.
        webbrowser.open(f"http://localhost:{PORT}")
        return
    ring = setup_logging()
    if "--no-tray" in sys.argv:
        asyncio.run(serve(ring))
        return

    t = threading.Thread(target=lambda: asyncio.run(serve(ring)), daemon=True)
    t.start()
    if "--no-browser" not in sys.argv:
        threading.Timer(1.5, lambda: webbrowser.open(f"http://localhost:{PORT}")).start()
    run_tray()


if __name__ == "__main__":
    main()
