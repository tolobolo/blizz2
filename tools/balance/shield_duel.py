"""Duel: player with a shield vs player with a gem passive (no shield), vanilla 26.4.1 formulas.

Both: full netherite with Protection IV, netherite sword with Sharpness V, 20 health, no healing,
swing every 0.625 s (sword attack speed 1.6), both start at the same time.
Shield model (the user's): the shield blocks one hit, then it is gone for 5 s (an axe hit disables it), and so on.
Run: python3 -I tools/balance/shield_duel.py
"""

SWING = 0.625          # s between full-strength sword hits
SHIELD_DOWN = 5.0      # s an axe disables a shield
HEALTH = 20.0


def hit_damage(strength_bonus, crit, armor_scale=1.0):
    base = 1 + 7 + strength_bonus           # player 1 + netherite sword 7 + strength
    if crit:
        base *= 1.5                         # Player.attack: crit multiplies the base damage only
    damage = base + 3.0                     # Sharpness V: 0.5 * 5 + 0.5, not multiplied by crit
    armor, toughness = 20.0 * armor_scale, 12.0  # full netherite (CombatRules.getDamageAfterAbsorb); armor_scale: vitality shred
    real_armor = min(max(armor - damage / (2 + toughness / 4), armor * 0.2), 20)
    damage *= 1 - real_armor / 25
    return damage * (1 - 16 / 25)           # Protection IV x 4 = 16 (getDamageAfterMagicAbsorb)


def frost_damage(frost, strength_bonus, crit):
    """Ice passive idea: a hit also does frost = this part of the hit's attack damage (before armor) as freeze
    damage (vanilla `freeze`: bypasses armor, Protection IV still takes 64 % off)."""
    base = 1 + 7 + strength_bonus
    raw = (base * 1.5 if crit else base) + 3.0
    return frost * raw * (1 - 16 / 25)


def duel(shield_strength, gem_strength, crit, use_shield=True, lifesteal=0.0, frost=0.0):
    """Time each player dies (s), or None if they don't die first. Returns the winner and the hits left."""
    hp_shield, hp_gem = HEALTH, HEALTH
    shield_ready_at = 0.0 if use_shield else float("inf")
    t = 0.0
    while True:
        # both swing at the same tick; the gem player's hit on a ready shield is blocked
        if t >= shield_ready_at:
            shield_ready_at = t + SHIELD_DOWN
        else:
            dealt = min(hit_damage(gem_strength, crit) + frost_damage(frost, gem_strength, crit), hp_shield)
            hp_shield -= dealt
            hp_gem = min(HEALTH, hp_gem + dealt * lifesteal)  # vampire passive: heal a part of the damage dealt
        hp_gem -= hit_damage(shield_strength, crit)
        if hp_shield <= 0 or hp_gem <= 0:
            if hp_shield <= 0 and hp_gem <= 0:
                return "both die", t, hp_shield, hp_gem
            return ("gem" if hp_shield <= 0 else "shield"), t, hp_shield, hp_gem
        t += SWING


def duel_chance(shield_strength, gem_strength, crit, break_chance, lifesteal=0.0, rng=None):
    """Like duel, but every hit on a raised shield is blocked and breaks it (5 s) only with break_chance
    (the user's idea: the attacker doesn't always land the axe hit). Returns the winner."""
    hp_shield, hp_gem = HEALTH, HEALTH
    shield_ready_at = 0.0
    t = 0.0
    while True:
        if t >= shield_ready_at:
            if rng.random() < break_chance:
                shield_ready_at = t + SHIELD_DOWN
        else:
            dealt = min(hit_damage(gem_strength, crit), hp_shield)
            hp_shield -= dealt
            hp_gem = min(HEALTH, hp_gem + dealt * lifesteal)
        hp_gem -= hit_damage(shield_strength, crit)
        if hp_shield <= 0 or hp_gem <= 0:
            if hp_shield <= 0 and hp_gem <= 0:
                return "tie"
            return "gem" if hp_shield <= 0 else "shield"
        t += SWING


def win_rates(break_chance, crit, s_str, g_str, lifesteal=0.0, runs=20000):
    import random
    rng = random.Random(1)
    counts = {"gem": 0, "shield": 0, "tie": 0}
    for _ in range(runs):
        counts[duel_chance(s_str, g_str, crit, break_chance, lifesteal, rng)] += 1
    return {k: v / runs for k, v in counts.items()}


SCENARIOS = [
    ("No potions: shield vs strength gem (Strength II = +6)", 0, 6),
    ("No potions: shield vs gem with +3 (Strength I)", 0, 3),
    ("No potions: shield vs gem with +2", 0, 2),
    ("Both Strength II potions, gem as now (effect: adds nothing)", 6, 6),
    ("Both Strength II potions, gem stacks +3 (like Strength I)", 6, 9),
    ("Both Strength II potions, gem stacks +2", 6, 8),
    ("Both Strength II potions, gem stacks +6 (like Strength II)", 6, 12),
    ("Shield vs NO gem at all (empty off hand), no potions", 0, 0),
]

if __name__ == "__main__":
    for crit in (False, True):
        print(f"=== {'all crits' if crit else 'no crits'} ===")
        for name, s_str, g_str in SCENARIOS:
            winner, t, hs, hg = duel(s_str, g_str, crit)
            print(f"{name}\n   hit: shield player {hit_damage(s_str, crit):.2f}, gem player {hit_damage(g_str, crit):.2f}"
                  f" -> winner {winner} at {t:.2f} s (health left: shield {max(hs, 0):.1f}, gem {max(hg, 0):.1f})")
        print()
    print("=== shield breaks only with a chance per hit (gem player's win % / shield's win % / tie %) ===")
    for chance in (1.0, 0.5, 1 / 3, 0.25):
        for label, s_str, g_str, steal in (("strength +2", 0, 2, 0.0), ("strength +2, both Str II", 6, 8, 0.0),
                                           ("vampire 15%", 0, 0, 0.15), ("vampire 15%, both Str II", 6, 6, 0.15)):
            for crit in (False, True):
                r = win_rates(chance, crit, s_str, g_str, steal)
                print(f"break chance {chance:4.0%}  {label:26} {'crits' if crit else 'no crits':8}: gem {r['gem']:4.0%}"
                      f"  shield {r['shield']:4.0%}  tie {r['tie']:4.0%}")
        print()
    print("=== ice frost: hits also do this part of their attack damage as freeze damage ===")
    for frost in (0.10, 0.15, 0.20, 0.25, 0.30, 0.40, 0.50):
        line = []
        for crit in (False, True):
            for s_str, g_str, pots in ((0, 0, "no pots"), (6, 6, "Str II")):
                winner, t, hs, hg = duel(s_str, g_str, crit, frost=frost)
                line.append(f"{pots}/{'crit' if crit else 'nocrit'}: {winner}")
        print(f"frost {frost:.0%}: " + ", ".join(line))
    print()
    print("=== vampire lifesteal (gem player heals this part of the melee damage it deals) ===")
    for steal in (0.10, 0.15, 0.20, 0.25, 0.30, 0.40):
        for crit in (False, True):
            for s_str, g_str, pots in ((0, 0, "no potions"), (6, 6, "both Strength II")):
                winner, t, hs, hg = duel(s_str, g_str, crit, lifesteal=steal)
                print(f"lifesteal {steal:.0%} {pots:17} {'crits' if crit else 'no crits':8} -> winner {winner} at {t:.2f} s"
                      f" (shield {max(hs, 0):.1f}, vampire {max(hg, 0):.1f})")
