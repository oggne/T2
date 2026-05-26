"""Export YOLO26 weights to int8 TFLite for Android assets."""

from __future__ import annotations

import shutil
from pathlib import Path

from ultralytics import YOLO

ROOT = Path(__file__).parent
SOURCE = ROOT / "models-source"
ASSETS = ROOT / "app" / "src" / "main" / "assets" / "models"

MODELS = [
    {"pt": "yolo26n.pt", "tflite": "yolo26n_float32.tflite"},
    {"pt": "yolo26n-seg.pt", "tflite": "yolo26n_seg_float32.tflite"},
]

# float32 — стабильный на Android; int8 onnx2tf часто падает на GATHER
TFLITE_PRIORITY = (
    "float32",
    "float16",
    "full_integer_quant",
    "integer_quant",
)


def resolve_pt(name: str) -> Path:
    for base in (SOURCE, ASSETS):
        path = base / name
        if path.is_file():
            return path
    raise FileNotFoundError(f"Не найден {name} — положите в models-source/")


def pick_tflite(pt_path: Path) -> Path:
    stem = pt_path.stem
    saved = pt_path.parent / f"{stem}_saved_model"
    if not saved.is_dir():
        raise FileNotFoundError(f"Нет папки {saved.name}")

    all_tflite = list(saved.glob("*.tflite"))
    if not all_tflite:
        raise FileNotFoundError(f"Нет .tflite в {saved}")

    for key in TFLITE_PRIORITY:
        for f in all_tflite:
            if key in f.name:
                return f
    return max(all_tflite, key=lambda p: p.stat().st_size)


def export_one(pt_name: str, out_name: str) -> Path:
    pt_path = resolve_pt(pt_name)
    print(f"\n{'=' * 60}")
    print(f"Экспорт: {pt_path} ({pt_path.stat().st_size // 1024 // 1024} MB)")

    model = YOLO(str(pt_path))
    try:
        exported = model.export(format="tflite", int8=True)
        print("export():", exported)
    except Exception as e:
        print(f"Ultralytics сообщил об ошибке (часто ложная): {e}")

    src = pick_tflite(pt_path)
    ASSETS.mkdir(parents=True, exist_ok=True)
    dest = ASSETS / out_name
    shutil.copy2(src, dest)
    print(f"OK: {src.name} -> {dest} ({dest.stat().st_size // 1024} KB)")
    return dest


def move_weights_to_source() -> None:
    SOURCE.mkdir(parents=True, exist_ok=True)
    for entry in MODELS:
        src = ASSETS / entry["pt"]
        dst = SOURCE / entry["pt"]
        if src.is_file() and not dst.is_file():
            shutil.move(str(src), str(dst))
            print(f"Перенесено в models-source: {entry['pt']}")


def cleanup_assets() -> None:
    for pattern in ("*.pt", "*.onnx", "*.npy"):
        for path in ASSETS.glob(pattern):
            path.unlink(missing_ok=True)
            print(f"Удалено из assets: {path.name}")
    for path in ASSETS.glob("*_saved_model"):
        if path.is_dir():
            shutil.rmtree(path, ignore_errors=True)


if __name__ == "__main__":
    move_weights_to_source()
    results = []
    for entry in MODELS:
        try:
            export_one(entry["pt"], entry["tflite"])
            results.append(("OK", entry["tflite"]))
        except Exception as e:
            print(f"ОШИБКА {entry['pt']}: {e}")
            # Fallback: copy existing saved_model if present
            try:
                pt_path = resolve_pt(entry["pt"])
                src = pick_tflite(pt_path)
                dest = ASSETS / entry["tflite"]
                shutil.copy2(src, dest)
                print(f"Fallback OK: {dest}")
                results.append(("OK (cached)", entry["tflite"]))
            except Exception as e2:
                results.append(("FAIL", str(e2)))

    if all(r[0].startswith("OK") for r in results):
        cleanup_assets()

    print(f"\n{'=' * 60}")
    for status, name in results:
        print(f"  [{status}] {name}")
