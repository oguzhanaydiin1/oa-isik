"""Panel ve API sunucusu (aiohttp)."""

import asyncio
import html
import logging

from aiohttp import web

log = logging.getLogger("oa")


def _hex(c: str):
    c = (c or "").lstrip("#")
    if len(c) != 6:
        return None
    try:
        return (int(c[0:2], 16), int(c[2:4], 16), int(c[4:6], 16))
    except ValueError:
        return None


def make_app(hub, port: int, panel_html: str) -> web.Application:
    app = web.Application()

    async def index(_):
        return web.Response(text=panel_html, content_type="text/html", charset="utf-8")

    async def state(_):
        return web.json_response(hub.state(port))

    async def light(req):
        body = await req.json()
        ids = body.get("ids") or []
        if ids == "all":
            ids = [l.id for l in hub.controllable()]
        color = _hex(body["color"]) if body.get("color") else None
        hub.apply(
            ids,
            on=body.get("on"),
            brightness=body.get("brightness"),
            color=color,
            effect=body.get("effect"),
        )
        return web.json_response({"ok": True})

    async def scan_lan(_):
        asyncio.create_task(hub.scan_lan())
        return web.json_response({"ok": True})

    async def scan_ble(_):
        asyncio.create_task(hub.scan_ble())
        return web.json_response({"ok": True})

    async def settings(req):
        body = await req.json()
        if body.get("neon_ip"):
            hub.set_neon_ip(str(body["neon_ip"]).strip())
        if "ble_color_mode" in body or "ble_bright_max" in body:
            bm = body.get("ble_bright_max")
            hub.set_ble_options(body.get("ble_color_mode"), int(bm) if bm else None)
        return web.json_response({"ok": True})

    async def mode(req):
        name = req.match_info["name"]
        ok = hub.run_mode(name)
        title = hub.MODES.get(name, "Bilinmeyen mod")
        msg = "çalıştı" if ok else "bulunamadı"
        page = f"""<!doctype html><html lang="tr"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>{html.escape(title)}</title></head>
<body style="margin:0;background:#0D0F16;color:#EEEAE2;font-family:system-ui,sans-serif;
display:flex;align-items:center;justify-content:center;height:100vh;text-align:center">
<div><div style="font-size:28px;font-weight:800">{html.escape(title)}</div>
<div style="color:#9EA2B3;margin-top:8px">{msg}</div>
<a href="/" style="display:inline-block;margin-top:24px;color:#F2A541">Panele dön</a></div></body></html>"""
        return web.Response(text=page, content_type="text/html", charset="utf-8", status=200 if ok else 404)

    app.add_routes(
        [
            web.get("/", index),
            web.get("/api/state", state),
            web.post("/api/light", light),
            web.post("/api/scan/lan", scan_lan),
            web.post("/api/scan/ble", scan_ble),
            web.post("/api/settings", settings),
            web.get("/mod/{name}", mode),
        ]
    )
    return app
