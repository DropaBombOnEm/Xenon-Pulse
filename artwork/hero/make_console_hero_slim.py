import numpy as np
from PIL import Image, ImageDraw, ImageFilter
import math, random

S = 2                      # supersample
W, H = 1376 * S, 768 * S
random.seed(7); np.random.seed(7)

def lerp(a, b, t): return a + (b - a) * t

def grad_img(size, top, bottom, left=None, right=None):
    """RGB gradient, vertical top->bottom, optionally modulated left->right."""
    w, h = size
    y = np.linspace(0, 1, h)[:, None, None]
    t = np.array(top, float)[None, None, :]; b = np.array(bottom, float)[None, None, :]
    img = t + (b - t) * y
    img = np.repeat(img, w, axis=1)
    if left is not None:
        x = np.linspace(0, 1, w)[None, :, None]
        l = np.array(left, float)[None, None, :]; r = np.array(right, float)[None, None, :]
        img = img + (l + (r - l) * x)
    return np.clip(img, 0, 255)

def polygon_mask(pts, blur=0):
    m = Image.new("L", (W, H), 0)
    ImageDraw.Draw(m).polygon([(x * S, y * S) for x, y in pts], fill=255)
    if blur: m = m.filter(ImageFilter.GaussianBlur(blur * S))
    return m

def rounded_poly(pts, r, steps=10):
    """Round the corners of a convex polygon."""
    n = len(pts); out = []
    for i in range(n):
        p0 = np.array(pts[i - 1], float); p1 = np.array(pts[i], float); p2 = np.array(pts[(i + 1) % n], float)
        v1 = p0 - p1; v2 = p2 - p1
        l1 = np.linalg.norm(v1); l2 = np.linalg.norm(v2)
        rr = min(r, l1 / 2, l2 / 2)
        a = p1 + v1 / l1 * rr; b = p1 + v2 / l2 * rr
        for k in range(steps + 1):
            t = k / steps
            out.append(tuple((1 - t) ** 2 * a + 2 * (1 - t) * t * p1 + t ** 2 * b))
    return out

canvas = np.zeros((H, W, 3), float)

# ---------- background: deep blue-black with soft vignette ----------
yy, xx = np.mgrid[0:H, 0:W]
cx0, cy0 = W * 0.5, H * 0.46
d = np.sqrt(((xx - cx0) / (W * 0.62)) ** 2 + ((yy - cy0) / (H * 0.75)) ** 2)
bg = np.stack([8 + 10 * np.clip(1 - d, 0, 1), 14 + 24 * np.clip(1 - d, 0, 1), 20 + 34 * np.clip(1 - d, 0, 1)], -1)
canvas[:] = bg

def add_layer(color_arr, mask, strength=1.0):
    global canvas
    a = (np.asarray(mask, float) / 255.0)[:, :, None] * strength
    canvas = canvas * (1 - a) + color_arr * a

def add_glow(img_l, color, strength=1.0):
    """Additive glow from an L image."""
    global canvas
    a = (np.asarray(img_l, float) / 255.0)[:, :, None] * strength
    canvas = canvas + a * np.array(color, float)[None, None, :]

# ---------- futuristic backdrop: horizon grid + HUD arcs + data line ----------
horizon = int(H * 0.535)
grid = Image.new("L", (W, H), 0); gd = ImageDraw.Draw(grid)
vx = W / 2
for i in range(-34, 35):             # lines converging to vanishing point
    x_bottom = vx + i * 150 * S
    gd.line([(vx + i * 14 * S, horizon), (x_bottom, H)], fill=150, width=2)
y = horizon; step = 6 * S
k = 0
while y < H:                          # horizontal lines, spacing grows towards viewer
    gd.line([(0, y), (W, y)], fill=int(170 - min(120, k * 5)), width=2)
    step *= 1.23; y += step; k += 1
grid_fade = np.clip((np.mgrid[0:H, 0:W][0] - horizon) / (H * 0.12), 0, 1) * np.clip(1.15 - np.abs(xx - W / 2) / (W * 0.62), 0, 1)
g = np.asarray(grid.filter(ImageFilter.GaussianBlur(0.6 * S)), float) * grid_fade
add_glow(Image.fromarray(g.astype(np.uint8)), (30, 190, 170), 0.9)
add_glow(Image.fromarray(g.astype(np.uint8)).filter(ImageFilter.GaussianBlur(5 * S)), (20, 160, 150), 0.9)

# horizon glow band
band = np.exp(-((yy - horizon) / (H * 0.025)) ** 2) * np.clip(1.2 - np.abs(xx - W / 2) / (W * 0.55), 0, 1)
canvas += band[:, :, None] * np.array([20, 150, 140])[None, None, :] * 0.8

# HUD rings behind the console
rings = Image.new("L", (W, H), 0); rd = ImageDraw.Draw(rings)
ccx, ccy = W // 2, int(H * 0.335)
for r, wd, a0, a1, val in [(330, 3, 200, 340, 200), (350, 2, 20, 120, 150), (410, 2, 150, 260, 120), (455, 3, 300, 395, 170), (300, 2, 100, 190, 140)]:
    rd.arc([ccx - r * S, ccy - r * S * 0.62, ccx + r * S, ccy + r * S * 0.62], a0, a1, fill=val, width=wd * S)
add_glow(rings.filter(ImageFilter.GaussianBlur(0.8 * S)), (40, 200, 190), 0.75)
add_glow(rings.filter(ImageFilter.GaussianBlur(7 * S)), (30, 170, 170), 0.8)

# data waveform (nod to the old hero's pulse line), thin, upper left to right
wave = Image.new("L", (W, H), 0); wd_ = ImageDraw.Draw(wave)
pts = []
for xi in range(0, 1376 + 1, 4):
    yv = 112 + 26 * math.sin(xi / 70.0) * math.exp(-((xi - 688) / 520.0) ** 2) + (46 if 880 < xi < 910 else 0) * -1 * math.sin((xi - 880) / 30 * math.pi)
    pts.append((xi * S, yv * S))
wd_.line(pts, fill=200, width=2 * S)
fade_x = np.clip(1.1 - np.abs(xx - W / 2) / (W * 0.55), 0, 1) ** 1.4
wv = np.asarray(wave.filter(ImageFilter.GaussianBlur(0.8 * S)), float) * fade_x
add_glow(Image.fromarray(wv.astype(np.uint8)), (60, 210, 230), 0.55)
add_glow(Image.fromarray(wv.astype(np.uint8)).filter(ImageFilter.GaussianBlur(6 * S)), (40, 170, 220), 0.9)

# floating particles
parts = Image.new("L", (W, H), 0); pd = ImageDraw.Draw(parts)
for _ in range(110):
    px = random.uniform(0, 1376); py = random.uniform(40, 560); r = random.choice([1, 1, 1.5, 2])
    pd.ellipse([(px - r) * S, (py - r) * S, (px + r) * S, (py + r) * S], fill=random.randint(90, 230))
add_glow(parts.filter(ImageFilter.GaussianBlur(0.7 * S)), (120, 255, 230), 0.8)

# ---------- floor reflection plane under console ----------
floor_y = 410
fl = polygon_mask([(0, floor_y), (1376, floor_y), (1376, 768), (0, 768)])
fl_col = grad_img((W, H), (14, 22, 28), (4, 7, 10))
add_layer(fl_col, fl, 0.55)

# ---------- the console: Xbox 360 S (Slim) ----------
# Perspective: slightly above, front-on. Real proportions: ~264 x 264 x 75 mm body with a raised rear section on the right.
fx0, fx1 = 330, 1046           # front face left/right
fy0, fy1 = 306, 414            # front face top/bottom
bx0, bx1 = 392, 984            # back edge left/right (top face)
by = 190                       # back edge y of the top face
body_depth_shift = 0

# soft contact shadow + neon underglow on the floor
sh = Image.new("L", (W, H), 0); sd = ImageDraw.Draw(sh)
sd.ellipse([(fx0 - 30) * S, (fy1 - 14) * S, (fx1 + 30) * S, (fy1 + 52) * S], fill=235)
sh = sh.filter(ImageFilter.GaussianBlur(16 * S))
add_layer(np.zeros((H, W, 3)), sh, 0.9)
ug = Image.new("L", (W, H), 0); ugd = ImageDraw.Draw(ug)
ugd.ellipse([(fx0 + 10) * S, (fy1 - 4) * S, (fx1 - 10) * S, (fy1 + 22) * S], fill=170)
add_glow(ug.filter(ImageFilter.GaussianBlur(20 * S)), (40, 230, 150), 0.55)

# reflection (mirrored faint copy) is added after the body is composed; draw body to a separate buffer
body_buf_canvas = canvas.copy()

def poly(pts, r=0): return rounded_poly(pts, r) if r else pts

# --- top face (matte slab, slightly lighter on the left, glossy sweep) ---
top_pts = [(bx0, by), (bx1, by), (fx1, fy0), (fx0, fy0)]
m_top = polygon_mask(poly(top_pts, 14))
top_col = grad_img((W, H), (20, 25, 30), (44, 52, 60), left=(10, 10, 10), right=(-6, -6, -6))
add_layer(top_col, m_top)

# raised rear section on the right half (the 360 S "step" that houses the drive bay)
step_pts = [(700, by + 6), (bx1 - 12, by + 6), (fx1 - 52, fy0 - 52), (736, fy0 - 52)]
m_step = polygon_mask(poly(step_pts, 10))
step_col = grad_img((W, H), (22, 27, 33), (10, 12, 15), left=(4, 4, 4), right=(2, 2, 2))
add_layer(step_col, m_step)
step_side = polygon_mask([(736, fy0 - 52), (fx1 - 52, fy0 - 52), (fx1 - 52, fy0 - 40), (736, fy0 - 40)])
add_layer(grad_img((W, H), (40, 48, 56), (14, 18, 22)), step_side)

# glossy diagonal highlight sweep on the top face
sweep = Image.new("L", (W, H), 0); sw = ImageDraw.Draw(sweep)
sw.polygon([(s * x, s * y) for x, y in [(430, by + 4), (560, by + 4), (470, fy0 - 2), (356, fy0 - 2)] for s in [S]], fill=95)
sweep = sweep.filter(ImageFilter.GaussianBlur(6 * S))
sweep_arr = np.asarray(sweep, float) * (np.asarray(m_top, float) / 255.0)
add_glow(Image.fromarray(sweep_arr.astype(np.uint8)), (190, 215, 235), 0.55)

# vent slots across the rear of the step
vents = Image.new("L", (W, H), 0); vd = ImageDraw.Draw(vents)
for i in range(16):
    t = i / 15
    xa = lerp(758, 944, t); xb = lerp(750, 960, t)
    vd.line([(xa * S, (by + 22) * S), (lerp(xa, xb, 0.9) * S, (by + 40) * S)], fill=255, width=3 * S)
add_layer(np.zeros((H, W, 3)) + np.array([3, 5, 7]), vents, 0.85)
vt = np.asarray(vents.filter(ImageFilter.GaussianBlur(1.2 * S)), float) * 0.25
add_glow(Image.fromarray(vt.astype(np.uint8)), (30, 140, 130), 0.5)

# rim light along the top front edge (futuristic cyan) and left/right edges
edge = Image.new("L", (W, H), 0); ed = ImageDraw.Draw(edge)
ed.line([(fx0 * S + 8, fy0 * S), (fx1 * S - 8, fy0 * S)], fill=255, width=2 * S)
ed.line([(fx0 * S, fy0 * S), (bx0 * S, by * S)], fill=160, width=2 * S)
ed.line([(fx1 * S, fy0 * S), (bx1 * S, by * S)], fill=160, width=2 * S)
add_glow(edge.filter(ImageFilter.GaussianBlur(1 * S)), (90, 225, 235), 0.9)
add_glow(edge.filter(ImageFilter.GaussianBlur(7 * S)), (50, 190, 215), 0.7)

# --- front face (glossy black, vertical gradient, subtle side shading) ---
front_pts = [(fx0, fy0), (fx1, fy0), (fx1 + 2, fy1), (fx0 - 2, fy1)]
m_front = polygon_mask(poly(front_pts, 12))
front_col = grad_img((W, H), (34, 40, 46), (7, 9, 12), left=(10, 10, 10), right=(-8, -8, -8))
add_layer(front_col, m_front)
# glossy reflection on the front panel
refl = Image.new("L", (W, H), 0); rf = ImageDraw.Draw(refl)
rf.polygon([(s * x, s * y) for x, y in [(fx0 + 18, fy0 + 6), (fx0 + 300, fy0 + 6), (fx0 + 230, fy0 + 40), (fx0 + 18, fy0 + 40)] for s in [S]], fill=70)
refl = refl.filter(ImageFilter.GaussianBlur(5 * S))
add_glow(Image.fromarray((np.asarray(refl, float) * (np.asarray(m_front, float) / 255)).astype(np.uint8)), (170, 205, 230), 0.5)

# bottom foot line
foot = Image.new("L", (W, H), 0); ImageDraw.Draw(foot).line([((fx0 + 20) * S, (fy1 + 2) * S), ((fx1 - 20) * S, (fy1 + 2) * S)], fill=255, width=2 * S)
add_glow(foot.filter(ImageFilter.GaussianBlur(2 * S)), (30, 210, 140), 0.45)

# disc tray slot (left of front), eject button
slot = polygon_mask(rounded_poly([(fx0 + 64, fy0 + 38), (fx0 + 330, fy0 + 38), (fx0 + 330, fy0 + 46), (fx0 + 64, fy0 + 46)], 3))
add_layer(np.zeros((H, W, 3)) + np.array([0, 0, 0]), slot, 0.95)
slot_edge = Image.new("L", (W, H), 0); ImageDraw.Draw(slot_edge).line([((fx0 + 64) * S, (fy0 + 47) * S), ((fx0 + 330) * S, (fy0 + 47) * S)], fill=255, width=S)
add_glow(slot_edge.filter(ImageFilter.GaussianBlur(0.7 * S)), (120, 150, 170), 0.55)
eject = Image.new("L", (W, H), 0); ImageDraw.Draw(eject).ellipse([(fx0 + 350) * S, (fy0 + 36) * S, (fx0 + 364) * S, (fy0 + 50) * S], fill=255)
add_layer(np.zeros((H, W, 3)) + np.array([20, 26, 32]), eject, 0.9)
add_glow(eject.filter(ImageFilter.GaussianBlur(3 * S)), (60, 200, 220), 0.25)

# power button: glowing ring with the sphere dot (right of the front panel)
pcx, pcy = fx1 - 118, fy0 + 52
ring = Image.new("L", (W, H), 0); rg = ImageDraw.Draw(ring)
rg.ellipse([(pcx - 24) * S, (pcy - 24) * S, (pcx + 24) * S, (pcy + 24) * S], outline=255, width=4 * S)
add_glow(ring.filter(ImageFilter.GaussianBlur(0.8 * S)), (110, 255, 160), 1.0)
add_glow(ring.filter(ImageFilter.GaussianBlur(10 * S)), (40, 255, 120), 1.5)
add_glow(ring.filter(ImageFilter.GaussianBlur(26 * S)), (30, 220, 110), 1.2)
inner = Image.new("L", (W, H), 0); ImageDraw.Draw(inner).ellipse([(pcx - 8) * S, (pcy - 8) * S, (pcx + 8) * S, (pcy + 8) * S], fill=255)
add_glow(inner.filter(ImageFilter.GaussianBlur(3 * S)), (80, 255, 150), 0.9)
add_glow(inner.filter(ImageFilter.GaussianBlur(1 * S)), (140, 255, 190), 0.5)

# small status LEDs and USB/sync slits on the right of the front
for i, xo in enumerate([fx1 - 56, fx1 - 40]):
    led = Image.new("L", (W, H), 0); ImageDraw.Draw(led).ellipse([(xo - 2) * S, (fy0 + 70) * S, (xo + 2) * S, (fy0 + 74) * S], fill=255)
    add_glow(led.filter(ImageFilter.GaussianBlur(1.2 * S)), (80, 220, 255) if i else (100, 255, 160), 1.2)

# ---------- reflection on the floor ----------
refl_buf = canvas[int(fy0 * S):int(fy1 * S), int(fx0 * S) - 20:int(fx1 * S) + 20, :]
rh = refl_buf.shape[0]
mirror = refl_buf[::-1, :, :]
fade = np.linspace(0.28, 0.0, rh)[:, None, None]
y0 = int(fy1 * S) + 4 * S
ry1 = min(H, y0 + rh)
canvas[y0:ry1, int(fx0 * S) - 20:int(fx1 * S) + 20, :] = canvas[y0:ry1, int(fx0 * S) - 20:int(fx1 * S) + 20, :] * (1 - fade[: ry1 - y0]) + mirror[: ry1 - y0] * fade[: ry1 - y0] + 0

# ---------- overall bloom + grade ----------
bright = np.clip(canvas - 150, 0, 255)
bl = Image.fromarray(bright.astype(np.uint8)).filter(ImageFilter.GaussianBlur(14 * S))
canvas += np.asarray(bl, float) * 0.55

# vignette
v = np.clip(1 - (((xx - W / 2) / (W * 0.72)) ** 2 + ((yy - H / 2) / (H * 0.85)) ** 2) * 0.9, 0.25, 1)
canvas *= v[:, :, None]

# film grain
canvas += np.random.normal(0, 2.0, canvas.shape)
img = Image.fromarray(np.clip(canvas, 0, 255).astype(np.uint8)).resize((1376, 768), Image.LANCZOS)
img.save("hero_new.png")
img.convert("RGB").save("hero_new.jpg", quality=92, optimize=True, subsampling=0)
print("ok")
