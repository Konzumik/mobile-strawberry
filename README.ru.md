<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/hero-dark.png">
    <img src="docs/hero-light.png" alt="Mobile Strawberry — the now playing screen and a Strawberry playlist on an Android phone" width="100%">
  </picture>
</p>

[English](README.md) · **Русский**

Сделано с [Claude Code](https://claude.com/claude-code): ИИ-агент Anthropic для программирования — мой напарник в этом проекте.

# Mobile Strawberry

Android-плеер для своей фонотеки, который выглядит как
[Strawberry Music Player](https://github.com/strawberrymusicplayer/strawberry) и берёт из Strawberry на компьютере
плейлисты, теги, счётчики прослушиваний и тексты песен.

Интерфейс на английском, на русском — если русский выбран языком телефона.

> **Это не официальный проект Strawberry.** Strawberry делает [Jonas Kvinge](https://github.com/jonaski) с
> контрибьюторами, в 2018 году он отделился от Clementine. Внешний вид повторяет
> интерфейс Strawberry на компьютере, а клубника и иконки — его собственные. Огромный респект Strawberry: хотелось такой же плеер в кармане, вот я его и
> сделал. Если Strawberry тебе нравится, [поддержи его](https://github.com/sponsors/jonaski).

## Что умеет

- **Strawberry в телефоне**: плейлисты, теги, счётчики прослушиваний и синхронизированные тексты берутся из базы
  Strawberry. Треки сопоставляются с файлами на телефоне по пути в папке с музыкой, потом по названию и исполнителю.
- **Вкладки**: эфир, фонотека, очередь, списки, файлы и **Coda**.
- **Coda**: порт моего терминального визуализатора [coda](https://github.com/konzumik/coda) — спектр, совпадающий с тем,
  что ты реально слышишь, в цветах палитры с обложки.
- **Тексты**: файл `.lrc` рядом с треком → синхронизированный текст из Strawberry → [LRCLIB](https://lrclib.net) →
  обычный текст.
- **Виджеты**: полоска 4×1, обложка 2×2 и карточка «Эфир» 4×2 в цветах обложки.
- Продолжает с того же места: очередь, трек, позиция, перемешивание и повтор восстанавливаются после перезапуска, а
  кнопка на наушниках или виджете их продолжает.
- **Цвета**: по умолчанию красные, как у Strawberry; Material You с обоев (Android 12+), цвета с обложки играющего трека
  или свой акцент из палитры. Меняются только цвета: раскладка, иконки и клубника остаются от Strawberry, а текст с любым
  акцентом остаётся читаемым.
- Своя картинка на фоне, прозрачность списков, мини-визуализатор.

Две сборки из одного кода: для Android 13+ и `-android8` для Android 8–12.

## Сборка

Нужны JDK 17+ и Android SDK (`local.properties` → `sdk.dir`).

```sh
./gradlew dist                   # → dist/MobileStrawberry-<версия>.apk и dist/MobileStrawberry-<версия>-android8.apk
adb install -r dist/MobileStrawberry-<версия>.apk
```

Релизные сборки подписываются твоим отладочным ключом.

## Музыка и плейлисты на телефон

Пока по проводу (телефон подключён по adb):

```sh
tools/mobstraw-sync.py --list              # плейлисты и их размеры
tools/mobstraw-sync.py Chill "Road trip"   # залить музыку этих плейлистов
tools/mobstraw-sync.py --only-json         # обновить только плейлисты, счётчики и тексты
tools/mobstraw-sync.py -s SERIAL Chill     # если подключено несколько телефонов
tools/mobstraw-sync-library.py --go        # залить всю фонотеку (без --go — только показать, что будет)
```

Файлы ложатся в `/sdcard/Music` с той же структурой папок, что в папке с музыкой на ПК (папка «Музыка» из XDG; другую
можно указать через `--music DIR` или `MOBSTRAW_MUSIC`). База Strawberry читается из копии, оригинал не трогается, и на
телефоне ничего никогда не удаляется.

## Лицензия

GPL-3.0, потому что иконки в `app/src/main/res/drawable-nodpi` взяты из Strawberry (GPL-3.0).
