import os
import sys
import shutil

# Устанавливаем UTF-8 для вывода
os.environ["PYTHONIOENCODING"] = "utf-8"
sys.stdout.reconfigure(encoding='utf-8')

print("=== YOLO TFLite INT8 Export Script ===")
print(f"Output dir: {os.getcwd()}")

from ultralytics import YOLO

output_dir = os.path.dirname(os.path.abspath(__file__))

models_to_export = [
    ("yolo11n.pt", "yolo11n_int8.tflite"),
    ("yolo11s.pt", "yolo11s_int8.tflite"),
]

for model_name, output_name in models_to_export:
    print(f"\n--- Exporting {model_name} -> {output_name} ---")
    try:
        model = YOLO(model_name)
        export_path = model.export(
            format="tflite",
            int8=True,
            imgsz=640,
            data="coco8.yaml",  # небольшой датасет для калибровки
        )
        print(f"Exported to: {export_path}")

        # Находим и переименовываем/копируем файл
        if isinstance(export_path, str) and os.path.exists(export_path):
            dest = os.path.join(output_dir, output_name)
            shutil.copy2(export_path, dest)
            size_mb = os.path.getsize(dest) / 1024 / 1024
            print(f"Saved: {dest} ({size_mb:.1f} MB)")
        else:
            # Поиск по шаблону
            model_stem = model_name.replace(".pt", "")
            search_dirs = [
                output_dir,
                os.path.join(output_dir, f"{model_stem}_saved_model"),
            ]
            for d in search_dirs:
                if os.path.exists(d):
                    for fname in os.listdir(d):
                        if "int8" in fname and fname.endswith(".tflite"):
                            src = os.path.join(d, fname)
                            dest = os.path.join(output_dir, output_name)
                            shutil.copy2(src, dest)
                            size_mb = os.path.getsize(dest) / 1024 / 1024
                            print(f"Found and saved: {dest} ({size_mb:.1f} MB)")
                            break

    except Exception as e:
        print(f"ERROR exporting {model_name}: {e}")
        import traceback
        traceback.print_exc()

print("\n=== Done ===")
# Список всех tflite файлов в папке
print("\nTFLite files in output dir:")
for f in os.listdir(output_dir):
    if f.endswith(".tflite"):
        size_mb = os.path.getsize(os.path.join(output_dir, f)) / 1024 / 1024
        print(f"  {f}  ({size_mb:.1f} MB)")
