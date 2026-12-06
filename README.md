# ZV-E1 Gate

Open gate 3840×2560 (3:2, вся высота матрицы) на Sony ZV-E1 с Android-телефона по USB — без компьютера.

**Скачать:** [последняя версия APK](https://github.com/i30mb1/zve1-gate/releases/latest/download/zve1-gate.apk) ·
[страница](https://i30mb1.github.io/zve1-gate/)

Приложение запускает внутри себя, без изменений, набор
[ArcaneLantern/zve1-open-gate-test](https://github.com/ArcaneLantern/zve1-open-gate-test) (`zv_apply.py apply [--si]`,
`zv_run.py check`). USB идёт через Android UsbManager вместо libusb. Всё пишется только в оперативную память камеры:
вынуть аккумулятор на 10 секунд — и камера снова заводская.

## Что нужно

- ZV-E1 с прошивкой **2.02**, камера **NTSC** (4K 24p). PAL-камеры (4K 25p) не поддерживаются.
- Android 12+ с USB-OTG, кабель USB-C — USB-C.
- Перед установкой: аккумулятор вынимали на 10 с, камера в режиме фото, в видео не заходила, USB — Mass Storage.

## Пока мод стоит

| Режим | |
|---|---|
| XAVC HS 4K 24p | работает (проверено набором) |
| XAVC S 4K 24p | по описанию набора — работает |
| XAVC S-I 4K 24p | только с переключателем «S-I» в приложении; камера просит карту V90 |
| 50p / 60p | **нельзя — камера падает при записи** |
| HD, S&Q, APS-C/S35, Proxy | выключить |

Перед REC проверить в меню формат и частоту кадров.

## Сборка и выпуск

Набор берётся при сборке из соседней папки `../zve1-open-gate-test/windows/tools` (`kitDir` в `gradle.properties`) и
кладётся в APK как `assets/kit.zip`. Выпуск: поднять `versionName`/`versionCode`, обновить `release-notes.md`,
закоммитить, `git push`, затем `./release.sh` — собирает из HEAD в отдельном worktree и выкладывает GitHub-релиз.

## Лицензия

GPL-3.0, как у набора ArcaneLantern. Без каких-либо гарантий: всё, что вы делаете с камерой, — на ваш риск.
Sony и ZV-E1 — товарные знаки Sony Group Corporation; проект с Sony не связан.
