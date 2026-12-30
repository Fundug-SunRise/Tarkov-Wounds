**English** · [Русский](Installation-RU.md)

# Installation and compatibility

1. Use **Java 21** and **NeoForge 21.1.268** for **Minecraft 1.21.1**.
2. Download `tarkovwounds-0.6.1.jar` from [Modrinth](https://modrinth.com/mod/tarkov-wounds/versions). Copy it to the active profile's `mods` folder. For multiplayer, install the **same version** on the server and every client.
3. Join a world and press **H**. If the chart does not open, check for a key conflict in Controls.

## Upgrading

Back up your world before changing versions. Remove the previous JAR from the active mods folder. Version 0.6.1 uses network protocol 5. Older wound data loads with defaults for new fields. Downgrading can lose kit contents or newer items.

## Optional integrations

| Mod | Integration |
| --- | --- |
| TaCZ 1.2.0+ | Projectile path, ammunition and player posture. Tested with 1.2.0-hotfix2. Vanilla arrows and melee work without TaCZ. |
| PixelGore 2.4.0 | Passes hit coordinates to the body model. Death from blood loss does not add another impact. |
| Zero Contact 1.1.7-beta, build 81 | Receives the hit region. Its own plate protection is applied only once by default. |

Install each add-on's own dependencies. Zero Contact was tested server-side separately from PixelGore. Its client animations, the combination with PixelGore and sessions with several remote clients remain unverified.

---

[Modrinth](https://modrinth.com/mod/tarkov-wounds) · [Source](https://github.com/Fundug-SunRise/Tarkov-Wounds) · [Home](Home.md) · [Issues](https://github.com/Fundug-SunRise/Tarkov-Wounds/issues)
