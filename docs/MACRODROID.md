# Управление Speed Volume из MacroDroid

Начиная с 1.3.0 доступны две экспортированные активности. Повторный запуск уже работающей автоматики не перезапускает службу; повторная остановка выключенной автоматики ничего не включает.

Один раз откройте Speed Volume, настройте магнитолы и кривую, выдайте точное местоположение «При использовании приложения», доступ к Bluetooth и уведомления. Включите системное местоположение. После этого настройте макросы.

## Действие «Отправить Intent / Send Intent»

| Поле | Включить | Остановить |
| --- | --- | --- |
| Target / Цель | Activity | Activity |
| Action / Действие | `ru.speedvolume.START` | `ru.speedvolume.STOP` |
| Package / Пакет | `ru.speedvolume` | `ru.speedvolume` |
| Class / Класс | `ru.speedvolume.StartAutomationActivity` | `ru.speedvolume.StopAutomationActivity` |
| Category, Data, MIME, Extras | Оставить пустыми | Оставить пустыми |

Можно выбрать эти же активности через действие запуска конкретной Activity: **Speed Volume: включить автоматику** и **Speed Volume: остановить автоматику**. Поддерживаются явный класс без Action и стандартный Action `android.intent.action.MAIN`.

Для включения удобно использовать триггер подключения к Bluetooth автомобиля, для остановки — отключение. Если запущенная служба должна сама ожидать следующего подключения магнитолы, остановка при отключении не нужна: служба отключает свои запросы GPS и возобновляет их при подключении.

## Что происходит

Остановка не запрашивает GPS, не меняет громкость и не требует открытого главного экрана. Включение кратко открывает служебный экран, запускает foreground-службу геолокации и закрывает экран после подтверждения её старта. Экран не появляется при каждом шаге громкости. Если нужны разрешения или выключен GPS, открывается главный экран с обычной настройкой запуска.

Android 14+ ограничивает запуск location-служб без видимой Activity, поэтому точка входа для старта сделана Activity, а не фоновым BroadcastReceiver. Если Android не разрешает самому MacroDroid запускать Activity из фона/с экрана блокировки, разрешите соответствующую работу MacroDroid в его настройках. Сам Speed Volume не запрашивает новое фоновое разрешение геолокации, Accessibility или показ поверх окон. Работа с конкретной прошивкой и заблокированным экраном требует проверки на устройстве.

Справка: [пример настройки Send Intent с целью Activity в MacroDroid](https://geo-tracker.org/en/docs/automation/macrodroid/), [ограничения Android на запуск foreground-служб](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start).

## Проверка с ADB

```shell
adb shell am start -n ru.speedvolume/.StartAutomationActivity -a ru.speedvolume.START
adb shell am start -n ru.speedvolume/.StopAutomationActivity -a ru.speedvolume.STOP
```

Это команды запуска Activity. `SpeedVolumeService` остаётся неэкспортированной: выбирать `Service` или `Broadcast` в MacroDroid не следует.
