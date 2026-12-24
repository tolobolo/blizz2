"""Duel: player with a shield vs player with a gem passive (no shield), vanilla 26.4.1 formulas.

Both: full netherite with Protection IV, netherite sword with Sharpness V, 20 health, no healing,
swing every 0.625 s (sword attack speed 1.6), both start at the same time.
Shield model (the user's): the shield blocks one hit, then it is gone for 5 s (an axe hit disables it), and so on.
Run: python3 -I tools/balance/shield_duel.py
"""

SWING = 0.625          # s between full-strength sword hits
SHIELD_DOWN = 5.0      # s an axe disables a shield
HEALTH = 20.0


def hit_damage(strength_bonus, crit):
    base = 1 + 7 + strength_bonus           # player 1 + netherite sword 7 + strength
    if crit:
        base *= 1.5                         # Player.attack: crit multiplies the base damage only
    damage = base + 3.0                     # Sharpness V: 0.5 * 5 + 0.5, not multiplied by crit
    armor, toughness = 20.0, 12.0           # full netherite (CombatRules.getDamageAfterAbsorb)
    real_armor = min(max(armor - damage / (2 + toughness / 4), armor * 0.2), 20)
    damage *= 1 - real_armor / 25
    return damage * (1 - 16 / 25)           # Protection IV x 4 = 16 (getDamageAfterMagicAbsorb)


def duel(shield_strength, gem_strength, crit, use_shield=True):
    """Time each player dies (s), or None if they don't die first. Returns the winner and the hits left."""
    hp_shield, hp_gem = HEALTH, HEALTH
    shield_ready_at = 0.0 if use_shield else float("inf")
    t = 0.0
    while True:
        # both swing at the same tick; the gem player's hit on a ready shield is blocked
        if t >= shield_ready_at:
            shield_ready_at = t + SHIELD_DOWN
        else:
            hp_shield -= hit_damage(gem_strength, crit)
        hp_gem -= hit_damage(shield_strength, crit)
        if hp_shield <= 0 or hp_gem <= 0:
            if hp_shield <= 0 and hp_gem <= 0:
                return "both die", t, hp_shield, hp_gem
            return ("gem" if hp_shield <= 0 else "shield"), t, hp_shield, hp_gem
        t += SWING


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
