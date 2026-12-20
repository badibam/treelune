"""Draws the packs the backgrounds and the coloured icons are tried with on a phone, in the published
formats (docs/BACKGROUND_PACK.md, docs/ICON_PACK.md): the mock-up's two scenes and two lots, with a part
that takes the tile's colour, a smooth scene finer than the screen, and icons in pixels with their
companions. Writes tmp/tile-background/packs/*.zip."""
import base64, io, json, os, sys, zipfile
from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import make_scenes as m
from make_scenes import rgb, mix, sheet

OUT = os.path.join(m.OUT, 'packs')
os.makedirs(OUT, exist_ok=True)

def png(im): b = io.BytesIO(); im.save(b, 'PNG', optimize=True); return b.getvalue()
def decoded(uri): return base64.b64decode(uri.split(',', 1)[1])
def ascii_(name): return name.translate(str.maketrans('éêèàç', 'eeeac'))
def write(name, files):
    with zipfile.ZipFile(f'{OUT}/{name}.zip', 'w', zipfile.ZIP_DEFLATED) as z:
        for f, b in files.items(): z.writestr(f, b if isinstance(b, bytes) else json.dumps(b, ensure_ascii=False, indent=2))
    print(f'{name}.zip', len(files), 'files', os.path.getsize(f'{OUT}/{name}.zip') // 1024, 'KB')

# ---- The part that takes the tile's colour

GREY = {'jour': (168, 128, 88), 'crepuscule': (140, 104, 70), 'nuit': (96, 70, 48)}
MARK = ('010203', '010204', '010205')

def roof(draw, palette, hour, deep):
    """The roof of a scene alone, in greys: drawn again with three colours no other thing has, kept where they stand."""
    im = draw({**palette, 'roof': list(MARK)}); p = im.load(); out = Image.new('RGBA', im.size); q = out.load()
    of = {rgb(c): g for c, g in zip(MARK, GREY[hour])}
    for y in range(im.height):
        for x in range(im.width):
            g = of.get(p[x, y][:3])
            if g is not None: g = round(g * .72) if deep else g; q[x, y] = (g, g, g, 255)
    return out

def greys(im, keep):
    """The pixels of [im] that [keep] accepts, their lightness around the middle grey, the others left clear."""
    out = Image.new('RGBA', im.size); p, q = im.load(), out.load()
    for y in range(im.height):
        for x in range(im.width):
            r, g, b, a = p[x, y]
            if a and keep(r, g, b): v = min(235, round((r * .3 + g * .59 + b * .11) * .85)); q[x, y] = (v, v, v, a)
    return out

# ---- The mock-up's scenes

def scene(key, id, name, description, draw, prefix):
    src = m.scenes[key]; files = {}; layers = []
    for l in src['layers']:
        images = []
        for i in l['images']:
            f = ascii_(i['name']) + '.png'; files[f] = decoded(i['src'])
            if 'dark' in i: files[f[:-4] + '.dark.png'] = decoded(i['dark'])
            images.append({'file': f, **({'when': i['when']} if i['when'] else {})})
        w, h = Image.open(io.BytesIO(files[images[0]['file']])).size
        whole = w // l['frames'] == m.W and h == m.H
        layers.append({'name': l['name'], **({} if whole else {'place': [*l['at'], w // l['frames'], h]}),
                       **({'frames': l['frames'], 'fps': l['speed']} if l['frames'] > 1 else {}), 'images': images})
    for season, palettes in (('ete', m.PALETTES), ('hiver', m.WINTERS)):
        for hour, palette in palettes.items():
            base = f'{prefix}-{season}-{hour}'
            assert base + '.png' in files, (base, [f for f in files if f.startswith(prefix)])
            files[base + '.tint.png'] = png(roof(draw, palette, hour, False))
            if hour != 'nuit': files[base + '.dark.tint.png'] = png(roof(draw, palette, hour, True))
    files['scene.json'] = {'id': id, 'name': name, 'description': description, 'credit': 'CC0', 'size': [src['width'], src['height']], 'cell': src['cell'], 'render': 'pixels',
        'dimensions': [{'name': n, 'values': v} for n, v in src['dimensions'].items()], 'layers': layers, 'content_above': src['layers'][src['content'] - 1]['name']}
    return files

# ---- A smooth scene, drawn twice as fine as a phone 1440 pixels wide shows it

def valley(night):
    W, H = 2880, 4096; im = Image.new('RGB', (W, H)); d = ImageDraw.Draw(im)
    top, low = (rgb('10183c'), rgb('5a5a94')) if night else (rgb('3c8ad8'), rgb('ffe6c4'))
    for y in range(H): d.line((0, y, W, y), fill=mix(top, low, min(1, y / 2200)))
    d.ellipse((2050, 420, 2410, 780), fill=rgb('f4f0d8' if night else 'fff4c0'))
    hills = (('3a4a7c', '2c3c68', '1e2c50', '142038') if night else ('a8c4c8', '7cac98', '58905c', '3c7040'))
    import math
    for k, c in enumerate(hills):
        base = 1500 + k * 420
        d.polygon([(0, H)] + [(x, base + 160 * math.sin(x / (520 - 60 * k) + k * 1.7) + 50 * math.sin(x / 150 + k)) for x in range(0, W + 9, 8)] + [(W, H)], fill=rgb(c))
    wood, dark, lit = (rgb('4c3c58'), rgb('2a2038'), rgb('ffd070')) if night else (rgb('d89858'), rgb('7a4a34'), rgb('bfe4f0'))
    d.rectangle((1180, 2180, 1700, 2560), fill=wood)
    for y in range(2200, 2560, 24): d.line((1180, y, 1700, y), fill=dark, width=3)          # thin boards, what a zoom shows sharp or blurred
    d.polygon([(1100, 2200), (1440, 1920), (1780, 2200)], fill=dark)
    for i in range(11): d.line((1440 - i * 30, 1925 + i * 25, 1440 + i * 30, 1925 + i * 25), fill=wood, width=3)
    for x in (1250, 1510):
        d.rectangle((x, 2280, x + 120, 2400), fill=lit); d.line((x + 60, 2280, x + 60, 2400), fill=dark, width=5); d.line((x, 2340, x + 120, 2340), fill=dark, width=5)
    for x in range(1900, 2300, 40):
        d.line((x, 2380, x, 2560), fill=dark, width=6)
    d.line((1880, 2430, 2310, 2430), fill=dark, width=5); d.line((1880, 2500, 2310, 2500), fill=dark, width=5)
    return im

# ---- The lots

KINDS = {'coin': 'corner', 'bord': 'edge', 'tuile': 'free', 'frise': 'frieze', 'ambiance': 'ambiance'}
SPOTS = {'hg': 'top_left', 'hd': 'top_right', 'bg': 'bottom_left', 'bd': 'bottom_right', 'haut': 'top', 'bas': 'bottom', 'gauche': 'left', 'droite': 'right'}
PARTS = {'debut': 'start', 'milieu': 'middle', 'fin': 'end'}

def lot(id, name, description, tinted=()):
    src = m.lots[id]; files = {}; pieces = []
    for piece, spec in src['pieces'].items():
        images = []
        for where, drawn in spec['images'].items():
            spot, _, part = where.partition('.')
            for i in drawn:
                f = ascii_(i['name']) + '.png'; files[f] = decoded(i['src'])
                if i['name'] in tinted: files[f[:-4] + '.tint.png'] = png(greys(Image.open(io.BytesIO(files[f])).convert('RGBA'), tinted[i['name']]))
                images.append({'file': f, **({'at': SPOTS[spot]} if spot in SPOTS else {}), **({'part': PARTS[part]} if part else {}), **({'when': i['when']} if i['when'] else {})})
        pieces.append({'name': piece, 'kind': KINDS[spec['kind']], **({'frames': spec['frames'], 'fps': spec['speed']} if spec['frames'] > 1 else {}), 'images': images})
    files['lot.json'] = {'id': id, 'name': name, 'description': description, 'credit': 'CC0', 'cell': src['cell'], 'render': 'pixels',
        'dimensions': [{'name': n, 'values': v} for n, v in src['dimensions'].items()], 'pieces': pieces}
    return files

# ---- Icons, 32 pixels across: the picture, and what a companion brings to each

LINE = rgb('241a30')
N = 32
def blank(): im = Image.new('RGBA', (N, N)); return im, ImageDraw.Draw(im)
def outlined(im):
    """[im] with a line of one pixel around what it draws."""
    p = im.load(); out = im.copy(); q = out.load()
    for y in range(N):
        for x in range(N):
            if p[x, y][3] < 128 and any(0 <= x + i < N and 0 <= y + j < N and p[x + i, y + j][3] >= 128 for i, j in ((1, 0), (-1, 0), (0, 1), (0, -1))): q[x, y] = LINE + (255,)
    return out
def shape(im): out = Image.new('RGBA', im.size); out.paste((255, 255, 255, 255), mask=im.getchannel('A').point(lambda a: 255 if a >= 128 else 0)); return out
def grey(v): return (v, v, v, 255)

def mushroom(dark):
    im, d = blank(); t, e = blank(); k = .62 if dark else 1; s = lambda h: mix((0, 0, 0), rgb(h), k)
    d.rectangle((12, 17, 19, 27), fill=s('f6ead0')); d.rectangle((17, 17, 19, 27), fill=s('d8c09c')); d.line((11, 28, 20, 28), fill=s('6aa84e'))
    for target, a, b, c in ((d, s('e05040'), s('ff8a6c'), s('a83038')), (e, grey(128), grey(180), grey(84))):
        target.pieslice((4, 4, 27, 27), 180, 360, fill=a); target.rectangle((4, 15, 27, 18), fill=a); target.line((6, 18, 25, 18), fill=c); target.line((22, 8, 26, 16), fill=c)
        target.line((8, 9, 12, 6), fill=b); target.line((7, 10, 7, 12), fill=b)
    for x, y, r in ((12, 11, 2), (20, 9, 1), (21, 15, 1), (8, 16, 1)):
        d.ellipse((x - r, y - r, x + r, y + r), fill=s('fff6e0')); e.ellipse((x - r, y - r, x + r, y + r), fill=(0, 0, 0, 0))
    return im, t

def potion(dark):
    im, d = blank(); t, e = blank(); glass = rgb('8fa4c0' if dark else 'dcecf6')
    d.rectangle((13, 5, 18, 12), fill=glass); d.ellipse((6, 10, 25, 28), fill=glass); d.rectangle((12, 2, 19, 5), fill=rgb('a8703c')); d.line((12, 2, 19, 2), fill=rgb('d8a060'))
    for target, a, b, c in ((d, rgb('7a50c8'), rgb('b090f0'), rgb('503090')), (e, grey(128), grey(196), grey(88))):
        target.chord((8, 12, 23, 26), 0, 180, fill=a); target.line((8, 19, 23, 19), fill=b); target.line((11, 25, 20, 25), fill=c); target.point([(12, 22), (17, 21), (19, 23)], fill=b)
    d.line((9, 15, 9, 17), fill=rgb('ffffff'))
    return im, t

def book(dark):
    im, d = blank(); t, e = blank(); page = rgb('b8ac98' if dark else 'f8f0dc')
    d.rectangle((6, 4, 25, 27), fill=page)
    for target, a, b, c in ((d, rgb('2f7a8c'), rgb('5cb0c0'), rgb('1c5264')), (e, grey(128), grey(180), grey(86))):
        target.rectangle((6, 4, 23, 24), fill=a); target.rectangle((6, 4, 8, 27), fill=c); target.line((9, 4, 23, 4), fill=b); target.line((6, 27, 24, 27), fill=c)
    for y in (25, 26): d.line((9, y, 24, y), fill=page)
    for target, gold in ((d, rgb('f0d070')), (e, (0, 0, 0, 0))):                              # the gilding keeps its own colour
        target.line((13, 9, 19, 9), fill=gold); target.line((13, 11, 19, 11), fill=gold); target.rectangle((15, 15, 17, 17), fill=gold)
    return im, t

def flame(dark):
    im, d = blank()
    for c, w, h in (('c8402c', 8, 22), ('f08a30', 6, 16), ('ffe080', 3, 9)):
        for y in range(h): n = w * min(1, (y + 1) / (h * .62)) * (1 if y < h * .8 else .82); sway = round(1.6 * ((h - y) / h) ** 2 * 2); d.line((15 + sway - n, 25 - h + y, 16 + sway + n, 25 - h + y), fill=rgb(c))
    d.line((6, 27, 25, 24), fill=rgb('8a5a3a'), width=2); d.line((6, 24, 25, 27), fill=rgb('6a4028'), width=2)
    return im

def lamp(on):
    im, d = blank(); metal = rgb('5a6078')
    d.arc((11, 1, 20, 10), 180, 360, fill=metal); d.rectangle((9, 6, 22, 8), fill=metal); d.rectangle((8, 25, 23, 28), fill=metal); d.line((9, 6, 22, 6), fill=rgb('8c94b0'))
    d.rectangle((10, 9, 21, 24), fill=rgb('ffd060' if on else 'b8ccd8')); d.rectangle((14, 13, 17, 22), fill=rgb('fff6c8' if on else 'd8e6ee'))
    for x in (10, 21): d.line((x, 9, x, 24), fill=metal)
    return im

def phantom(dark):
    im, d = blank(); w, s = (rgb('c8d4f4'), rgb('8c9cd0')) if dark else (rgb('ffffff'), rgb('c8d0ec'))
    d.ellipse((6, 3, 25, 22), fill=w); d.rectangle((6, 12, 25, 24), fill=w); d.rectangle((22, 12, 25, 24), fill=s)
    for x in (6, 13, 20): d.polygon([(x, 24), (x + 5, 24), (x + 2, 28)], fill=w)
    for x in (11, 18): d.rectangle((x, 10, x + 2, 14), fill=LINE)
    d.rectangle((14, 17, 16, 19), fill=LINE); d.point([(9, 16), (22, 16)], fill=rgb('f0a0b8'))
    return im

def icons():
    files = {}
    for name, draw in (('champignon', mushroom), ('potion', potion), ('livre', book)):
        day, part = draw(False); night, _ = draw(True)
        files[name + '.png'] = png(outlined(day)); files[name + '.dark.png'] = png(outlined(night)); files[name + '.tint.png'] = png(part)
    files['potion.mono.png'] = png(shape(potion(False)[0]))
    files['feu.png'] = png(outlined(flame(False)))                                              # alone: one picture for both modes
    files['lanterne.png'] = png(outlined(lamp(False))); files['lanterne.dark.png'] = png(outlined(lamp(True)))  # lit in the dark mode
    files['fantome.png'] = png(outlined(phantom(False))); files['fantome.dark.png'] = png(outlined(phantom(True))); files['fantome.mono.png'] = png(shape(phantom(False)))
    words = {'champignon': ['mushroom', 'forest'], 'potion': ['flask', 'magic'], 'livre': ['book', 'read'], 'feu': ['fire', 'camp'], 'lanterne': ['lantern', 'light'], 'fantome': ['ghost', 'halloween']}
    files['pack.json'] = {'id': 'essai-pixel', 'name': 'Essai pixel', 'credit': 'CC0', 'restyle': False, 'pixel': N,
        'icons': [{'name': n, 'tags': t, 'categories': ['essai']} for n, t in words.items()], 'categories': [{'id': 'essai', 'icon': 'potion'}]}
    return files

def flag(r, g, b): return max(r, g, b) - min(r, g, b) > 90 and r > 180

if __name__ == '__main__':
    write('scene-cabane', scene('cabane', 'cabane', 'Cabane sur la mer', "Une cabane sur pilotis au milieu de la largeur, aux deux cinquièmes de la hauteur (tile.y vers 38), la mer dessous, une barque à sa droite, le soleil ou la lune au-dessus de l'horizon. heure change la lumière, la nuit allume la fenêtre ; saison pose la neige ; lucioles ne se montrent que la nuit.", m.sea_scene, 'mer'))
    write('scene-foret', scene('forêt', 'foret', 'Cabane en forêt', "Une cabane en A au milieu de la largeur, aux deux cinquièmes de la hauteur (tile.y vers 38), un feu de camp devant elle, des sapins de chaque côté, un chemin qui descend dans la moitié basse. heure, saison et lucioles comme la cabane sur la mer ; feu allume le feu de camp.", m.forest_scene, 'foret'))
    write('scene-lisse', {'scene.json': {'id': 'vallee-lisse', 'name': 'Vallée (image lissée)', 'description': "Une maison de planches au milieu, une barrière à sa droite, des collines, le soleil ou la lune en haut à droite.", 'credit': 'CC0', 'size': [2880, 4096], 'cell': 720, 'render': 'smooth',
        'dimensions': [{'name': 'heure', 'values': ['jour', 'nuit']}], 'layers': [{'name': 'vallée', 'images': [{'file': f'vallee-{h}.png', 'when': {'heure': h}} for h in ('jour', 'nuit')]}]},
        'vallee-jour.png': png(valley(False)), 'vallee-nuit.png': png(valley(True))})
    write('lot-nature', lot('nature', 'Nature', "De la mousse dans les coins du bas, une liane sur les côtés, de l'herbe en bas, des fanions en haut qui prennent la couleur de la tuile, une lanterne, la neige qui tombe l'hiver.", {'fanions-milieu': flag}))
    write('lot-halloween', lot('halloween', 'Halloween', "Des toiles d'araignée pour les quatre coins, un fantôme qui flotte, une citrouille au bord du bas, allumée le soir et la nuit."))
    write('icones-pixel', icons())
