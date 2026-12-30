"""Exchange model (user's description of real Minecraft PvP, 2026-12-27).

A fight is many short exchanges, not one brawl to the death:
- An exchange has 3-5 landed hits (random). Turns pass like this: the attacker hits; a combo is at most 2 hits in a
  row, then the one being comboed gets a hit back. A miss (MISS, rare) passes the turn.
- After an exchange both back off and heal HEAL_BETWEEN (a golden apple / some regeneration), the shield is ready
  again (it blocks one hit per exchange: then an axe disables it for 5 s, longer than an exchange), and stacks
  (ice frost, vitality shred) melt by MELT_BETWEEN (3 s per stack while backing off).
- Lifesteal heals during the exchange, regeneration ticks during it (and between, but then everyone heals anyway).
- Repeat until someone dies. Measures: win %, and the average health lead per exchange (gem minus shield).
Damage per hit from shield_duel.py (netherite + Prot IV, netherite sword + Sharpness V); CRIT chance per hit.
Run: python3 -I tools/balance/exchange_duel.py
"""
import os
import random
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))  # python -I leaves the script folder out
from shield_duel import hit_damage, frost_damage  # noqa: E402

SWING = 0.625
MISS = 0.15             # chance an attack misses (passes the turn)
COMBO_CAP = 2
HITS_MIN, HITS_MAX = 3, 5  # landed hits per exchange (user: 3-5; 6-8 to test longer exchanges)
CRIT = 0.35
HEAL_BETWEEN = 4.0
MELT_BETWEEN = 2
STACKS_FULL = 6


class Fighter:
    def __init__(self, shield=False, strength=0, ice_bonus=None, shred=None, health=20.0, extra_hp=0.0,
                 lifesteal=0.0, regen=0.0, combo_heal=0.0, shred_max=STACKS_FULL,
                 armor_loss=0.0, damage_mult=1.0):
        self.shield, self.strength, self.ice_bonus, self.shred = shield, strength, ice_bonus, shred
        self.hp = self.max_hp = health + extra_hp
        self.lifesteal, self.regen = lifesteal, regen
        self.shred_max = shred_max  # vitality: most shred stacks
        self.armor_loss, self.damage_mult = armor_loss, damage_mult  # explosion gem's adrenaline: own armor -x, own damage x
        self.combo_heal = combo_heal  # vampire idea: heal this much when you land the 2nd hit of a combo
        self.stacks = 0          # frost/shred stacks ON me
        self.frozen_by_ice = False
        self.shield_ready = True


def attack(me, other, rng):
    """Returns True if the attack landed (blocked counts as landed: the exchange goes on)."""
    miss = MISS
    if me.ice_bonus is not None:
        miss *= 1 - other.stacks / STACKS_FULL  # a frozen target is slow: easier to hit
    if rng.random() < miss:
        return False
    if other.shield and other.shield_ready:
        other.shield_ready = False
        return True
    crit = rng.random() < CRIT
    armor_scale = (1.0 - (me.shred or 0.0) * other.stacks) * (1.0 - other.armor_loss)
    damage = hit_damage(me.strength, crit, armor_scale) * me.damage_mult
    if me.ice_bonus is not None and other.stacks >= STACKS_FULL:
        damage += frost_damage(me.ice_bonus, me.strength, crit)
    if me.shred is not None or me.ice_bonus is not None:
        other.stacks = min(me.shred_max if me.shred is not None else STACKS_FULL, other.stacks + 1)
        other.frozen_by_ice = me.ice_bonus is not None
    dealt = min(damage, max(other.hp, 0.0))
    other.hp -= damage
    me.hp = min(me.max_hp, me.hp + dealt * me.lifesteal)
    return True


def exchange(a, b, rng):
    hits = rng.randint(HITS_MIN, HITS_MAX)
    me, other = (a, b) if rng.random() < 0.5 else (b, a)
    combo, landed, t = 0, 0, 0.0
    while landed < hits and a.hp > 0 and b.hp > 0:
        if attack(me, other, rng):
            landed += 1
            combo += 1
            if combo == COMBO_CAP and me.combo_heal:
                me.hp = min(me.max_hp, me.hp + me.combo_heal)
            if combo < COMBO_CAP:
                t += SWING
                for f in (a, b):
                    tick(f, SWING)
                continue
        combo = 0
        me, other = other, me
        t += SWING
        for f in (a, b):
            tick(f, SWING)
    return t


def tick(f, dt):
    if f.hp <= 0:
        return
    if f.regen:
        f.hp = min(f.max_hp, f.hp + f.regen * dt)
    if f.stacks >= STACKS_FULL and f.frozen_by_ice:
        f.hp -= 1.0 * 0.36 * dt / 2.0  # vanilla freeze damage 1 every 2 s, Protection IV


def fight(a, b, rng):
    leads = []
    for _ in range(200):
        ha, hb = a.hp, b.hp
        exchange(a, b, rng)
        leads.append((a.hp - ha) - (b.hp - hb))
        if a.hp <= 0 or b.hp <= 0:
            return ("tie" if a.hp <= 0 and b.hp <= 0 else ("a" if b.hp <= 0 else "b")), leads
        for f in (a, b):
            f.hp = min(f.max_hp, f.hp + HEAL_BETWEEN)
            f.stacks = max(0, f.stacks - MELT_BETWEEN)
            f.shield_ready = True
    return "tie", leads


def rate(make_a, make_b, runs=10000, seed=3):
    rng = random.Random(seed)
    counts = {"a": 0, "b": 0, "tie": 0}
    all_leads = []
    for _ in range(runs):
        w, leads = fight(make_a(), make_b(), rng)
        counts[w] += 1
        all_leads.extend(leads)
    return {k: v / runs for k, v in counts.items()}, sum(all_leads) / len(all_leads)


def lead(passive, other=None, runs=3000, exchanges=10, seed=3):
    """Average health lead per exchange of a gem player with `passive` over one with `other` (default: nothing).
    Both are back to full health after each exchange (fights end long after; this measures the exchange itself);
    stacks melt by MELT_BETWEEN in between."""
    rng = random.Random(seed)
    total, n = 0.0, 0
    for _ in range(runs):
        a, b = Fighter(**passive), Fighter(**(other or {}))
        for _ in range(exchanges):
            ha, hb = a.hp, b.hp
            exchange(a, b, rng)
            total += (a.hp - ha) - (b.hp - hb)
            n += 1
            for f in (a, b):
                f.hp = f.max_hp
                f.stacks = max(0, f.stacks - MELT_BETWEEN)
                f.shield_ready = True
    return total / n


CANDIDATES = {
    "none": [("no passive", {})],
    "ice": [(f"ice frost {v:.0%}", {"ice_bonus": v}) for v in (0.10,)],
    "vitality": [(f"vitality shred {v:.0%}", {"shred": v}) for v in (0.06, 0.08, 0.10, 0.12)],
    "strength": [(f"strength +{v}", {"strength": v}) for v in (2, 3, 4)],
    "vampire": [(f"vampire {v:.0%}", {"lifesteal": v}) for v in (0.08, 0.15, 0.30)],
    "turtle": [(f"turtle +{v / 2:g} hearts", {"extra_hp": v}) for v in (4, 6, 10)],
    "adrenaline": [(f"adrenaline armor -{a:.0%} dmg +{d - 1:.0%}", {"armor_loss": a, "damage_mult": d})
                   for a in (0.1, 0.2, 0.3) for d in (1.15, 1.25, 1.35, 1.5)],
    "heart": [(f"heart regen {v:.2f}/s", {"regen": v}) for v in (0.1, 0.2, 0.3)],
}

if __name__ == "__main__":
    for group in sys.argv[1:] or CANDIDATES:
        for name, passive in CANDIDATES[group]:
            r, lead = rate(lambda: Fighter(**passive), lambda: Fighter(shield=True))
            print(f"{name:22} vs shield: gem {r['a']:4.0%} / shield {r['b']:4.0%}   health lead per exchange {lead:+.2f}")
