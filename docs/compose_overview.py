"""Composes docs/jak-dziala.png and docs/galeria.png from docs/screenshots.

Usage: python3 docs/compose_overview.py docs/screenshots docs docs/brand/logo-mark-512.png
"""
import sys
from PIL import Image, ImageDraw, ImageFilter, ImageFont

SHOTS = sys.argv[1]
LOGO = sys.argv[3]
OUT = sys.argv[2]
F = "/usr/share/fonts/opentype/inter/"


def font(weight, size):
    return ImageFont.truetype(F + {"b": "Inter-Bold.otf", "sb": "Inter-SemiBold.otf", "m": "Inter-Medium.otf", "r": "Inter-Regular.otf", "xb": "InterDisplay-Bold.otf"}[weight], size)


W = 4000
PHONE_W = 640
BLUE = (31, 91, 216)
INDIGO = (67, 56, 202)
GREEN = (14, 159, 110)
MINT = (52, 224, 161)
TEXT = (16, 24, 40)
SUB = (102, 112, 133)


def rounded_mask(size, r):
    m = Image.new("L", size, 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, size[0] - 1, size[1] - 1], r, fill=255)
    return m


def phone(path, width=PHONE_W, crop_bottom=0):
    img = Image.open(path).convert("RGB")
    if crop_bottom:
        img = img.crop((0, 0, img.width, img.height - crop_bottom))
    h = int(img.height * width / img.width)
    img = img.resize((width, h), Image.LANCZOS)
    bezel = 18
    r = 78
    frame = Image.new("RGBA", (width + 2 * bezel, h + 2 * bezel), (0, 0, 0, 0))
    d = ImageDraw.Draw(frame)
    d.rounded_rectangle([0, 0, frame.width - 1, frame.height - 1], r + bezel, fill=(20, 24, 33, 255))
    d.rounded_rectangle([3, 3, frame.width - 4, frame.height - 4], r + bezel - 3, outline=(70, 76, 90, 255), width=3)
    frame.paste(img, (bezel, bezel), rounded_mask(img.size, r))
    return frame


def shadow(canvas, frame, xy, radius=40, offset=24, alpha=70):
    sh = Image.new("RGBA", (frame.width + 4 * radius, frame.height + 4 * radius), (0, 0, 0, 0))
    m = Image.new("L", frame.size, 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, frame.width - 1, frame.height - 1], 90, fill=alpha)
    sh.paste((20, 30, 60, 255), (2 * radius, 2 * radius), m)
    sh = sh.filter(ImageFilter.GaussianBlur(radius))
    canvas.alpha_composite(sh, (xy[0] - 2 * radius, xy[1] - 2 * radius + offset))
    canvas.alpha_composite(frame, xy)


def gradient(size, top, bottom):
    g = Image.new("RGBA", size)
    d = ImageDraw.Draw(g)
    for y in range(size[1]):
        t = y / (size[1] - 1)
        d.line([(0, y), (size[0], y)], fill=tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3)) + (255,))
    return g


def wrap(d, text, f, width):
    lines, line = [], ""
    for word in text.split():
        test = (line + " " + word).strip()
        if d.textlength(test, font=f) <= width:
            line = test
        else:
            lines.append(line)
            line = word
    lines.append(line)
    return lines


def overview(steps, title, subtitle, out):
    sample = phone(steps[0][3])
    col_w = W // len(steps)
    top = 420
    H = top + sample.height + 620
    canvas = gradient((W, H), (238, 243, 252), (248, 250, 253))
    d = ImageDraw.Draw(canvas)
    # Soft color blobs.
    blob = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    bd = ImageDraw.Draw(blob)
    bd.ellipse([-400, -500, 1100, 900], fill=(33, 92, 217, 40))
    bd.ellipse([W - 1100, H - 1100, W + 400, H + 300], fill=(13, 158, 110, 36))
    canvas.alpha_composite(blob.filter(ImageFilter.GaussianBlur(160)))
    d = ImageDraw.Draw(canvas)

    tf = font("xb", 112)
    logo = Image.open(LOGO).convert("RGBA").resize((150, 150), Image.LANCZOS)
    tw = d.textlength(title, font=tf) + 190
    x = (W - tw) / 2
    canvas.alpha_composite(logo, (int(x), 92))
    d = ImageDraw.Draw(canvas)
    d.text((x + 190, 110), title, font=tf, fill=TEXT)
    sf = font("m", 50)
    sw = d.textlength(subtitle, font=sf)
    d.text(((W - sw) / 2, 262), subtitle, font=sf, fill=SUB)

    for i, (head, body, color, path) in enumerate(steps):
        cx = col_w * i + col_w // 2
        frame = phone(path)
        x = cx - frame.width // 2
        shadow(canvas, frame, (x, top))
        d = ImageDraw.Draw(canvas)
        # Arrow to the next step.
        if i < len(steps) - 1:
            ax = col_w * (i + 1)
            ay = top + frame.height // 2
            d.ellipse([ax - 46, ay - 46, ax + 46, ay + 46], fill=(255, 255, 255))
            d.line([(ax - 18, ay), (ax + 16, ay)], fill=BLUE, width=9)
            d.polygon([(ax + 22, ay), (ax + 2, ay - 20), (ax + 2, ay + 20)], fill=BLUE)
        ty = top + frame.height + 70
        r = 46
        d.ellipse([cx - r, ty, cx + r, ty + 2 * r], fill=color)
        nf = font("b", 52)
        n = str(i + 1)
        d.text((cx - d.textlength(n, font=nf) / 2, ty + 14), n, font=nf, fill=(255, 255, 255))
        hf = font("b", 62)
        d.text((cx - d.textlength(head, font=hf) / 2, ty + 120), head, font=hf, fill=TEXT)
        bf = font("r", 40)
        for j, line in enumerate(wrap(d, body, bf, col_w - 160)):
            d.text((cx - d.textlength(line, font=bf) / 2, ty + 210 + j * 56), line, font=bf, fill=SUB)
    canvas.convert("RGB").save(out, optimize=True)
    print("saved", out, canvas.size)


def gallery(items, title, out):
    frames = [(label, phone(p, 560)) for label, p in items]
    gap = 110
    total = sum(f.width for _, f in frames) + gap * (len(frames) - 1)
    Wg = total + 360
    top = 300
    H = top + max(f.height for _, f in frames) + 230
    canvas = gradient((Wg, H), (236, 241, 250), (250, 251, 253))
    d = ImageDraw.Draw(canvas)
    tf = font("xb", 96)
    logo = Image.open(LOGO).convert("RGBA").resize((130, 130), Image.LANCZOS)
    tw = d.textlength(title, font=tf) + 165
    canvas.alpha_composite(logo, (int((Wg - tw) / 2), 88))
    d = ImageDraw.Draw(canvas)
    d.text(((Wg - tw) / 2 + 165, 100), title, font=tf, fill=TEXT)
    x = (Wg - total) // 2
    for label, f in frames:
        shadow(canvas, f, (x, top))
        d = ImageDraw.Draw(canvas)
        lf = font("sb", 44)
        d.text((x + (f.width - d.textlength(label, font=lf)) / 2, top + f.height + 70), label, font=lf, fill=SUB)
        x += f.width + gap
    canvas.convert("RGB").save(out, optimize=True)
    print("saved", out, canvas.size)


if __name__ == "__main__":
    import os

    s = lambda n: os.path.join(SHOTS, n + ".png")
    overview(
        [
            ("Zaloguj się", "Konto PrawkoRadar: e-mail, Google albo Apple. Potem połącz info-kierowca.pl.", BLUE, s("android-auth")),
            ("Ustaw", "Wybierz do 3 ośrodków WORD, egzamin i kategorię oraz godziny.", BLUE, s("android-setup")),
            ("Monitoruj", "Radar sprawdza info-kierowca.pl bez przerwy, co 6 minut, także w tle.", BLUE, s("android-dashboard")),
            ("Powiadomienie", "Gdy pojawi się wcześniejszy termin, telefon od razu da Ci znać.", BLUE, s("android-notification")),
            ("Zarezerwuj", "Najbliższy termin i ostatnio złapane — zarezerwuj jednym dotknięciem.", GREEN, s("android-slots")),
        ],
        "PrawkoRadar — jak to działa",
        "Szybciej znajdź wolny termin egzaminu na prawo jazdy",
        os.path.join(OUT, "jak-dziala.png"),
    )
    items = [(l, s(n)) for l, n in [
        ("iPhone — Monitoring", "ios-dashboard"), ("iPhone — Terminy", "ios-slots"), ("iPhone — Konto", "ios-account"),
        ("iPhone — ciemny", "ios-dashboard-dark"), ("Android — ciemny", "android-dashboard-dark"),
    ] if os.path.exists(s(n))]
    if items:
        gallery(items, "iPhone i Android, jasny i ciemny motyw", os.path.join(OUT, "galeria.png"))
