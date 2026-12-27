"""Turn-based 1-on-1 with hit chances (the user's combo model), to balance the ice freeze passive.

Turns alternate (one turn = 0.75 s). On your turn you try one attack, picked at random: crit, sweep (a normal hit)
or knockback (sprint hit). Your chance to land it depends on the other's last attack:
  after their crit or sweep (they stayed close): HIT_CLOSE; after their knockback hit (you were pushed away):
  HIT_PUSHED; after a miss or a block: HIT_BASE.
A frozen target is slower: the ice player's chance goes up by SLOW_BONUS x percent frozen.
Damage per hit from shield_duel.py (netherite + Prot IV, netherite sword + Sharpness V).
Shield (the user's rule): blocks one hit, then gone for 5 s.
Ice: every hit adds one frost stack (max 6 = fully frozen, vanilla frost on the screen, up to -50 % speed); a stack
melts every 3 s without an ice hit. Fully frozen: vanilla freeze damage 1 every 2 s (Protection IV: x 0.36) and
the ice player's hits also do `bonus` x their attack damage as freeze damage (through armor, x 0.36).
Run: python3 -I tools/balance/combo_duel.py
"""
import os
import random
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))  # python -I leaves the script folder out
from shield_duel import hit_damage, frost_damage  # noqa: E402

TURN = 0.75
HIT_CLOSE, HIT_PUSHED, HIT_BASE = 0.70, 0.40, 0.55
SLOW_BONUS = 0.25
STACKS_FULL = 6
MELT_SECONDS = 3.0


class Fighter:
    def __init__(self, shield=False, strength=0, ice_bonus=None):
        self.shield, self.strength, self.ice_bonus = shield, strength, ice_bonus
        self.hp = 20.0
        self.shield_ready = 0.0
        self.last = None        # my last attack: "crit", "sweep", "knockback" or None (miss/blocked)
        self.stacks = 0         # frost stacks ON me
        self.last_frost = 0.0   # when my stacks were last refreshed


def turn(me, other, t, rng):
    """me attacks other at time t."""
    kind = rng.choice(("crit", "sweep", "knockback"))
    chance = {"crit": HIT_CLOSE, "sweep": HIT_CLOSE, "knockback": HIT_PUSHED, None: HIT_BASE}[other.last]
    if me.ice_bonus is not None:
        chance += SLOW_BONUS * other.stacks / STACKS_FULL
    if rng.random() >= min(chance, 0.95):
        me.last = None
        return
    if other.shield and t >= other.shield_ready:
        other.shield_ready = t + 5.0  # blocked, an axe disables it
        me.last = None
        return
    crit = kind == "crit"
    damage = hit_damage(me.strength, crit)
    if me.ice_bonus is not None:
        if other.stacks >= STACKS_FULL:
            damage += frost_damage(me.ice_bonus, me.strength, crit)
        other.stacks = min(STACKS_FULL, other.stacks + 1)
        other.last_frost = t
    other.hp -= damage
    me.last = kind


def thaw_and_freeze_damage(f, t):
    if f.stacks and t - f.last_frost >= MELT_SECONDS:
        f.stacks -= 1
        f.last_frost = t
    if f.stacks >= STACKS_FULL:
        f.hp -= 1.0 * (1 - 16 / 25) * TURN / 2.0  # vanilla: 1 freeze damage every 2 s


def duel(a, b, rng):
    order = [a, b] if rng.random() < 0.5 else [b, a]
    t = 0.0
    while t < 300:
        me, other = order
        turn(me, other, t, rng)
        thaw_and_freeze_damage(a, t)
        thaw_and_freeze_damage(b, t)
        if a.hp <= 0 or b.hp <= 0:
            return "tie" if a.hp <= 0 and b.hp <= 0 else ("a" if b.hp <= 0 else "b")
        order.reverse()
        t += TURN
    return "tie"


def rate(make_a, make_b, runs=20000):
    rng = random.Random(3)
    counts = {"a": 0, "b": 0, "tie": 0}
    for _ in range(runs):
        counts[duel(make_a(), make_b(), rng)] += 1
    return {k: v / runs for k, v in counts.items()}


def show(name, make_a, make_b):
    r = rate(make_a, make_b)
    print(f"{name:40} first wins {r['a']:5.1%}  second wins {r['b']:5.1%}  tie {r['tie']:4.1%}")


if __name__ == "__main__":
    show("normal vs normal (check ~50 %)", lambda: Fighter(), lambda: Fighter())
    show("shield vs normal", lambda: Fighter(shield=True), lambda: Fighter())
    show("strength +2 vs normal", lambda: Fighter(strength=2), lambda: Fighter())
    show("strength +2 vs shield", lambda: Fighter(strength=2), lambda: Fighter(shield=True))
    for bonus in (0.0, 0.05, 0.10, 0.15, 0.20, 0.30):
        show(f"ice (frozen bonus {bonus:.0%}) vs shield", lambda b=bonus: Fighter(ice_bonus=b), lambda: Fighter(shield=True))
        show(f"ice (frozen bonus {bonus:.0%}) vs strength +2", lambda b=bonus: Fighter(ice_bonus=b), lambda: Fighter(strength=2))
