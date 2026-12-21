import math

# ---------- Gravity gem: how much movement the target loses in 15 s ----------
def run(gravity, ticks=300, jump_power=0.42):
    """Sprint-jump forward holding space; player physics per tick (vanilla)."""
    x = y = vx = vy = 0.0
    on_ground, delay, peak, jumps = True, 0, 0.0, 0
    for _ in range(ticks):
        if delay > 0:
            delay -= 1
        if on_ground and delay == 0:          # jump
            vy = jump_power; vx += 0.2; delay = 10; on_ground = False; jumps += 1
        accel = 0.13 if on_ground else 0.026  # sprint: ground 0.1*1.3, air 0.02*1.3
        vx += accel
        x += vx; y += vy
        peak = max(peak, y)
        if y <= 0 and not on_ground:
            y, vy, on_ground = 0.0, 0.0, True
        if not on_ground:
            vy = (vy - gravity) * 0.98
        vx *= 0.546 if on_ground else 0.91
    return x, peak, jumps

print("GRAVITY GEM: target sprint-jumping for 15 s")
n_x, n_peak, n_j = run(0.08)
h_x, h_peak, h_j = run(0.32)
print(f"  normal gravity : {n_x:5.1f} blocks forward, jumps {n_peak:.2f} high")
print(f"  4x gravity     : {h_x:5.1f} blocks forward, jumps {h_peak:.2f} high (can't jump onto a block)")
print(f"  lost forward movement: {abs(h_x - n_x):.1f} blocks")
lost_up = (n_peak - h_peak) * n_j
print(f"  lost height: {n_peak - h_peak:.2f} per jump x {n_j} jumps = {lost_up:.1f} blocks of climbing")
gravity_blocks = abs(h_x - n_x)

# ---------- Speed gem: Haste V on a netherite axe for 10 s ----------
axe = 10.0            # netherite axe 1 + 4 + 5
sharp5 = 3.0
hit = axe * 1.5 + sharp5          # crit + sharpness V
normal_rate, haste_rate = 1.0, 1.0 * 1.5   # attacks per second; haste V = +50 % attack speed
extra_hits = (haste_rate - normal_rate) * 10
print(f"\nSPEED GEM: Haste V with a netherite axe for 10 s")
print(f"  axe attack speed {normal_rate}/s -> {haste_rate}/s (netherite sword is 1.6/s)")
print(f"  best hit {hit:.0f} (crit + Sharpness V); {extra_hits:.0f} extra hits in 10 s = +{extra_hits*hit:.0f} damage")
speed_dmg = extra_hits * hit

# ---------- Strength gem with an axe instead of a sword ----------
sword_hit = (8 + 6) * 1.5 + 3
axe_hit = (10 + 6) * 1.5 + 3
print(f"\nSUPER ATTACK extra damage: sword +{sword_hit:.0f}, axe +{axe_hit:.0f} (Strength II from the gem, crit, Sharpness V)")

# ---------- Dash ----------
dash_blocks = 17.6
fire_dmg = 162

print("\nCOOLDOWNS: 1.5 s per heart (2 damage), 0.75 s per block")
rows = [
    ("Strength (super attack, axe)", axe_hit / 2 * 1.5, "damage"),
    ("Speed (Haste V axe, 10 s)", speed_dmg / 2 * 1.5, "damage"),
    ("Fire (fireball)", fire_dmg / 2 * 1.5, "damage"),
    ("Buff (dash)", dash_blocks * 0.75, "movement"),
    ("Gravity (4x, 15 s)", gravity_blocks * 0.75, "movement"),
]
for name, cd, kind in rows:
    print(f"  {name:30} {cd:6.1f} s   ({kind})")
