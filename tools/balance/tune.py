"""Tune passives against a shield in both models, at normal health (20) and a longer fight (40 health each).

Main measure: the combo model (combo_duel.py, ~real fights). Check: the simple model (shield_duel.py) should not
show a clear win. Passive = keyword arguments for combo_duel.Fighter: strength, lifesteal, extra_hp, shred, ice_bonus.
Run: python3 -I tools/balance/tune.py [name ...]
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))  # python -I leaves the script folder out
import combo_duel as C  # noqa: E402
from shield_duel import hit_damage, frost_damage, SWING, SHIELD_DOWN  # noqa: E402


def simple(passive, crit, pots, health):
    """Simple model with a passive: both hit every swing, the shield blocks one hit every 5 s.
    Returns (winner, gem health left - shield health left)."""
    s = 6 if pots else 0
    extra = passive.get("extra_hp", 0.0)
    hs, hg, max_g = health, health + extra, health + extra
    ready, t, stacks = 0.0, 0.0, 0
    while t < 600:
        if t >= ready:
            ready = t + SHIELD_DOWN
        else:
            d = hit_damage(s + passive.get("strength", 0), crit, 1 - passive.get("shred", 0.0) * stacks)
            if "ice_bonus" in passive and stacks >= 6:
                d += frost_damage(passive["ice_bonus"], s, crit)
            dealt = min(d, hs)
            hs -= d
            hg = min(max_g, hg + dealt * passive.get("lifesteal", 0.0))
            stacks = min(6, stacks + 1)
        hg -= hit_damage(s, crit)
        if hg > 0:
            hg = min(max_g, hg + passive.get("regen", 0.0) * SWING)
        if "ice_bonus" in passive and stacks >= 6 and int(t / 2) != int((t + SWING) / 2):
            hs -= 0.36
        if hs <= 0 or hg <= 0:
            w = "tie" if hs <= 0 and hg <= 0 else ("gem" if hs <= 0 else "shield")
            return w, max(hg, 0) - max(hs, 0)
        t += SWING
    return "tie", 0.0


def report(name, passive, runs=6000):
    for health in (20.0, 40.0):
        r = C.rate(lambda: C.Fighter(health=health, **passive), lambda: C.Fighter(shield=True, health=health), runs)
        sims = [simple(passive, crit, pots, health) for pots in (False, True) for crit in (False, True)]
        wins = sum(1 for w, _ in sims if w == "gem")
        losses = sum(1 for w, _ in sims if w == "shield")
        margin = sum(m for _, m in sims) / len(sims)
        print(f"{name:24} hp {health:4.0f}: combo gem {r['a']:4.0%} / shield {r['b']:4.0%} | simple gem {wins}, "
              f"shield {losses}, tie {4 - wins - losses}, avg health lead {margin:+.1f}")


CANDIDATES = {
    "ice": [("ice frost 10%", {"ice_bonus": 0.10})],
    "vitality": [(f"vitality shred {p:.0%}", {"shred": p}) for p in (0.04, 0.06, 0.08, 0.10, 0.12)],
    "strength": [(f"strength +{v}", {"strength": v}) for v in (2, 3, 4, 5)],
    "vampire": [(f"vampire {v:.0%}", {"lifesteal": v}) for v in (0.15, 0.25, 0.35, 0.45)],
    # Regeneration I heals 1 health every 50 ticks = 0.4/s, II every 25 = 0.8/s, III every 12 = 1.67/s
    "heart": [(f"heart regen {v:.2f}/s", {"regen": v}) for v in (0.2, 0.3, 0.4, 0.5, 0.6, 0.8)],
    "turtle": [(f"turtle +{v / 2:g} hearts", {"extra_hp": v}) for v in (6, 8, 10, 12)],
}

if __name__ == "__main__":
    for group in sys.argv[1:] or CANDIDATES:
        for name, passive in CANDIDATES[group]:
            report(name, passive)
        print()
