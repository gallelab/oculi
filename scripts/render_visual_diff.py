#!/usr/bin/env python3
"""Render design/stitch/*.html via Playwright at 412x915 (@2x) and stitch side-by-side
comparison PNGs against Roborazzi Jetpack Compose snapshots.
"""
from __future__ import annotations

import base64
import re
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont
from playwright.sync_api import sync_playwright

REPO_ROOT = Path(__file__).resolve().parent.parent
STITCH_DIR = REPO_ROOT / "design" / "stitch"
DRAWABLE_DIR = REPO_ROOT / "app" / "src" / "main" / "res" / "drawable-nodpi"
ROBORAZZI_DIR = REPO_ROOT / "app" / "build" / "outputs" / "roborazzi"
OUT_DIR = REPO_ROOT / "build" / "visual-diff"

# Map Stitch alt-text prefixes to our local bundled WebP drawables so Playwright renders real photos
ALT_TO_WEBP = [
    ("Bosque de niebla", "stitch_hero_cloud_forest.webp"),
    ("Vista previa de cámara", "stitch_guayacan_flowers.webp"),
    ("Guayacán amarillo fotografiado", "stitch_guayacan_flowers.webp"),
    ("Guayacán amarillo en flor", "stitch_guayacan_tree.webp"),
    ("Guayacán amarillo", "stitch_guayacan_flowers.webp"),
    ("Última foto en galería", "stitch_guayacan_tree.webp"),
    ("Yarumo blanco", "stitch_yarumo_blanco.webp"),
    ("Chagualo", "stitch_chagualo.webp"),
    ("Roble colombiano", "stitch_roble_colombiano.webp"),
    ("Mapa offline de Cali", "stitch_map_cali_farallones.webp"),
    ("Barranquero andino", "stitch_barranquero_andino.webp"),
    ("Rana venenosa del Cauca", "stitch_rana_cauca.webp"),
    ("Bichofué gritón", "stitch_bichofue_griton.webp"),
    ("Azulejo común", "stitch_azulejo_comun.webp"),
]

# Pairs: (id, human title, stitch_html_filename_or_None, compose_png_name)
PAIRS = [
    ("01b_bienvenida", "1B. Bienvenida — Lista para descargar", "01b_bienvenida_lista_para_descargar.html", "01b_bienvenida.png"),
    ("01c_descargando", "1C. Bienvenida — Descargando", "01c_bienvenida_descargando.html", "01c_descargando.png"),
    ("02_camara", "2. Cámara con guía de órganos", "02_camara_guia_organos.html", "02_camara.png"),
    ("03a_identificado", "3A. Identificado", "03a_identificado.html", "03a_identificado.png"),
    ("03b_no_estoy_seguro", "3B. No estoy seguro", "03b_no_estoy_seguro.html", "03b_no_estoy_seguro.png"),
    ("04b_ficha_editorial", "4B. Ficha de especie — Editorial", "04b_ficha_especie_editorial.html", "04b_ficha_editorial.png"),
    ("04c_ficha_pendiente", "4C. Ficha de campo pendiente", "04c_ficha_campo_pendiente.html", "04c_ficha_pendiente.png"),
    ("05b_mapa_coleccion", "5B. Mapa y colección", "05b_mapa_y_coleccion.html", "05b_mapa_coleccion.png"),
    ("05c_coleccion", "Colección (Checklist Slice 1)", "05b_mapa_y_coleccion.html", "05c_coleccion.png"),
    ("06_modo_noche", "6. Modo noche", "06_modo_noche.html", "06_modo_noche.png"),
    ("07_escuchando", "7. Escuchando (Aves)", "07_escuchando_aves.html", "07_escuchando.png"),
    ("08_ajustes", "Ajustes (Slice 1 Hub)", None, "08_ajustes.png"),
]


def inline_local_images(html: str) -> str:
    """Replace Google-auth lh3.googleusercontent.com URLs with inline base64 WebP data URIs."""
    cache: dict[str, str] = {}

    def data_uri(fname: str) -> str:
        if fname not in cache:
            b64 = base64.b64encode((DRAWABLE_DIR / fname).read_bytes()).decode("ascii")
            cache[fname] = f"data:image/webp;base64,{b64}"
        return cache[fname]

    def repl(match: re.Match[str]) -> str:
        full = match.group(0)
        url = match.group(1)
        alt = match.group(2)
        for prefix, webp in ALT_TO_WEBP:
            if alt.startswith(prefix):
                return full.replace(url, data_uri(webp))
        return full.replace(url, data_uri("stitch_guayacan_flowers.webp"))

    return re.sub(
        r'<img\s+src="(https://lh3\.googleusercontent\.com/[^"]+)"\s+alt="([^"]+)"',
        repl,
        html,
    )


def load_font(size: int) -> ImageFont.FreeTypeFont | ImageFont.ImageFont:
    font_path = REPO_ROOT / "app" / "src" / "main" / "res" / "font" / "instrument_sans.ttf"
    if font_path.exists():
        try:
            return ImageFont.truetype(str(font_path), size=size)
        except Exception:
            pass
    return ImageFont.load_default()


def make_side_by_side(
    title: str,
    stitch_img: Image.Image | None,
    compose_img: Image.Image,
    out_path: Path,
) -> Image.Image:
    target_w, target_h = 824, 1830
    compose_resized = compose_img.convert("RGB").resize((target_w, target_h), Image.Resampling.LANCZOS)

    header_h = 84
    gap = 24
    pad = 24
    bg_color = (24, 24, 24)
    title_font = load_font(30)
    sub_font = load_font(22)

    if stitch_img is not None:
        stitch_resized = stitch_img.convert("RGB").resize((target_w, target_h), Image.Resampling.LANCZOS)
        canvas_w = pad * 2 + target_w * 2 + gap
        canvas_h = header_h + pad + target_h + pad
        canvas = Image.new("RGB", (canvas_w, canvas_h), bg_color)
        draw = ImageDraw.Draw(canvas)
        draw.text((pad, 16), title, fill=(250, 249, 244), font=title_font)
        draw.text((pad, 52), "Stitch HTML (412x915 @2x)", fill=(247, 190, 43), font=sub_font)
        draw.text((pad + target_w + gap, 52), "Jetpack Compose (Roborazzi 412x915 @2x)", fill=(212, 251, 213), font=sub_font)
        canvas.paste(stitch_resized, (pad, header_h))
        canvas.paste(compose_resized, (pad + target_w + gap, header_h))
    else:
        canvas_w = pad * 2 + target_w
        canvas_h = header_h + pad + target_h + pad
        canvas = Image.new("RGB", (canvas_w, canvas_h), bg_color)
        draw = ImageDraw.Draw(canvas)
        draw.text((pad, 16), title, fill=(250, 249, 244), font=title_font)
        draw.text((pad, 52), "Jetpack Compose (Roborazzi 412x915 @2x)", fill=(212, 251, 213), font=sub_font)
        canvas.paste(compose_resized, (pad, header_h))

    canvas.save(out_path, format="PNG", optimize=True)
    return canvas


def main() -> None:
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    stitch_cache_dir = OUT_DIR / "_stitch_renders"
    stitch_cache_dir.mkdir(parents=True, exist_ok=True)

    needed_htmls = sorted({h for _, _, h, _ in PAIRS if h is not None})
    stitch_pngs: dict[str, Path] = {}

    with sync_playwright() as p:
        browser = p.chromium.launch()
        context = browser.new_context(
            viewport={"width": 412, "height": 915},
            device_scale_factor=2,
            locale="es-CO",
        )
        page = context.new_page()
        for html_name in needed_htmls:
            raw_html = (STITCH_DIR / html_name).read_text(encoding="utf-8")
            patched = inline_local_images(raw_html)
            page.set_content(patched, wait_until="networkidle")
            page.wait_for_timeout(400)
            out_png = stitch_cache_dir / f"{Path(html_name).stem}.png"
            page.screenshot(path=str(out_png), full_page=False)
            stitch_pngs[html_name] = out_png
            print(f"Rendered Stitch HTML: {html_name} -> {out_png.name}")
        browser.close()

    thumbs: list[Image.Image] = []
    for screen_id, title, html_name, compose_name in PAIRS:
        compose_path = ROBORAZZI_DIR / compose_name
        if not compose_path.exists():
            raise FileNotFoundError(f"Missing Roborazzi snapshot: {compose_path}")
        compose_img = Image.open(compose_path)
        stitch_img = Image.open(stitch_pngs[html_name]) if html_name else None
        out_path = OUT_DIR / f"{screen_id}_compare.png"
        combined = make_side_by_side(title, stitch_img, compose_img, out_path)
        print(f"Generated side-by-side: {out_path.name} ({combined.size})")
        thumb = combined.copy()
        thumb.thumbnail((720, 720), Image.Resampling.LANCZOS)
        thumbs.append(thumb)

    # Build a compact overview contact sheet (3 columns)
    cols = 3
    rows = (len(thumbs) + cols - 1) // cols
    cell_w = max(t.width for t in thumbs)
    cell_h = max(t.height for t in thumbs)
    sheet = Image.new("RGB", (cols * cell_w + (cols + 1) * 16, rows * cell_h + (rows + 1) * 16), (18, 18, 18))
    for idx, t in enumerate(thumbs):
        r, c = divmod(idx, cols)
        sheet.paste(t, (16 + c * (cell_w + 16), 16 + r * (cell_h + 16)))
    sheet.save(OUT_DIR / "00_contact_sheet.png", format="PNG", optimize=True)
    print(f"Generated 00_contact_sheet.png ({sheet.size})")


if __name__ == "__main__":
    main()
