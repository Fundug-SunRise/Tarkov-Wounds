**English** · [Русский](Troubleshooting-RU.md)

# Troubleshooting and commands

| Symptom | Check |
| --- | --- |
| H does nothing | Check controls and conflicting key bindings. |
| Cannot treat a teammate | Stay within four blocks, maintain line of sight and check your own supplies. |
| Leg treatment has paused | Slow down to a walk. |
| Cannot jump | Look for a leg fracture and apply a splint. |
| Cannot connect | Compare Minecraft, NeoForge and Tarkov Wounds versions on both sides. |
| One weapon gives unexpected results | Record the weapon pack, ammo ID, posture, distance and armor. |

## Test in a separate world with commands enabled

The final command clears all injuries. Before resetting, put the bandages into a kit, close it and press **H**. Bandage the right leg and check that the arm wound remains.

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

## Reporting a bug

[Create an issue](https://github.com/Fundug-SunRise/Tarkov-Wounds/issues/new/choose) with exact versions, reproduction steps and a relevant log excerpt. Remove passwords, tokens, addresses and personal paths first.

---

[Modrinth](https://modrinth.com/mod/tarkov-wounds) · [Source](https://github.com/Fundug-SunRise/Tarkov-Wounds) · [Home](Home.md) · [Issues](https://github.com/Fundug-SunRise/Tarkov-Wounds/issues)
