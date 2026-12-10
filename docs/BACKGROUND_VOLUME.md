# Точная громкость в фоне

## Зачем второй способ

В 1.3.0–1.3.1 точная регулировка выполнялась только через `AudioManager.setStreamVolume`. Пользователь OnePlus 10T с Android 15 подтвердил повторение симптома: в фоне громкость не меняется, после возврата на экран приложения снова меняется. Ранее относительный API работал в фоне, но давал неприемлемые скачки по 6–7 % и мог перескакивать цель.

В 1.3.2 первым используется `MediaController.setVolumeTo(index, 0)` собственной локальной `MediaSession` с атрибутами `USAGE_MEDIA`. На Android 15 это другой путь: `MediaSessionRecord` передаёт точный индекс системному `AudioService.setStreamVolumeForUid`. Для собственной сессии доступ к сессиям чужих плееров не нужен.

Сессия остаётся неактивной: нет воспроизведения, аудиофокуса, транспорта чужих плееров или постоянного скрытого экрана. Она создаётся лениво, освобождается при приостановке GPS и при остановке службы. При возобновлении создаётся снова по необходимости.

## Подтверждение и резерв

Основная проверка — фактический `AudioManager.getStreamVolume(STREAM_MUSIC)`, а не оптимистичное значение медиаконтроллера. Контроллер плавности допускает одну ожидающую команду и до 2 с на её применение. При отсутствии результата выбирается второй абсолютный API после обычной технической задержки 5 с. При исключении Android задержка 10 с. Успешный способ используется дальше; если он позднее перестаёт работать, второй путь проверяется снова.

Прямой `AudioManager.setStreamVolume` остаётся резервом для устройств, где сессионный путь недоступен. Команд `ADJUST_RAISE`/`ADJUST_LOWER` нет ни в одном варианте. Если оба API не применяются, приложение сообщает отсутствие подтверждения; успешный вызов Java-метода сам по себе не считается изменением громкости.

Два точных пути не создают отсутствующие аппаратные ступени: при шкале 0–15 стандартный целочисленный индекс всё равно соответствует примерно 6,67 %, а при более подробной шкале возможны меньшие изменения. Реальная шкала показана в диагностике.

## Проверка на телефоне

Проверять удобно на стоящем автомобиле: подключить выбранную магнитолу, дождаться свежей GPS-скорости, задать отличающуюся цель в точке 0 км/ч и открыть настройки телефона на 10–15 с, пока громкость меняется. Затем вернуться и скопировать диагностику.

В отчёте отдельно показаны запросы/подтверждения/отказы системной медиаслужбы и прямого AudioManager, в том числе в фоне. При выключенной автоматике отчёт службы не обновляется. Тесты на компьютере моделируют отказы API, но не подтверждают поведение конкретной версии OxygenOS.

## Справочные источники

- [MediaController.setVolumeTo](https://developer.android.com/reference/android/media/session/MediaController#setVolumeTo(int,int))
- [Локальная MediaSession](https://developer.android.com/reference/android/media/session/MediaSession#setPlaybackToLocal(android.media.AudioAttributes))
- [Android 15: MediaSessionRecord, обработка точного индекса](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android15-release/services/core/java/com/android/server/media/MediaSessionRecord.java)
- [Android 15: AudioService, системный вызов setStreamVolumeForUid](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android15-release/services/core/java/com/android/server/audio/AudioService.java)
- [Описание ограничения OnePlus/Oppo у разработчика Precise Volume](https://precisevolume.phascinate.com/docs/device-specific-tweaks-fixes-etc/oneplus-oppo-devices/)
