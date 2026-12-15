# Wapiti-Strat NPC pose integration

Wapiti-Strat is a sibling project at `../wapiti-strat` in the local
`minecraft-server` workspace, but that directory has no discoverable Git
metadata. Keep the replacement source below in this repository so the change
can be reviewed and reapplied.

## Patch contents

`StratArmAnimation.java` is a full-file replacement for:

```text
wapiti-strat/src/main/java/fr/wapitiwoop/strat/client/StratArmAnimation.java
```

It retains the player guitar animation and attaches a client render layer to
`wapiticraft_musicians:musician` when that renderer is registered. The layer
runs after vanilla `setupAnim` and before the held-item layer, and only animates
entities implementing Toolkit's `fr.wapiticraft.tools.api.GuitarPerformer`
while holding a Wapiti-Strat-profile instrument. It uses the same
server-synchronized `StratPoseSettings`, `Motion` oscillator, PLAYING_POS1 /
PLAYING_POS2 calibration, and per-state Strat item transform as the player
animation. The NPC's synchronized activity value drives the oscillator; a
constant positive value during practice is sufficient because the render layer
advances its phase locally. RenderLiving Pre/Post hide and restore the normal
arms/head to prevent duplicate rendering. Hiding is gated on the exact renderer
having the NPC layer installed. The snapshot restores every visibility flag it
changes (arms, head, sleeves, and hat), including stale-snapshot cleanup, so
rendering cannot leave humanoid model parts invisible.

The static-pose bug was caused by applying rotations in `RenderLivingEvent.Pre`:
NeoForge posts that event before `EntityModel.setupAnim`, which overwrote the
NPC pose before drawing. `javap` inspection of the 1.21.1 renderer bytecode
confirmed the ordering. The new layer sets rotations after `setupAnim`, matching
the existing player `GuitarArmLayer` timing.

The bridge contract lives in
`wapiticraft-tools/src/main/java/fr/wapiticraft/tools/api/GuitarPerformer.java`:

```java
boolean isGuitarPracticing();
float guitarPracticeActivity();
```

Musicians should implement that Toolkit interface using synchronized entity
state. The interface does not refer to the Musicians or Wapiti-Strat classes.
Wapiti-Strat's mod id is `wapiti_strat`; the rendering hook runs only when that
mod is loaded. Musicians does not need a hard dependency on Wapiti-Strat.

## Reapply the source

From the `minecraft-server` workspace root, copy the reviewed replacement into
the sibling project:

```sh
cp wapiticraft-tools/musicians/docs/integrations/wapiti-strat/StratArmAnimation.java \
   wapiti-strat/src/main/java/fr/wapitiwoop/strat/client/StratArmAnimation.java
```

To confirm that the current sibling source matches this preserved copy:

```sh
cmp wapiti-strat/src/main/java/fr/wapitiwoop/strat/client/StratArmAnimation.java \
    wapiticraft-tools/musicians/docs/integrations/wapiti-strat/StratArmAnimation.java
```

## Build result and remaining validation

The build command below completed successfully on 2026-12-06 after moving NPC
pose application into the render layer and fixing visibility snapshot/restore.
It produced `wapiti-strat/build/libs/wapiti_strat-0.2.0.jar` (4,288,839 bytes,
SHA-256 `a1c3091c311fe3f620c0e23f4328a39b4fa4838dddbddaf5bf7634b8004bd14f`). Archive
inspection confirms `StratArmAnimation$HumanoidEvents.class` and
`StratArmAnimation$PerformerGuitarArmLayer.class`; `javap` confirms the latter
reads `GuitarPerformer.isGuitarPracticing()` and `guitarPracticeActivity()`,
uses `StratPoseSettings` and the shared `Motion.blend`, and obtains the NPC
texture from its renderer. Metadata remains mod `wapiti_strat` version `0.2.0`,
requiring Toolkit `[0.2.31,)`, NeoForge `[21.1.233,)` and Minecraft `[1.21.1]`.
There are ten existing EventBusSubscriber deprecation warnings; no compile
errors. No Gradle automated tests exist in the Wapiti-Strat project.

To reproduce the build, first compile/package Toolkit so its JAR contains
`GuitarPerformer`, then run Wapiti-Strat with that Toolkit JAR:

```sh
cd wapiticraft-tools
./gradlew build --offline --console=plain
cd ../wapiti-strat
./gradlew build --offline --console=plain \
  -Pwapiticraft_jar=../wapiticraft-tools/build/libs/wapiticraft_tools-0.1.0.jar
```

The integrated build must also compile Musicians, whose `MusicianEntity`
implements `GuitarPerformer`. The verified Wapiti-Strat JAR has not been copied
into either `client-fresh` or `server-fresh`; do not stage it while a client or
server is open. Alex owns staging after both have stopped.

Manual client validation remains necessary: after Alex stages the verified JAR
with both client and server stopped, start both fresh instances, place a
Wapiti-Strat on a stand and let a recruited Classic-skin musician practise.
Observe visible rhythmic arm/hand movement and verify the guitar remains
aligned with the configured Strat PLAYING poses. Repeat with a Slim-skin
musician, watch the return-to-stand transition and idle pose, then check the
same NPC from a second client. The JAR has compiled, but these visual results
are not yet claimed as tested.
