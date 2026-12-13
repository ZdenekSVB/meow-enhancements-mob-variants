Mobs look different depending on where they come from. A creeper from the desert is not the one from the swamp, and a zombie found deep in a cave is not the one that walks the snow.

## By biome and by place

Each mob gets its look once, when it first appears in the world. The look depends on two things:

- **the biome**: desert, badlands, snow, jungle, swamp, the Nether forests
- **the place**: how deep it is, whether there is sky above it, or which structure it stands in

A place can have more than one look, so two creepers from the same jungle do not have to match. The looks are redesigned mobs, not recolours: growths, stone, ice, bones and wrappings that belong to the place.

Creepers, zombies, skeletons, spiders and endermen are covered: 51 looks across 25 places, from sandstone creepers and ice-crusted zombies to crystal skeletons, poison-dart-frog spiders and endermen with wither-skeleton bones in the Nether. Zombies in a desert pyramid rise as mummies. Vanilla variants such as the husk, the stray or the bogged stay as they are.

## More than a look

- **In 3D:** cactus arms, crystals, icicles, branches and hats stick out as real rounded shapes on top of the vanilla model. Flowers, branches and wrappings sway, crystals pulse.
- **Not all alike:** cave miners each carry their own kit: a pickaxe or shovel in hand or on the back, a swinging lantern, a backpack with a torch, a sack of coal, a hard-hat brim, a knee patch. The tools are the real game items.
- **Glow in the dark:** amethyst, glowing lichen and a miner's lamp light up in caves.
- **Abilities that fit the look:** the cactus creeper leaves cacti behind, the sandstone one buries you in sand, the ice zombie freezes what it hits, the pharaoh calls two mummies, the outlaw skeleton shoots faster, the sand spider hides in the sand, the tomb guardian enderman blinds whoever stares at it. Effects are noticeable (level II for 5–8 seconds) but not unfair.
- **Loot:** every look drops a little of what it is made of on top of the usual drops: ice from the frozen zombie, amethyst from the crystal skeleton, vines from the sprouting enderman. The rock tower creeper and the pharaoh drop gold, the outlaw skeleton now and then a saddle.
- **Sounds:** each look sounds like its material when hurt, when it dies, when it walks and now and then on its own.

## Add your own with a data pack

Every variant is one small JSON file with a texture and the conditions for it, in the same format vanilla uses for wolf and cow variants. It can also name abilities, a loot table and sounds. A data pack or another mod can add looks for any mob, including mobs from other mods.

## Compatibility

The mod swaps the texture and draws the parts that stick out on top of the vanilla model; abilities and sounds run through Fabric events. Models and animations stay vanilla, so it works next to mods that change mob behaviour or draw things on mobs. If you remove the mod, every mob returns to its vanilla look.

Works with:
- **JEI**: a "Mob looks" page shows every look's spawn egg, where it lives, what it can do and what it drops; look up the uses of an item to see which looks drop it.
- **Jade** and **WTHIT**: looking at a mob shows its look, where it comes from and what it can do.
- **LambDynamicLights**: glowing looks (the miner's lamp, crystals, glowing lichen) light up their surroundings.
- **Entity Model Features** and **Fresh Animations**: looks are drawn on their animated models; the settings can use the vanilla model for mobs with a look, or keep their look instead.
- **Serene Seasons**: in winter, mobs under the open sky can come in their snowy looks outside snowy biomes too.
- **Friends and Foes**: its crab, penguin and rascal get a look by their place (sand and a sea pickle on a beach crab, a pebble in a stony-shore penguin's bill, a lantern on a mineshaft rascal's bag…). Their own skin stays.
- **Biomes O' Plenty** and other biome mods that use the common biome tags: their deserts, swamps, snowy lands, jungles and wastelands get the matching looks.
- **Spawn Animations**: mobs climbing out of the ground already wear their look.
- **Sodium** and **Iris** shaders, **Xaero's Minimap** and **JourneyMap** (each look has its own radar icon).
- **Mod Menu**: a settings screen (how often looks appear, abilities, sounds, drops, which mobs, what is drawn), also usable with Controlify.
- Performance mods such as Entity Culling, ImmediatelyFast, FerriteCore, Lithium, ModernFix, MoreCulling, C2ME, Sodium Extra and Particle Core.

Operators can try looks with `/meow_variants set`, `reset` and `reroll`.

**Minecraft Java 26.4 · Fabric · Requires Fabric API on client and server.**

The creator chose the looks and the direction of the mod. Generative AI produced most of the code, the textures and the text, including this page.
