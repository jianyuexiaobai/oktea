#!/usr/bin/env python3
"""Generate original launcher and status-bar icons for TeaTimer Local.

Requires Pillow. The generated artwork is part of this MIT-licensed project.
"""

from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app" / "src" / "main" / "res"


def rounded_mask(size, radius):
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, size - 1, size - 1), radius=radius, fill=255)
    return mask


def make_launcher(px):
    """Teal rounded tile with a cream timer ring and an original tea-cup shape."""
    scale = 4
    w = px * scale
    image = Image.new("RGBA", (w, w), (0, 0, 0, 0))
    # Vertical teal gradient, drawn in lines for a simple original look.
    gradient = Image.new("RGBA", (w, w))
    px_gradient = gradient.load()
    top = (42, 139, 118)
    bottom = (18, 85, 73)
    for y in range(w):
        t = y / max(1, w - 1)
        color = tuple(int(top[i] * (1 - t) + bottom[i] * t) for i in range(3)) + (255,)
        for x in range(w):
            px_gradient[x, y] = color
    mask = rounded_mask(w, int(w * 0.23))
    image.paste(gradient, (0, 0), mask)
    draw = ImageDraw.Draw(image)
    # Cream ring like a simple timer dial.
    inset = int(w * 0.14)
    draw.ellipse((inset, inset, w - inset, w - inset), outline=(245, 236, 211, 255),
                 width=max(2, int(w * 0.024)))
    # Small timer marker at the top of the ring.
    cx = w // 2
    draw.rectangle((cx - int(w * 0.035), int(w * 0.085), cx + int(w * 0.035), int(w * 0.135)),
                   fill=(245, 236, 211, 255))
    # A simple cream tea bowl, drawn with geometric shapes (no fonts, so the
    # artwork does not depend on a proprietary typeface).
    cream = (255, 252, 242, 255)
    bowl = (int(w * 0.31), int(w * 0.45), int(w * 0.69), int(w * 0.70))
    draw.pieslice(bowl, 0, 180, fill=cream)
    rim = (int(w * 0.29), int(w * 0.40), int(w * 0.71), int(w * 0.53))
    draw.ellipse(rim, outline=cream, width=max(2, int(w * 0.022)))
    handle = (int(w * 0.62), int(w * 0.44), int(w * 0.80), int(w * 0.58))
    draw.arc(handle, -90, 90, fill=cream, width=max(2, int(w * 0.022)))
    # Two little steam curves above the bowl.
    steam_width = max(2, int(w * 0.018))
    draw.arc((int(w * 0.38), int(w * 0.27), int(w * 0.48), int(w * 0.43)),
             200, 360, fill=cream, width=steam_width)
    draw.arc((int(w * 0.50), int(w * 0.25), int(w * 0.60), int(w * 0.41)),
             200, 360, fill=cream, width=steam_width)
    return image.resize((px, px), Image.Resampling.LANCZOS)


def make_status_icon():
    """A flat white timer ring for the status bar (48x48, alpha only matters)."""
    w = 192
    image = Image.new("RGBA", (w, w), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)
    draw.ellipse((28, 28, w - 28, w - 28), outline=(255, 255, 255, 255), width=22)
    cx = w // 2
    draw.rounded_rectangle((cx - 11, 6, cx + 11, 34), radius=6, fill=(255, 255, 255, 255))
    draw.line((cx, cx, cx + 38, cx - 36), fill=(255, 255, 255, 255), width=20)
    return image


def main():
    sizes = {
        "mipmap-mdpi": 48,
        "mipmap-hdpi": 72,
        "mipmap-xhdpi": 96,
        "mipmap-xxhdpi": 144,
        "mipmap-xxxhdpi": 192,
    }
    for folder, size in sizes.items():
        target = RES / folder / "ic_launcher.png"
        target.parent.mkdir(parents=True, exist_ok=True)
        make_launcher(size).save(target)
        print("wrote", target.relative_to(ROOT), target.stat().st_size, "bytes")
    target = RES / "drawable" / "ic_stat_tea.png"
    target.parent.mkdir(parents=True, exist_ok=True)
    make_status_icon().save(target)
    print("wrote", target.relative_to(ROOT), target.stat().st_size, "bytes")


if __name__ == "__main__":
    main()
