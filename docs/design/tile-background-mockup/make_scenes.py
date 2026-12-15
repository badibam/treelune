"""Draws the mock-up's scenes as finished PNGs and writes the page that shows them, whole in one file to open or send: tmp/tile-background/fond-de-tuile.html."""
import base64, io, json, math, os, random
from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, '..', '..', '..', 'tmp', 'tile-background')
W, H = 288, 640
BAYER = [[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]

def rgb(h): return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))
def mix(a, b, t): return tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(3))
def ramp(stops, n):
    stops = [rgb(s) for s in stops]
    out = []
    for i in range(n):
        x = i / (n - 1) * (len(stops) - 1); k = min(int(x), len(stops) - 2)
        out.append(mix(stops[k], stops[k + 1], x - k))
    return out

def bands(im, top, bottom, colours):
    """A dithered gradient of a few colours."""
    p = im.load()
    for y in range(top, bottom):
        v = (y - top) / (bottom - top) * (len(colours) - 1)
        k = int(v); f = v - k
        for x in range(W):
            p[x, y] = colours[min(k + (f > .35 + BAYER[y % 4][x % 4] / 52), len(colours) - 1)] + (255,)

def cloud(d, x, y, s, light, shade):
    for dx, dy, r in ((-16, 2, 7), (-6, -3, 10), (7, -1, 9), (17, 3, 6)):
        d.ellipse((x + (dx - r) * s, y + (dy - r * .8) * s, x + (dx + r) * s, y + (dy + r * .6) * s), fill=light)
    d.rectangle((x - 24 * s, y + 4 * s, x + 24 * s, y + 7 * s), fill=shade)

def ridge(d, base, amp, seed, colour, bottom, step=1):
    r = random.Random(seed); ph = [r.random() * 6.28 for _ in range(4)]
    for x in range(W):
        q = x // step * step
        y = base - amp * (.5 * math.sin(q / 41 + ph[0]) + .3 * math.sin(q / 17 + ph[1]) + .2 * math.sin(q / 7 + ph[2]))
        d.line((x, y, x, bottom), fill=colour)

PALETTES = {
    'jour': dict(sky=['3f8fe0', '7cc3f2', 'cdeef5'], cloud='ffffff', cloud2='cfe4f2', far='9cc4d8', near='6fa8b4', sea=['5cc0c8', '2f8fae', '1c5f8c'], glint='d8fbf4', disc='fff3b8',
                 wood=['e0914c', 'b86438', '7a3a34'], roof=['f2b35c', 'd47a40', '9a4a3a'], pine=['8fc9b8', '4f9c86', '2c6e62', '174a4a'], ground=['8fce62', '5da552', '3a7a48'], path='e8cf92', stars=0),
    'crepuscule': dict(sky=['4a3a86', 'd0608a', 'ffc078'], cloud='ffb0a0', cloud2='c86a8c', far='a8608c', near='74457a', sea=['f09a80', '8a5490', '3c3a74'], glint='ffd9a0', disc='fff0b0',
                 wood=['c06a50', '8a4350', '4e2a48'], roof=['e08a58', 'a85054', '6a3050'], pine=['b8708c', '7a4a80', '4a3468', '2a234e'], ground=['9a7a5e', '6a5a5c', '443f54'], path='e0a078', stars=10),
    'nuit': dict(sky=['0b1034', '1c2660', '41508c'], cloud='3c4a80', cloud2='28346a', far='2e3c70', near='1e2a56', sea=['34508a', '1a2c60', '0c1538'], glint='9cc4f0', disc='f4f4e0',
                 wood=['5a4468', '3c2f54', '221c3c'], roof=['6e5070', '4a3a60', '2c2446'], pine=['2c4a70', '1d3658', '122642', '0a172e'], ground=['24485a', '183648', '0e2236'], path='4c5a7c', stars=150),
}

SNOW = {'jour': 'f6fafe', 'crepuscule': 'ecc8d4', 'nuit': '8ca4cc'}
WINTER = {
    'jour': dict(sky=['6fa0cc', 'a9c8e0', 'e6eef2'], cloud='ffffff', cloud2='d4e0ea', far='e4ecf4', near='b4c8d8', sea=['8cc4d0', '5a94b0', '34608a'], pine=['b4d0d4', '6fa0a0', '3c7274', '205050'], ground=['f4f8fc', 'd6e4f0', 'b0c8de'], path='c4d2de', disc='fffbe0'),
    'crepuscule': dict(sky=['54488c', 'b87aa8', 'f4c4b0'], far='c8acc8', near='8c78a4', sea=['d0a0b0', '7a6aa0', '3c4478'], ground=['dcc0cc', 'a890b8', '7470a0'], path='c89cb0'),
    'nuit': dict(far='5c70a0', near='3c5080', ground=['6480ac', '46608e', '2c4470'], path='38507c'),
}
WINTERS = {k: {**PALETTES[k], **WINTER[k], 'snow': SNOW[k]} for k in PALETTES}

def sky(p, horizon, disc_at, seed):
    im = Image.new('RGBA', (W, H)); bands(im, 0, horizon, ramp(p['sky'], 9)); d = ImageDraw.Draw(im)
    r = random.Random(seed)
    for i in range(p['stars']):
        x, y = r.randrange(W), int(r.random() ** 1.3 * (horizon - 30)); c = rgb('ffffff') if i % 5 == 0 else rgb('a8b8e8')
        im.putpixel((x, y), c + (255,))
    x, y = disc_at
    d.ellipse((x - 11, y - 11, x + 11, y + 11), fill=rgb(p['disc']))
    for cx, cy, s in ((60, 70, 1.3), (214, 120, 1), (110, 160, .8), (262, 190, .7), (40, 206, .8), (170, 30, 1)):
        cloud(d, cx, cy, s, rgb(p['cloud']), rgb(p['cloud2']))
    return im, d

def sea_scene(p):
    hz = 258; im, d = sky(p, hz, (208, 224), 3)
    ridge(d, 246, 9, 5, rgb(p['far']), hz); ridge(d, 254, 5, 9, rgb(p['near']), hz)
    bands(im, hz, H, ramp(p['sea'], 8)); d = ImageDraw.Draw(im); r = random.Random(11); g = rgb(p['glint'])
    for _ in range(420):
        y = hz + 2 + int(r.random() ** 1.5 * (H - hz - 3)); n = r.randint(2, 4 + (y - hz) // 14); x = r.randrange(W)
        d.line((x, y, x + n, y), fill=g if r.random() < .35 else mix(g, ramp(p['sea'], 8)[min(7, (y - hz) * 8 // (H - hz))], .65))
    for y in range(hz + 1, hz + 34, 2):
        n = r.randint(3, 11); d.line((208 - n, y, 208 + n - r.randint(0, 5), y), fill=rgb(p['disc']))
    w1, w2, w3 = map(rgb, p['wood']); r1, r2, r3 = map(rgb, p['roof'])
    for x in (130, 140, 152, 164, 173): d.rectangle((x, 272, x + 1, 291), fill=w3)
    d.line((130, 288, 141, 276), fill=w3); d.line((173, 288, 163, 276), fill=w3)
    d.rectangle((125, 270, 179, 272), fill=w2); d.line((125, 270, 179, 270), fill=w1)
    d.rectangle((134, 246, 168, 269), fill=w1)
    for y in range(249, 270, 4): d.line((134, y, 168, y), fill=w2)
    d.rectangle((163, 246, 168, 269), fill=w2)
    d.rectangle((139, 254, 146, 269), fill=w3); d.rectangle((152, 253, 159, 260), fill=w3)
    for i, y in enumerate(range(229, 249)):
        n = 3 + i * 1.25; c = r1 if i % 5 < 3 else r2
        d.line((151 - n, y, 151 + n, y), fill=c); d.line((151 + n * .45, y, 151 + n, y), fill=r2 if i % 5 < 3 else r3)
        if 'snow' in p and i < 13 + (i * 7) % 3: d.line((151 - n, y, 151 + n * (.8 if i < 9 else .3), y), fill=rgb(p['snow']))
    d.line((125, 249, 177, 249), fill=r3)
    for y in range(274, 292, 4): d.line((177, y, 182, y), fill=w2)
    d.line((176, 271, 176, 292), fill=w2); d.line((183, 271, 183, 292), fill=w2)
    return im

def pine(d, x, y, h, c, c2, snow=None):
    d.rectangle((x - 1, y - 3, x, y), fill=c2)
    for i in range(h):
        n = (i / h) * h * .27 * (.62 + .38 * ((i % 7) / 6)) + .5
        d.line((x - n, y - 3 - h + i, x + n, y - 3 - h + i), fill=c)
        if n > 2: d.line((x + n * .3, y - 3 - h + i, x + n, y - 3 - h + i), fill=c2)
        if snow and i % 7 in (4, 5, 6) and n > 1: d.line((x - n, y - 3 - h + i, x - n * (.1 if i % 7 == 6 else .55), y - 3 - h + i), fill=snow)

def forest_scene(p):
    gr = 268; im, d = sky(p, gr, (84, 196), 7)
    ridge(d, 226, 22, 21, rgb(p['far']), gr + 4); sn = rgb(p['snow']) if 'snow' in p else None; pn = [rgb(c) for c in p['pine']]; r = random.Random(4)
    for x in range(-4, W + 8, 7): pine(d, x + r.randint(-2, 2), 262, r.randint(26, 40), pn[0], mix(pn[0], pn[1], .5), sn and mix(sn, pn[0], .4))
    for x in range(-4, W + 8, 11): pine(d, x + r.randint(-3, 3), 270, r.randint(36, 56), pn[1], pn[2], sn and mix(sn, pn[1], .2))
    bands(im, gr, H, ramp(p['ground'], 7)); d = ImageDraw.Draw(im)
    for x in list(range(0, 104, 13)) + list(range(196, W + 6, 13)): pine(d, x + r.randint(-3, 3), 278 + r.randint(0, 8), r.randint(58, 84), pn[2], pn[3], sn)
    for y in range(287, H):
        c = 150 + 26 * math.sin((y - 287) / 34) ; n = 3 + (y - 287) * .11; d.line((c - n, y, c + n, y), fill=rgb(p['path']))
    g1, g2, g3 = map(rgb, p['ground'])
    for _ in range(900):
        x, y = r.randrange(W), r.randrange(gr + 3, H)
        if abs(x - 150 - 26 * math.sin((y - 287) / 34)) > 5 + (y - 287) * .12: d.line((x, y, x, y - 2), fill=r.choice((g1, g3, g2)))
    w1, w2, w3 = map(rgb, p['wood']); r1, r2, r3 = map(rgb, p['roof'])
    for i in range(38):                                   # an A-frame hut
        n = i * .62 + 1; d.line((150 - n, 249 + i, 150 + n, 249 + i), fill=w1 if i % 4 else w2)
        d.line((150 - n - 4, 249 + i, 150 - n, 249 + i), fill=r1 if i % 6 < 4 else r2); d.line((150 + n, 249 + i, 150 + n + 4, 249 + i), fill=r3 if i % 6 < 4 else r2)
        if sn and i < 27: d.line((150 - n - 4, 249 + i, 150 - n, 249 + i), fill=sn); d.line((150 + n, 249 + i, 150 + n + (4 if i < 18 else 2), 249 + i), fill=sn)
    d.rectangle((146, 273, 153, 286), fill=w3); d.rectangle((146, 261, 153, 267), fill=w3)
    d.rectangle((168, 290, 180, 291), fill=w3); d.line((170, 288, 178, 292), fill=w2); d.line((178, 288, 170, 292), fill=w2)
    return im

def turned(im, f):
    out = im.copy(); p = out.load()
    for y in range(im.height):
        for x in range(im.width):
            r, g, b, a = p[x, y]; p[x, y] = tuple(max(0, min(255, int(v))) for v in f(r, g, b)) + (a,)
    return out

def deeper(im): # the same hour for the dark mode: deeper and richer, never greyed
    def f(r, g, b):
        if r > 250 and g > 235 and b < 230: return (r * .94, g * .9, b * .85)   # the sun stays a light
        m = (r + g + b) / 3; return ((m + (r - m) * 1.2) * .62, (m + (g - m) * 1.2) * .66, (m + (b - m) * 1.15) * .78)
    return turned(im, f)
def lit(im, k): # a small thing in the light of an hour
    m = {'jour': (1, 1, 1), 'crepuscule': (.95, .68, .74), 'nuit': (.40, .44, .74)}[k]; return turned(im, lambda r, g, b: (r * m[0], g * m[1], b * m[2]))

def glow(im, x, y, colour, radius, strength):
    p = im.load()
    for j in range(-radius, radius + 1):
        for i in range(-radius, radius + 1):
            q = math.hypot(i, j)
            if q <= radius and 0 <= x + i < im.width and 0 <= y + j < im.height:
                a = int(255 * strength * (1 - q / (radius + 1)) ** 2); o = p[x + i, y + j]
                if a > o[3]: p[x + i, y + j] = colour + (a,)

def sheet(frames):
    w, h = frames[0].size; s = Image.new('RGBA', (w * len(frames), h))
    for i, f in enumerate(frames): s.paste(f, (i * w, 0))
    return s

def fireflies(n, seed):
    r = random.Random(seed); flies = [(r.randrange(12, 188), r.randrange(10, 110), r.random() * 6.28, r.choice(('ffe98a', 'c8ff9a', 'ffc2e0'))) for _ in range(n)]; out = []
    for f in range(12):
        im = Image.new('RGBA', (200, 120)); t = f / 12 * 6.283
        for x, y, ph, c in flies:
            s = max(0, .55 + .45 * math.sin(t + ph)); X, Y = round(x + 3 * math.sin(t + ph * 2)), round(y + 2 * math.cos(t + ph))
            glow(im, X, Y, rgb(c), 5, .55 * s)
            if s > .3: im.putpixel((X, Y), (255, 255, 240, int(255 * s)))
        out.append(im)
    return sheet(out)

def window(boxes, size):
    out = []
    for f in (1, .88, .96, .82):
        im = Image.new('RGBA', size)
        for (x0, y0, x1, y1) in boxes:
            glow(im, (x0 + x1) // 2, (y0 + y1) // 2, rgb('ffb84a'), 15, .6 * f)
            ImageDraw.Draw(im).rectangle((x0, y0, x1, y1), fill=mix(rgb('e08a30'), rgb('ffe08a'), f))
            ImageDraw.Draw(im).line(((x0 + x1) // 2, y0, (x0 + x1) // 2, y1), fill=rgb('8a4a30'))
        out.append(im)
    return sheet(out)

def boat():
    out = []
    for dy in (0, 0, 1, 1, 1, 0):
        im = Image.new('RGBA', (30, 32)); d = ImageDraw.Draw(im)
        d.polygon([(14, 2 + dy), (14, 21 + dy), (3, 21 + dy)], fill=rgb('f6efd8')); d.polygon([(16, 6 + dy), (16, 21 + dy), (25, 21 + dy)], fill=rgb('e0c8a0'))
        d.line((15, 1 + dy, 15, 24 + dy), fill=rgb('5a3040')); d.polygon([(2, 24 + dy), (28, 24 + dy), (23, 29 + dy), (7, 29 + dy)], fill=rgb('b04a48'))
        d.line((2, 24 + dy, 28, 24 + dy), fill=rgb('e88a60')); d.line((5, 30, 12, 30), fill=rgb('d8fbf4')); d.line((17, 31, 26, 31), fill=rgb('d8fbf4')); out.append(im)
    return sheet(out)

def fire():
    r = random.Random(2); out = []
    for f in range(6):
        im = Image.new('RGBA', (60, 56)); glow(im, 30, 42, rgb('ff9a3c'), 24, .5 + .08 * (f % 3)); d = ImageDraw.Draw(im)
        for c, n, h in (('e8502c', 5, 15), ('ff9a3c', 4, 11), ('ffe08a', 2, 6)):
            for x in range(-n, n + 1):
                t = h * (1 - abs(x) / (n + 1)) + r.randint(-2, 2); d.line((30 + x, 46, 30 + x, 46 - max(1, t)), fill=rgb(c))
        out.append(im)
    return sheet(out)

def vine(winter=False):
    im = Image.new('RGBA', (18, 56)); d = ImageDraw.Draw(im); stem, dark, mid, light = map(rgb, ('5a6a6c', '7a98a0', 'a8c4cc', 'eef6fa') if winter else ('2f5a3c', '2f7a48', '4fa356', '8fd66e'))
    at = lambda y: 13 + round(2 * math.sin(y / 56 * 6.283) + math.sin(y / 28 * 6.283))
    for y in range(56): d.line((at(y), y, at(y) + 1, y), fill=stem)
    for y, side, size in ((4, -1, 4), (13, 1, 2), (20, -1, 5), (30, 1, 2), (34, -1, 4), (45, -1, 5), (50, 1, 2)):
        x = at(y) + (0 if side < 0 else 1)
        for i in range(size + 1):                          # a pointed leaf, hanging from the stem
            h = [1, 2, 2, 2, 1, 0][i + (5 - size)] if size > 2 else 1 - i // 2
            X = x + side * (i + 1); d.line((X, y + i // 2 - h, X, y + i // 2 + h), fill=mid); d.point((X, y + i // 2 - h), fill=light); d.point((X, y + i // 2 + h), fill=dark)
    if not winter:
        for x, y in ((6, 27), (7, 53 - 14)): d.rectangle((x - 1, y, x + 1, y), fill=rgb('ff9ac0')); d.rectangle((x, y - 1, x, y + 1), fill=rgb('ff9ac0')); d.point((x, y), fill=rgb('fff0a0'))
    return im

def moss(winter=False):
    im = Image.new('RGBA', (34, 18)); r = random.Random(5); d = ImageDraw.Draw(im); tops = ('eef6fa', 'd4e4ec') if winter else ('8fd66e', '5fb35a')
    for x in range(34):
        h = int(13 * (1 - x / 34) ** 1.4 + 2.4 * r.random()); d.line((x, 17, x, 17 - h), fill=rgb('7a98a0' if winter else '2f7a48')); d.line((x, 17 - h, x, 17 - h + 2), fill=rgb(r.choice(tops)))
    return im

def grass(winter=False): # repeats along the bottom edge: its two ends meet
    im = Image.new('RGBA', (28, 12)); r = random.Random(9); d = ImageDraw.Draw(im); blade, top = map(rgb, ('9ab4c0', 'f2f6fa') if winter else ('3a8a48', '8fd66e'))
    for x in range(28):
        h = 4 + int(4 * (.5 + .5 * math.sin(x / 28 * 6.283 * 3))) + r.randint(0, 3); d.line((x, 11, x, 11 - h), fill=blade); d.point((x, 11 - h), fill=top)
    return im

def knot():
    im = Image.new('RGBA', (6, 16)); d = ImageDraw.Draw(im); d.ellipse((0, 0, 5, 5), fill=rgb('8a5a3a')); d.point((2, 2), fill=rgb('c08a5a')); return im
def flags(): # a garland's middle, repeated along the top edge: the string meets itself at both ends
    im = Image.new('RGBA', (28, 16)); d = ImageDraw.Draw(im)
    for x in range(28): d.point((x, 3 + round(1.5 * math.sin(math.pi * x / 28))), fill=rgb('6a4a3a'))
    for x0, c in ((3, 'e8503c'), (16, 'f2c040')):
        y0 = 4 + round(1.5 * math.sin(math.pi * (x0 + 4) / 28)); d.polygon([(x0, y0), (x0 + 9, y0), (x0 + 4, y0 + 10)], fill=rgb(c)); d.line((x0, y0, x0 + 9, y0), fill=mix(rgb(c), (255, 255, 255), .4))
    return im

def lantern(lit):
    out = []
    for f in (1, .85, .95, .8):
        im = Image.new('RGBA', (30, 40)); d = ImageDraw.Draw(im)
        if lit: glow(im, 15, 21, rgb('ffb84a'), 14, .5 * f)
        d.line((15, 0, 15, 10), fill=rgb('3a3a44')); d.rectangle((10, 10, 20, 12), fill=rgb('3a3a44'))
        d.rectangle((11, 13, 19, 27), fill=mix(rgb('ffd070'), rgb('fff2b0'), f) if lit else rgb('6a7080')); d.line((15, 13, 15, 27), fill=rgb('3a3a44')); d.rectangle((10, 28, 20, 30), fill=rgb('3a3a44'))
        out.append(im)
    return sheet(out)

def web():
    im = Image.new('RGBA', (34, 34)); d = ImageDraw.Draw(im)
    for a in range(0, 91, 18): t = math.radians(a); d.line((0, 0, 33 * math.cos(t), 33 * math.sin(t)), fill=(238, 238, 248, 210))
    for rad in (7, 13, 20, 27):
        pts = [(rad * math.cos(math.radians(a)), rad * math.sin(math.radians(a))) for a in range(0, 91, 18)]; d.line(pts, fill=(226, 226, 240, 170))
    return im

def ghost(): # floats where it is laid: the bobbing is in its frames
    out = []
    for f in range(8):
        im = Image.new('RGBA', (26, 38)); d = ImageDraw.Draw(im); dy = round(2 * math.sin(f / 8 * 6.283)); w = (240, 244, 255, 220); e = (40, 40, 64, 255)
        d.ellipse((3, 2 + dy, 22, 21 + dy), fill=w); d.rectangle((3, 11 + dy, 22, 28 + dy), fill=w)
        for i in range(4): x = 3 + i * 5; d.polygon([(x, 28 + dy), (x + 5, 28 + dy), (x + 2 + (f + i) % 2, 32 + dy)], fill=w)
        d.rectangle((8, 10 + dy, 10, 13 + dy), fill=e); d.rectangle((15, 10 + dy, 17, 13 + dy), fill=e); d.ellipse((11, 16 + dy, 14, 20 + dy), fill=e)
        out.append(im)
    return sheet(out)

def pumpkin(lit):
    im = Image.new('RGBA', (22, 20)); d = ImageDraw.Draw(im)
    if lit: glow(im, 11, 12, rgb('ffb84a'), 10, .35)
    d.rectangle((10, 0, 11, 4), fill=rgb('4a7a3a')); d.ellipse((1, 4, 20, 19), fill=rgb('e8782c')); d.ellipse((6, 4, 15, 19), fill=rgb('f08c38')); d.line((10, 5, 10, 18), fill=rgb('c05a20'))
    eye = rgb('ffe070') if lit else rgb('5a2a10')
    d.polygon([(4, 10), (8, 10), (6, 7)], fill=eye); d.polygon([(13, 10), (17, 10), (15, 7)], fill=eye); d.rectangle((6, 13, 15, 15), fill=eye)
    return im

def snowfall():
    r = random.Random(12); flakes = [(r.randrange(56), r.randrange(56), r.choice((0, 0, 1)), r.random() * 6.28) for _ in range(13)]; out = []
    for f in range(14):
        im = Image.new('RGBA', (56, 56)); p = im.load()
        for x, y, big, ph in flakes:
            X, Y = round(x + 1.5 * math.sin(f / 14 * 6.283 + ph)) % 56, (y + f * 4) % 56
            for i in range(1 + big):
                for j in range(1 + big): p[(X + i) % 56, (Y + j) % 56] = (255, 255, 255, 235 if big else 170)
        out.append(im)
    return sheet(out)

def uri(im, name):
    b = io.BytesIO(); im.save(b, 'PNG', optimize=True); os.makedirs(OUT + '/scenes', exist_ok=True); open(f'{OUT}/scenes/{name}.png', 'wb').write(b.getvalue())
    return 'data:image/png;base64,' + base64.b64encode(b.getvalue()).decode()

NAMED = {'jour': 'jour', 'crepuscule': 'crépuscule', 'nuit': 'nuit'}
def image(im, name, dark=None, **when): # an image, and its companion for the dark mode when it has one
    return dict(when=when, name=name, src=uri(im, name), **({'dark': uri(dark, name + '.dark')} if dark else {}))
def hours(make, name, **when): # an image by hour, the day and the dusk with a dark companion of their own
    return [image(make(k), f'{name}-{k}', deeper(make(k)) if k != 'nuit' else None, heure=NAMED[k], **when) for k in PALETTES]
def landscape(draw, name): return hours(lambda k: draw(PALETTES[k]), name + '-ete', saison='été') + hours(lambda k: draw(WINTERS[k]), name + '-hiver', saison='hiver')
def layer(name, images, at=None, frames=1, speed=0): return dict(name=name, images=images, at=at or [0, 0], frames=frames, speed=speed)
def glowing(box_at, name): return layer('fenêtre', [image(window([(13, 14, 18, 18)], (32, 32)), name, heure='nuit'), image(window([(13, 14, 18, 18)], (32, 32)), name + '-c', heure='crépuscule')], at=box_at, frames=4, speed=3)
def flies(at): return layer('lucioles', [image(fireflies(6, 1), 'lucioles-quelques-unes', heure='nuit', lucioles='quelques-unes'), image(fireflies(26, 8), 'lucioles-beaucoup', heure='nuit', lucioles='beaucoup')], at=at, frames=12, speed=8)
def piece(kind, images, frames=1, speed=0): return dict(kind=kind, images=images, frames=frames, speed=speed)
def by_hour(make, name): return [image(make(False), name + '-jour', heure='jour'), image(make(True), name + '-crepuscule', heure='crépuscule'), image(make(True), name + '-nuit', heure='nuit')]

HOUR, SEASON, FLIES = ['jour', 'crépuscule', 'nuit'], ['été', 'hiver'], ['aucune', 'quelques-unes', 'beaucoup']
FX, FY = Image.Transpose.FLIP_LEFT_RIGHT, Image.Transpose.FLIP_TOP_BOTTOM   # each place's drawing, made here by turning one: a lot's author draws them
scenes = {
    'cabane': dict(width=W, height=H, cell=56, dimensions=dict(heure=HOUR, saison=SEASON, lucioles=FLIES), content=3, pieces=[dict(lot='nature', name='neige')], layers=[
        layer('paysage', landscape(sea_scene, 'mer')),
        layer('barque', hours(lambda k: lit(boat(), k), 'barque'), at=[190, 254], frames=6, speed=4),
        glowing([140, 241], 'fenetre-mer'), flies([52, 196])]),
    'forêt': dict(width=W, height=H, cell=56, dimensions=dict(heure=HOUR, saison=SEASON, lucioles=FLIES, feu=['éteint', 'allumé']), content=3, pieces=[dict(lot='nature', name='neige')], layers=[
        layer('paysage', landscape(forest_scene, 'foret')), glowing([134, 248], 'fenetre-foret'),
        layer('feu', [image(fire(), 'feu', feu='allumé')], at=[144, 245], frames=6, speed=8), flies([52, 190])]),
}
w = web()
lots = {
    'nature': dict(cell=56, dimensions=dict(saison=SEASON, heure=HOUR), pieces={
        'mousse': piece('coin', {'bg': [image(moss(), 'mousse-bg-ete', saison='été'), image(moss(True), 'mousse-bg-hiver', saison='hiver')],
                                 'bd': [image(moss().transpose(FX), 'mousse-bd-ete', saison='été'), image(moss(True).transpose(FX), 'mousse-bd-hiver', saison='hiver')]}),
        'liane': piece('frise', {'droite.milieu': [image(vine(), 'liane-droite-ete', saison='été'), image(vine(True), 'liane-droite-hiver', saison='hiver')],
                                 'gauche.milieu': [image(vine().transpose(FX), 'liane-gauche-ete', saison='été'), image(vine(True).transpose(FX), 'liane-gauche-hiver', saison='hiver')]}),
        'herbe': piece('frise', {'bas.milieu': [image(grass(), 'herbe-ete', saison='été'), image(grass(True), 'herbe-hiver', saison='hiver')]}),
        'fanions': piece('frise', {'haut.debut': [image(knot(), 'fanions-debut')], 'haut.milieu': [image(flags(), 'fanions-milieu')], 'haut.fin': [image(knot().transpose(FX), 'fanions-fin')]}),
        'lanterne': piece('bord', {'haut': by_hour(lantern, 'lanterne')}, frames=4, speed=3),
        'neige': piece('ambiance', {'tout': [image(snowfall(), 'neige', saison='hiver')]}, frames=14, speed=9)}),
    'halloween': dict(cell=56, dimensions=dict(heure=HOUR), pieces={
        'toile': piece('coin', {'hg': [image(w, 'toile-hg')], 'hd': [image(w.transpose(FX), 'toile-hd')], 'bg': [image(w.transpose(FY), 'toile-bg')], 'bd': [image(w.transpose(FX).transpose(FY), 'toile-bd')]}),
        'fantôme': piece('tuile', {'libre': [image(ghost(), 'fantome')]}, frames=8, speed=6),
        'citrouille': piece('bord', {'bas': by_hour(pumpkin, 'citrouille')})}),
}
page = open(HERE + '/index.html', encoding='utf-8').read()
call = '<script src="scenes.js"></script>'
assert page.count(call) == 1
with open(OUT + '/fond-de-tuile.html', 'w', encoding='utf-8') as out:
    out.write(page.replace(call, '<script>\nconst SCENES = ' + json.dumps(scenes, ensure_ascii=False) + ';\nconst LOTS = ' + json.dumps(lots, ensure_ascii=False) + ';\n</script>'))
