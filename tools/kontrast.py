"""WCAG-2.1-Kontrast beider Designs. Kleiner Text (<24sp) braucht 4,5:1, großer Text 3:1,
Symbole/Grafik 3:1 (AA)."""
import re, sys  # Aufruf: python tools/kontrast.py

src = open(r'E:\GitHub\ha-odys-wetterapp\src\de\ha\wettertablet\MainActivity.java', encoding='utf-8').read()
blk = src[src.index('private static void applyTheme'):src.index('private boolean themeLight') if False else src.index('    /** Soll gerade')]
light_part = blk[blk.index('if (light) {'):blk.index('} else {')]
dark_part = blk[blk.index('} else {'):]


def pal(part):
    d = {k: int(v, 16) for k, v in re.findall(r'(\w+) = 0x([0-9A-Fa-f]{8});', part)}
    d['TEMP'] = [int(x, 16) for x in re.findall(r'0x([0-9A-Fa-f]{8})', part[part.index('TEMP_COLORS'):])]
    return d


def lum(c):
    r, g, b = [(c >> s) & 255 for s in (16, 8, 0)]

    def ch(v):
        v /= 255
        return v / 12.92 if v <= 0.03928 else ((v + 0.055) / 1.055) ** 2.4
    return 0.2126 * ch(r) + 0.7152 * ch(g) + 0.0722 * ch(b)


def cr(a, b):
    la, lb = lum(a), lum(b)
    return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)


def blend(a, b, f):
    ch = [round(((a >> s) & 255) * (1 - f) + ((b >> s) & 255) * f) for s in (16, 8, 0)]
    return (ch[0] << 16) | (ch[1] << 8) | ch[2]


# (Beschreibung, Vordergrund, Hintergrund, Anforderung)
def checks(p):
    T, W = p['TILE'], p['TILE_WET']
    c = [
        ('Hauptwerte (46–80sp) TXT', p['TXT'], T, 3),
        ('Nebentexte 16–19sp TXT2', p['TXT2'], T, 4.5),
        ('Kachel-Titel 16sp TXT3', p['TXT3'], T, 4.5),
        ('Statuszeile 14sp TXT3', p['TXT3'], T, 4.5),
        ('Sonnen-Wort 18sp TXT3', p['TXT3'], T, 4.5),
        ('graue Werte (veraltet) 46sp TXT3', p['TXT3'], T, 3),
        ('Drucktrend-Text 19sp GREEN', p['GREEN'], T, 4.5),
        ('Drucktrend-Text 19sp RED', p['RED'], T, 4.5),
        ('Gedenktag 15sp GOLD', p['GOLD'], T, 4.5),
        ('Warnung 14sp WARN', p['WARN'], T, 4.5),
        ('UV mittel 17sp SUN_YELLOW', p['SUN_YELLOW'], T, 4.5),
        ('UV hoch 17sp SUN_ORANGE', p['SUN_ORANGE'], T, 4.5),
        ('UV sehr hoch 17sp RED', p['RED'], T, 4.5),
        ('UV extrem 17sp VIOLET', p['VIOLET'], T, 4.5),
        ('Windpfeil (Grafik) BLUE', p['BLUE'], T, 3),
        ('Sonnensymbol gelb (Grafik)', p['SUN_YELLOW'], T, 3),
        ('Sonnensymbol orange (Grafik)', p['SUN_ORANGE'], T, 3),
        ('Mondrand vs. Kachel (Grafik)', p['MOON_DARK'], T, 3),
        ('Mond hell vs. Schatten (Grafik)', p['MOON_LIT'], p['MOON_DARK'], 3),
        ('Regen nass: Text 16sp BLUE auf TILE_WET', p['BLUE'], W, 4.5),
        ('Regen nass: Wert TXT auf TILE_WET', p['TXT'], W, 3),
    ]
    # Luftdruck-Kachel: Schrift über der blassen Verlaufsfläche (CHART_FILL in MainActivity)
    F = blend(T, p['TXT'], 0.07)
    c += [
        ('Druckkachel: Wert TXT auf Kurvenfläche', p['TXT'], F, 3),
        ('Druckkachel: Text 19sp TXT2 auf Kurvenfläche', p['TXT2'], F, 4.5),
        ('Druckkachel: Pfeil/Text TXT3 auf Kurvenfläche', p['TXT3'], F, 4.5),
        ('Druckkachel: GREEN auf Kurvenfläche', p['GREEN'], F, 4.5),
        ('Druckkachel: RED auf Kurvenfläche', p['RED'], F, 4.5),
    ]
    for i, t in enumerate(p['TEMP']):
        c.append((f'Temperaturfarbe {["<0","<10","<20","<28",">=28"][i]} (60sp)', t, T, 3))
    return c


bad = 0
for name, part in (('DUNKEL', dark_part), ('HELL (Creme)', light_part)):
    p = pal(part)
    print(f'== {name}')
    for desc, fg, bg, need in checks(p):
        r = cr(fg, bg)
        ok = r >= need
        bad += not ok
        print(f'  {"OK  " if ok else "FAIL"} {r:5.2f}:1 (braucht {need}) {desc}')
print('Verstöße:', bad)
sys.exit(1 if bad else 0)
