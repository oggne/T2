# YOLO26 TFLite (on-device)

## Файлы в APK

| Файл | Режим |
|------|--------|
| `yolo26n_float32.tflite` | Лёгкий |
| `yolo26n_seg_float32.tflite` | Полный (+ маски) |
| `coco_labels.txt` | Классы COCO |
| `sku110k_yolo11n_640.onnx` | Детектор полки (SKU-110K, ONNX Runtime) |
| `eslav_ppocrv5_rec.onnx` | Офлайн-OCR кириллицы (PaddleOCR PP-OCRv5 eslav, Apache-2.0) |
| `eslav_ppocrv5_dict.txt` | Словарь символов кириллицы и латиницы (517 символов) |

> **Примечание по лицензии `sku110k_yolo11n_640.onnx`:** веса обучены на наборе данных SKU-110K (исследовательская / некоммерческая лицензия). Для коммерческого релиза замените на собственные веса, переэкспортированные под тем же именем.

> **Не используйте** `*_int8.tflite` из onnx2tf — на устройстве даёт сбой `GATHER` / пустой вывод.

## Экспорт

```bash
python export_yolo_models.py
```

Веса `.pt` — в `models-source/`, не в assets.
