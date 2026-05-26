# YOLO26 TFLite (on-device)

## Файлы в APK

| Файл | Режим |
|------|--------|
| `yolo26n_float32.tflite` | Лёгкий |
| `yolo26n_seg_float32.tflite` | Полный (+ маски) |
| `coco_labels.txt` | Классы COCO |

> **Не используйте** `*_int8.tflite` из onnx2tf — на устройстве даёт сбой `GATHER` / пустой вывод.

## Экспорт

```bash
python export_yolo_models.py
```

Веса `.pt` — в `models-source/`, не в assets.
