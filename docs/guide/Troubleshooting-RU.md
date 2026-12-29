[English](Troubleshooting.md) · **Русский**

# Решение проблем

| Симптом | Проверка |
| --- | --- |
| H ничего не открывает | Проверь привязку клавиши и конфликты управления. |
| Не удаётся лечить напарника | Нужны прямая видимость, расстояние до четырёх блоков и лекарства у медика. |
| Перевязка ноги остановилась | Перейди с бега на шаг. |
| Нельзя прыгнуть | Проверь ноги на перелом и наложи шину. |
| Нельзя подключиться | Сверь версии Minecraft, NeoForge и Tarkov Wounds у всех игроков и на сервере. |
| Проблема с конкретным оружием | Запиши название пака, идентификатор патрона, позу, дистанцию и броню цели. |

## Проверка в отдельном тестовом мире с командами

Последняя команда сбросит ранения персонажа. Не запускай её в основном мире, если хочешь их сохранить.

```text
/tarkovwounds damage left_arm 12 gunshot
/tarkovwounds damage right_leg 5 laceration
/give @s tarkovwounds:bandage 2
/give @s tarkovwounds:surgical_kit
/give @s tarkovwounds:splint
/give @s tarkovwounds:medkit
/give @s tarkovwounds:large_medkit
/give @s tarkovwounds:sterile_dressing 3
/give @s tarkovwounds:adrenaline
/tarkovwounds status
/tarkovwounds reset
```

Перед сбросом положи бинты в аптечку, закрой её, нажми H, перевяжи правую ногу и проверь, что рана руки сохранилась. Последняя команда сбрасывает всё состояние ранений.

## Нашли ошибку?

[Открой задачу](https://github.com/Fundug-SunRise/Tarkov-Wounds/issues/new/choose). Приложи версии модов, шаги для повторения и нужный фрагмент журнала. Сначала убери пароли, токены, личные пути и адреса.

---

[Modrinth](https://modrinth.com/mod/tarkov-wounds) · [Source](https://github.com/Fundug-SunRise/Tarkov-Wounds) · [Главная](Home-RU.md) · [Issues](https://github.com/Fundug-SunRise/Tarkov-Wounds/issues)
