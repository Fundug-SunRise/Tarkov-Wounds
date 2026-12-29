**English** · [Русский](Configuration-RU.md)

# Configuration

Start the game once to generate the files under `config/`. Existing files receive the new sections. The values below are the defaults.

## tarkovwounds-common.toml

| Section | Values | Effect |
| --- | --- | --- |
| fieldCare | `stationarySpeed=1.0`, `walkingSpeed=0.7`, `sprintSpeed=0.4` | Bandage and tourniquet speed is recalculated each tick. Sprinting pauses leg treatment. |
| fieldCare | `stepHeight=1.0` | Assisted step height in blocks. |
| fieldCare | `minimumFallDamage=1.5`, `minimumCollisionDamage=2.0` | Minimum fall and wall impact damage for an injury. |
| ballistics | `classI` through `classVI` default to 1 through 6, `defaultClass=3` | Resistance and fallback class for unrecognized armor. |
| ballistics | `pistol=1.6`, `buckshot=0.85`, `rifle=3.8`, `piercing=5.6`, `arrow=1.2` | Penetration if there is no exact ammunition override. |
| ballistics | `bluntFraction=0.08`, `wornProtection=0.25`, `penetrationLoss=0.35` | Maximum blunt damage fraction, protection retained at full wear and damage lost on penetration. |
| ballistics | `armorTable` | Comma-separated rules such as `minecraft:iron_chestplate=3/chest+stomach+arms`. Zones are `head`, `face`, `chest`, `stomach`, `arms`, `legs` and `feet`. Add `+sleeves` to `arms` to cover forearms. |
| ballistics | `ammoTable` | Exact identifiers take priority. Example values are `tacz:9mm=1.6,tacz:556x45=3.8`. |

## tarkovwounds-client.toml

- In `[bloodVision]`, keep `start=75`, `moderate=50`, `severe=30` and `critical=15` in descending order. These are percentages of blood remaining. Adjust strength with `intensity=1.0`.
- `blurDistance=18` sets the distance in blocks. `blurRadius=2.5` controls the blur radius.
- In `[hud]`, `menuScale=1.0` accepts values from 0.65 to 1.5.

## Example

Append `example:vest=4/chest+stomach` to the existing armor table and `example:round=3.8` to the ammo table. Replace these sample IDs with actual item IDs and separate entries with commas. With default class values, an intact vest stops this round at the chest. The arms stay exposed and a worn vest may be penetrated.

---

[Modrinth](https://modrinth.com/mod/tarkov-wounds) · [Source](https://github.com/Fundug-SunRise/Tarkov-Wounds) · [Home](Home.md) · [Issues](https://github.com/Fundug-SunRise/Tarkov-Wounds/issues)
