# Heady's Lumen: ShaderLights

By **Headypeace**. A client-side Fabric mod for **Minecraft 1.20.1** that makes held **torch-like items from any mod**, and any vanilla
item you choose, give off **dynamic light in Iris shader packs**. Each item can get its own **colour** and
**intensity**. Nothing runs on the server and nothing changes Minecraft's own lighting: the mod only adjusts the
handheld-light values Iris passes to the shader pack.

Companion shader pack: **Heady's Lumen: ShaderPack_PhotonFork**, a small Photon fork that shows the exact colour,
intensity and animation, held and placed. Download it from the [`shaderpack`](shaderpack) folder (see below).

## What it does
- **Modded torches and lanterns light up automatically** (toggle in the config), each as its vanilla counterpart:
  ids ending in `soul_torch` / `soul_lantern` (cyan), `redstone_torch` (red), `sea_lantern`, `jack_o_lantern`,
  `lantern`, and `copper_torch` / `copper_lantern` (green). Any other id ending in `torch` acts as a normal torch.
  Built in as well: a **glow ink sac** glows teal (#59FFE6, intensity 8) in your hand.
- **Your Light items list**: per item an **intensity** (1-15), a **colour** (hue + saturation sliders with a live
  preview box), an optional **"Pretend to be"** item, and **Animation**: *Auto* (default: flickers like a flame
  when its group does), *On* (your own animation) or *Off*. Each item has its own section; the **Search** box at the
  top of the tab finds items by id.
- **Animations**, held and placed: **Flicker** (a random flame), **Pulse** (a quick flash that fades), **Heartbeat**
  (two thumps, then a pause; where the second thump lands and how strong it is are sliders), **Breathe** (a slow ease in and out) and **Wave** (sine, triangle, saw up, saw down,
  square, or your own rise / hold / fall / curve). **Depth** sets how far a wave dims (0% = steady, 100% = fully dark).
  Items with Animation *On* get their own section in the **Animations** tab.
- **Song tempo (BPM)**: a cycle can last ¼ to 8 beats of one shared song tempo, so every synced light, held or
  placed, pulses in step. Start the beat on cue with `/lumen beat` (or `/lumen beat 128` to set the tempo too), or
  with the **Restart beat** key (unbound by default: Options > Controls > Key Binds > Heady's Lumen). A cycle in
  **seconds** instead runs on its own, light by light.
- **Which lights animate on Auto**: **Immersion mode** (default: a hand-picked set), the **group** switches
  (torches, lanterns, fire, nether, froglights, cave and End lights on; redstone and sea lights off) or **all
  lights**. On *Auto* (and when not in your list), flames **flicker** (default speed and strength), while
  steady-looking lights get a **soft glow**: a slow, shallow sine wave (default depth 30%, 4 seconds). The soft glow
  is for redstone lights, froglights, sea lanterns, glowstone, shroomlight, glow lichen, glow berries, enchanting
  tables, ender chests, end rods, end portal frames and the dragon egg.
- **Immersion mode** flickers torches, lanterns, all fire lights, lava, magma, crying obsidian and the portals, and
  softly glows redstone lights, froglights, sea lanterns, glowstone, shroomlight, glow lichen, glow berries,
  enchanting tables, ender chests and glow ink sacs.
- **On/off lights** (lamps, furnaces, candles, campfires, a modded torch with an unlit state): each item in your
  list has **Gives light**: *When on* (default: switched off it stays dark), *When off* or *Always*. Lights that are
  not in your list give light when on.
- **Unknown modded lights** in the PhotonFork: a modded light the pack does not know (and that is not in your list)
  gets a warm white light at its own brightness, like stock Photon shows it. Add it to Light items for an exact
  colour. Wall-mounted variants without an item of their own (`mod:blue_wall_torch`) follow their standing
  sibling's entry (`mod:blue_torch`).
- **Lava cauldrons** follow your `minecraft:lava` entry (or `minecraft:lava_bucket`) in colour, intensity and
  animation, unless you add `minecraft:lava_cauldron` itself.
- **Vanilla items can be overridden**: add e.g. `minecraft:torch` with a pink colour and your settings win over the
  shader pack's own torch colour.
- Intensity in your list is used exactly (it can also dim); auto-detected torches only ever get brighter.
- **Placed lights**: placed modded torches and lanterns glow like the vanilla light they act as, by the same rules
  (your list, then auto-detect). Colours come from the pack's own table; the brightness is the block's own. With
  the PhotonFork, placed lights show your exact colour and intensity and can animate, through the mod's light table
  (a small texture the pack reads). It
  also stops packs such as Kappa from treating a modded torch as a solid block that casts a full block of shadow.
  Potted plants follow the plant's entry (`minecraft:torchflower` also covers a potted torchflower). On by default,
  in its own **Placed blocks** tab.

## How the colour reaches each shader pack
| Pack | What happens |
|---|---|
| **Heady's Lumen: ShaderPack_PhotonFork** | Reads Iris' `heldBlockLightColor`: your **exact colour**, and intensity sets brightness **and** reach. |
| **Rethinking Voxels**, GitHub `main` branch (tested in game) | Reads the item id *as a colour*: the mod sends your **exact colour** (16 steps per channel), and intensity works by dimming that colour. |
| **Rethinking Voxels**, release beta 9 from Modrinth (tested in game) | Lights the hand from how the held item is **drawn**: the mod draws your item as the vanilla light with the **closest colour** (or your "Pretend to be"). The pack ignores intensity. Needs the pack's Dynamic Handheld Lighting on. |
| **Complementary Reimagined** | Colour table by item id: the mod picks the item with the **closest colour**. Intensity works. |
| **Photon** | Colour table: **closest colour**, including Photon's 16 colour slots for modded lights. The pack ignores intensity when coloured lights are on. |
| **Solas** | Colour table: **closest colour**. The pack ignores intensity. |

Both Rethinking Voxels versions are handled automatically; `/lumen status` shows which one the mod detected. The
other rows are packs whose source was checked. The mod detects which approach a pack needs by itself, and
`/lumen status` shows what it found. Where it can only guess, "Pretend to be" lets you choose the item yourself.
Details per pack: `docs/HOW_IT_WORKS.md`.

## Repository layout
    Lumen-ShaderLights/                 <- repo root
    |- .github/workflows/build.yml      builds the jar on every push
    |- README.md                        this file
    |- LICENSE                          MIT (covers the mod)
    |- shaderpack/                      the companion shader pack (zip, under Photon's license, not MIT)
    '- headys-lumen-shaderlights/       the mod's Gradle project
       |- src/main/java/...             code (package io.github.kook1023.lumen)
       |- src/main/resources/...        fabric.mod.json, mixins, language file
       |- docs/HOW_IT_WORKS.md          guide to the code: how it works, where to look, how to change it
       |- docs/FOR_SHADER_AUTHORS.md    how a shader pack can support exact colours and intensity
       '- build.gradle, gradle.properties, gradlew ...

The jar includes `LICENSE` from the repo root.

## Install
Put the jar in `mods/` together with **Fabric API** and **Iris** (+ Sodium). **Mod Menu** and **Cloth Config** are
optional; they give you the in-game editor.

## Build
Needs JDK 21 (or 17) to run Gradle; the mod targets Java 17. Uses Loom 1.7.4 / Gradle 8.10.2.

    cd headys-lumen-shaderlights
    ./gradlew build        # jar -> headys-lumen-shaderlights/build/libs/headys-lumen-shaderlights-1.5.0.jar
    ./gradlew runClient    # test game with Cloth Config + Mod Menu

GitHub builds it automatically too (`.github/workflows/build.yml`): every push and pull request uploads the jar as an
artifact, and pushing a tag like `v1.5.0` publishes it as a Release.

## Commands (client-side)
| Command | Does |
|---|---|
| `/lumen config` or `/lumen config 1` | open the config screen on the **General** tab |
| `/lumen config 2` | open it on the **Light items** tab |
| `/lumen config 3` | open it on the **Animations** tab |
| `/lumen config 4` | open it on the **Handheld** tab |
| `/lumen config 5` | open it on the **Placed blocks** tab |
| `/lumen beat` | restart the beat: every light on the song tempo starts its cycle now (there is also a key for it) |
| `/lumen beat <40-240>` | set the song tempo in BPM and restart the beat |

**Keys** (Options > Controls > Key Binds > Heady's Lumen, all unbound until you pick one): **Restart beat**, and one
key per config tab (**Open settings: General / Light items / Animations / Handheld / Placed blocks**).
| `/lumen addheld` | add the item in your main hand to your list (works instantly) |
| `/lumen guide` | a short how-to in chat; click a line to open the right settings |
| `/lumen info` | every command with what it does; click one to put it in the chat box |
| `/lumen removeheld` | remove the item in your main hand from your list. Never removes a wildcard entry; if a wildcard or auto-detect still lights the item, it tells you which |
| `/lumen reload` | re-read the config file |
| `/lumen status` | Iris hook state, how the current pack takes colours, **what the pack knows**, **your items** (listed separately), exactly what was sent to the shader, how your item was last drawn ("Item look"), how many placed block states were given a light id, and which vanilla light your placed blocks pose as |

## Config
**In game:** Mod Menu -> Heady's Lumen: ShaderLights -> Configure, or `/lumen config`. Tabs: **General** (on/off,
auto-detect, the fallbacks used for both held and placed lights), **Light items** (your list: one section per item,
**+** under "Add items" to add one, "Remove from list" to drop one; type in **Search** to find an item), **Animations**
(song tempo, which lights animate, and how each item set to *On* animates), **Handheld** (how the light in your hand
reaches the pack) and **Placed blocks**. Saving applies immediately.

**By file:** `config/headys_lumen.json`, then `/lumen reload` (or rejoin the world).

    {
      "enabled": true,
      "matchTorchSuffix": true,
      "defaultLightLevel": 14,
      "spoofTorchItemId": true,
      "sendLightColor": true,
      "pickNearestColorItem": true,
      "rgbIdMode": "AUTO",
      "placedLights": true,
      "placedRecolorVanilla": true,
      "placedFlicker": true,
      "bpm": 120,
      "flickerPreset": "IMMERSION",
      "defaultFlickerSpeed": 6,
      "defaultFlickerStrength": 35,
      "defaultGlowDepth": 30,
      "defaultGlowSeconds": 4.0,
      "flickerTorches": true,
      "flickerLanterns": true,
      "flickerFire": true,
      "flickerRedstone": false,
      "flickerSea": false,
      "flickerNether": true,
      "flickerFroglights": true,
      "flickerCave": true,
      "flickerEnd": true,
      "matchRenderedItem": true,
      "items": [
        { "id": "minecraft:torch",       "level": 14, "color": "#FF8CD9", "pretendToBe": "" },
        { "id": "examplemod:blue_torch", "level": 12, "color": "#3399FF", "useColor": true, "pretendToBe": "",
          "animation": "on", "animationType": "pulse", "tempo": "song_bpm", "beatsPerCycle": 1.0, "depth": 60 },
        { "id": "examplemod:*_lamp",     "level": 10, "color": "",        "pretendToBe": "minecraft:sea_lantern" }
      ]
    }

- `id`: `modid:item`, `*` wildcards, or a bare `item` for any namespace. Vanilla ids work too. Blocks without an item
  (lava, fire, soul fire, nether portal) work by their block id, e.g. `minecraft:lava`: that changes the light they
  cast when placed, only in packs with the light table (the PhotonFork). For lava in your hand use `minecraft:lava_bucket`.
- `level`: intensity 1-15, used exactly. `0` = no held light at all, for unlit or burnt-out torches (e.g. `{ "id": "*:unlit_torch", "level": 0 }`).
- `color`: `#RRGGBB`, or `""` to let the pack decide. `useColor`: `false` lets the pack decide but keeps the colour
  stored (what the "Use custom colour" switch does), so switching it back on restores it.
- `pretendToBe`: any item id, or `""` for automatic.
- `lightsUp`: for placed blocks that switch on and off: `"when_on"` (default), `"when_off"` or `"always"`.
- `animation`: `"auto"` (default: flickers with the default speed and strength when the Animations tab says so, by
  group), `"on"` (always, with its own animation below) or `"off"`. Files from before 1.6.0
  with `"flicker": "follow" / "on" / "off"` (or `true` / `false`) still load.
- How it animates (the Animations tab): `animationType` `"flicker"` (with `flickerSpeed` 1-20 and `flickerStrength`
  5-100, how far it dims as % of the intensity), `"pulse"`, `"heartbeat"`, `"breathe"` or `"wave"` (with `waveShape`
  `"sine"`, `"triangle"`, `"saw_up"`, `"saw_down"`, `"square"` or `"custom"`, which uses `rise`, `hold`, `fall` in % of
  one cycle and `curve` `"smooth"`, `"linear"` or `"punchy"`). `depth` 0-100: how far a wave dims. `tempo`
  `"song_bpm"` (a cycle is `beatsPerCycle` 0.25, 0.5, 1, 2, 4 or 8 beats of `bpm`, in step with all other synced
  lights) or `"seconds"` (a cycle is `cycleSeconds` 0.2-10).
- The held light animates in packs that use the held light level (PhotonFork, Complementary, BSL, KappaPT) and in
  Rethinking Voxels; Photon and Solas use a fixed hand-light brightness. Packs other than the PhotonFork only take
  whole light levels, so slow, shallow waves move in steps there. Placed, only the PhotonFork (and the KappaPT
  personal build) shows it.
- `rgbIdMode`: `AUTO`, `ON` or `OFF` (the Rethinking Voxels colour-in-id trick).
- `matchRenderedItem`: also change how your items are drawn (needed for Rethinking Voxels beta 9).
- `placedLights`: give placed modded lights the id of the vanilla light they act as.
- `placedRecolorVanilla`: also change placed vanilla blocks that your list recolours (e.g. a pink `minecraft:torch`).
- `placedUnknownLights`: modded lights the pack does not know get a warm white light (light-table packs only).
- `placedFlicker`: lights that animate also animate when placed, in packs that read the light table (the PhotonFork).
  No extra cost: the pack animates them.
- `bpm`: the song tempo, 40-240.
- `flickerPreset`: which lights animate on `"auto"`: `IMMERSION` (default), `GROUPS` (the `flicker...` switches
  decide) or `ALL` (every light, even items set to off). Items on auto and lights not in your list flicker with
  `defaultFlickerSpeed` / `defaultFlickerStrength`, or, for steady-looking lights, get the soft glow:
  `defaultGlowDepth` (0-100 %) and `defaultGlowSeconds` (0.2-10). (These names still say "flicker" so older files
  keep working.)

## Heady's Lumen: ShaderPack_PhotonFork
A fork of **Photon** by SixthSurge with **coloured lights switched on by default**, made to show everything the mod
can do:
- **In your hand:** it reads Iris' `heldBlockLightColor`, so modded and recoloured items show the exact colour you
  pick, and their intensity controls brightness and reach. Items Photon already knows look exactly like in Photon,
  and they animate too, smoothly (not in whole light levels).
- **Placed:** it reads the mod's light table, so placed lights show your exact colour and brightness and animate in
  the same rhythm as your hand: flicker, pulse, heartbeat, breathe or wave, synced to the song tempo. The pack
  animates them, so it costs no extra performance.

**Download:** [`shaderpack/Heady's Lumen - ShaderPack_PhotonFork.zip`](shaderpack) and drop it into
`.minecraft/shaderpacks`. The file is called `Heady's Lumen - ShaderPack_PhotonFork.zip` because file names cannot
contain `:`. Use it with the mod version it was made for (1.5.0 or newer); with an older mod, placed lights fall back
to plain torch light. Every change against Photon is marked `LUMEN` in the code and listed in the README inside the
zip.

**Sharing:** it contains Photon's code, so Photon's license applies (included in the zip). You may share it for free
(GitHub, Discord, direct download). You may **not** upload it to Modrinth or CurseForge without SixthSurge's written
permission, and you may not charge for it.

## Credits
- **Headypeace**: author.
- **Claude** (AI assistant by Anthropic): helped write the code and documentation.
- The companion shader pack is based on **Photon** by SixthSurge.

## Troubleshooting
Run `/lumen status` with a shader pack enabled while holding the item. Its first line shows the mod version, so you
can check the jar you just built is the one running (also visible in Mod Menu).
- `Iris hook: waiting` -> no pack has run yet; enable one.
- `Iris hook: FAILED (...)` -> your Iris version is laid out differently; check `logs/latest.log` for `Lumen ShaderLights`.
- `Sent to shader: ... light=0` -> the item did not match (check its id under "Your items"). `id=-1` with a light
  above 0 is normal on the PhotonFork.
- `id` and `light` look right but there is no light -> the pack is not using them (its handheld lighting may be off).
- Colour is off but light works -> the pack only offers table colours; pick one with "Pretend to be", or use the
  PhotonFork pack.

## Notes
- **OptiFine** is not supported (it does not run on Fabric 1.20.1). Iris loads the same shader packs.
- Mod id `headys_lumen`, config file `config/headys_lumen.json`, Java package `io.github.kook1023.lumen`.
- The mod hooks Iris in two places: `IdMapUniforms$HeldItemSupplier.update()` (the held-item values) and Minecraft's
  item renderer (how an item is drawn, Iris' `currentRenderedItemId`). Iris is reached by reflection, so if Iris
  changes, the affected hook switches itself off instead of crashing.
