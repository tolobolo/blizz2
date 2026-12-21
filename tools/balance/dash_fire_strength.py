import math

# ---------- Buff gem dash: Minecraft player physics, flat ground ----------
def dash(pitch_deg, speed=2.0, gravity=0.08):
    p = math.radians(pitch_deg)            # positive = looking up
    vx, vy = speed * math.cos(p), max(speed * math.sin(p), 0.3)
    x = y = 0.0; t = 0
    while True:
        x += vx; y += vy; t += 1
        if y <= 0 and t > 1:
            # on ground: slide with ground friction until stopped
            while vx > 0.003:
                vx *= 0.546; x += vx
            return x, t
        vy = (vy - gravity) * 0.98
        vx *= 0.91
print("DASH (speed 2.0)")
for pitch in (0, 10, 20, 30, 45):
    d, t = dash(pitch)
    print(f"  look {pitch:>2} deg up: {d:5.1f} blocks, {t/20:.1f}s in the air")

# ---------- Explosion damage (vanilla formula) ----------
def explosion(power, dist, exposure=1.0):
    dr = power * 2
    pw = (1 - dist / dr) * exposure
    return 0 if pw <= 0 else (pw * pw + pw) / 2 * 7 * dr + 1
print("\nFIREBALL (power 11.5), damage before armor")
for d in (0, 2, 4, 6, 8, 12, 16):
    print(f"  {d:>2} blocks away: {explosion(11.5, d):6.1f}")

# ---------- Strength super attack: extra damage of the doubled hit ----------
sword = 8          # netherite sword
sharp5 = 3         # sharpness V
strength2 = 6      # the gem's own off-hand Strength II
crit = (sword + strength2) * 1.5
hit = crit + sharp5
print(f"\nSUPER ATTACK: best normal hit (netherite sword, Sharpness V, Strength II, crit) = {hit:.0f}, doubled adds +{hit:.0f}")
