# Чек-лист перед публичным релизом (Волна 1 GitHub/Telegram + RuStore + INMO Air 3)

## 1. Боевой ключ подписи (`release.jks`)
- `applicationId`: `ru.oggne.t2visor` (`versionCode = 3`, `versionName = "2.0.0-beta.1"`).
- Боевой ключ `release.jks` (`alias = t2_release`) и `keystore.properties` хранятся **только локально** (оба исключены через `.gitignore`).
- Обязательно сохраните резервную копию `release.jks` и `keystore.properties` в зашифрованном облаке/флешке — потеря ключа сделает невозможным обновление приложения в RuStore.
- Команда локальной сборки подписанного релиза:
  ```powershell
  .\gradlew.bat testDebugUnitTest assembleRelease bundleRelease --no-daemon
  ```
- Артефакты (только `arm64-v8a` в release для компактного размера):
  - `app/build/outputs/apk/release/app-release.apk` — для **Волны 1** (Telegram / GitHub Releases / INMO Air 3)
  - `app/build/outputs/bundle/release/app-release.aab` — для загрузки в **RuStore**
  - `app/build/outputs/mapping/release/mapping.txt` — для деобфускации стектрейсов

## 2. GitHub (`oggne/T2`) и GitHub Pages
- Репозиторий: `https://github.com/oggne/T2`
- В настройках GitHub → **Settings → Pages → Build and deployment** выберите **Source: GitHub Actions**.
- После деплоя workflow [.github/workflows/pages.yml](../.github/workflows/pages.yml) автоматически откроются страницы:
  - Главная страница беты: `https://oggne.github.io/T2/`
  - Конструктор / диплинк миссий: `https://oggne.github.io/T2/mission/` (прописан в `AndroidManifest.xml` и по умолчанию в `SettingsManager`)
  - Политика конфиденциальности: `https://oggne.github.io/T2/privacy/` (ссылка для карточки RuStore)
- Чтобы GitHub Actions сам подписывал и публиковал релиз при теге `v*`, добавьте в **Settings → Secrets and variables → Actions** секреты: `RELEASE_KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` (`t2_release`), `KEY_PASSWORD`.

## 3. Загрузка беты в RuStore Console
1. Зарегистрируйтесь/войдите в [console.rustore.ru](https://console.rustore.ru/) (пакет `ru.oggne.t2visor`).
2. Создайте приложение «Мне нужна твоя одежда», выберите трек **Тестирование (Закрытая / Открытая бета)** — в RuStore он не требует платной публикации перед проверкой с живыми тестерами.
3. Загрузите `app-release.aab` (или подписанный `app-release.apk`, если используете единый бинарник с GitHub Releases).
4. Укажите Политику конфиденциальности: `https://oggne.github.io/T2/privacy/` и email поддержки `oggne13@gmail.com`.
5. Перед коммерческой публикацией уберите исследовательскую модель `sku110k_yolo11n_640.onnx` (сейчас она не включена в Git и может быть исключена из локальных релизов).

## 4. Data Safety / Разрешения и 16 КБ
- **Камера (`CAMERA`):** компьютерное зрение YOLO26-Seg, PaddleOCR кириллицы (Apache-2.0) и штрихкоды/DataMatrix «Честный ЗНАК» работают локально.
- **Микрофон (`RECORD_AUDIO`):** по выбору пользователя для голосового добавления товаров и озвучки Shorts.
- **Физическая активность (`ACTIVITY_RECOGNITION`):** шагомер для офлайн-карты «Нить Ариадны».
- **Запись экрана (`MediaProjection`):** только по явному нажатию `REC`, файлы сохраняются локально в `Movies/T2Shorts`.
- **Выравнивание 16 КБ:** проверять `verify_build.py` — `UNALIGNED_16KB: 0 []`.
