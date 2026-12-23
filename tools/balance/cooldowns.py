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
# + Slowness IV (user's wish): movement speed -15 % per level = -60 % (ground acceleration x 0.4)
gravity_blocks = (tap_run(0.08) - tap_run(0.32, jump=0, speed=0.1 * 0.4)) * 15 + n_peak * n_j
print(f"  no jumping + Slowness IV: {tap_run(0.32, jump=0, speed=0.04):.1f} blocks/s, loses {gravity_blocks:.0f} blocks in 15 s")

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

# ---------- Strength gem primary: push the target away (like Knockback III) ----------
# LivingEntity.knockback(power): horizontal speed = power (blocks/tick), up = min(0.4, power) if on the ground.
# Old Knockback enchant: 0.5 per level -> III = 1.5. Air: drag 0.91 (horizontal), 0.98 (vertical), gravity 0.08.
PUSH = 1.5
def push_distance(power):
    x, y, vx, vy = 0.0, 0.0, power, min(0.4, power)
    for _ in range(200):
        x += vx; y += vy
        if y <= 0 and vy < 0:
            break
        vy = (vy - 0.08) * 0.98
        vx *= 0.91
    while vx > 0.003:      # sliding on the ground: block friction 0.6 x 0.91
        vx *= 0.546
        x += vx
    return x
push_blocks = push_distance(PUSH)
print(f"\nSTRENGTH PUSH power {PUSH}: target flies {push_blocks:.1f} blocks (a normal hit: {push_distance(0.4):.1f})")

# ---------- Village gem primary: Regeneration III for 5 s ----------
# Regeneration heals 1 every (50 >> amplifier) ticks: III = every 12 ticks. Healing counts like damage.
REGEN_SECONDS = 5
regen_heal = REGEN_SECONDS * 20 // (50 >> 2)
print(f"\nREGENERATION III for {REGEN_SECONDS} s: heals {regen_heal} ({regen_heal / 2:.0f} hearts)")

# ---------- Vampire gem ----------
# Passive lifesteal, measured against the strength gem's passive (Strength II, +6 attack damage):
# per crit axe hit the raw damage goes from 18 to 27 = +50 %. Armor cuts both the same way, so Strength II moves the
# health difference between two fighters by 0.5 x (damage dealt). Healing L x (damage dealt) moves it by the same
# amount at L = 50 %. But healing is wasted at full health and extra damage also ends the fight sooner (fewer hits
# back), so lifesteal is worth less per point: take half of that.
strength_bonus = ((axe + 6) * 1.5 + sharp5) / (axe * 1.5 + sharp5) - 1
LIFESTEAL = round(strength_bonus / 2, 2)
print(f"\nVAMPIRE: Strength II = +{strength_bonus:.0%} damage -> same health swing at {strength_bonus:.0%} lifesteal; "
      f"half of it (wasted healing, slower kills): {LIFESTEAL:.0%}")
# Primary: 6 damage through armor + heal 6 (Regeneration III for 4 s = 6 heals at 12 ticks) = 12 = 6 hearts.
feast = 6 + 6
# Secondary: bat form: fly 5 s; vanilla flight 10.9 blocks/s, sprint-flying 21.6 blocks/s.
bat_blocks = 21.6 * 5
print(f"VAMPIRE FEAST: {feast} health swing; BAT FORM: up to {bat_blocks:.0f} blocks in 5 s")

# ---------- Void gem primary: Levitation I + Slowness X for 3 s ----------
# The target can't walk away: loses its sprint-jumping (7.1 blocks/s) for 3 s, plus it is lifted ~2.8 blocks.
hold_blocks = tap_run(0.08) * 3 + 2.8
print(f"\nVOID HOLD 3 s: {hold_blocks:.0f} blocks of movement taken")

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

# ---------- Turtle gem ----------
# Primary: target Slowness IV for 5 s (loses movement) + you Resistance III for 5 s (60 % less damage taken).
# Damage prevented counts like healing; the attacker: netherite sword, crit + Sharpness V = 15, 1.6 hits/s.
sword_crit, sword_rate = 8 * 1.5 + 3, 1.6
TURTLE_SECONDS = 5
# Sprinting on the ground: 5.6 blocks/s, Slowness IV = -60 % -> 2.2. (This simple jump model says sprint-jumping
# ignores slowness, so take plain sprinting: the target can't outrun you on foot.)
turtle_slow_blocks = 5.6 * 0.6 * TURTLE_SECONDS
turtle_saved = 0.6 * sword_crit * sword_rate * TURTLE_SECONDS
print(f"\nTURTLE: Slowness IV {TURTLE_SECONDS} s: target sprints 5.6 -> 2.2 blocks/s, "
      f"loses {turtle_slow_blocks:.0f} blocks; Resistance III saves {turtle_saved:.0f} damage")
# Secondary: 15 s of Resistance I (20 %) + thorns 4 damage on every melee hit taken (max: sword, 1.6 hits/s).
SHELL_SECONDS, THORNS = 15, 4
shell_hits = sword_rate * SHELL_SECONDS
shell_value = shell_hits * THORNS + 0.2 * sword_crit * shell_hits
print(f"TURTLE SHELL {SHELL_SECONDS} s: {shell_hits:.0f} hits x {THORNS} thorns + Resistance I saves "
      f"{0.2 * sword_crit * shell_hits:.0f} = {shell_value:.0f} damage")

# ---------- Heart gem ----------
# Primary: target's max health -4 for 15 s (at full health that's 4 damage they can't heal back) = 2 hearts.
# Secondary: +5 full hearts for 30 s = 10 healing.
heart_steal, heart_boost = 4, 10
print(f"\nHEART: steal {heart_steal} max health for 15 s; boost +{heart_boost} full health for 30 s")

# ---------- Archer gem ----------
# Arrow rain: 15 arrows over 2 s, falling 12 blocks (speed ~2 blocks/tick at the ground: ceil(2 x 2) = 4 damage).
# Hit immunity (0.5 s) lets at most 4 of them hurt one target in 2 s.
rain_dmg = 4 * 4
print(f"\nARCHER RAIN: at most {rain_dmg} damage on one target")

SEC_PER_HEART, SEC_PER_BLOCK = 1.0, 0.5
print(f"\nCOOLDOWNS: {SEC_PER_HEART} s per heart (2 damage), {SEC_PER_BLOCK} s per block")
rows = [
    ("Strength (push, Knockback III)", push_blocks * SEC_PER_BLOCK, "movement"),
    ("Strength sec. (super attack)", axe_hit / 2 * SEC_PER_HEART, "damage"),
    ("Speed (Haste V axe, 15 s)", speed_dmg / 2 * SEC_PER_HEART, "damage"),
    ("Fire (fireball)", fire_dmg / 2 * SEC_PER_HEART, "damage"),
    ("Vampire (feast 6 + heal 6)", feast / 2 * SEC_PER_HEART, "damage + healing"),
    ("Vampire sec. (bat form, 5 s)", bat_blocks * SEC_PER_BLOCK, "movement"),
    ("Void (levitate + Slowness X, 3 s)", hold_blocks * SEC_PER_BLOCK, "movement"),
    ("Village (Regeneration III)", regen_heal / 2 * SEC_PER_HEART, "healing"),
    ("Buff (dash + hit)", dash_blocks * SEC_PER_BLOCK + dash_hit_dmg / 2 * SEC_PER_HEART, "movement + damage"),
    ("Turtle (Slowness IV + Resistance III)", turtle_slow_blocks * SEC_PER_BLOCK + turtle_saved / 2 * SEC_PER_HEART, "movement + damage saved"),
    ("Turtle sec. (thorns + Resistance I)", shell_value / 2 * SEC_PER_HEART, "damage + damage saved"),
    ("Heart (steal 2 hearts)", heart_steal / 2 * SEC_PER_HEART, "damage"),
    ("Heart sec. (+5 full hearts)", heart_boost / 2 * SEC_PER_HEART, "healing"),
    ("Archer (arrow rain)", rain_dmg / 2 * SEC_PER_HEART, "damage"),
    ("Gravity (4x + Slowness IV, 15 s)", gravity_blocks * SEC_PER_BLOCK, "movement"),
]
for name, cd, kind in rows:
    print(f"  {name:30} {cd:6.1f} s   ({kind})")
