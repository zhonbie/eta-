#!/usr/bin/env python3
"""Animate the supplied Baize cutout using Pillow. Pass the transparent PNG as input."""
import argparse
import json
import math
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

WIDTH, HEIGHT = 324, 512
COLS = 4

# (frame count, milliseconds per frame, loop)
ACTIONS = {
    "idle": (12, 210, True), "thinking": (8, 170, True),
    "working": (8, 130, True), "working2": (8, 100, True),
    "juggling": (8, 120, True), "juggling2": (8, 90, True),
    "done": (10, 100, False), "cheer2": (10, 120, False),
    "error": (8, 135, False), "notification": (8, 150, True),
    "sweeping": (8, 130, True), "carrying": (8, 145, True),
    "sleep": (8, 240, True), "waking": (8, 145, False),
    "walk": (8, 115, True), "gaze": (8, 150, False),
    "blink": (8, 120, False), "stretch": (8, 155, False),
    "tap": (8, 110, False), "praise": (8, 130, False),
    "tickle": (8, 105, False), "tickle2": (8, 110, False),
    "annoyed": (8, 115, False), "drag": (8, 115, True),
}

STATES = dict(idle="idle", thinking="thinking", working="working", juggling="juggling",
              attention="done", error="error", notification="notification", sweeping="sweeping",
              carrying="carrying", sleeping="sleep", waking="waking", roam="walk")
GOLD = (167, 129, 68)
JADE = (91, 127, 123)
INK = (95, 101, 119)
CREAM = (255, 246, 209)


def prepare(source):
    raw = Image.open(source).convert("RGBA")
    if raw.getchannel("A").getextrema() != (0, 255):
        raise ValueError("Supply the transparent cutout of the reference illustration")
    # Coordinates below follow the 930×1560 cutout, including its transparent margins.
    raw = raw.resize((278, 466), Image.Resampling.LANCZOS)
    base = Image.new("RGBA", (WIDTH, HEIGHT))
    base.paste(raw, (23, 26))
    return base


def close_eyes(base):
    """Make a closed-eye cel with color sampled from the original cheek and eyelids."""
    patch = Image.new("RGBA", base.size)
    draw = ImageDraw.Draw(patch)
    for (x, y, angle, skin_x) in ((154, 103, 0.15, 156), (172, 101, -0.25, 171)):
        skin = base.getpixel((skin_x, y + 5))[:3]
        draw.polygon([(x-5, y-1-angle*5), (x+5, y-1+angle*5), (x+5, y+3+angle*5),
                      (x-5, y+3-angle*5)], fill=(*skin, 255))
    patched = Image.alpha_composite(base, patch.filter(ImageFilter.GaussianBlur(0.7)))
    lashes = ImageDraw.Draw(patched)
    for x, y, slope in ((154, 103, 0.15), (172, 101, -0.25)):
        lashes.line([(x-4, y-slope*4), (x-1, y+1), (x+2, y+1.4), (x+4, y+slope*4)],
                     fill=(107, 91, 86, 225), width=1)
    return patched


def sparkle(draw, x, y, r, color, opacity):
    draw.polygon([(x-r,y), (x-r*.26,y-r*.28), (x,y-r*1.4), (x+r*.22,y-r*.28),
                  (x+r,y), (x+r*.22,y+r*.28), (x,y+r*1.4), (x-r*.26,y+r*.28)],
                 fill=(*color, opacity))
    if r >= 3:
        draw.ellipse((x-1,y-1,x+1,y+1), fill=(*CREAM, opacity))


def effects(action, t, wave, pulse):
    layer = Image.new("RGBA", (WIDTH, HEIGHT))
    d = ImageDraw.Draw(layer)
    if action in {"working", "working2", "juggling", "juggling2", "sweeping", "carrying"}:
        qty = 5 if action.endswith("2") else 3
        if action.startswith("working"):
            for i in range(qty):
                f = (t+i/qty) % 1
                sparkle(d, 89-32*f, 161-35*f, 2.5+3*math.sin(math.pi*f), GOLD, int(255*math.sin(math.pi*f)))
        elif action.startswith("juggling"):
            for i in range(qty):
                a = (t+i/qty)*2*math.pi
                sparkle(d, 234+32*math.cos(a), 142+29*math.sin(a), 5, JADE if i%2 else GOLD, 225)
        elif action == "sweeping":
            for i in range(qty):
                f = (t+i/qty)%1
                sparkle(d, 52+245*f, 449-22*math.sin(math.pi*f), 2+4*f, GOLD, int(240*math.sin(math.pi*f)))
        else:
            y = 145+4*wave
            d.polygon([(244,y-9),(253,y),(244,y+9),(235,y)], fill=(*JADE,215), outline=(*GOLD,255), width=2)
            sparkle(d, 244, y, 3, CREAM, 255)
    elif action == "thinking":
        for i in range(3):
            x, y = 220+i*10, 88-i*5
            a = int(125+115*math.sin((t+i/5)*math.tau))
            d.ellipse((x-3,y-3,x+3,y+3), fill=(*JADE,a), outline=(*CREAM,a))
    elif action in {"done", "cheer2", "praise", "tickle", "tickle2", "waking"}:
        qty = 7 if action == "cheer2" else 4
        for i in range(qty):
            a = (i-.5*(qty-1))*.7 - math.pi/2
            x, y = 163+(60+43*t)*math.cos(a), 117+(37+51*t)*math.sin(a)
            sparkle(d, x, y, 4+(i%3)*1.8, JADE if i%2 else GOLD, int(250*pulse))
    elif action in {"error", "notification", "annoyed"}:
        color = (151,91,77) if action != "notification" else GOLD
        alpha = int(135+112*pulse)
        y = 58 - 6*wave
        d.line((229,y,229,y+13), fill=(*color,alpha), width=4)
        d.ellipse((227,y+17,231,y+21), fill=(*color,alpha))
    elif action == "sleep":
        for i in range(3):
            f = (t+i/3)%1
            x, y, r = 209+36*f, 91-39*f, 3+5*f
            d.line([(x,y),(x+r,y),(x,y+r),(x+r,y+r)], fill=(*INK,int(245*math.sin(math.pi*f))), width=2)
    return layer


def render(base, closed, action, i, n, loop):
    t = i/(n if loop else n-1)
    wave = math.sin(t*math.tau)
    pulse = math.sin(t*math.pi)
    sway, tilt, lift, bend = 1.0*wave, 0.5*wave, 2.5*(1-math.cos(t*math.tau)), 0.0
    shut = action == "sleep" or (action in {"blink", "tickle", "tickle2"} and .28 < t < .72)
    shut |= action == "idle" and i == n-2 or action == "waking" and t < .35
    if action == "thinking":
        sway, tilt, lift = -6*wave, -3*pulse, 1.5*wave
    elif action in {"working", "working2", "juggling", "juggling2", "sweeping", "carrying"}:
        sway, tilt, bend = 5*wave, 3*wave, 3*pulse
    elif action in {"done", "cheer2", "waking"}:
        lift, tilt = 15*pulse, (5 if action == "cheer2" else 2)*wave
    elif action in {"error", "annoyed"}:
        lift, tilt, sway = -4*pulse, -5*pulse, 3*wave
    elif action == "sleep":
        lift, tilt, bend = -4+1.8*wave, -2.5, 4
    elif action in {"gaze", "praise", "stretch"}:
        sway, tilt, lift = 6*wave, 4*pulse, 7*pulse
    elif action in {"tap", "tickle", "tickle2"}:
        lift, tilt, bend = 4*pulse, 4*wave, (7 if action == "tickle2" else 3)*pulse
    elif action == "drag":
        lift, tilt = 9, 7*wave
    elif action == "walk":
        lift, sway, tilt = 6*abs(wave), 9*wave, 3*wave

    # The original face, embroidery and linework remain on the same cel.
    # Shift upper and lower strips by different amounts to give the drapery a gentle follow-through.
    art = closed if shut else base
    x_points, y_points = (0, WIDTH//3, 2*WIDTH//3, WIDTH), (0, 65, 125, 200, 292, 395, HEIGHT)
    def vertex(x, y):
        side = (x-WIDTH/2)/(WIDTH/2)
        flutter = max(0, (y-118)/(HEIGHT-118)) * 7*math.sin(t*math.tau-y*.018)
        return (x-flutter*abs(side), y+bend*math.sin(y/HEIGHT*math.pi))
    mesh = []
    for left, right in zip(x_points, x_points[1:]):
        for top, bottom in zip(y_points, y_points[1:]):
            quad = tuple(v for p in ((left,top),(left,bottom),(right,bottom),(right,top)) for v in vertex(*p))
            mesh.append(((left,top,right,bottom),quad))
    if action != "idle" or i != 0:
        art = art.transform(art.size, Image.Transform.MESH, mesh, Image.Resampling.BICUBIC)
    art = art.rotate(tilt, resample=Image.Resampling.BICUBIC, center=(WIDTH/2,HEIGHT*.46),
                     translate=(round(sway), -round(lift)))
    return Image.alpha_composite(art, effects(action,t,wave,pulse))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("--out", type=Path, default=Path(__file__).resolve().parents[1]/"app/src/main/assets/pets/baize")
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    base = prepare(args.source)
    closed = close_eyes(base)
    animations = {}
    for name, (n, ms, loop) in ACTIONS.items():
        sheet = Image.new("RGBA", (WIDTH*COLS, HEIGHT*((n+COLS-1)//COLS)))
        for i in range(n):
            sheet.paste(render(base,closed,name,i,n,loop), (WIDTH*(i%COLS), HEIGHT*(i//COLS)))
        sheet.save(args.out/f"{name}.webp", quality=93, method=4)
        animations[name] = dict(sheet=f"{name}.webp", frameW=WIDTH, frameH=HEIGHT, cols=COLS,
                                loop=loop, frames=[dict(i=i, ms=ms) for i in range(n)])
    manifest = dict(schema=1, id="baize", name="白泽 · 人形", pixelArt=False,
                    source="用户提供的《白泽》参考图（原图署名：印斯茅斯绘游人）",
                    canvas=dict(w=WIDTH,h=HEIGHT), animations=animations, states=STATES,
                    reactions=dict(tapLeft="tap", tapRight="praise", tickle="tickle", tickle2="tickle2",
                                   annoyed="annoyed", drag="drag"),
                    tiers={name:[dict(min=2, anim=name+"2")] for name in ("working","juggling")},
                    idlePool=dict(everyMs=dict(min=8_000,mean=13_000,max=20_000),
                                  anims=[dict(anim=name,weight=1) for name in ("gaze","blink","stretch")]),
                    bonus=dict(attention=dict(anims=["cheer2"],chance=.3)),
                    roam=dict(anim="walk",faces="front"),
                    timings=dict(wakeMs=1_160,autoReturn=dict(attention=3_200,error=3_600)),
                    sleep=dict(afterMs=60_000))
    (args.out/"pack.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2)+"\n",encoding="utf-8")


if __name__ == "__main__":
    main()
