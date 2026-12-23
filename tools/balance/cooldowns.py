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

# Tapping jump: vanilla's 10-tick jump delay only applies while jump is HELD, so tapping jumps on every landing.
# With 4x gravity you land after ~3 ticks and get the sprint-jump boost (+0.2) far more often: faster than normal.
# Slowness doesn't fix it (the boost ignores speed); jump strength 0 while heavy does.
def tap_run(g, jump=0.42, speed=0.1, ticks=300):
    x = y = vx = vy = 0.0
    ground = True
    for _ in range(ticks):
        if ground and jump > 1e-5:
            vy = jump; vx += 0.2; ground = False
        vx += speed * 1.3 if ground else 0.026
        x += vx; y += vy
        if y <= 0 and not ground:
            y, vy, ground = 0.0, 0.0, True
        if not ground:
            vy = (vy - g) * 0.98
        vx *= 0.546 if ground else 0.91
    return x / ticks * 20
print("  tap-jumping speed: normal %.1f, 4x gravity %.1f, 4x + Slowness IV %.1f, 4x + no jump %.1f blocks/s"
      % (tap_run(0.08), tap_run(0.32), tap_run(0.32, speed=0.04), tap_run(0.32, jump=0)))
gravity_blocks = (tap_run(0.08) - tap_run(0.32, jump=0)) * 15 + n_peak * n_j   # forward lost + all climbing lost
print(f"  with no jumping: loses {gravity_blocks:.0f} blocks of movement in 15 s")

# ---------- Speed gem: Haste V on a netherite axe for 15 s ----------
axe = 10.0            # netherite axe 1 + 4 + 5
sharp5 = 3.0
hit = axe * 1.5 + sharp5          # crit + sharpness V
normal_rate, haste_rate = 1.0, 1.0 * 1.5   # attacks per second; haste V = +50 % attack speed
HASTE_SECONDS = 15
extra_hits = (haste_rate - normal_rate) * HASTE_SECONDS
print(f"\nSPEED GEM: Haste V with a netherite axe for {HASTE_SECONDS} s")
print(f"  axe attack speed {normal_rate}/s -> {haste_rate}/s (netherite sword is 1.6/s)")
print(f"  best hit {hit:.0f} (crit + Sharpness V); {extra_hits:.0f} extra hits in {HASTE_SECONDS} s = +{extra_hits*hit:.0f} damage")
speed_dmg = extra_hits * hit

# ---------- Strength gem with an axe instead of a sword ----------
sword_hit = (8 + 6) * 1.5 + 3
axe_hit = (10 + 6) * 1.5 + 3
print(f"\nSUPER ATTACK extra damage: sword +{sword_hit:.0f}, axe +{axe_hit:.0f} (Strength II from the gem, crit, Sharpness V)")

# ---------- Strength gem primary: Weakness II on the target for 15 s ----------
# Weakness: -4 attack damage per level (MobEffects.WEAKNESS), so II = -8. Crits multiply it, Sharpness is added after.
# Same attacker as the speed gem: netherite axe, 1 hit/s, every hit a crit.
WEAK_SECONDS = 15
weak_per_hit = min(8, axe) * 1.5
weak_dmg = weak_per_hit * normal_rate * WEAK_SECONDS
print(f"\nWEAKNESS II for {WEAK_SECONDS} s: -{weak_per_hit:.0f} per crit axe hit x {normal_rate * WEAK_SECONDS:.0f} hits = {weak_dmg:.0f} damage prevented")

# ---------- Dash ----------
dash_blocks = 17.6

# ---------- Buff dash hit: spear formula at the dash speed ----------
# Netherite spear: damage = 1 (player base) + floor(relative speed in blocks/s * 1.2), needs >= 4.6 blocks/s.
# Dash: 2.0 blocks/tick = 40 blocks/s, air drag 0.91 per tick. Capped so a dash can't one-shot.
DASH_HIT_CAP = 20
print("\nBUFF DASH HIT (target standing still, netherite spear formula, cap %d):" % DASH_HIT_CAP)
v, dist = 2.0, 0.0
for tick in range(15):
    bps = v * 20
    raw = 1 + math.floor(bps * 1.2) if bps >= 4.6 else 0
    print(f"  tick {tick:2}: {dist:5.1f} blocks out, {bps:4.1f} blocks/s -> spear {raw:3} dmg, gem {min(raw, DASH_HIT_CAP):2}")
    dist += v
    v *= 0.91
dash_hit_dmg = DASH_HIT_CAP
fire_dmg = 162

SEC_PER_HEART, SEC_PER_BLOCK = 1.0, 0.5
print(f"\nCOOLDOWNS: {SEC_PER_HEART} s per heart (2 damage), {SEC_PER_BLOCK} s per block")
rows = [
    ("Strength (Weakness II, 15 s)", weak_dmg / 2 * SEC_PER_HEART, "damage prevented"),
    ("Strength sec. (super attack)", axe_hit / 2 * SEC_PER_HEART, "damage"),
    ("Speed (Haste V axe, 15 s)", speed_dmg / 2 * SEC_PER_HEART, "damage"),
    ("Fire (fireball)", fire_dmg / 2 * SEC_PER_HEART, "damage"),
    ("Buff (dash + hit)", dash_blocks * SEC_PER_BLOCK + dash_hit_dmg / 2 * SEC_PER_HEART, "movement + damage"),
    ("Gravity (4x, 15 s)", gravity_blocks * SEC_PER_BLOCK, "movement"),
]
for name, cd, kind in rows:
    print(f"  {name:30} {cd:6.1f} s   ({kind})")
