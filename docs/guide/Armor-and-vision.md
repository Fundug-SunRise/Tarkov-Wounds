**English** · [Русский](Armor-and-vision-RU.md)

# Armor, hits and vision

## Hit regions

The head, thorax, stomach, arms and legs each track damage separately. Disabling the head or thorax causes critical shock by default. Excess damage to other regions spreads across the body.

- Injured arms shake and slow mining. A disabled right arm prevents firing TaCZ weapons. Reloading requires both arms.
- Leg injuries limit sprinting. A fracture blocks jumping until splinted. With both legs disabled, the player crawls.
- Lung damage reduces endurance. A disabled stomach or critical liver injury increases hunger. Open wounds become dirty faster in water. Water and sprinting wear down dressings.
- Hard falls can injure both legs. Explosions dealing at least 5 damage affect two regions. Zombie attacks can cause lacerations.

## Armor and projectiles

The server checks posture and body rotation, finds the closest region crossed by an arrow or TaCZ bullet and checks coverage there. If penetration is below the armor’s remaining resistance, the projectile stops but can cause a bruise. Armor still reduces damage when penetrated.

TaCZ's normal and piercing components are handled as a single hit. Custom pack ammunition can fall back to a generic gunshot. See [Configuration](Configuration.md) for class I–VI resistance and per-item overrides.

## Eyes and blood loss

Only a direct hit to an eye can injure it. Select **Head → Surgical kit** to heal a wounded eye. Surgery after losing an eye leaves distant objects blurred. Losing both eyes is fatal even after surgery.

Below 75% blood the edges of the screen darken. The vignette becomes stronger at 50%, visibility drops sharply below 30%, and intermittent blur appears below 15%. The effects fade as blood recovers.

---

[Modrinth](https://modrinth.com/mod/tarkov-wounds) · [Source](https://github.com/Fundug-SunRise/Tarkov-Wounds) · [Home](Home.md) · [Issues](https://github.com/Fundug-SunRise/Tarkov-Wounds/issues)
