#!/usr/bin/env python3
"""Export YOLO26 .pt models to int8 TFLite for Android assets."""

from __future__ import annotations

import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "models-source"
ASSETS = ROOT / "app" / "src" / "main" / "assets" / "models"

EXPORTS = [
    ("yolo26n.pt", "yolo26n_int8.tflite"),
    ("yolo26n-seg.pt", "yolo26n_seg_int8.tflite"),
]


def find_tflite(stem: str, search_dir: Path) -> Path | None:
    candidates = list(search_dir.rglob("*.tflite"))
    if not candidates:
        return None
    # Prefer int8 / quantized names
    for c in candidates:
        name = c.name.lower()
        if stem.replace(".pt", "") in name or "int8" in name:
            return c
    return max(candidates, key=lambda p: p.stat().st_mtime)


def export_one(pt_name: str, out_name: str) -> None:
    pt_path = SOURCE / pt_name
    if not pt_path.exists():
        pt_path = ASSETS / pt_name
    if not pt_path.exists():
        raise FileNotFoundError(f"Missing weights: {pt_name}")

    print(f"\n=== Export {pt_name} -> {out_name} ===")
    from ultralytics import YOLO

    model = YOLO(str(pt_path))
    result = model.export(format="tflite", int8=True)
    print("Ultralytics export returned:", result)

    stem = pt_path.stem
    search_roots = [
        pt_path.parent,
        SOURCE,
        ASSETS,
        ROOT,
    ]
    tflite_src = None
    if result and Path(str(result)).suffix == ".tflite":
        tflite_src = Path(str(result))
    else:
        for root in search_roots:
            saved = root / f"{stem}_saved_model"
            if saved.exists():
                tflite_src = find_tflite(stem, saved)
                if tflite_src:
                    break
            tflite_src = find_tflite(stem, root)
            if tflite_src:
                break

    if tflite_src is None or not tflite_src.exists():
        raise RuntimeError(f"TFLite not found after exporting {pt_name}")

    ASSETS.mkdir(parents=True, exist_ok=True)
    dest = ASSETS / out_name
    shutil.copy2(tflite_src, dest)
    print(f"Copied: {tflite_src} -> {dest} ({dest.stat().st_size // 1024} KB)")


def main() -> int:
    try:
        from ultralytics import YOLO  # noqa: F401
    except ImportError:
        print("Install: pip install ultralytics", file=sys.stderr)
        return 1

    SOURCE.mkdir(parents=True, exist_ok=True)

    # Move .pt from assets to models-source if still there
    for pt_name, _ in EXPORTS:
        src_assets = ASSETS / pt_name
        dst_source = SOURCE / pt_name
        if src_assets.exists() and not dst_source.exists():
            shutil.move(str(src_assets), str(dst_source))
            print(f"Moved {src_assets.name} -> models-source/")

    for pt_name, out_name in EXPORTS:
        export_one(pt_name, out_name)

    print("\nDone. Assets:")
    for f in sorted(ASSETS.glob("*.tflite")):
        print(f"  {f.name} ({f.stat().st_size // 1024} KB)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
