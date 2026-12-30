# Tarkov Wounds

**Minecraft 1.21.1 · NeoForge 21.1.268 · Java 21 · v0.6.1**

[Modrinth](https://modrinth.com/mod/tarkov-wounds) · [Source / Код](https://github.com/Fundug-SunRise/Tarkov-Wounds) · [Wiki](https://github.com/Fundug-SunRise/Tarkov-Wounds/wiki) · [Issues / Ошибки](https://github.com/Fundug-SunRise/Tarkov-Wounds/issues)

Tarkov Wounds tracks injuries across seven body regions and each eye. Stop bleeding, splint fractures and perform field surgery. Armor coverage, durability and ammunition determine whether a projectile penetrates. TaCZ is optional.

Install `tarkovwounds-0.6.1.jar` on the server and every client. Press **H** for your medical chart. Sneak and right-click a teammate to help them.

**Player guide** · [English](docs/guide/Home.md) · [Русский](docs/guide/Home-RU.md)

## New in 0.6.1

The medical tab in Creative mode contains all 12 items. Treatment animations follow server progress. Unconscious players settle into one of four prone poses.

![Medical supplies and training dummy](docs/images/items.png)

[Editable Blockbench models](blockbench) · [Release notes](CHANGELOG.md)

## Быстрый старт

Скачай мод с [Modrinth](https://modrinth.com/mod/tarkov-wounds/versions) и положи JAR в папку `mods`. В мультиплеере версия мода на сервере и у игроков должна совпадать.

- **H** открывает карту ранений. Выбери зону и лечение.
- **Shift + ПКМ** по напарнику открывает его карту. Для реанимации выбери **Грудь → Адреналин**.
- **ПКМ** с аптечкой в руке открывает хранилище. При лечении медикаменты расходуются прямо из аптечки.

[Изменения в 0.6.1](CHANGELOG.md) · [Лицензия MIT](LICENSE)

## Build and test

Use JDK 21. The optional TaCZ adapter needs the TaCZ JAR at compile time. Place `tacz-neoforge-1.21.1-1.2.0-hotfix2.jar` in `libs/` or pass `-PtaczJar=/path/to/tacz.jar` to Gradle. Third-party mods are not included.

```sh
./gradlew clean build
./gradlew -PgameTests -PwithoutTacz runFieldTest
./gradlew -PgameTests runFieldTest
```

On Windows use `gradlew.bat`. The release JAR appears in `build/libs/`. Build releases without test flags. Run the two server test suites in separate game directories, as configured by default.

## Editing models

Open the projects in `blockbench/` to edit the cubes and the `idle` and `use` clips. Gradle packages these projects directly. Export texture edits to `src/main/resources/assets/tarkovwounds/textures/item/field_atlas.png`. Running `python tools/field_models.py` with Pillow regenerates the projects and overwrites manual model edits.

## Reporting bugs

Open an [issue](https://github.com/Fundug-SunRise/Tarkov-Wounds/issues/new/choose) with exact mod versions and steps to reproduce. Remove private data from logs before attaching them.
