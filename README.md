# WapitiCraft Toolkit

Build a recording studio in Minecraft: play instruments, write piano rolls and
drum patterns, and route sound through amplifiers. Presented by [Wapitiwoop](https://wapitiwoop.band/).

**Minecraft Java 1.21.1 · NeoForge 21.1.233+ · Create 6.0.10**
Install the Toolkit and Create on your client and any server you play on. Download
Create separately; it is not bundled with the Toolkit. Musicians, Settlers, and
WapitiWoop Instruments are not included in this first public release and are not
required to use the Toolkit. Sound of Steam is optional. The default melodic
fallback is Minecraft's harp when a custom sound pack is unavailable.

The included acoustic drum kit has ten CC0 samples. You can replace individual
drum sounds with your own [resource pack](DRUM-RESOURCE-PACK.md). No personal
recordings or optional external sample libraries are bundled.

## Build

With Java 21, run `./gradlew jar` (or `gradlew.bat jar` on Windows). The
compiled mod is under `build/libs/`. The Gradle wrapper and required
dependencies are fetched on the first build. Java 21 is required to play, too.

The original Toolkit code is under [AGPL-3.0-only](LICENSE). Other material
retains its own terms; see [NOTICE.md](NOTICE.md) and the [project credits](https://wapiticraft.life/credits/).
The mod is a community project and is not affiliated with Mojang or Microsoft.

---

## Français

Construis un studio dans Minecraft : joue des instruments, compose au piano roll
et au drum roll, puis diffuse le son avec les amplis.

**Minecraft Java 1.21.1 · NeoForge 21.1.233+ · Create 6.0.10**. Installe le
Toolkit et Create côté client et serveur, en téléchargeant Create séparément.
Musicians, Settlers et WapitiWoop Instruments ne sont pas inclus et ne sont pas
requis. Sound of Steam est facultatif. Sans pack de sons personnalisé, les
sons mélodiques utilisent la harpe de Minecraft par défaut.

La batterie acoustique livrée contient dix échantillons CC0. Tu peux les
remplacer séparément avec un [pack de ressources](DRUM-RESOURCE-PACK.md).
Aucun enregistrement personnel ni banque d’échantillons optionnelle n’est inclus.

Avec Java 21, lance `./gradlew jar` (ou `gradlew.bat jar` sous Windows).
Le JAR se trouve dans `build/libs/`. Voir la [licence](LICENSE),
les [mentions](NOTICE.md) et les [crédits du projet](https://wapiticraft.life/fr/credits/).
