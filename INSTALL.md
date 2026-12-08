# Установка

1. Установи Android Studio (с Android SDK и NDK) и Git.
2. Склонируй исходники Telegram-FOSS (мод проверен на версии 10.14.3):
   ```
   git clone https://github.com/Telegram-FOSS-Team/Telegram-FOSS
   ```
3. Положи все файлы этого репозитория (`HoneyMod.java`, `HoneyModSettingsActivity.java`,
   `apply_honey_mod.py`, файлы `res_*.xml`) рядом с папкой `Telegram-FOSS` и запусти:
   ```
   python3 apply_honey_mod.py Telegram-FOSS
   ```
   Скрипт правит исходники на месте. Повторный запуск безопасен — уже применённые
   правки он пропускает.
4. Открой папку `Telegram-FOSS` в Android Studio, дождись загрузки Gradle.
5. Получи `api_id` и `api_hash` на https://my.telegram.org и впиши их в
   `TMessagesProj/src/main/java/org/telegram/messenger/BuildVars.java`
   (поля `APP_ID`, `APP_HASH`). Без этого вход не заработает.
6. Собери: Run на телефоне с USB-отладкой, либо Build > Build APK.

Модифицированное приложение подписано иначе, чем официальный Telegram — войти придётся
заново, обычный Telegram оно не обновляет.

Если сборка упадёт с ошибкой — это ожидаемо на первой попытке (см. README, раздел
"Что делает" и примечание о проверке). Текст ошибки можно разобрать и поправить точечно.


## Про файлы `res_*.xml`

В репозитории нет папок (GitHub веб-загрузка не умеет их принимать), поэтому иконки лежат как плоские файлы с именем вида `res_drawable_honey_icon_1.xml`. Это означает: положить в `res/drawable/honey_icon_1.xml`. Скрипт `apply_honey_mod.py` делает это сам — руками ничего раскладывать не нужно.
