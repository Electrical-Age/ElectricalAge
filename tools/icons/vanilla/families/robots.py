"""Family: robotics v2 - the Robot Rail and its Rail Feeder (cadmodels RobotParts).

Shared look: bolted steel track (STEEL bars on IRON sleepers) with a copper conductor and the field bus's violet
strip between the bars; the feeder is a cabinet with the 400 V tier's band, on the end of such a track."""
from kit import Canvas, STEEL, IRON, VCOPPER, TIER, CAV
from families.bus_devices import VIOLET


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
