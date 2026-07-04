"""Generate the Russian Google Play feature graphic for FollowMyMus.

Mirrors docs/img/feature-graphic.png layout, with Russian copy from
docs/ru/index.html. Output: docs/img/feature-graphic-ru.png (1024x500).
"""
from __future__ import annotations

import math
import os
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

# --------------------------------------------------------------------------- #
# Design tokens (from docs/styles.css :root)
# --------------------------------------------------------------------------- #
INK        = (11, 10, 8)         # #0B0A08  deep vinyl black
INK_DEEP   = (5, 4, 2)           # #050402  record core
RULE       = (42, 37, 29)        # #2A251D  hairline rule
PAPER      = (242, 235, 217)     # #F2EBD9  cream paper
BONE       = (217, 209, 188)     # #D9D1BC  faded paper / main cream text
GROOVE     = (107, 98, 88)       # #6B6258  secondary text
GROOVE_2   = (180, 168, 148)     # lighter secondary on dark
LABEL      = (255, 90, 31)       # #FF5A1F  record-label orange

W, H = 1024, 500

# --------------------------------------------------------------------------- #
# Font loading
# --------------------------------------------------------------------------- #
FONT_DIR = "/System/Library/Fonts/Supplemental"


def load(name: str, size: int) -> ImageFont.FreeTypeFont:
    return ImageFont.truetype(os.path.join(FONT_DIR, name), size)


# Display (serif) — Georgia is the closest available match for Bricolage Grotesque
display_bold   = load("Georgia Bold.ttf", 78)
display_bold_l = load("Georgia Bold.ttf", 72)  # for the accent line

# Body (sans) — Arial as Inter substitute
body_reg  = load("Arial.ttf", 17)
body_bold = load("Arial Bold.ttf", 14)

# Mono — Courier New as JetBrains Mono substitute
mono_reg  = load("Courier New.ttf", 13)
mono_bold = load("Courier New Bold.ttf", 13)
mono_s    = load("Courier New.ttf", 11)
mono_xs   = load("Courier New.ttf", 9)

# --------------------------------------------------------------------------- #
# Background: dark base + warm radial glow
# --------------------------------------------------------------------------- #
def make_background() -> Image.Image:
    img = Image.new("RGBA", (W, H), INK + (255,))
    draw = ImageDraw.Draw(img)

    # Warm radial glow upper-center (mimics the orange-tinged light on the disc)
    glow = Image.new("RGB", (W, H), INK)
    gd = ImageDraw.Draw(glow)
    for r in range(420, 0, -8):
        t = max(0.0, 1.0 - r / 420.0)
        # interpolate between a warm dark and the ink
        col = (
            int(INK[0] + (54 - INK[0]) * t * 0.55),
            int(INK[1] + (28 - INK[1]) * t * 0.45),
            int(INK[2] + (14 - INK[2]) * t * 0.40),
        )
        gd.ellipse((W // 2 - r, 60 - r // 2, W // 2 + r, 60 + r // 2), fill=col)
    glow = glow.filter(ImageFilter.GaussianBlur(60))
    img = Image.alpha_composite(img, Image.blend(Image.new("RGBA", (W, H), INK + (255,)), glow.convert("RGBA"), 0.85))
    draw = ImageDraw.Draw(img)

    # Subtle horizontal hairline rules (top + bottom), like the original
    for y in (18, H - 18):
        for x in range(60, W - 60):
            a = 1 - abs((x - W / 2) / (W / 2 - 60))
            alpha = int(36 * a)
            draw.point((x, y), fill=(alpha, alpha, alpha))

    # Faint vertical separator between text and record area (very subtle)
    return img


# --------------------------------------------------------------------------- #
# Vinyl record
# --------------------------------------------------------------------------- #
def draw_record(base: Image.Image, cx: int, cy: int, radius: int) -> None:
    draw = ImageDraw.Draw(base, "RGBA")

    # Outer halo (orange glow)
    halo = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    hd = ImageDraw.Draw(halo)
    for i in range(20, 0, -2):
        a = int(8 * (1 - i / 20))
        hd.ellipse(
            (cx - radius - i, cy - radius - i, cx + radius + i, cy + radius + i),
            outline=(255, 90, 31, a),
        )
    halo = halo.filter(ImageFilter.GaussianBlur(8))
    base.alpha_composite(halo)

    # Disc base (deep black)
    draw.ellipse(
        (cx - radius, cy - radius, cx + radius, cy + radius),
        fill=INK_DEEP,
    )

    # Subtle outer rim highlight
    draw.ellipse(
        (cx - radius, cy - radius, cx + radius, cy + radius),
        outline=(255, 255, 255, 18),
        width=1,
    )

    # Vinyl texture: soft radial sheen on the disc, then many fine
    # concentric groove rings layered on top. The cumulative effect of
    # many low-alpha rings reads as vinyl texture, not a bullseye.
    label_r = int(radius * 0.44)

    # Soft radial sheen so the disc isn't dead flat (drawn first, then
    # grooves layered on top so they aren't washed out by the sheen)
    sheen_disc = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    sd2 = ImageDraw.Draw(sheen_disc)
    for rr in range(radius, int(radius * 0.5), -2):
        t = (rr - radius * 0.5) / (radius * 0.5)
        a = int(5 * t)
        sd2.ellipse(
            (cx - rr, cy - rr, cx + rr, cy + rr),
            outline=(255, 255, 255, a),
            width=1,
        )
    sheen_disc = sheen_disc.filter(ImageFilter.GaussianBlur(8))
    base.alpha_composite(sheen_disc)

    # Many fine groove rings between the label and the rim
    groove_layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    gd = ImageDraw.Draw(groove_layer)
    inner_clear = int(radius * 0.48)
    outer_clear = radius - 3
    for r in range(inner_clear, outer_clear, 2):
        gd.ellipse(
            (cx - r, cy - r, cx + r, cy + r),
            outline=(255, 255, 255, 12),
            width=1,
        )
    # Light Gaussian blur softens antialiasing artifacts
    groove_layer = groove_layer.filter(ImageFilter.GaussianBlur(0.6))
    base.alpha_composite(groove_layer)

    # Light reflection sweep on the disc (top-left to bottom-right) for sheen
    sheen = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    sd = ImageDraw.Draw(sheen)
    sd.polygon(
        [
            (cx - radius * 0.95, cy - radius * 0.2),
            (cx - radius * 0.10, cy - radius * 0.95),
            (cx - radius * 0.05, cy - radius * 0.85),
            (cx - radius * 0.90, cy - radius * 0.05),
        ],
        fill=(255, 255, 255, 8),
    )
    sheen = sheen.filter(ImageFilter.GaussianBlur(18))
    base.alpha_composite(sheen)

    # Orange label
    draw.ellipse(
        (cx - label_r, cy - label_r, cx + label_r, cy + label_r),
        fill=LABEL,
    )
    # Inner shadow ring on label
    draw.ellipse(
        (cx - label_r, cy - label_r, cx + label_r, cy + label_r),
        outline=(0, 0, 0, 60),
        width=2,
    )

    # Label text — SIDE A / FMM / 33⅓ RPM · STEREO
    cy_top = cy - label_r * 0.30
    cy_mid = cy - label_r * 0.02
    cy_bot = cy + label_r * 0.32

    side = "SIDE A"
    title = "FMM"
    meta = "33⅓ RPM · STEREO"

    # SIDE A
    bbox = draw.textbbox((0, 0), side, font=mono_xs)
    draw.text(
        (cx - (bbox[2] - bbox[0]) / 2, cy_top - (bbox[3] - bbox[1]) / 2 - 2),
        side,
        font=mono_xs,
        fill=INK,
    )
    # FMM (slightly smaller so it fits the label diameter comfortably)
    title_font = load("Georgia Bold.ttf", 56)
    bbox = draw.textbbox((0, 0), title, font=title_font)
    draw.text(
        (cx - (bbox[2] - bbox[0]) / 2, cy_mid - (bbox[3] - bbox[1]) / 2 - 2),
        title,
        font=title_font,
        fill=INK,
    )
    # 33⅓ RPM · STEREO
    bbox = draw.textbbox((0, 0), meta, font=mono_xs)
    draw.text(
        (cx - (bbox[2] - bbox[0]) / 2, cy_bot - (bbox[3] - bbox[1]) / 2 - 2),
        meta,
        font=mono_xs,
        fill=INK,
    )

    # Spindle hole
    sp = 7
    draw.ellipse(
        (cx - sp, cy - sp, cx + sp, cy + sp),
        fill=INK_DEEP,
        outline=(255, 255, 255, 25),
        width=1,
    )


# --------------------------------------------------------------------------- #
# Sleeve info card (bottom-right)
# --------------------------------------------------------------------------- #
def draw_sleeve(base: Image.Image, x: int, y: int) -> None:
    overlay = Image.new("RGBA", base.size, (0, 0, 0, 0))
    od = ImageDraw.Draw(overlay)

    # Card geometry
    card_w, card_h = 232, 96
    pad_x, pad_y = 14, 10
    line_h = (card_h - 2 * pad_y) // 4

    # Card body
    od.rounded_rectangle(
        (x, y, x + card_w, y + card_h),
        radius=2,
        fill=(15, 13, 10, 230),
    )
    od.rounded_rectangle(
        (x, y, x + card_w, y + card_h),
        radius=2,
        outline=(42, 37, 29, 255),
        width=1,
    )

    base.alpha_composite(overlay)
    draw = ImageDraw.Draw(base)

    rows = [
        ("CAT.No",  "FMM-001"),
        ("ARTIST",  "Вы"),       # Russian: "You"
        ("FORMAT",  "KMP / Compose"),
        ("PRESSED", "2025 – 2026"),
    ]

    for i, (k, v) in enumerate(rows):
        ry = y + pad_y + i * line_h
        draw.text((x + pad_x, ry), k,  font=mono_s, fill=GROOVE)
        bbox = draw.textbbox((0, 0), v, font=mono_s)
        draw.text(
            (x + card_w - pad_x - (bbox[2] - bbox[0]), ry),
            v,
            font=mono_s,
            fill=BONE,
        )
        if i < len(rows) - 1:
            dash_y = ry + line_h - 1
            for dx in range(x + pad_x, x + card_w - pad_x, 6):
                draw.point((dx, dash_y), fill=RULE)


# --------------------------------------------------------------------------- #
# Main composition
# --------------------------------------------------------------------------- #
def compose() -> Image.Image:
    img = make_background()
    draw = ImageDraw.Draw(img)

    # ---- Top-left: eyebrow ----
    eyebrow_y = 80
    dot_r = 5
    draw.ellipse((40, eyebrow_y - dot_r, 40 + 2 * dot_r, eyebrow_y + dot_r), fill=LABEL)
    draw.text(
        (40 + 2 * dot_r + 10, eyebrow_y - 8),
        "Мультиплатформенное приложение · v1.0.0",
        font=mono_s,
        fill=GROOVE_2,
    )

    # ---- Display headline (3 lines, mirroring the English version's rhythm) ----
    # "Слушайте" / "музыку," / "а не ленту."  — last line in accent orange
    line1 = "Слушайте"
    line2 = "музыку,"
    line3 = "а не ленту."

    h1_x, h1_y = 40, 110
    line_gap = 80
    draw.text((h1_x, h1_y),                       line1, font=display_bold,   fill=BONE)
    draw.text((h1_x, h1_y + line_gap),            line2, font=display_bold,   fill=BONE)
    draw.text((h1_x, h1_y + 2 * line_gap),        line3, font=display_bold,   fill=LABEL)

    # ---- Lede / body text ----
    body_lines = [
        "FollowMyMus — трекер музыкальных релизов. Ищите",
        "исполнителей в MusicBrainz, добавляйте в избранное",
        "и получайте обновляемую ленту новых релизов.",
    ]
    body_y = h1_y + 2 * line_gap + 88
    for i, line in enumerate(body_lines):
        draw.text(
            (h1_x, body_y + i * 22),
            line,
            font=body_reg,
            fill=GROOVE_2,
        )

    # ---- Bottom-left: platforms + CTA pill ----
    cta_y = H - 56
    draw.text(
        (h1_x, cta_y - 6),
        "ANDROID · IOS · DESKTOP",
        font=mono_s,
        fill=GROOVE_2,
    )

    # CTA pill: "▶ ДОСТУПНО В GOOGLE PLAY"
    cta_label = "ДОСТУПНО В GOOGLE PLAY"
    bbox = draw.textbbox((0, 0), cta_label, font=mono_bold)
    tri_w = 11
    pad_l, pad_r, pad_t, pad_b = 22, 22, 8, 8
    text_w = bbox[2] - bbox[0]
    pill_w = tri_w + 10 + text_w + pad_l + pad_r
    pill_h = (bbox[3] - bbox[1]) + pad_t + pad_b
    pill_x = h1_x + 252
    pill_y = cta_y - 10

    # Pill background
    overlay = Image.new("RGBA", img.size, (0, 0, 0, 0))
    od = ImageDraw.Draw(overlay)
    od.rounded_rectangle(
        (pill_x, pill_y, pill_x + pill_w, pill_y + pill_h),
        radius=2,
        fill=(20, 18, 14, 235),
    )
    od.rounded_rectangle(
        (pill_x, pill_y, pill_x + pill_w, pill_y + pill_h),
        radius=2,
        outline=(58, 50, 38, 255),
        width=1,
    )
    img.alpha_composite(overlay)
    draw = ImageDraw.Draw(img)

    # Triangle (play) icon — drawn directly, anchored to the text vertical center
    text_cy = pill_y + pill_h / 2
    tri_h = 12
    tri_cx = pill_x + pad_l + tri_w / 2
    draw.polygon(
        [
            (tri_cx - tri_w / 2, text_cy - tri_h / 2),
            (tri_cx - tri_w / 2, text_cy + tri_h / 2),
            (tri_cx + tri_w / 2, text_cy),
        ],
        fill=LABEL,
    )
    draw.text(
        (pill_x + pad_l + tri_w + 10, pill_y + pad_t - 2),
        cta_label,
        font=mono_bold,
        fill=BONE,
    )

    # ---- Vinyl record (right side) ----
    draw_record(img, cx=760, cy=205, radius=185)

    # ---- Sleeve info card (bottom-right, under record) ----
    draw_sleeve(img, x=638, y=415)

    return img


def main() -> None:
    out_dir = Path("docs/img")
    out_dir.mkdir(parents=True, exist_ok=True)
    img = compose()
    out = out_dir / "feature-graphic-ru.png"
    img.save(out, "PNG", optimize=True)
    print(f"Wrote {out} ({out.stat().st_size / 1024:.1f} KB)")


if __name__ == "__main__":
    main()
