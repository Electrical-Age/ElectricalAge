"""400v_oil_pump - OilPump oilpump400v, 400V HV body cue (families/oil_chain.py)."""
from families.oil_chain import oil_pump


def draw():
    return oil_pump('hv')
