[English](Configuration.md) · **Русский**

# Настройки

В профиле сохраняются существующие файлы. После загрузки версии 0.6.1 проверьте новые разделы в папке `config`. Значения ниже указаны для стандартных настроек.

### tarkovwounds-common.toml

| Раздел | Ключи и значения | Назначение |
| --- | --- | --- |
| fieldCare | `stationarySpeed=1.0`, `walkingSpeed=0.7`, `sprintSpeed=0.4` | Скорость обработки. Для бинта и жгута рассчитывается заново каждый тик. Лечение ног на бегу приостанавливается. |
| fieldCare | `stepHeight=1.0` | Высота автоматического шага при травме, в блоках. |
| fieldCare | `minimumFallDamage=1.5`, `minimumCollisionDamage=2.0` | Минимальный урон от падения и столкновения для регистрации травмы. |
| ballistics | `classI` … `classVI` от 1 до 6, `defaultClass=3` | Сопротивление классов и запасной класс для неизвестной стандартной брони. |
| ballistics | `pistol=1.6`, `buckshot=0.85`, `rifle=3.8`, `piercing=5.6`, `arrow=1.2` | Значения пробития без точной записи для снаряда. |
| ballistics | `bluntFraction=0.08`, `wornProtection=0.25`, `penetrationLoss=0.35` | Верхняя доля заброневого урона, остаточная эффективность изношенной брони и потери при пробитии. |
| ballistics | `armorTable` | Строка правил через запятую. Пример `minecraft:iron_chestplate=3/chest+stomach+arms`. Зоны `head`, `face`, `chest`, `stomach`, `arms`, `legs`, `feet`. Для защиты предплечья добавьте `+sleeves` к `arms`. |
| ballistics | `ammoTable` | Строка сопоставлений через запятую, например `tacz:9mm=1.6,tacz:556x45=3.8`. Приоритет у точного идентификатора. |

### tarkovwounds-client.toml

- В `[bloodVision]` пороги `start=75`, `moderate=50`, `severe=30`, `critical=15` задают оставшуюся кровь в процентах. Задавайте их по убыванию. Интенсивность задаёт `intensity=1.0`.
- `blurDistance=18` задаёт дальность в блоках для размытия, `blurRadius=2.5` регулирует его радиус.
- В `[hud]` сохранился `menuScale=1.0` с диапазоном 0.65–1.5. Число HP возле каждой части тела скрыто.

## Пример настройки

В существующем разделе `[ballistics]` можно добавить в строку `armorTable` запись `example:vest=4/chest+stomach`, а в `ammoTable` запись `example:round=3.8`. Замени эти условные идентификаторы на реальные. Разделяй записи запятыми и сохрани существующие правила, которые хочешь оставить.

При стандартных значениях целый жилет из примера остановит такой выстрел в грудь. Руки он не прикрывает. С потерей прочности сопротивление падает.

---

[Modrinth](https://modrinth.com/mod/tarkov-wounds) · [Source](https://github.com/Fundug-SunRise/Tarkov-Wounds) · [Главная](Home-RU.md) · [Issues](https://github.com/Fundug-SunRise/Tarkov-Wounds/issues)
