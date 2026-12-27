"""1-on-1 with movement and knockback: is +0.5 attack reach (void passive idea) about as good as a shield?

Simple 1D model per tick: both sprint at each other (5.6 blocks/s, a little random), swing when the sword is ready
(0.625 s) and the other's hitbox is within reach (+ a random 0-3 tick reaction delay). A hit knocks the target back
(vanilla 0.4, +0.5 for a sprint hit half the time, x 0.6 for full netherite's knockback resistance; airborne ~8 ticks
with air friction 0.91, then ground friction 0.546), during which it can barely move. Damage per hit as in
shield_duel.py (netherite + Prot IV, netherite sword + Sharpness V, no crits).
Shield (the user's rule): blocks one hit, then gone for 5 s.
Run: python3 -I tools/balance/reach_duel.py
"""
import random
import os
import sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))  # python -I leaves the script folder out
from shield_duel import hit_damage, frost_damage  # noqa: E402

SPRINT = 5.6 / 20       # blocks per tick
SWING_TICKS = 13        # 0.625 s rounded up
HALF_WIDTH = 0.3        # player hitbox half width: reach counts to the edge


class Fighter:
    def __init__(self, reach=3.0, shield=False, strength=0, spacing=False, weaken=0, weaken_ticks=0, frost=0.0, freeze_per_hit=0):
        self.frost = frost  # ice passive idea: part of the hit's attack damage again as freeze damage
        self.freeze_per_hit = freeze_per_hit  # ice idea 2: my hits add vanilla freeze ticks
        self.frozen = 0  # my vanilla ticksFrozen (140 = fully frozen)
        # weaken: void touch idea: my hits lower the target's attack damage by this much for weaken_ticks
        self.weaken, self.weaken_ticks, self.weak_until, self.weak_by = weaken, weaken_ticks, -1, 0
        self.reach, self.shield, self.strength = reach, shield, strength
        self.spacing = spacing  # skilled: stops at the edge of its own reach instead of walking in
        self.hp = 20.0
        self.cooldown = 0
        self.delay = 0
        self.kb = 0.0          # knockback speed (blocks/tick, away from the other)
        self.air = 0           # ticks left in the air after a hit
        self.shield_ready = 0


def duel(a, b, rng, max_ticks=20 * 120):
    pos = {id(a): 0.0, id(b): 8.0}  # start 8 blocks apart
    for t in range(max_ticks):
        gap = pos[id(b)] - pos[id(a)] - HALF_WIDTH
        for me in (a, b):
            # vanilla freezing: -2 ticks per tick outside powder snow; fully frozen (140): 1 freeze damage every
            # 2 s (bypasses armor, Protection IV takes 64 % off)
            me.frozen = max(0, me.frozen - 2)
            if me.frozen >= 140 and t % 40 == 0:
                me.hp -= 1.0 * (1 - 16 / 25)
        for me, sign in ((a, 1), (b, -1)):
            # a walks to +x, b to -x; knockback pushes away from the other; in the air only a little control
            if me.air > 0:
                move = 0.02 - me.kb
                me.kb *= 0.91
                me.air -= 1
            else:
                # frozen slowdown: movement speed -0.05 x percent frozen on base 0.1 = up to -50 %
                walk = SPRINT * rng.uniform(0.85, 1.0) * (1 - 0.5 * min(me.frozen, 140) / 140)
                if me.spacing and gap <= me.reach - 0.05:
                    walk = 0.0  # hold the distance: the other has to walk into my reach
                move = walk - me.kb
                me.kb *= 0.546
            pos[id(me)] += sign * move
        # no overlapping
        if pos[id(b)] - pos[id(a)] < 2 * HALF_WIDTH:
            mid = (pos[id(a)] + pos[id(b)]) / 2
            pos[id(a)], pos[id(b)] = mid - HALF_WIDTH, mid + HALF_WIDTH
        dist = pos[id(b)] - pos[id(a)] - HALF_WIDTH  # attacker's eye to the target's hitbox edge
        hits = []
        for me, other in ((a, b), (b, a)):
            if me.cooldown > 0:
                me.cooldown -= 1
                continue
            if dist <= me.reach:
                if me.delay == 0:
                    me.delay = rng.randint(1, 4)  # reaction
                me.delay -= 1
                if me.delay == 0:
                    hits.append((me, other))
            else:
                me.delay = 0
        for me, other in hits:
            me.cooldown = SWING_TICKS
            if other.shield and t >= other.shield_ready:
                other.shield_ready = t + 100  # blocked, axe disables it 5 s
                continue
            weak = me.weak_by if t < me.weak_until else 0
            if me.freeze_per_hit:
                # vanilla doesn't cap ticksFrozen: above 140 it stays fully frozen until it thaws back under 140
                other.frozen = min(other.frozen + me.freeze_per_hit, 140 + me.freeze_per_hit)
            frost = me.frost if not me.freeze_per_hit or other.frozen >= 140 else 0.0  # with freezing: only when fully frozen
            other.hp -= hit_damage(me.strength - weak, False) + frost_damage(frost, me.strength - weak, False)
            if me.weaken:
                other.weak_until, other.weak_by = t + me.weaken_ticks, me.weaken
            sprint = 0.5 if rng.random() < 0.5 else 0.0
            other.kb = (0.4 + sprint) * 0.6  # vanilla knockback strength, x 0.6 for netherite knockback resistance
            other.air = 8
        if a.hp <= 0 or b.hp <= 0:
            if a.hp <= 0 and b.hp <= 0:
                return "tie"
            return "a" if b.hp <= 0 else "b"
    return "tie"


def rate(make_a, make_b, runs=4000):
    rng = random.Random(7)
    counts = {"a": 0, "b": 0, "tie": 0}
    for i in range(runs):
        # swap sides half the time so nobody profits from the side
        if i % 2:
            r = duel(make_b(), make_a(), rng)
            r = {"a": "b", "b": "a", "tie": "tie"}[r]
        else:
            r = duel(make_a(), make_b(), rng)
        counts[r] += 1
    return {k: v / runs for k, v in counts.items()}


if __name__ == "__main__":
    tests = [
        ("normal vs normal (check: ~50 %)", lambda: Fighter(), lambda: Fighter()),
        ("shield vs normal", lambda: Fighter(shield=True), lambda: Fighter()),
        ("strength +2 vs normal", lambda: Fighter(strength=2), lambda: Fighter()),
        ("reach +0.5 vs normal", lambda: Fighter(reach=3.5), lambda: Fighter()),
        ("reach +0.25 vs normal", lambda: Fighter(reach=3.25), lambda: Fighter()),
        ("reach +1.0 vs normal", lambda: Fighter(reach=4.0), lambda: Fighter()),
        ("reach +0.5 vs shield", lambda: Fighter(reach=3.5), lambda: Fighter(shield=True)),
        ("reach +0.5 vs strength +2", lambda: Fighter(reach=3.5), lambda: Fighter(strength=2)),
        ("void touch: Weakness I (-4) 2 s", lambda: Fighter(weaken=4, weaken_ticks=40), lambda: Fighter(shield=True)),
        ("void touch -2 for 2 s vs shield", lambda: Fighter(weaken=2, weaken_ticks=40), lambda: Fighter(shield=True)),
        ("void touch -1 for 2 s vs shield", lambda: Fighter(weaken=1, weaken_ticks=40), lambda: Fighter(shield=True)),
        ("void touch -4 for 2 s vs str +2", lambda: Fighter(weaken=4, weaken_ticks=40), lambda: Fighter(strength=2)),
        ("void touch -2 for 2 s vs str +2", lambda: Fighter(weaken=2, weaken_ticks=40), lambda: Fighter(strength=2)),
        ("void touch -1 for 2 s vs str +2", lambda: Fighter(weaken=1, weaken_ticks=40), lambda: Fighter(strength=2)),
        ("SKILLED (holds distance):", None, None),
        ("skilled normal vs normal", lambda: Fighter(spacing=True), lambda: Fighter()),
        ("skilled reach +0.5 vs normal", lambda: Fighter(reach=3.5, spacing=True), lambda: Fighter()),
        ("skilled reach +0.5 vs skilled", lambda: Fighter(reach=3.5, spacing=True), lambda: Fighter(spacing=True)),
        ("skilled reach +0.5 vs skilled shield", lambda: Fighter(reach=3.5, spacing=True), lambda: Fighter(shield=True, spacing=True)),
        ("skilled reach +0.5 vs skilled str +2", lambda: Fighter(reach=3.5, spacing=True), lambda: Fighter(strength=2, spacing=True)),
        ("skilled touch -4 2 s vs skilled shield", lambda: Fighter(weaken=4, weaken_ticks=40, spacing=True), lambda: Fighter(shield=True, spacing=True)),
        ("skilled touch -2 2 s vs skilled shield", lambda: Fighter(weaken=2, weaken_ticks=40, spacing=True), lambda: Fighter(shield=True, spacing=True)),
        ("skilled touch -1 2 s vs skilled shield", lambda: Fighter(weaken=1, weaken_ticks=40, spacing=True), lambda: Fighter(shield=True, spacing=True)),
        ("skilled touch -4 2 s vs skilled str +2", lambda: Fighter(weaken=4, weaken_ticks=40, spacing=True), lambda: Fighter(strength=2, spacing=True)),
        ("skilled touch -2 2 s vs skilled str +2", lambda: Fighter(weaken=2, weaken_ticks=40, spacing=True), lambda: Fighter(strength=2, spacing=True)),
        ("skilled touch -1 2 s vs skilled str +2", lambda: Fighter(weaken=1, weaken_ticks=40, spacing=True), lambda: Fighter(strength=2, spacing=True)),
    ]
    for name, a, b in tests:
        if a is None:
            print(name)
            continue
        r = rate(a, b)
        print(f"{name:34} first wins {r['a']:5.1%}  second wins {r['b']:5.1%}  tie {r['tie']:5.1%}")
