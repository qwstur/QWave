<div align="center">

<img src="assets/logo.png" alt="QWave" width="96" />

<h1>QWave</h1>

<p>
  Музыкальный клиент для <b>Android, Windows, macOS и Linux</b>.<br/>
  Без рекламы, с режимом «Без цензуры», поиском по строчке текста и своей «Моей волной».
</p>

<p>
  <a href="https://t.me/qwstur"><img src="https://img.shields.io/badge/Telegram-%40qwstur-26A5E4?style=for-the-badge&logo=telegram&logoColor=white" alt="Telegram"></a>
  <a href="#скачать"><img src="https://img.shields.io/badge/Release-v1.0.0_(20.12)-7CC4FA?style=for-the-badge&logo=github&logoColor=white" alt="Release"></a>
  <a href="https://github.com/qwstur/QWave/stargazers"><img src="https://img.shields.io/github/stars/qwstur/QWave?style=for-the-badge&label=Stars&color=F2B84B" alt="Stars"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-64748B?style=for-the-badge" alt="License"></a>
</p>

<p>
  <a href="#скачать"><img src="https://img.shields.io/badge/Android-APK-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android"></a>
  <a href="#скачать"><img src="https://img.shields.io/badge/Windows-x64-0078D6?style=flat-square&logo=windows&logoColor=white" alt="Windows"></a>
  <a href="#скачать"><img src="https://img.shields.io/badge/macOS-M1--M4_%2F_Intel-111827?style=flat-square&logo=apple&logoColor=white" alt="macOS"></a>
  <a href="#скачать"><img src="https://img.shields.io/badge/Linux-.deb_%2F_AppImage-FCC624?style=flat-square&logo=linux&logoColor=black" alt="Linux"></a>
</p>

<p>
  <a href="#о-проекте">О проекте</a> •
  <a href="#как-это-работает">Как устроено</a> •
  <a href="#киллер-фичи">Фичи</a> •
  <a href="#скачать">Скачать</a> •
  <a href="#сборка-из-исходников">Сборка</a> •
  <a href="#english">EN</a> •
  <a href="https://t.me/qwstur">ТГК</a>
</p>

</div>

---

## О проекте

Делал QWave изначально для себя, потому что достали ограничения обычных стримингов: 30-секундные обрезки без подписки, запиканный мат в треках, отваливающийся YouTube без VPN и необходимость держать разные костыли на телефоне и компьютере.

В итоге получился один проект с открытыми исходниками сразу под четыре платформы:
- **Android** (`android/`) на Kotlin, Jetpack Compose и Media3/ExoPlayer, с эквалайзером на Rust.
- **Linux, Windows и macOS** (`desktop/`) на Electron с нативным треем, горячими клавишами и Discord Rich Presence.

Можно просто войти как гость без аккаунта и сразу слушать, либо подключить свой аккаунт Яндекса и синхронизировать любимые треки, плейлисты и офлайн-кэш.

---

## Скриншоты

<p align="center">
  <img src="assets/screenshots/desktop-home.jpg" alt="QWave Desktop — Главная и Моя волна" width="49%" />
  <img src="assets/screenshots/desktop-player.jpg" alt="QWave Desktop — Плеер и тексты" width="49%" />
</p>

<p align="center">
  <img src="assets/screenshots/android-player.jpg" alt="QWave Android — Альбомный плеер" width="49%" />
  <img src="assets/screenshots/android-lyrics.jpg" alt="QWave Android — Таймкоды и Караоке" width="49%" />
</p>

<details>
<summary>Ещё один экран плеера на ПК (тема под обложку и локальные файлы)</summary>
<p align="center">
  <img src="assets/screenshots/desktop-player-alt.jpg" alt="QWave Desktop — Альтернативная обложка" width="85%" />
</p>
</details>

---

## Как это работает

Чтобы музыка стартовала быстро и не ломалась от блокировок или кривого прокси, под капотом сделана связка из нескольких механизмов:

1. **Гонка источников вместо ожидания одного сервера**  
   Когда включаешь трек, QWave параллельно проверяет доступные площадки: прямой поток Яндекс Музыки, встроенный HTTP-клиент YouTube Music (`InnerTube`, работает без внешнего `yt-dlp`), Hitmo, SoundCloud, Saavn и Audius. Кто первым отдал рабочий поток в нужном качестве и с нужным фильтром, тот сразу и играет. Пока трек звучит, клиент заранее прогревает следующие 2 трека из очереди.

2. **Работа с VPN и без VPN**  
   Встроен собственный локальный DPI-обход для YouTube (DNS-over-HTTPS через Cloudflare/Google и дробление TLS ClientHello), плюс автодетект локального прокси вроде FlClash (`127.0.0.1:7890`). Если включён зарубежный VPN и Яндекс отдаёт `451`, чарты и подборки сами переключаются на Deezer и Hitmo, поэтому экран никогда не остаётся пустым.

3. **Звук на Rust (Android)**  
   В мобильную версию вшит самописный 5-полосный эквалайзер и Bass Boost на Rust (`android/rust-dsp-eq/`), который через JNI подключается напрямую к аудиопотоку ExoPlayer.

---

## Киллер-фичи

- **Музыка без цензуры.** Если в обычном сервисе трек запикан или порезан, можно включить приоритет полных оригинальных версий.
- **Шазам по строчке текста.** Помнишь только кусок припева или примерную фразу из песни — вбиваешь в поиск, и QWave находит трек через Deezer, NetEase и LRCLIB (без отвалившегося Genius).
- **Синхронизированные тексты и Караоке.** Клик по любой строке с таймкодом перематывает песню точно на неё. Когда сохраняешь трек в офлайн, синхронизированный текст качается вместе с аудио.
- **Умная «Моя волна».** Работает даже на чистом гостевом аккаунте без единого лайка. Настраивается под настроение, новинку, язык или конкретный плейлист, запоминает быстрые скипы и не включает надоевшие треки снова. Есть тумблер «Не включать лайкнутое».
- **Оформление под себя.** 12 цветовых тем, режим «Цвет обложки везде», поверхности `Стекло`, `ColorUI`, `Графит` и `AMOLED`, 4 стиля плеера (`Волна`, `Винил`, `Стекло`, `Классика`), 5 шрифтов включая `Minecraft` и `Terraria`, плавные анимации и удобный альбомный режим на телефоне.
- **Переходы к артистам (даже на фитах).** Нажимаешь на исполнителя, и если их на треке несколько, вылезает аккуратный выбор, к кому именно перейти.
- **Discord Rich Presence (ПК).** Показывает в статусе Discord обложку, название, исполнителя, сколько осталось до конца трека и кнопку моего ТГК.
- **Секретное меню для своих.** Если в настройках пролистать вниз и зажать кнопку ТГК, открываются скрытые тумблеры: можно вырубить фонки, полностью скрыть треки `madk1d` (вместе с фитами) или включить «аэрогрильные» треки.

---

## Скачать

Актуальные сборки лежат в [GitHub Releases](https://github.com/qwstur/QWave/releases/tag/v1.0.0). Выбирай файл под своё устройство:

| Платформа | Формат | Ссылка на скачивание | Размер |
| :--- | :--- | :--- | :---: |
| **Android** (7.0+) | `.apk` (подписан релизным ключом) | [Скачать QWave-1.0.0-beta.1-android.apk](https://github.com/qwstur/QWave/releases/download/v1.0.0/QWave-1.0.0-beta.1-android.apk) | `5.6 МБ` |
| **Windows** (x64) | `.zip` (распаковать -> `QWave.exe`) | [Скачать QWave-1.0.0-win-x64.zip](https://github.com/qwstur/QWave/releases/download/v1.0.0/QWave-1.0.0-win-x64.zip) | `108 МБ` |
| **macOS** (Apple Silicon M1–M4) | `.zip` (`QWave.app`) | [Скачать QWave-1.0.0-mac-arm64.zip](https://github.com/qwstur/QWave/releases/download/v1.0.0/QWave-1.0.0-mac-arm64.zip) | `94 МБ` |
| **macOS** (Intel) | `.zip` (`QWave.app`) | [Скачать QWave-1.0.0-mac-x64.zip](https://github.com/qwstur/QWave/releases/download/v1.0.0/QWave-1.0.0-mac-x64.zip) | `99 МБ` |
| **Linux** (Ubuntu / Debian / Mint) | `.deb` пакет | [Скачать QWave-1.0.0-linux-amd64.deb](https://github.com/qwstur/QWave/releases/download/v1.0.0/QWave-1.0.0-linux-amd64.deb) | `84 МБ` |
| **Linux** (любой дистрибутив) | `.AppImage` | [Скачать QWave-1.0.0-linux-x86_64.AppImage](https://github.com/qwstur/QWave/releases/download/v1.0.0/QWave-1.0.0-linux-x86_64.AppImage) | `106 МБ` |

<details>
<summary>Подсказки по первому запуску на macOS, Windows и Linux</summary>

- **macOS:** приложение не подписано платным сертификатом Apple за $99/год, поэтому после переноса `QWave.app` в «Программы» macOS может написать про неизвестного разработчика или повреждённый файл. Нажми правой кнопкой → **Открыть**, либо сними карантин одной командой в Терминале:
  ```bash
  xattr -cr /Applications/QWave.app
  ```
- **Windows:** если SmartScreen покажет синее окно при запуске `QWave.exe`, нажми **Подробнее** → **Выполнить в любом случае**.
- **Linux `.deb`:**
  ```bash
  sudo apt install ./QWave-1.0.0-linux-amd64.deb
  ```
- **Linux `.AppImage`:**
  ```bash
  chmod +x QWave-1.0.0-linux-x86_64.AppImage && ./QWave-1.0.0-linux-x86_64.AppImage
  ```

</details>

---

## Сборка из исходников

<details>
<summary>Десктоп (Windows / macOS / Linux)</summary>

```bash
git clone https://github.com/qwstur/QWave.git
cd QWave/desktop
npm install
npm start
```

Сборка пакетов:
- `npm run dist:linux` — `.deb` и `.AppImage`
- `npm run dist:win` — Windows `.zip` / `.exe`
- `npm run dist:mac` — macOS `.zip` (`arm64` + `x64`)

</details>

<details>
<summary>Android APK</summary>

Требуется JDK 17 и Android SDK.

```bash
git clone https://github.com/qwstur/QWave.git
cd QWave/android
./gradlew :app:assembleFastRelease
```

Свой ключ подписи можно подложить через `keystore.properties` (см. `android/keystore.properties.example`) или переменные окружения `QWAVE_STORE_PASSWORD` / `QWAVE_KEY_PASSWORD`. Без них сборка автоматически подпишется тестовым debug-ключом.

</details>

---

## English

**QWave** is an open-source music client built for **Android, Windows, macOS, and Linux**. It focuses on fast playback startup, uncensored track versions, synced karaoke lyrics, lyric-snippet search (Deezer + NetEase + LRCLIB), customizable themes (`Glass`, `ColorUI`, `Graphite`, `AMOLED`, custom cover colors, 5 fonts), and built-in bypass/proxy options so playback stays reliable with or without a VPN. On Android, EQ and bass boost run on a native Rust DSP engine (`android/rust-dsp-eq/`) hooked into ExoPlayer.

- Download ready-to-run builds from [Releases](https://github.com/qwstur/QWave/releases)
- Source code lives in `desktop/` (Electron) and `android/` (Kotlin + Jetpack Compose + Rust)

---

## Автор и новости

Делал `qwstur`. Все свежие апдейты, тестовые билды и фиксы выкладываю сначала в канал:

<a href="https://t.me/qwstur"><img src="https://img.shields.io/badge/%D0%9F%D0%BE%D0%B4%D0%BF%D0%B8%D1%81%D0%B0%D1%82%D1%8C%D1%81%D1%8F_%D0%BD%D0%B0_%D0%A2%D0%93%D0%9A-%40qwstur-26A5E4?style=for-the-badge&logo=telegram&logoColor=white" alt="Telegram @qwstur"></a>
