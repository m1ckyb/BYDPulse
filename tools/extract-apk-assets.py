#!/usr/bin/env python3
"""Extract launcher icons and image assets from a directory of Android APKs.

Usage:
    python3 extract-apk-assets.py --apks /path/to/apks --out /path/to/output

The input directory is expected to contain one sub-directory per package (as
created by pull-car-apps.sh), but a flat directory of APKs also works.

Outputs:
    apps.json              Metadata for every package found.
    icons/<package>.png    Best available launcher icon, converted to PNG.
    icons/original/        The original icon file (png/webp/jpg).
    images/<package>/...   Every raster image in the APK(s), original format.
    thumbnails/<package>/  Down-scaled gallery thumbnails (max 320px).
    index.html             Browsable app-icon gallery.
    images.html            Browsable full image gallery.
    icons-contact-sheet.png
    errors.log
"""

from __future__ import annotations

import argparse
import hashlib
import html
import json
import os
import re
import shutil
import subprocess
import sys
import zipfile
from dataclasses import dataclass, field
from pathlib import Path
from typing import Iterable

try:
    from PIL import Image, ImageDraw, ImageFont
except Exception:  # pragma: no cover - Pillow is optional for the raw extract
    Image = None  # type: ignore

IMAGE_EXTS = {".png", ".webp", ".jpg", ".jpeg", ".gif", ".bmp"}
ICON_RE = re.compile(r"^application-icon-(\d+):'(.*)'$")
LABEL_RE = re.compile(r"^application-label(?:-[^:]+)?:'(.*)'$")
PACKAGE_RE = re.compile(r"^package: name='([^']+)' versionCode='([^']*)' versionName='([^']*)'")
SDK_RE = re.compile(r"^sdkVersion:'([^']*)'")
TARGET_SDK_RE = re.compile(r"^targetSdkVersion:'([^']*)'")
APP_ICON_RE = re.compile(r"^application: label='([^']*)' icon='([^']*)'")


@dataclass
class ApkInfo:
    path: Path
    package: str = ""
    version_code: str = ""
    version_name: str = ""
    min_sdk: str = ""
    target_sdk: str = ""
    label: str = ""
    icons: dict[int, str] = field(default_factory=dict)
    default_icon: str = ""


def find_aapt2(script_dir: Path) -> str:
    candidates = [
        os.environ.get("AAPT2", ""),
        str(script_dir / "build-tools" / "aapt2"),
        str(script_dir.parent / "tools" / "build-tools" / "aapt2"),
        shutil.which("aapt2") or "",
    ]
    for candidate in candidates:
        if candidate and Path(candidate).is_file() and os.access(candidate, os.X_OK):
            return candidate
    raise SystemExit(
        "aapt2 not found. Set AAPT2=/path/to/aapt2 or put it in tools/build-tools/."
    )


def run_aapt2(aapt2: str, *args: str) -> str:
    proc = subprocess.run(
        [aapt2, *args],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        errors="replace",
    )
    if proc.returncode != 0:
        raise RuntimeError(proc.stderr.strip() or f"aapt2 exited {proc.returncode}")
    return proc.stdout


def parse_badging(aapt2: str, apk: Path) -> ApkInfo:
    info = ApkInfo(path=apk)
    text = run_aapt2(aapt2, "dump", "badging", str(apk))
    for line in text.splitlines():
        if m := PACKAGE_RE.match(line):
            info.package, info.version_code, info.version_name = m.groups()
        elif m := SDK_RE.match(line):
            info.min_sdk = m.group(1)
        elif m := TARGET_SDK_RE.match(line):
            info.target_sdk = m.group(1)
        elif m := ICON_RE.match(line):
            info.icons[int(m.group(1))] = m.group(2)
        elif m := APP_ICON_RE.match(line):
            if not info.label:
                info.label = m.group(1)
            if not info.default_icon:
                info.default_icon = m.group(2)
        elif m := LABEL_RE.match(line):
            if not info.label:
                info.label = m.group(1)
    if not info.label:
        info.label = info.package or apk.stem
    return info


def choose_icon(info: ApkInfo) -> str | None:
    """Pick the highest-density raster icon, falling back to the default."""
    raster = {
        density: path
        for density, path in info.icons.items()
        if Path(path).suffix.lower() in IMAGE_EXTS
    }
    if raster:
        # 65535 is a synthetic "any density" entry; ignore it when possible.
        normal = {d: p for d, p in raster.items() if d != 65535}
        return (normal or raster)[max(normal or raster)]
    if info.default_icon and Path(info.default_icon).suffix.lower() in IMAGE_EXTS:
        return info.default_icon
    # Last resort: an XML adaptive icon. It cannot be rendered without
    # resolving resource references, so report it but do not extract.
    if info.default_icon:
        return None
    return None


def safe_name(value: str) -> str:
    cleaned = re.sub(r"[^A-Za-z0-9._-]+", "_", value).strip("._")
    return cleaned or "app"


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def save_icon(info: ApkInfo, apk: Path, entry: str, out_dir: Path, errors: list[str]) -> str | None:
    try:
        with zipfile.ZipFile(apk) as zf:
            data = zf.read(entry)
    except Exception as exc:
        errors.append(f"{info.package}: icon {entry}: {exc}")
        return None

    pkg = safe_name(info.package or apk.stem)
    orig_dir = out_dir / "icons" / "original"
    orig_dir.mkdir(parents=True, exist_ok=True)
    ext = Path(entry).suffix.lower() or ".png"
    orig = orig_dir / f"{pkg}{ext}"
    orig.write_bytes(data)

    if Image is None:
        return None

    target = out_dir / "icons" / f"{pkg}.png"
    try:
        import io

        with Image.open(io.BytesIO(data)) as img:
            img = img.convert("RGBA")
            # Keep small icons crisp; avoid giant 9-patch canvases.
            img.save(target)
    except Exception as exc:
        errors.append(f"{info.package}: convert icon {entry}: {exc}")
        return None
    return str(target)


def extract_images(
    info: ApkInfo,
    apk: Path,
    out_dir: Path,
    seen: set[str],
    errors: list[str],
) -> int:
    pkg = safe_name(info.package or apk.stem)
    dest_root = out_dir / "images" / pkg
    count = 0
    try:
        with zipfile.ZipFile(apk) as zf:
            for entry in zf.infolist():
                if entry.is_dir():
                    continue
                suffix = Path(entry.filename).suffix.lower()
                if suffix not in IMAGE_EXTS:
                    continue
                try:
                    data = zf.read(entry)
                except Exception as exc:
                    errors.append(f"{info.package}: {entry.filename}: {exc}")
                    continue
                digest = sha256(data)
                if digest in seen:
                    continue
                seen.add(digest)
                # Preserve the APK-relative path to keep names meaningful.
                rel = Path(entry.filename)
                if rel.is_absolute() or ".." in rel.parts:
                    rel = Path(rel.name)
                dest = dest_root / apk.stem / rel
                dest.parent.mkdir(parents=True, exist_ok=True)
                dest.write_bytes(data)
                count += 1
    except Exception as exc:
        errors.append(f"{info.package}: open {apk.name}: {exc}")
    return count


def make_thumbnail(src: Path, dest: Path, max_px: int = 320) -> bool:
    if Image is None:
        return False
    try:
        with Image.open(src) as img:
            img = img.convert("RGBA")
            img.thumbnail((max_px, max_px))
            dest.parent.mkdir(parents=True, exist_ok=True)
            img.save(dest)
        return True
    except Exception:
        return False


def image_dimensions(path: Path) -> tuple[int, int] | None:
    if Image is None:
        return None
    try:
        with Image.open(path) as img:
            return img.size
    except Exception:
        return None


def make_contact_sheet(apps: list[dict], out_dir: Path, columns: int = 8, cell: int = 150) -> None:
    if Image is None or not apps:
        return
    rows = (len(apps) + columns - 1) // columns
    label_h = 30
    sheet = Image.new("RGBA", (columns * cell, rows * (cell + label_h)), (28, 28, 32, 255))
    draw = ImageDraw.Draw(sheet)
    try:
        font = ImageFont.load_default()
    except Exception:
        font = None
    for idx, app in enumerate(apps):
        x = (idx % columns) * cell
        y = (idx // columns) * (cell + label_h)
        icon_path = app.get("icon_png")
        if icon_path and Path(icon_path).is_file():
            try:
                with Image.open(icon_path) as img:
                    img = img.convert("RGBA")
                    img.thumbnail((cell - 16, cell - 16))
                    sheet.alpha_composite(img, (x + (cell - img.width) // 2, y + (cell - img.height) // 2))
            except Exception:
                pass
        label = app.get("label") or app.get("package") or ""
        draw.text((x + 4, y + cell + 4), label[:24], fill=(230, 230, 235, 255), font=font)
    sheet.convert("RGB").save(out_dir / "icons-contact-sheet.png")


def write_gallery(apps: list[dict], out_dir: Path) -> None:
    cards = []
    for app in sorted(apps, key=lambda a: (a.get("label") or "").lower()):
        icon = app.get("icon_png")
        icon_rel = os.path.relpath(icon, out_dir) if icon else ""
        icon_tag = (
            f'<img src="{html.escape(icon_rel)}" alt="" loading="lazy">'
            if icon_rel
            else '<div class="noicon">?</div>'
        )
        images_rel = f"images.html#{html.escape(app['package'])}"
        cards.append(
            f"""
            <article class="card">
              <div class="icon">{icon_tag}</div>
              <div class="meta">
                <h2>{html.escape(app.get('label') or app['package'])}</h2>
                <code>{html.escape(app['package'])}</code>
                <p>{html.escape(app.get('version_name') or '')} · {app.get('image_count', 0)} images</p>
                <a href="{images_rel}">Browse images</a>
              </div>
            </article>"""
        )
    doc = f"""<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Car app icons</title>
<style>
  :root {{ color-scheme: dark; }}
  body {{ margin: 0; padding: 24px; background: #151518; color: #e8e8ee;
         font: 15px/1.4 system-ui, sans-serif; }}
  h1 {{ margin: 0 0 20px; }}
  .grid {{ display: grid; gap: 14px; grid-template-columns: repeat(auto-fill, minmax(300px, 1fr)); }}
  .card {{ display: flex; gap: 14px; align-items: center; padding: 14px;
           background: #202026; border: 1px solid #303038; border-radius: 14px; }}
  .icon img, .noicon {{ width: 72px; height: 72px; object-fit: contain; border-radius: 12px; }}
  .noicon {{ display: grid; place-items: center; background: #303038; font-size: 28px; }}
  .meta h2 {{ margin: 0 0 2px; font-size: 16px; }}
  .meta p {{ margin: 4px 0; color: #a9a9b6; font-size: 13px; }}
  code {{ color: #9cdcfe; font-size: 12px; word-break: break-all; }}
  a {{ color: #7cc4ff; }}
</style></head><body>
<h1>Car app icons <small>({len(apps)} apps)</small></h1>
<div class="grid">{''.join(cards)}</div>
</body></html>
"""
    (out_dir / "index.html").write_text(doc, encoding="utf-8")


def write_image_gallery(apps: list[dict], out_dir: Path) -> None:
    sections = []
    for app in sorted(apps, key=lambda a: (a.get("label") or "").lower()):
        entries = []
        for img in app.get("images", []):
            src = Path(img["path"])
            thumb = Path(img.get("thumbnail") or src)
            try:
                src_rel = os.path.relpath(src, out_dir)
                thumb_rel = os.path.relpath(thumb, out_dir)
            except ValueError:
                src_rel = thumb_rel = str(src)
            dims = img.get("dimensions") or ""
            entries.append(
                f"""
                <figure>
                  <a href="{html.escape(src_rel)}"><img src="{html.escape(thumb_rel)}" loading="lazy" alt=""></a>
                  <figcaption>{html.escape(img['name'])}<br><small>{html.escape(str(dims))}</small></figcaption>
                </figure>"""
            )
        if not entries:
            continue
        sections.append(
            f"""
            <section id="{html.escape(app['package'])}">
              <h2>{html.escape(app.get('label') or app['package'])}</h2>
              <p><code>{html.escape(app['package'])}</code></p>
              <div class="images">{''.join(entries)}</div>
            </section>"""
        )
    doc = f"""<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Car app images</title>
<style>
  :root {{ color-scheme: dark; }}
  body {{ margin: 0; padding: 24px; background: #151518; color: #e8e8ee;
         font: 15px/1.4 system-ui, sans-serif; }}
  h1 {{ margin: 0 0 24px; }}
  section {{ margin: 0 0 32px; }}
  h2 {{ margin: 0 0 4px; }}
  p {{ margin: 0 0 12px; }}
  code {{ color: #9cdcfe; font-size: 12px; }}
  .images {{ display: grid; gap: 10px; grid-template-columns: repeat(auto-fill, minmax(120px, 1fr)); }}
  figure {{ margin: 0; padding: 8px; background: #202026; border: 1px solid #303038; border-radius: 10px; }}
  figure img {{ width: 100%; height: 100px; object-fit: contain; display: block; }}
  figcaption {{ margin-top: 6px; font-size: 11px; color: #a9a9b6; word-break: break-all; }}
</style></head><body>
<h1>Car app images <small>({sum(len(a.get('images', [])) for a in apps)} files)</small></h1>
{''.join(sections)}
</body></html>
"""
    (out_dir / "images.html").write_text(doc, encoding="utf-8")


def main() -> int:
    parser = argparse.ArgumentParser(description="Extract icons and images from APKs")
    parser.add_argument("--apks", required=True, help="Directory containing APKs")
    parser.add_argument("--out", required=True, help="Output directory")
    parser.add_argument("--no-images", action="store_true", help="Only extract launcher icons")
    parser.add_argument("--no-thumbnails", action="store_true", help="Skip gallery thumbnails")
    args = parser.parse_args()

    script_dir = Path(__file__).resolve().parent
    aapt2 = find_aapt2(script_dir)
    apks_dir = Path(args.apks).resolve()
    out_dir = Path(args.out).resolve()
    out_dir.mkdir(parents=True, exist_ok=True)

    apk_paths = sorted(p for p in apks_dir.rglob("*.apk") if p.is_file())
    if not apk_paths:
        print(f"No APKs found under {apks_dir}", file=sys.stderr)
        return 1

    print(f"Found {len(apk_paths)} APK files; reading manifests with {aapt2}")

    infos: list[ApkInfo] = []
    errors: list[str] = []
    for apk in apk_paths:
        try:
            info = parse_badging(aapt2, apk)
        except Exception as exc:
            errors.append(f"{apk}: badging failed: {exc}")
            continue
        if not info.package:
            errors.append(f"{apk}: no package name")
            continue
        infos.append(info)

    # Group splits by package, keeping the base APK that has the icon manifest.
    by_package: dict[str, list[ApkInfo]] = {}
    for info in infos:
        by_package.setdefault(info.package, []).append(info)

    apps: list[dict] = []
    seen_images: set[str] = set()
    for package, group in sorted(by_package.items()):
        base = next((i for i in group if i.icons or i.default_icon), group[0])
        icon_png = None
        icon_entry = choose_icon(base)
        if icon_entry:
            icon_png = save_icon(base, base.path, icon_entry, out_dir, errors)

        image_records: list[dict] = []
        image_count = 0
        if not args.no_images:
            for info in group:
                image_count += extract_images(info, info.path, out_dir, seen_images, errors)

            pkg_safe = safe_name(package)
            pkg_images = out_dir / "images" / pkg_safe
            if pkg_images.exists():
                for src in sorted(p for p in pkg_images.rglob("*") if p.is_file()):
                    record = {"name": str(src.relative_to(pkg_images)), "path": str(src)}
                    dims = image_dimensions(src)
                    if dims:
                        record["dimensions"] = f"{dims[0]}×{dims[1]}"
                    if not args.no_thumbnails:
                        thumb = out_dir / "thumbnails" / pkg_safe / src.relative_to(pkg_images)
                        thumb = thumb.with_suffix(".png")
                        if make_thumbnail(src, thumb):
                            record["thumbnail"] = str(thumb)
                    image_records.append(record)

        apps.append(
            {
                "package": package,
                "label": base.label,
                "version_name": base.version_name,
                "version_code": base.version_code,
                "min_sdk": base.min_sdk,
                "target_sdk": base.target_sdk,
                "apk_files": [str(i.path.relative_to(apks_dir)) for i in group],
                "icon_entry": icon_entry,
                "icon_png": icon_png,
                "image_count": image_count or len(image_records),
                "images": image_records,
            }
        )
        print(f"  {package}: {base.label!r}, icon={'yes' if icon_png else 'no'}, "
              f"images={image_count or len(image_records)}")

    (out_dir / "apps.json").write_text(json.dumps(apps, indent=2), encoding="utf-8")
    if errors:
        (out_dir / "errors.log").write_text("\n".join(errors) + "\n", encoding="utf-8")
    write_gallery(apps, out_dir)
    if not args.no_images:
        write_image_gallery(apps, out_dir)
    make_contact_sheet(apps, out_dir)

    print(f"\nDone: {len(apps)} apps, {sum(a['image_count'] for a in apps)} images")
    print(f"Gallery: {out_dir / 'index.html'}")
    if errors:
        print(f"{len(errors)} errors written to {out_dir / 'errors.log'}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
