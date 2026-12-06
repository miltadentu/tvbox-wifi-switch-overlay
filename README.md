# TVBox WiFi Switch Overlay

Оверлейное меню выбора Wi-Fi для Android TV box (Android 11, встроенный root, без Magisk).
Управляется пультом, вызывается командой из adb/ssh.

Идея и часть логики: https://github.com/iskolhungla/wifi-overlay-switcher

## Как работает
Все действия идут через `su 0 sh -c "<команда>"` (`cmd wifi ...`, `ip`, чтение `WifiConfigStore.xml`).

## Возможности
- Значок приложения сразу открывает меню (при первом запуске само выдаёт право «поверх окон» через root, иначе открывает системный запрос).
- Шапка меню: шестерёнка (настройки), история подключений, обновить, закрыть.
- Доступные сети по уровню сигнала; ниже - сохранённые сети вне зоны видимости, по давности подключения.
- История подключений: приёмник системных событий + `dumpsys wifi`; читаемый журнал `connection_log.txt`.
- Настройки: размер, прозрачность, положение, шрифт, папки журналов, сохранение диагностики (пароли скрыты).

## Вызов меню
    am start -n com.den.wifimenu/.ShowActivity
    am start -n com.den.wifimenu/.ShowActivity --ez hide true

## Сборка
    ./build.sh   # нужны: aapt apksigner zipalign dalvik-exchange android-sdk-platform-23 JDK
Журнал работы приложения: `/sdcard/Android/data/com.den.wifimenu/files/wifimenu.log`
