"""Draws the mock-up's coloured icons as finished PNGs, reads the themes' colours in the app's code, and writes the page that shows them, whole in one file: tmp/coloured-icons/icones-en-couleurs.html. Its landscapes are the tile background's: run ../tile-background-mockup/make_scenes.py first."""
import base64, io, json, math, os, re
import numpy as np
from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.join(HERE, '..', '..', '..')
OUT = os.path.join(ROOT, 'tmp', 'coloured-icons')
SCENES = os.path.join(ROOT, 'tmp', 'tile-background', 'scenes')
THEMES = os.path.join(ROOT, 'app', 'src', 'main', 'java', 'app', 'treelune', 'themes')
PALETTES = os.path.join(ROOT, 'app', 'src', 'main', 'resources', 'app', 'treelune', 'themes')
COLOURS = ['RED', 'ORANGE', 'YELLOW', 'GREEN', 'TEAL', 'BLUE', 'PURPLE', 'PINK']

def rgb(h): return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))
def hard_light(grey, colour):
    g = np.asarray(grey, float)[..., None] / 255; c = np.asarray(colour, float) / 255
    return np.where(g < .5, 2 * g * c, 1 - 2 * (1 - g) * (1 - c)) * 255
def painted(part, colour):
    """A tinted part (grey, alpha) in a colour."""
    a = np.asarray(part); out = np.dstack([hard_light(a[..., 0], colour), a[..., 3]]); return Image.fromarray(out.round().astype('uint8'), 'RGBA')
def darker(im, r=.62, g=.66, b=.8):
    a = np.asarray(im).astype(float); a[..., :3] *= (r, g, b); return Image.fromarray(a.round().astype('uint8'), 'RGBA')

# ---- A hut drawn in pixels, 44 across: more than the retro's own 22

def hut(dark):
    base = Image.new('RGBA', (44, 44)); d = ImageDraw.Draw(base); tint = Image.new('RGBA', (44, 44)); t = ImageDraw.Draw(tint)
    line = rgb('2a1c34'); w1, w2, w3 = map(rgb, ('8a5a5c', '6c4350', '4a2d44') if dark else ('e8a868', 'c67a48', '8e4c3c')); grey = lambda v: (v, v, v, 255)
    for x, y, r in ((33, 4, 2), (36, 2, 1)): d.ellipse((x - r, y - r, x + r, y + r), fill=rgb('8c90b4' if dark else 'e6eaf2'))
    d.rectangle((29, 7, 34, 17), fill=line); d.rectangle((30, 8, 33, 17), fill=w3); d.line((30, 8, 33, 8), fill=w1)
    d.rectangle((8, 20, 35, 40), fill=line); d.rectangle((9, 20, 34, 39), fill=w1)
    for y in range(24, 40, 4): d.line((9, y, 34, y), fill=w2)
    d.rectangle((31, 20, 34, 39), fill=w2); d.line((9, 22, 34, 22), fill=w3); d.line((9, 23, 34, 23), fill=w2)
    d.rectangle((12, 27, 19, 39), fill=line); d.rectangle((13, 28, 18, 39), fill=w3); d.point((17, 34), fill=rgb('ffd27a'))
    d.rectangle((23, 27, 30, 34), fill=line); d.rectangle((24, 28, 29, 33), fill=rgb('ffcf6a' if dark else '9fdcf0')); d.line((26, 28, 26, 33), fill=line); d.line((24, 30, 29, 30), fill=line)
    if not dark: d.point([(24, 28), (25, 28), (24, 29)], fill=rgb('ffffff'))
    d.line((4, 41, 39, 41), fill=rgb('3c6a50' if dark else '5fae58')); d.line((7, 42, 36, 42), fill=rgb('28503e' if dark else '3f8a4a'))
    for i in range(17):                                       # the roof: its outline in the picture, its tiles in the part
        n = 2 + i * 1.12; y = 5 + i; x0, x1 = round(21.5 - n), round(21.5 + n)
        d.line((x0 - 1, y, x1 + 1, y), fill=line)
        for x in range(x0, x1 + 1):
            v = 150 if x < 21 else 112
            if i % 4 == 3: v -= 42
            elif (x + (i // 4) * 2) % 5 == 0: v -= 20
            if x <= x0 + 1 and i % 4 != 3: v = 205
            t.point((x, y), fill=grey(v))
    d.line((2, 22, 41, 22), fill=line); d.point([(20, 4), (21, 4), (22, 4), (23, 4)], fill=line)
    base.alpha_composite(painted(tint, rgb('7a4a78' if dark else 'c0563c')))
    return base, tint

def hut_mono():
    im = Image.new('RGBA', (44, 44)); d = ImageDraw.Draw(im); ink = (255, 255, 255, 255)
    d.polygon([(21, 3), (22, 3), (41, 22), (2, 22)], fill=ink); d.rectangle((30, 5, 34, 16), fill=ink); d.rectangle((7, 22, 36, 41), fill=ink)
    d.rectangle((17, 28, 26, 41), fill=(0, 0, 0, 0)); return im

# ---- Two smooth icons, 256 across, drawn four times larger

S, N = 4, 256
def coords(): return np.meshgrid(np.arange(N * S) / S, np.arange(N * S) / S)
def shape(draw):
    m = Image.new('L', (N * S, N * S)); draw(ImageDraw.Draw(m)); return np.asarray(m).astype(float) / 255
def laid(layers):
    """Layers (mask, colour array or colour), from the bottom up."""
    out = np.zeros((N * S, N * S, 4))
    for mask, colour in layers:
        c = np.broadcast_to(np.asarray(colour, float), (N * S, N * S, 3)); a = mask[..., None]
        total = a + out[..., 3:] * (1 - a); out[..., :3] = np.where(total > 0, (c * a + out[..., :3] * out[..., 3:] * (1 - a)) / np.maximum(total, 1e-6), 0); out[..., 3:] = total
    out[..., 3] *= 255; im = Image.fromarray(np.clip(out, 0, 255).round().astype('uint8'), 'RGBA')
    return im.convert('RGBa').resize((N, N), Image.LANCZOS).convert('RGBA')
def poly(points): return shape(lambda d: d.polygon([(x * S, y * S) for x, y in points], fill=255))
def curve(p0, p1, p2, n=40): return [((1 - t) ** 2 * p0[0] + 2 * t * (1 - t) * p1[0] + t * t * p2[0], (1 - t) ** 2 * p0[1] + 2 * t * (1 - t) * p1[1] + t * t * p2[1]) for t in (i / n for i in range(n + 1))]
def fade(a, b, v): return np.asarray(rgb(a), float) + (np.asarray(rgb(b), float) - np.asarray(rgb(a), float)) * np.clip(v, 0, 1)[..., None]

def sailboat(dark):
    X, Y = coords(); k = (.6, .64, .78) if dark else (1, 1, 1)
    main = poly(curve((134, 22), (222, 92), (218, 168)) + [(134, 168)]); jib = poly(curve((122, 44), (98, 112), (44, 168)) + [(122, 168)])
    hull = poly([(26, 182)] + [(230, 182)] + curve((230, 182), (214, 222), (184, 226)) + curve((72, 226), (44, 222), (26, 182)))
    mast = poly([(124, 14), (131, 14), (131, 184), (124, 184)]); sea = poly(curve((14, 222), (64, 204), (128, 222)) + curve((128, 222), (192, 240), (242, 220)) + curve((242, 236), (128, 262), (14, 236)))
    g_main = 168 - 84 * np.clip((X - 134) / 86, 0, 1) - 34 * ((Y - 20) % 37 < 2.4); g_jib = 206 - 70 * np.clip((122 - X) / 78, 0, 1)
    grey = np.where(jib > 0, g_jib, g_main); part = laid([(np.maximum(main, jib), np.repeat(grey[..., None], 3, 2))])
    base = laid([(mast, np.multiply(rgb('6a4a3c'), k)), (hull, fade('c98a5a', '6e3c30', (Y - 182) / 46) * k), (hull * (Y < 190), np.multiply(rgb('f2d9b0'), k)), (sea, fade('58b8d8', '2670a8', (Y - 212) / 34) * k)])
    base.alpha_composite(painted(part, rgb('a8a0c0' if dark else 'd8d0bc'))); return base, part

def tree(dark):
    X, Y = coords(); k = (.55, .64, .78) if dark else (1, 1, 1)
    trunk = poly(curve((112, 238), (122, 190), (112, 140)) + [(144, 140)] + curve((144, 140), (136, 196), (150, 238)))
    layers = [(trunk, fade('a87850', '5a3828', (X - 112) / 36) * k)]
    for x, y, r in ((78, 122, 46), (180, 124, 46), (128, 136, 48), (96, 76, 46), (162, 78, 46), (128, 54, 42)):
        mask = np.clip((r - np.hypot(X - x, Y - y)) * S / 2 + .5, 0, 1); lit = np.hypot(X - x + r * .4, Y - y + r * .45) / (r * 1.5)
        layers.append((mask, fade('9ad860', '2c7a44', lit ** 1.3) * k))
    return laid(layers)

def uri(im, name):
    b = io.BytesIO(); im.save(b, 'PNG', optimize=True); os.makedirs(OUT, exist_ok=True); open(f'{OUT}/{name}.png', 'wb').write(b.getvalue())
    return 'data:image/png;base64,' + base64.b64encode(b.getvalue()).decode()

# ---- The themes' colours, read where the app reads them

def kotlin(theme, file, function):
    """The two tones of each tag colour, light then dark, in [function]'s `when`."""
    text = open(f'{THEMES}/{theme}/{file}.kt', encoding='utf-8').read(); text = text[text.index(function):]
    found = {m[0]: {'light': '#' + m[2], 'dark': '#' + m[1]} for m in re.findall(r'TagColor\.(\w+) -> if \(dark\) Color\(0xFF(\w{6})\) else Color\(0xFF(\w{6})\)', text)[:9]}
    assert all(c in found for c in COLOURS), (theme, function, found); return {c: found[c] for c in COLOURS}
def palettes(theme): return {p['mode'].lower(): p for p in json.load(open(f'{PALETTES}/{theme}/palettes.json', encoding='utf-8'))['palettes']}
retro, swiss = palettes('retro'), palettes('swiss')
hues = {m[0]: float(m[1]) for m in re.findall(r'TagColor\.(\w+) to ([\d.]+)f', open(f'{THEMES}/swiss/SwissPalette.kt', encoding='utf-8').read())}
tag = lambda p, c: f"oklch({p['numbers']['tag_lightness']} {p['numbers']['tag_chroma']} {hues[c]})"
themes = {
    'default': dict(tag=kotlin('default', 'DefaultTheme', 'override fun getTagColor'), deep=kotlin('default', 'DefaultTheme', 'fun itemIconDeepTone'), drawing=kotlin('default', 'DefaultDrawing', '')),
    'retro': dict(drawing={c: {m: retro[m]['derived']['drawing_' + c.lower()] for m in retro} for c in COLOURS}, ground={m: retro[m]['derived']['panel_ground'] for m in retro}, line={m: retro[m]['derived']['panel_border_inner'] for m in retro}),
    'swiss': dict(drawing={c: {m: tag(swiss[m], c) for m in swiss} for c in COLOURS}, ground={m: 'oklch({ground_lightness} {ground_chroma} {ground_hue})'.format(**swiss[m]['numbers']) for m in swiss}, ink={m: f"oklch({swiss[m]['numbers']['ink_lightness']} 0 0)" for m in swiss}),
}
hut_l, hut_t = hut(False); hut_d, _ = hut(True); boat_l, boat_t = sailboat(False); boat_d, _ = sailboat(True)
icons = {
    'cabane': dict(pixels=True, side=44, light=uri(hut_l, 'cabane'), dark=uri(hut_d, 'cabane.dark'), tint=uri(hut_t, 'cabane.tint'), mono=uri(hut_mono(), 'cabane.mono')),
    'voilier': dict(pixels=False, side=N, light=uri(boat_l, 'voilier'), dark=uri(boat_d, 'voilier.dark'), tint=uri(boat_t, 'voilier.tint')),
    'arbre': dict(pixels=False, side=N, light=uri(tree(False), 'arbre'), dark=uri(tree(True), 'arbre.dark')),
}
def scene(name, x, y): # what a tile shows, 84 of the scene's pixels across
    path = f'{SCENES}/{name}.png'
    if not os.path.exists(path): raise SystemExit(f'No {path}: run ../tile-background-mockup/make_scenes.py first')
    b = io.BytesIO(); Image.open(path).crop((x, y, x + 84, y + 84)).save(b, 'PNG'); return 'data:image/png;base64,' + base64.b64encode(b.getvalue()).decode()
scenes = {'mer': dict(light=scene('mer-ete-jour', 30, 200), dark=scene('mer-ete-nuit', 30, 200)), 'forêt': dict(light=scene('foret-ete-jour', 4, 206), dark=scene('foret-ete-nuit', 4, 206))}
data = dict(icons=icons, themes=themes, scenes=scenes, colours=COLOURS)
page = open(HERE + '/index.html', encoding='utf-8').read(); call = '<script src="data.js"></script>'; assert page.count(call) == 1
with open(OUT + '/icones-en-couleurs.html', 'w', encoding='utf-8') as out: out.write(page.replace(call, '<script>\nconst DATA = ' + json.dumps(data, ensure_ascii=False) + ';\n</script>'))
print(OUT + '/icones-en-couleurs.html')
