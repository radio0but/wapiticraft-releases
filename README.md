# WapitiCraft Toolkit

Build a recording studio in Minecraft: play instruments, write piano rolls and
drum patterns, and route sound through amplifiers. Presented by [Wapitiwoop](https://wapitiwoop.band/).

**Minecraft Java 1.21.1 · NeoForge 21.1.233+ · Create 6.0.10**
Install the Toolkit and Create on your client and any server you play on. Download
Create separately; it is not bundled with the Toolkit. Musicians, Settlers, and
WapitiWoop Instruments are optional, separate downloads and are not required to use the Toolkit. Sound of Steam is optional. The default melodic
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
Musicians, Settlers et WapitiWoop Instruments sont des téléchargements séparés et facultatifs. Sound of Steam est facultatif. Sans pack de sons personnalisé, les
sons mélodiques utilisent la harpe de Minecraft par défaut.

La batterie acoustique livrée contient dix échantillons CC0. Tu peux les
remplacer séparément avec un [pack de ressources](DRUM-RESOURCE-PACK.md).
Aucun enregistrement personnel ni banque d’échantillons optionnelle n’est inclus.

Avec Java 21, lance `./gradlew jar` (ou `gradlew.bat jar` sous Windows).
Le JAR se trouve dans `build/libs/`. Voir la [licence](LICENSE),
les [mentions](NOTICE.md) et les [crédits du projet](https://wapiticraft.life/fr/credits/).

## Optional extensions / Extensions facultatives

**Musicians 0.1.2**: recruit and rehearse with NPC musicians. Public characters use an offline palette, with no downloads of real players' skins. **Settlers 0.1.2**: build neighborhoods, shops and restaurants for autonomous residents. Install both for the complete ticketed-show and audience experience. **WapitiWoop Instruments 0.2.1**: play low-poly replicas of the band's Strat and Manu's Gretsch. The stable mod ID is wapiti_strat. Choose this optional add-on for those two models; it isn't required by the other extensions.

**Musicians 0.1.2** : recrute des musiciens et fais-les répéter. Les apparences publiques sont fournies dans le JAR, sans téléchargement de skins de joueurs. **Settlers 0.1.2** : bâtis des quartiers, des commerces et des restaurants pour des habitants autonomes. Installe les deux pour l'expérience complète des spectacles avec billetterie et public. **WapitiWoop Instruments 0.2.1** : joue sur les répliques low-poly de la Strat du band et de la Gretsch de Manu. Son identifiant reste wapiti_strat et les autres extensions n'en dépendent pas.

Each extension requires Toolkit 0.2.34 (and Toolkit's Create 6.0.10 dependency) on Minecraft Java 1.21.1 / NeoForge 21.1.233. Put one JAR per mod into your instance's mods folder. For a server, use matching releases on clients and server. The public suite is a separate distribution from any private server pack.

Chaque extension demande le Toolkit 0.2.34 et sa dépendance Create 6.0.10, sur Minecraft Java 1.21.1 / NeoForge 21.1.233. Place un seul JAR par mod dans le dossier mods. En multijoueur, garde des versions correspondantes côté client et serveur. Cette distribution publique est distincte de tout pack de serveur privé.

Java 21 build: ./gradlew jar :musicians:jar :settlers:jar :settlers:check. Then, from addons/wapitiwoop-instruments, use ./gradlew -Pwapiticraft_jar=/absolute/path/to/wapiticraft-toolkit-0.2.34.jar jar. See each module's NOTICE.md for its asset credits.
