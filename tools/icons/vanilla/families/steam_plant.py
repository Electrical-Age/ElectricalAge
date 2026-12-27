"""Steam plant family (vanilla, 16 px): the boilers, the turbines' add-on condensers and the electric
heaters (src/cadmodels Boiler, LargeBoiler, Condenser, ElectricHeater).

Shared visual system
--------------------
* The CAD steam machines stand on a dark iron skid with riveted copper pads on its faces; the
  shipped siblings (plant_steam_condenser, 200v_inline_pump, lp_steam_turbine) draw that skid in
  the warm dark iron ramp IRON_D and the pads in PAD.  The boiler and the condensers reuse both,
  so the family reads as one plant.
* boiler: the riveted drum lying on its side (``revolve``-style CYL_BANDS shading per column), its
  steam dome on top, the dark firebox hatch, a pressure gauge and the feed pipe, on the skid.
* large_boiler: the big drum (d 10, chamfered heads, seam bands) filling the slot on steel girder
  feet, fat copper heat pipes up from the skid's pads into its belly, two domes and the dial on its
  stalk breaking the top silhouette: fuller and rounder than the boiler (d 8, one dome,
  firebox hatch), and round where the electrical furnace is a dark box under a flat white slab.
* condensers: the grey shell lying on its side, wound with copper cooling fins, the exhaust stack
  on top, the thin painted ring by its end (model paint PAINT_50V / PAINT_200V: the turbine it
  belongs to; the item is untiered: the ring is drawn in the lv/mv ramp colours as model paint only,
  like water_turbine's housing - ``ring=False`` drops it), on the
  skid.  small_ = the same drawing smaller (SMALL_BOX).
* electric heaters: a full block, steel front with the glowing element behind a grille, the tier
  lid (top face ramp[4] with dark vent slots, a 2-row front lip in ramp[3], side in ramp[2]) and
  the copper heat pad on its right side (VCOPPER; TERRACOTTA is barred on tiered devices).

Family ramps (frozen here, reported for promotion):
    IRON_D  warm dark iron of the CAD skids (sampled from the shipped lp_steam_turbine)
    PAD     riveted copper pads (#6b2a0e #a04416 #c85e22 sampled from the shipped siblings)
    DRUM    the boilers' dark riveted steel (families.machines.MINER)
"""
from kit import (Canvas, box, cylinder, outline_region, tier_ramp, h, CYL_BANDS,
                 STEEL, CAV, VCOPPER, LIT, WHITE, MARK_RED, GOLD)
from families.machines import MINER, sub
from families.generators import revolve

IRON_D = (h('#242228'), h('#353236'), h('#47433f'), h('#5c5752'), h('#79736b'), h('#958e84'))
PAD = (h('#3d190a'), h('#6b2a0e'), h('#a04416'), h('#c85e22'), h('#e08a48'), h('#f2b47c'))
DRUM = MINER


def _pads(cv, y, xs, w=3, hgt=2):
    """Riveted copper pads on a skid's front face: PAD[3] with a lit top row."""
    for x in xs:
        cv.rect(x, y, w, hgt, PAD[3])
        cv.hline(x, x + w - 1, y, PAD[4])


# ------------------------------------------------------------------------------- boiler
def boiler():
    """Boiler (cadmodels Boiler): the riveted drum on its side with the steam dome, the firebox
    hatch, the pressure gauge and the feed pipe, on the copper-padded skid."""
    cv = Canvas(16)
    box(cv, 1, 12, 12, 3, 2, IRON_D, bevel=False)                      # skid
    _pads(cv, 12, (2, 8), w=4)
    # the saddles under the drum (red in the model): two dark-red stubs on the skid
    # -> left out (another hue; the skid already carries the drum)
    diams = [4, 6, 8, 8, 8, 8, 8, 8, 8, 8, 6, 4]               # capsule: rounded heads
    revolve(cv, 1, 15, diams, DRUM)                                      # rows 4..11
    for sx in (4, 9):                                                  # rivet seams round the drum
        for yy in range(5, 11):
            c = cv.get(sx, yy)
            cv.set(sx, yy, DRUM[2] if c in (DRUM[3], DRUM[4], DRUM[5]) else DRUM[1])
    sub(cv, lambda c: cylinder(c, 5, 1, 4, 4, DRUM, axis='y'))          # steam dome
    cv.hline(5, 8, 1, DRUM[4])                                         # dome's flat lid
    cv.hline(6, 7, 1, DRUM[5])
    # the firebox hatch: a dark door between the seams, lit rim top-left
    cv.rect(6, 7, 2, 3, CAV[1])
    cv.set(6, 7, DRUM[5])
    # pressure gauge: a white face with a dark needle, right of the rear seam
    cv.set(10, 6, WHITE); cv.set(11, 6, WHITE)
    cv.set(11, 7, DRUM[1])
    # feed pipe up the right end, elbow over the drum (the same dark steel)
    cv.vline(13, 3, 11, DRUM[3])
    cv.vline(14, 3, 11, DRUM[0])
    cv.set(12, 3, DRUM[4]); cv.set(13, 3, DRUM[4]); cv.set(14, 3, DRUM[0])
    cv.set(11, 3, MARK_RED)                                            # the safety valve
    return cv


# ------------------------------------------------------------------------------- large boiler
def large_boiler():
    """Large Boiler (cadmodels LargeBoiler, 2x2x2): the big riveted drum lying along the slot (front
    head on the left, chamfered heads, seam bands) on two steel box-girder feet, a fat copper heat
    pipe rising from each copper plate on the skid and bending in to the drum's belly beside the
    feet, the safety-valve dome and the steam dome on its crest and the pressure dial on its stalk
    over the front (the feed line is on the far side). Taller and fuller than the Boiler (whose drum is
    d 8 with one dome), and no firebox: it is heated from outside."""
    cv = Canvas(16)
    box(cv, 1, 13, 13, 2, 1, IRON_D, bevel=False)                     # the skid, rows 12..14
    _pads(cv, 13, (2, 11), w=3)
    diams = [6, 8, 10, 10, 10, 10, 10, 10, 10, 10, 10, 8, 6]         # chamfered heads
    revolve(cv, 2, 13, diams, DRUM)                                    # cols 2..14, rows 2..11
    for sx in (4, 8, 12):                                              # seam bands round the drum
        for yy in range(3, 11):
            c = cv.get(sx, yy)
            cv.set(sx, yy, DRUM[2] if c in (DRUM[3], DRUM[4], DRUM[5]) else DRUM[1])
    # the box-girder feet in front of the drum's belly, and the heat pipes beside them: up from the
    # pads, a dark collar where each bends in to the drum
    for x in (5, 9):
        box(cv, x, 10, 3, 3, 0, STEEL, bevel=False)
    for x in (2, 12):
        for yy in range(9, 13):
            cv.set(x, yy, PAD[4]); cv.set(x + 1, yy, PAD[2])
        cv.set(x, 8, DRUM[1]); cv.set(x + 1, 8, DRUM[0])
    # the safety-valve dome (its brass valve) and the steam dome with its flange
    sub(cv, lambda c: cylinder(c, 5, 0, 3, 3, DRUM, axis='y'))
    sub(cv, lambda c: cylinder(c, 10, 0, 3, 4, DRUM, axis='y'))
    cv.hline(10, 13, 0, DRUM[4])
    cv.set(6, 0, GOLD[3])
    # the pressure dial on its stalk over the front head
    cv.set(2, 1, STEEL[3]); cv.set(3, 1, STEEL[3]); cv.set(3, 2, GOLD[3])
    return cv


# ------------------------------------------------------------------------------- condenser
def condenser(paint, small=False, ring=True):
    """Steam condenser (cadmodels Condenser): grey shell on its side wound with copper cooling fins,
    the exhaust stack on top, the thin ring in the model's paint by its end, on the skid.
    small: the same drawing in SMALL_BOX (cols 3..12, rows 5..14)."""
    cv = Canvas(16)
    P = tier_ramp(paint) if ring else None
    if small:
        sx, sw, sy, sd, fins, stack = 3, 10, 7, 6, (5, 7, 9), (6, 5, 3)
        skid = (3, 13, 9, 2, 1)
        pads = (4, 8)
    else:
        sx, sw, sy, sd, fins, stack = 1, 12, 4, 8, (3, 5, 7, 9, 11), (5, 1, 4)
        skid = (1, 12, 12, 3, 2)
        pads = (2, 8)
    box(cv, *skid, IRON_D, bevel=False)
    _pads(cv, skid[1], pads, w=3 if small else 4, hgt=1 if small else 2)
    sub(cv, lambda c: cylinder(c, stack[0], stack[1], stack[2] + 2, 3, STEEL, axis='y'))
    sub(cv, lambda c: cylinder(c, sx, sy, sw, sd, STEEL, axis='x'))
    top, bot = sy + 1, sy + sd - 2
    for fx in fins:                                                    # copper fins round the shell
        cv.set(fx, top, PAD[4])
        for yy in range(top + 1, bot + 1):
            cv.set(fx, yy, PAD[3] if yy < sy + sd // 2 else PAD[2])
    if ring:                                                           # the painted ring (2 cols, 1 small)
        rx = sx + sw - 3
        for xx in ((rx,) if small else (rx, rx + 1)):
            for yy in range(sy + 1, sy + sd - 1):                      # inside the shell outline
                cv.set(xx, yy, P[3] if yy < sy + sd // 2 else P[2])
    return cv


# ------------------------------------------------------------------------------- electric heater
def electric_heater(tier):
    """Electric heater (cadmodels ElectricHeater): a full block, steel front with the glowing
    element behind its grille, the tier lid with dark vent slots (front lip ramp[3]), and the copper
    heat pad covering its right side."""
    T = tier_ramp(tier)
    cv = Canvas(16)
    x0, y0, w, hh, d = 1, 5, 10, 10, 4
    box(cv, x0, y0, w, hh, d, STEEL, bevel=False)
    # heat pad: the whole right side in VCOPPER, two darker courses
    for k in range(1, d + 1):
        for yy in range(y0 - k, y0 - k + hh):
            cv.set(x0 + w - 1 + k, yy, VCOPPER[2])
    outline_region(cv, {(x0 + w - 1 + k, yy) for k in range(1, d + 1)
                        for yy in range(y0 - k, y0 - k + hh)}, VCOPPER[0], VCOPPER[1])
    for k in (1, 2, 3):
        cv.set(x0 + w - 1 + k, y0 + 4 - k, VCOPPER[1])
    # the tier lid: top face ramp[4] with two dark vent slots, a 2-row lip on the front in ramp[3]
    lid = set()
    for k in range(1, d + 1):
        for xx in range(x0 + k, x0 + k + w):
            lid.add((xx, y0 - k))
    lid |= {(xx, yy) for xx in range(x0, x0 + w) for yy in (y0, y0 + 1)}
    for p in lid:
        cv.set(*p, T[4] if p[1] < y0 else T[3])
    outline_region(cv, lid, T[0], T[1])
    for k in (2, 3):                                                   # vent slots in the lid
        cv.hline(x0 + k + 2, x0 + k + 6, y0 - k, CAV[1])
    # the grille: glowing element behind dark bars
    gx, gy, gw, gh = x0 + 2, y0 + 3, 6, 5
    cv.rect(gx, gy, gw, gh, LIT[2])
    cv.hline(gx, gx + gw - 1, gy + 2, LIT[3])
    for xx in range(gx + 1, gx + gw, 2):
        cv.vline(xx, gy, gy + gh - 1, CAV[1])
    # recessed frame: shadowed top/left jamb, lit bottom/right lip
    cv.hline(gx - 1, gx + gw, gy - 1, STEEL[1])
    cv.vline(gx - 1, gy - 1, gy + gh, STEEL[1])
    cv.hline(gx, gx + gw, gy + gh, STEEL[4])
    cv.vline(gx + gw, gy, gy + gh, STEEL[4])
    return cv


# ------------------------------------------------------------------------------- still pot
def still_pot():
    """Still Pot (cadmodels StillPot, 2x2x2): the riveted copper kettle standing on the Large Boiler's
    copper-padded skid, its domed head and crown, the swan neck over to the vapour flange on the right,
    the thermometer's white face on its front. Upright and copper where the Large Boiler is a dark drum on
    its side."""
    cv = Canvas(16)
    box(cv, 1, 13, 13, 2, 1, IRON_D, bevel=False)                     # the skid, rows 12..14
    _pads(cv, 13, (2, 11), w=3)
    cylinder(cv, 3, 5, 8, 10, VCOPPER, axis='y')                       # the kettle, cols 3..12, rows 5..12
    for yy in (7, 10):                                                 # riveted seam bands
        for xx in range(3, 13):
            c = cv.get(xx, yy)
            cv.set(xx, yy, VCOPPER[1] if c in (VCOPPER[2], VCOPPER[3]) else VCOPPER[2])
    sub(cv, lambda c: cylinder(c, 4, 3, 3, 8, VCOPPER, axis='y'))      # the dome
    sub(cv, lambda c: cylinder(c, 6, 1, 3, 4, VCOPPER, axis='y'))      # its crown
    # the swan neck off the crown, over to the flange on the right
    cv.hline(9, 12, 1, VCOPPER[4])
    cv.hline(9, 12, 2, VCOPPER[2])
    cv.vline(13, 1, 3, STEEL[3])
    cv.vline(14, 1, 3, STEEL[1])
    # the thermometer: a white face with a dark needle on the kettle's front
    cv.set(5, 8, WHITE); cv.set(6, 8, WHITE)
    cv.set(6, 9, VCOPPER[0])
    return cv


# ------------------------------------------------------------------------------- condenser coil
def condenser_coil():
    """Condenser Coil (cadmodels CondenserCoil, 1x1x2): the tall grey drum on its legs, the copper cooling
    coil wound round it in diagonal bands, a copper heat plate on its flank and the vapour flange on top.
    Upright and tall where the turbines' condensers lie on their sides."""
    cv = Canvas(16)
    cylinder(cv, 4, 2, 11, 8, STEEL, axis='y')                         # the drum, cols 4..11, rows 2..12
    for x in (5, 10):                                                  # its legs
        cv.vline(x, 13, 14, IRON_D[1])
    sub(cv, lambda c: cylinder(c, 6, 0, 2, 4, STEEL, axis='y'))         # the vapour neck and flange
    for y0 in (3, 6, 9):                                               # the coil's turns, rising to the left
        for i in range(8):
            x, y = 4 + i, y0 + 2 - i // 3
            cv.set(x, y, PAD[4] if i < 4 else PAD[2])
    cv.rect(12, 5, 2, 4, PAD[3])                                       # the heat plate on its flank
    cv.vline(13, 5, 8, PAD[1])
    return cv


# ------------------------------------------------------------------------------- florentine flask
FLASK_GLASS = (h('#4a5a62'), h('#7f949c'), h('#b8cad0'), h('#e4f0f2'))
FLASK_WATER = (h('#1e3f7a'), h('#2f5fae'), h('#4a80d0'))
FLASK_OIL = (h('#8a5a12'), h('#c08624'), h('#e6b44a'))


def florentine_flask():
    """Florentine Flask (cadmodels FlorentineFlask): a glass flask in a steel-framed glass shell, blue
    water under an amber oil layer, its water leg up the left side and over, the inlet flange on the
    top plate, the oil flange high on the right and the water flange low on the left."""
    cv = Canvas(16)
    for y in range(2, 13):                                             # the shell's panes, faint
        for x in range(2, 14):
            cv.set(x, y, FLASK_GLASS[3] if (x + y) % 5 else FLASK_GLASS[2])
    cv.hline(1, 14, 1, IRON_D[1])                                      # the top plate
    cv.hline(1, 14, 13, IRON_D[1])                                     # the base plate
    cv.hline(1, 14, 14, IRON_D[2])
    cv.vline(1, 2, 12, STEEL[2])                                       # the corner posts
    cv.vline(14, 2, 12, STEEL[1])
    cv.hline(2, 13, 7, STEEL[3])                                       # the band
    for y in range(4, 13):                                             # the flask: glass edge, its liquids
        cv.set(5, y, FLASK_GLASS[1])
        cv.set(11, y, FLASK_GLASS[0])
        for x in range(6, 11):
            if y >= 9:
                c = FLASK_WATER[2] if x == 6 else FLASK_WATER[1] if x < 9 else FLASK_WATER[0]
            elif y >= 5:
                c = FLASK_OIL[2] if x == 6 else FLASK_OIL[1] if x < 9 else FLASK_OIL[0]
            else:
                c = FLASK_GLASS[2]
            cv.set(x, y, c)
    cv.hline(6, 10, 8, FLASK_OIL[2])                                   # the interface's lit line
    cv.hline(6, 10, 3, FLASK_GLASS[1])                                 # the shoulder
    cv.vline(8, 2, 2, FLASK_GLASS[1])                                  # the neck
    cv.hline(6, 10, 0, STEEL[3])                                       # the inlet flange
    cv.vline(3, 6, 12, FLASK_WATER[1])                                 # the water leg up the left
    cv.set(4, 12, FLASK_WATER[1])
    cv.set(4, 6, FLASK_WATER[1])
    cv.vline(0, 9, 11, STEEL[3])                                       # the water flange
    cv.hline(1, 2, 10, FLASK_WATER[1])
    cv.hline(12, 13, 4, FLASK_OIL[1])                                  # the oil arm, out right
    cv.vline(15, 3, 5, STEEL[2])                                       # its flange
    return cv


# ---- the chimneys (cadmodels Chimney) ---------------------------------------------------------
STACK_BRICK = (h('5a2a22'), h('7c3c30'), h('9c5140'), h('b56a55'))     # dark edge, shade, brick, lit
STACK_MORTAR = h('b09086')
STACK_STONE = (h('5c5a56'), h('86847e'), h('a3a19a'), h('bdbbb3'))
STACK_BORE = h('242020')


def _shaft(cv, x0, x1, y0, y1, brick):
    """The round stack between columns x0 and x1: brick courses under light mortar, or a steel pipe."""
    n = x1 - x0
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            t = (x - x0) / n
            if brick:
                c = STACK_BRICK[0] if x in (x0, x1) else STACK_BRICK[3] if t < 0.35 else STACK_BRICK[2] if t < 0.7 else STACK_BRICK[1]
                if x not in (x0, x1) and (y - y0) % 3 == 2:
                    c = STACK_MORTAR
            else:
                c = STEEL[0] if x in (x0, x1) else STEEL[3] if t < 0.35 else STEEL[2] if t < 0.7 else STEEL[1]
            cv.set(x, y, c)


def _course(cv, x0, x1, y, ramp):
    cv.hline(x0, x1, y, ramp[2])
    cv.set(x0, y, ramp[1])
    cv.set(x1, y, ramp[1])


def _flange(cv, y0, y1):
    """The flue flange on the left, its neck to the body."""
    cv.vline(1, y0, y1, STEEL[3])
    cv.vline(2, y0 + 1, y1 - 1, STEEL[1])


def brick_chimney():
    """Brick Chimney: the square brick foot on its stone plinth, soot door in front, flange left, short round mouth on top."""
    cv = Canvas(16)
    cv.hline(5, 11, 1, STACK_STONE[3])                                 # the mouth: a stone ring, its bore
    cv.hline(6, 10, 2, STACK_BORE)
    cv.set(5, 2, STACK_STONE[2])
    cv.set(11, 2, STACK_STONE[1])
    _course(cv, 5, 11, 3, STACK_STONE)
    _shaft(cv, 4, 12, 4, 4, True)
    _course(cv, 2, 14, 5, STACK_STONE)
    _shaft(cv, 3, 13, 6, 12, True)
    cv.hline(2, 14, 13, STACK_STONE[2])                                # the plinth
    cv.hline(2, 14, 14, STACK_STONE[1])
    for y in range(8, 12):                                             # the soot door
        cv.hline(7, 10, y, IRON_D[1])
    cv.hline(7, 10, 8, IRON_D[2])
    cv.set(10, 10, h('c9a24a'))
    _flange(cv, 7, 11)
    return cv


def steel_chimney():
    """Steel Chimney: the riveted drum on its bolted plate, soot door in front, flange left, short mouth on top."""
    cv = Canvas(16)
    cv.hline(5, 10, 1, IRON_D[2])                                      # the mouth
    cv.hline(6, 9, 2, STACK_BORE)
    cv.set(5, 2, IRON_D[1])
    cv.set(10, 2, IRON_D[1])
    _shaft(cv, 5, 10, 3, 3, False)
    _shaft(cv, 4, 11, 4, 4, False)
    cv.hline(3, 12, 5, IRON_D[2])
    _shaft(cv, 3, 12, 6, 11, False)
    cv.hline(3, 12, 12, IRON_D[2])
    cv.hline(2, 13, 13, IRON_D[2])                                     # the plate
    cv.hline(2, 13, 14, IRON_D[1])
    for y in range(7, 11):
        cv.hline(6, 9, y, IRON_D[1])
    cv.hline(6, 9, 7, IRON_D[2])
    cv.set(9, 9, h('c9a24a'))
    _flange(cv, 6, 10)
    return cv


def brick_chimney_section():
    """Brick Chimney Section, as its top one: the round, iron-banded shaft and its corbelled stone crown."""
    cv = Canvas(16)
    cv.hline(3, 12, 1, STACK_STONE[3])
    cv.hline(5, 10, 2, STACK_BORE)
    for x, c in ((3, 2), (4, 3), (11, 2), (12, 1)):
        cv.set(x, 2, STACK_STONE[c])
    _course(cv, 3, 12, 3, STACK_STONE)
    _shaft(cv, 4, 11, 4, 14, True)
    cv.hline(3, 12, 9, IRON_D[2])
    cv.set(3, 9, IRON_D[1])
    cv.set(12, 9, IRON_D[1])
    return cv


def steel_chimney_section():
    """Steel Chimney Section, as its top one: the flanged pipe under its rain cap."""
    cv = Canvas(16)
    cv.hline(6, 9, 1, STEEL[3])                                        # the rain cap
    cv.hline(4, 11, 2, STEEL[3])
    cv.hline(3, 12, 3, STEEL[1])
    cv.set(5, 4, IRON_D[1])                                            # its struts over the dark mouth
    cv.set(10, 4, IRON_D[1])
    cv.hline(6, 9, 4, STACK_BORE)
    cv.hline(4, 11, 5, IRON_D[2])
    _shaft(cv, 5, 10, 6, 12, False)
    cv.hline(4, 11, 13, IRON_D[2])                                     # its flange
    cv.hline(4, 11, 14, IRON_D[1])
    return cv
