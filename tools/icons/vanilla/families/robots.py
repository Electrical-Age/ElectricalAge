"""Family: robotics v2 - the Robot Rail and its Rail Feeder, the robot, its pendant and its modules (cadmodels RobotParts, RobotModules).

Shared look: bolted steel track (STEEL bars on IRON sleepers) with a copper conductor and the field bus's violet
strip between the bars; the feeder is a cabinet with the 400 V tier's band, on the end of such a track."""
from kit import h, Canvas, STEEL, IRON, VCOPPER, TIER, CAV, LIT
from families.bus_devices import VIOLET

STOP = (h('#7a1a14'), h('#c0302a'), h('#e8645a'))


def robot_rail():
    """One block of track from above, running up: two bars on three bolted sleepers, copper and bus strips between."""
    cv = Canvas(16)
    for y in (2, 7, 12):                               # sleepers, rows y..y+1, full width
        cv.hline(1, 14, y, IRON[1])
        cv.hline(1, 14, y + 1, IRON[0])
        cv.hline(2, 13, y, IRON[2])
        cv.set(1, y, IRON[4]); cv.set(14, y, IRON[4])  # bolt heads
    for x in (3, 10):                                  # bars, 3 wide, the full height
        cv.vline(x, 0, 15, STEEL[1])
        cv.vline(x + 1, 0, 15, STEEL[4])
        cv.vline(x + 2, 0, 15, STEEL[0])
        cv.set(x + 1, 0, STEEL[1]); cv.set(x + 1, 15, STEEL[0])
        for y in (5, 10):
            cv.set(x + 1, y, STEEL[3])                 # a worn spot
    cv.vline(7, 1, 14, VCOPPER[3])                     # the conductor
    cv.vline(8, 1, 14, VIOLET[2])                      # the bus
    cv.set(7, 1, VCOPPER[1]); cv.set(7, 14, VCOPPER[1])
    cv.set(8, 1, VIOLET[0]); cv.set(8, 14, VIOLET[0])
    return cv


def robot_bogie():
    """The robot from the front: a cabinet with bumpered corners, its lamp and eye, four socket studs, the truck below."""
    cv = Canvas(16)
    S = STEEL
    cv.rect(2, 1, 12, 11, S[1])                        # body cols 2..13, rows 1..11
    cv.rect(3, 2, 10, 9, S[3])
    cv.hline(3, 12, 2, S[4])
    cv.vline(12, 3, 10, S[2]); cv.vline(13, 1, 11, S[0]); cv.hline(2, 13, 11, S[0])
    cv.rect(5, 4, 6, 4, CAV[1])                        # the face: a dark glass, the eye lit
    cv.hline(5, 10, 4, CAV[2])
    cv.rect(7, 5, 2, 2, LIT[3]); cv.set(7, 5, LIT[5])
    for x in (3, 12):                                  # corner bolts
        for y in (2, 10):
            cv.set(x, y, IRON[1])
    cv.hline(5, 10, 9, VCOPPER[3])                     # the socket ring's lower edge
    for x in (3, 10):                                  # two wheels on the track
        cv.rect(x, 12, 3, 2, IRON[1])
        cv.set(x + 1, 12, IRON[3]); cv.hline(x, x + 2, 13, IRON[0])
    cv.hline(7, 8, 12, VCOPPER[2]); cv.hline(7, 8, 13, VCOPPER[1])   # the collector shoe
    cv.hline(1, 14, 14, S[0])                          # the rail
    return cv


def rail_feeder():
    """The cabinet from its rail side: two insulators on the lid, the 400 V band, a louvre, the track in front."""
    cv = Canvas(16)
    S, T = STEEL, TIER['hv']
    for x in (4, 10):                                  # insulators, 2 wide, copper caps
        cv.hline(x, x + 1, 0, VCOPPER[3])
        cv.hline(x, x + 1, 1, IRON[4]); cv.hline(x, x + 1, 2, IRON[2])
    cv.rect(2, 3, 12, 10, S[1])                        # body cols 2..13, rows 3..12
    cv.rect(3, 4, 10, 8, S[3])
    cv.hline(3, 12, 4, S[4])
    cv.vline(12, 5, 11, S[2])
    cv.vline(13, 3, 12, S[0]); cv.hline(2, 13, 12, S[0])
    cv.hline(3, 12, 6, T[3]); cv.hline(3, 12, 5, T[4]) # the 400 V band
    for y in (8, 10):                                  # louvre
        cv.hline(4, 9, y, CAV[1]); cv.hline(4, 9, y + 1, S[2])
    cv.rect(11, 8, 2, 3, VIOLET[1]); cv.set(11, 8, VIOLET[2])   # the bus pin
    cv.hline(1, 14, 13, IRON[2]); cv.hline(1, 14, 14, IRON[0])   # the track it stands on
    cv.hline(5, 6, 13, VCOPPER[3]); cv.hline(5, 6, 14, VCOPPER[1])
    cv.hline(9, 10, 13, VIOLET[2]); cv.hline(9, 10, 14, VIOLET[0])
    return cv


def robot_pendant():
    """The handheld controls: a dark box with a stub aerial, a lit screen, a cross of jog buttons and a red stop."""
    cv = Canvas(16)
    cv.vline(11, 0, 3, IRON[1]); cv.set(11, 0, IRON[4])  # the aerial
    cv.rect(3, 3, 10, 13, IRON[0])                       # body cols 3..12, rows 3..15
    cv.rect(4, 4, 8, 11, IRON[2])
    cv.hline(4, 11, 4, IRON[3])
    cv.rect(5, 5, 6, 4, CAV[1])                          # the screen: two lines of text
    cv.hline(6, 9, 6, LIT[3]); cv.hline(6, 8, 7, LIT[3])
    cv.set(6, 10, STEEL[4]); cv.set(6, 12, STEEL[4])     # the jog cross
    cv.set(5, 11, STEEL[4]); cv.set(7, 11, STEEL[4])
    cv.set(6, 11, STEEL[1])
    cv.rect(9, 10, 2, 2, STOP[1]); cv.set(9, 10, STOP[2])   # stop
    cv.hline(5, 10, 14, VIOLET[1])                       # the bus's strip
    return cv


WOOD = (h('#4a3018'), h('#6e4a26'), h('#8f6436'), h('#b0824a'))


def _cage(cv):
    """A module's edges: a square of steel bars, 13 wide, with bolted corners."""
    for y in (1, 13):
        cv.hline(1, 14, y, STEEL[4]); cv.hline(1, 14, y + 1, STEEL[1])
    for x in (1, 13):
        cv.vline(x, 1, 14, STEEL[4]); cv.vline(x + 1, 1, 14, STEEL[1])
    for x in (1, 13):
        for y in (1, 13):
            cv.rect(x, y, 2, 2, IRON[2]); cv.set(x, y, IRON[4])


def chassis_frame():
    """The empty cube from the front: a cage of bars, its spars crossing in the middle."""
    cv = Canvas(16)
    cv.rect(7, 3, 2, 10, IRON[1]); cv.vline(7, 3, 12, IRON[2])
    cv.rect(3, 7, 10, 2, IRON[1]); cv.hline(3, 12, 7, IRON[2])
    cv.rect(6, 6, 4, 4, STEEL[1]); cv.rect(6, 6, 3, 3, STEEL[3])
    _cage(cv)
    return cv


def crate_bay():
    """The cage with a planked chest in it, a brass latch."""
    cv = Canvas(16)
    cv.rect(3, 3, 10, 10, WOOD[2])
    for y in (3, 8):
        cv.hline(3, 12, y, WOOD[3])
    for y in (7, 12):
        cv.hline(3, 12, y, WOOD[0])
    cv.vline(8, 4, 6, WOOD[1]); cv.vline(5, 9, 11, WOOD[1]); cv.vline(10, 9, 11, WOOD[1])
    cv.rect(7, 6, 2, 3, VCOPPER[3]); cv.set(7, 6, VCOPPER[4] if len(VCOPPER) > 4 else VCOPPER[3])
    _cage(cv)
    return cv


def telescopic_mast():
    """The winch's case on top, three tubes out of it, each narrower than the last."""
    cv = Canvas(16)
    cv.rect(2, 1, 12, 5, STEEL[1]); cv.rect(3, 2, 10, 3, STEEL[3]); cv.hline(3, 12, 2, STEEL[4])
    cv.rect(6, 3, 4, 2, CAV[1]); cv.hline(6, 9, 3, CAV[2])   # the winch
    for i, (x, w, y) in enumerate(((5, 6, 6), (6, 4, 9), (7, 2, 12))):
        cv.rect(x, y, w, 3, STEEL[3 if i % 2 == 0 else 2])
        cv.vline(x, y, y + 2, STEEL[4]); cv.vline(x + w - 1, y, y + 2, STEEL[1])
        cv.hline(x - 1, x + w, y + 2, IRON[1])
    cv.hline(6, 9, 15, IRON[2])
    return cv


def robot_saw():
    """The saw from above: its case at the bottom, the arm, a toothed disc at the end."""
    cv = Canvas(16)
    for y in range(10):                                   # the disc, radius 4.5 about (7.5, 4.5), a tooth on every other rim pixel
        for x in range(3, 13):
            d = ((x - 7.5) ** 2 + (y - 4.5) ** 2) ** 0.5
            if d <= 4.0: cv.set(x, y, STEEL[4] if x + y < 11 else STEEL[3])
            elif d <= 5.0 and (x + y) % 2: cv.set(x, y, STEEL[1])
    cv.rect(7, 4, 2, 7, IRON[1]); cv.set(7, 4, IRON[4])   # the arm to its hub
    cv.rect(3, 10, 10, 6, STEEL[0]); cv.rect(4, 11, 8, 4, TIER['hv'][2])
    cv.hline(4, 11, 11, TIER['hv'][3])
    cv.rect(6, 13, 4, 1, CAV[1])
    return cv
