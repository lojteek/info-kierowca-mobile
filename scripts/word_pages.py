"""Generate crawlable pages and map data from the same catalog as the apps."""
from html import escape
import json
import re
import unicodedata
from public_stats import CATALOG, ROOT

DOCS = ROOT / "docs"


def slug(text):
    ascii_name = unicodedata.normalize("NFKD", text.lower().replace("ł", "l")).encode("ascii", "ignore").decode()
    return re.sub("[^a-z0-9]+", "-", ascii_name).strip("-")


def generate():
    home = (DOCS / 'index.html').read_text()
    stats = home[home.index('<section class="wrap block" id="statystyki"'):home.index('<section id="jak"')]
    stores = home[home.index('<div class="stores">'):home.index('<div class="note">')]
    used = set()
    for c in CATALOG:
        name = {25: 'warszawa-odlewnicza', 26: 'warszawa-bemowo'}.get(c["id"], slug(c["location"]))
        if name in used:
            name += '-' + str(c["id"])
        c["slug"] = name
        used.add(name)
    assert len(used) == len(CATALOG)
    (DOCS / 'map/centers.js').write_text('const points = ' + json.dumps(CATALOG, ensure_ascii=False, indent=2) + ';\n')
    for c in CATALOG:
        name = escape(c['name'])
        out = DOCS / 'word' / c['slug']
        out.mkdir(parents=True, exist_ok=True)
        same = [d for d in CATALOG if d != c]
        nearest = sorted(same, key=lambda d: (c['lat']-d['lat'])**2 + 0.39*(c['lon']-d['lon'])**2)[:3]
        links = ''.join(f'<li><a href="../{d["slug"]}/">{escape(d["name"])} →</a></li>' for d in nearest)
        page = f'''<!doctype html>
<html lang="pl">
<head>
  <meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
  <title>{name} – wolne terminy egzaminu i statystyki | PrawkoRadar</title>
  <meta name="description" content="Egzamin na prawo jazdy w {name}. Sprawdź godziny wykryć wcześniejszych terminów i pobliskie ośrodki.">
  <link rel="icon" href="../../brand/favicon.svg">
  <link rel="stylesheet" href="../../assets/fonts.css"><link rel="stylesheet" href="../../site.css">
  <script defer src="../../map/centers.js"></script><script defer src="../../stats.js"></script>
  <script defer src="../../charts.js"></script>
</head>
<body data-center="{c['id']}">
<header><div class="wrap bar">
  <a class="brand" href="../../"><img src="../../brand/icon-192.png" alt="">Prawko<span>Radar</span></a>
  <a href="../../#osrodki">Wszystkie ośrodki</a>
</div></header>
<main>
<section class="tint"><div class="wrap block two">
  <div><p>Egzamin na prawo jazdy · {escape(c['location'])}</p>
  <h1>{name}</h1>
  <p>W aplikacji otwórz Radar → Ośrodki WORD, wybierz ten ośrodek i włącz monitoring.
  Gdy znajdziemy wcześniejszy termin, dostaniesz powiadomienie.</p>
  {stores.replace('src="assets/', 'src="../../assets/')}
  <p>7 dni gratis od rejestracji, potem 9,99 zł za 14 dni.</p></div>
  <div><iframe class="map" src="../../map/?id={c['id']}" title="Mapa okolicy"></iframe>
  <p class="caption">Orientacyjne położenie miejscowości. Sprawdź adres egzaminu na potwierdzeniu rezerwacji.</p></div>
</div></section>
{stats}
<section class="wrap"><h2>W pobliżu</h2><ul>{links}</ul></section>
</main>
<footer class="wrap">PrawkoRadar jest niezależną aplikacją.<a href="../../polityka-prywatnosci.html">Polityka prywatności</a></footer>
</body></html>'''
        (out / 'index.html').write_text('\n'.join(line.rstrip() for line in page.splitlines()) + '\n')
    directory = ''.join(f'<li><a href="{c["slug"]}/">{escape(c["name"])}</a></li>' for c in CATALOG)
    (DOCS / 'word/index.html').write_text(f'''<!doctype html><html lang="pl"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Ośrodki WORD · PrawkoRadar</title>
<link rel="stylesheet" href="../assets/fonts.css"><link rel="stylesheet" href="../site.css">
<main class="wrap block"><a href="../">← PrawkoRadar</a><h1>Ośrodki WORD</h1><ul>{directory}</ul></main></html>\n''')


if __name__ == "__main__":
    generate()
