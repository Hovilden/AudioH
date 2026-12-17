"""Generate every AudioH icon from the master 1254x1254 artwork.

The source art has an opaque black surround, so a rounded alpha mask is applied
first. Everything else (desktop window icon, Windows .ico, Android legacy and
adaptive icons) is derived from that one file.

Run from the repository root:
    python tools/generate_icons.py
"""

from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "assets" / "icon-source.png"

ANDROID_RES = ROOT / "android" / "app" / "src" / "main" / "res"
DENSITIES = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}


def rounded_icon(size: int) -> Image.Image:
    """Return the master art at `size` with its corners made transparent."""
    art = Image.open(SOURCE).convert("RGBA")
    art = art.resize((size, size), Image.LANCZOS)

    mask = Image.new("L", (size * 4, size * 4), 0)
    draw = ImageDraw.Draw(mask)
    radius = int(size * 4 * 0.225)
    draw.rounded_rectangle((0, 0, size * 4 - 1, size * 4 - 1), radius=radius, fill=255)
    mask = mask.resize((size, size), Image.LANCZOS)

    output = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    output.paste(art, (0, 0), mask)
    return output


def save_png(image: Image.Image, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path, format="PNG", optimize=True)


def main() -> None:
    assets = ROOT / "assets"
    save_png(rounded_icon(1024), assets / "icon-1024.png")
    save_png(rounded_icon(512), assets / "icon-512.png")
    save_png(rounded_icon(256), assets / "icon-256.png")

    # Slint looks icons up relative to the .slint file.
    desktop_assets = ROOT / "desktop" / "assets"
    save_png(rounded_icon(256), desktop_assets / "icon.png")

    # Windows .ico, multi-resolution.
    ico = rounded_icon(256)
    ico.save(
        ROOT / "desktop" / "icon.ico",
        format="ICO",
        sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)],
    )

    # Android legacy launcher icon.
    for density, size in DENSITIES.items():
        resized = rounded_icon(size)
        save_png(resized, ANDROID_RES / f"mipmap-{density}" / "ic_launcher.png")
        save_png(resized, ANDROID_RES / f"mipmap-{density}" / "ic_launcher_round.png")

        # Adaptive foreground: 108dp canvas, artwork kept inside the 72dp safe
        # zone so launchers can mask it without clipping the monitor or phone.
        canvas_size = round(size * 108 / 48)
        inner_size = round(canvas_size * 0.64)
        canvas = Image.new("RGBA", (canvas_size, canvas_size), (0, 0, 0, 0))
        inner = rounded_icon(inner_size)
        offset = (canvas_size - inner_size) // 2
        canvas.alpha_composite(inner, (offset, offset))
        save_png(canvas, ANDROID_RES / f"mipmap-{density}" / "ic_launcher_foreground.png")

        # Notification large icon.
        if size == 192:
            save_png(rounded_icon(256), ANDROID_RES / "drawable" / "app_icon.png")

    print("Icons written.")


if __name__ == "__main__":
    main()
