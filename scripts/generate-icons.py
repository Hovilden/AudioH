"""Generate every AudioH icon from assets/icon-source.png.

The source is the stylised dark-red "A" with the white diagonal bar and a
transparent background. Its antialiased alpha edge is preserved so the icon
adapts to dark docks, Windows, Android launchers and the in-app loader.
"""

import json
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "assets" / "icon-source.png"
MASTER = ROOT / "assets" / "icon-master.png"
ANDROID_RES = ROOT / "android" / "app" / "src" / "main" / "res"
TAURI_ICONS = ROOT / "desktop-tauri" / "src-tauri" / "icons"
FONT_BOLD = ANDROID_RES / "font" / "manrope_800.ttf"
FONT_MEDIUM = ANDROID_RES / "font" / "manrope_600.ttf"


def app_version() -> str:
    """Read the current version from the Tauri config so art never drifts."""
    try:
        config = json.loads(
            (ROOT / "desktop-tauri" / "src-tauri" / "tauri.conf.json").read_text(
                encoding="utf-8"
            )
        )
        return str(config["version"])
    except (OSError, KeyError, ValueError):
        return "1.6.0"


def generate_installer_art(master: Image.Image) -> None:
    """Installer header/sidebar with the AudioH wordmark."""
    bg = (8, 9, 13)
    text = (245, 246, 250)
    muted = (124, 132, 152)
    accent = (255, 47, 69)

    # NSIS header: 150 x 57.
    header = Image.new("RGB", (150, 57), bg)
    icon = master.resize((45, 45), Image.Resampling.LANCZOS)
    header.paste(icon, (5, 6), icon)
    draw = ImageDraw.Draw(header)
    draw.text((58, 8), "AudioH", font=ImageFont.truetype(FONT_BOLD, 21), fill=text)
    draw.text(
        (59, 35),
        "PC AUDIO  →  PHONE",
        font=ImageFont.truetype(FONT_MEDIUM, 7),
        fill=muted,
    )
    draw.rectangle((0, 54, 150, 57), fill=(180, 22, 40))
    header.save(TAURI_ICONS / "installer-header.bmp")

    # NSIS sidebar: 164 x 314.
    sidebar = Image.new("RGB", (164, 314), bg)
    pixels = sidebar.load()
    for y in range(sidebar.height):
        mix = y / max(1, sidebar.height - 1)
        pixels_row = (
            int(8 + 10 * mix),
            int(9 + 1 * mix),
            int(13 + 3 * mix),
        )
        for x in range(sidebar.width):
            pixels[x, y] = pixels_row
    logo = master.resize((86, 86), Image.Resampling.LANCZOS)
    sidebar.paste(logo, (39, 28), logo)
    draw = ImageDraw.Draw(sidebar)
    title = "AudioH"
    title_font = ImageFont.truetype(FONT_BOLD, 26)
    box = draw.textbbox((0, 0), title, font=title_font)
    draw.text(((164 - (box[2] - box[0])) / 2, 130), title, font=title_font, fill=text)
    sub = "PC audio to phone"
    sub_font = ImageFont.truetype(FONT_MEDIUM, 9)
    box = draw.textbbox((0, 0), sub, font=sub_font)
    draw.text(((164 - (box[2] - box[0])) / 2, 163), sub, font=sub_font, fill=muted)
    draw.rectangle((28, 190, 136, 191), fill=accent)
    draw.text(
        (28, 207), "RUST + TAURI", font=ImageFont.truetype(FONT_MEDIUM, 7), fill=muted
    )
    draw.text(
        (28, 286),
        f"AudioH {app_version()}",
        font=ImageFont.truetype(FONT_MEDIUM, 7),
        fill=(70, 70, 80),
    )
    sidebar.save(TAURI_ICONS / "installer-sidebar.bmp")


def rounded_alpha(size: int, ratio: float = 0.138) -> Image.Image:
    """Antialiased rounded-square mask matching the supplied artwork."""
    scale = 4
    big = Image.new("L", (size * scale, size * scale), 0)
    draw = ImageDraw.Draw(big)
    radius = int(size * ratio * scale)
    draw.rounded_rectangle(
        (0, 0, size * scale - 1, size * scale - 1), radius=radius, fill=255
    )
    return big.resize((size, size), Image.Resampling.LANCZOS)


def main() -> None:
    original = Image.open(SOURCE).convert("RGBA")
    side = min(original.size)
    original = original.crop(
        (
            (original.width - side) // 2,
            (original.height - side) // 2,
            (original.width + side) // 2,
            (original.height + side) // 2,
        )
    )

    # Full-resolution transparent master. Newer artwork already carries a
    # carefully antialiased alpha edge; preserve it instead of masking it.
    if original.getchannel("A").getextrema()[0] < 250:
        master = original
    else:
        master = original.convert("RGB").convert("RGBA")
        master.putalpha(rounded_alpha(side))
    master.save(MASTER)

    def icon_at(size: int) -> Image.Image:
        return master.resize((size, size), Image.Resampling.LANCZOS)

    # Desktop: window icon, tray icon, installer and AppImage.
    icon_at(256).save(ROOT / "desktop" / "src" / "icon.png")
    icon_at(256).save(ROOT / "desktop" / "assets" / "icon.png")
    icon_at(256).save(ROOT / "assets" / "icon-256.png")
    icon_at(512).save(ROOT / "assets" / "icon-512.png")
    icon_at(1024).save(ROOT / "assets" / "icon-1024.png")

    ico_sizes = [(16, 16), (20, 20), (24, 24), (32, 32), (40, 40), (48, 48), (64, 64), (128, 128), (256, 256)]
    ico_base = icon_at(256)
    ico_base.save(ROOT / "desktop" / "icon.ico", sizes=ico_sizes)
    ico_base.save(ROOT / "desktop-tauri" / "src-tauri" / "icons" / "icon.ico", sizes=ico_sizes)

    # Tauri window/bundle/tray icons.
    for size, name in [
        (32, "32x32.png"),
        (64, "tray.png"),
        (128, "128x128.png"),
        (256, "128x128@2x.png"),
        (512, "icon.png"),
    ]:
        icon_at(size).save(TAURI_ICONS / name)
    icon_at(256).save(ROOT / "desktop-tauri" / "src" / "assets" / "icon.png")

    # Android in-app header artwork.
    icon_at(512).save(ANDROID_RES / "drawable" / "app_icon.png")

    # Legacy launcher icons.
    legacy = {
        "mdpi": 48,
        "hdpi": 72,
        "xhdpi": 96,
        "xxhdpi": 144,
        "xxxhdpi": 192,
    }
    for density, size in legacy.items():
        folder = ANDROID_RES / f"mipmap-{density}"
        icon = icon_at(size)
        icon.save(folder / "ic_launcher.png")
        icon.save(folder / "ic_launcher_round.png")

        # Adaptive foreground: keep the whole artwork inside the 66% safe
        # zone; the launcher supplies the black background and mask.
        canvas_size = round(size * 108 / 48)
        canvas = Image.new("RGBA", (canvas_size, canvas_size), (0, 0, 0, 0))
        art_size = round(canvas_size * 0.65)
        art = icon_at(art_size)
        offset = (canvas_size - art_size) // 2
        canvas.alpha_composite(art, (offset, offset))
        canvas.save(folder / "ic_launcher_foreground.png")

    generate_installer_art(master)
    print("icons generated")


if __name__ == "__main__":
    main()
