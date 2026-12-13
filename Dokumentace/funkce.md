# Mob Variants – funkce a chování s mody

Celkový stav modu podle Standardu 3.8. Mění se ve stejném commitu jako kód. Než se změní funkce, přečti její bod.
Testy: serverové v `src/gametest/java/dev/meow/variants/*GameTest.java` (`./gradlew build`), klientské `*ClientTest.java`
(`./gradlew runClientGameTest`, s celou testovací instancí `-PwithMods`).

## 1 · Funkce bez dalších modů

- **Vzhled podle místa.** Mob (creeper, zombie, kostlivec, pavouk, enderman) dostane při prvním vstupu do světa vzhled podle biomu (poušť, badlands, sníh, džungle, bažina, warped les, Nether) nebo místa (jeskyně hluboko pod zemí, pouštní pyramida). 51 vzhledů (s Friends and Foes 57), 2 na místo; mezi stejně silnými se losuje. Vybírá se jednou, mob si vzhled nechá. Mládě bez vlastní textury zůstane vanilla. Koně vynechá, když je Animal Genetics. — `VariantPicker`, `MobVariant`; `VariantGameTest.biomeDecidesTheLook`, `aPlaceMixesItsLooks`, `deepUnderRoofBeatsBiome`, `mummiesOnlyInThePyramid`, `mobsWithoutVariantsStayUntouched`.
- **Vzhledy z datapacku.** Vzhled = JSON v `data/<ns>/meow_variants/mob_variant/`, podmínky jako vanilla varianty vlka + `meow_variants:height`, `sky`, `all_of`, `not`, `winter`. Jde přidat i pro moby jiných modů. — `PlaceConditions`; `VariantGameTest.shippedVariantsLoad`, `heightAndSkyConditions`, `winterNeedsSereneSeasons`.
- **3D části.** Vyčnívající kusy (kaktusy, krystaly, krempy, větve) na vanilla modelu; některé se kývou nebo pulzují, svítící části svítí ve tmě. Model zůstává vanilla. — `ExtrasLayer`, `VariantExtras`; `CompatClientTest`.
- **Sady výbavy (od 0.5.0).** Horník nosí jednu z 5 sad (krumpáč nebo lopata v ruce či na zádech, lucerna, batoh s pochodní, pytel uhlí, krempa, záplata na koleni), podle UUID, na všech klientech stejně. Nástroje jsou skutečné předměty, v ruce jen když je prázdná; nic nepadá. — `VariantExtras.kit`, `art/VariantKits.java`; `KitClientTest`.
- **Schopnosti** (46, např. zmrazení zásahem, kaktusy po výbuchu, faraon volá stráže), **drop** (každý vzhled kousek svého materiálu) a **zvuky** (zásah, smrt, kroky, občas sám). Síla „znatelná“: efekty II na 5–8 s. — `VariantAbilities`, `VariantEffects`, `VariantSounds`; `VariantAbilityGameTest` (všechny metody).
- **Kreativní záložka „Meow – Vzhledy mobů“**: vajíčko pro každý vzhled. — `VariantCreativeTab`; `VariantGameTest.creativeEggsHatchTheirLook`.
- **Příkaz** `/meow_variants set|reset|reroll <cíl>` (operátor). — `VariantCommand`.
- **Nastavení** `config/meow-mob-variants.json` (s Mod Menu i obrazovka): svět (čte server) – Jak často vzhled 0–200 %, Schopnosti, Vlastní zvuky, Vlastní drop, Mobové; vzhled (jen klient) – Kreslit vzhledy, Vyčnívající části, Svítící části, Dynamické světlo, Mobové s vlastním modelem. — `VariantConfig`; `VariantGameTest.settingsDecideWhoGetsALook`.

## 2 · S dalšími mody

| Mod (id) | Co se změní | Napojení | Kód | Test | Od |
|---|---|---|---|---|---|
| JEI (`jei`) | kategorie „Vzhledy mobů“: vajíčko, místo, schopnost, drop; vzhledy z datapacků ne | entrypoint `jei_mod_plugin` | `client/jei/` | `JeiClientTest`, `recipeViewersSeeEveryBundledLook` | 0.3.0 |
| Jade (`jade`), WTHIT (`wthit`) | pod mobem vzhled, místo, schopnosti (max. 4 řádky, styl série) | entrypoint `jade`, `waila_plugins.json` | `client/compat/LookTooltip` | `CompatClientTest` | 0.4.0 |
| LambDynamicLights (`lambdynlights`) | svítící vzhledy svítí do okolí | `lambdynlights:initializer` | `DynamicLights` | `CompatClientTest` | 0.4.0 |
| Entity Model Features / ETF + Fresh Animations | nastavení „Mobové s vlastním modelem“: náš vzhled na jejich modelu / vanilla model / jen jejich. Bez EMF základní návrh (kusy na vanilla těle), s EMF plný návrh je plán (varianta 2) | API EMF/ETF | `CustomModels`, `EmfHooks` | `CompatClientTest` (snímky všech 3) | 0.4.0 |
| Sodium, Iris | vzhledy i 3D části se kreslí; shadery Complementary ověřené | – | – | `CompatClientTest` | 0.4.0 |
| Xaero's Minimap / World Map | každý vzhled má ikonu na radaru | data `assets/xaerominimap/...` | `XaeroIcons` | `CompatClientTest` | 0.4.0 |
| JourneyMap (`journeymap`) | ikona = obličej vzhledu | entrypoint `journeymap` | `JourneyMapRadar` | `CompatClientTest` | 0.4.0 |
| Mod Menu + Cloth Config | obrazovka nastavení (Cloth přibalený) | `modmenu` | `VariantConfigScreen` | – | 0.4.0 |
| Biomes O' Plenty (`biomesoplenty`) | jejich biomy mají naše vzhledy (bayou, marsh → bažina, dryland → poušť, cold desert → sníh, wasteland → badlands, rainforest → džungle…) | tagy `#c:is_*`, `#minecraft:is_badlands/jungle/nether` v našich tazích | `tags/worldgen/biome` | `ModpackClientTest` | 0.5.1 |
| Serene Seasons (`sereneseasons`) | v zimě dostávají mobové pod širým nebem sněžné vzhledy i mimo sníh; v tropických biomech ne | podmínka `meow_variants:winter` (API čtené reflexí) | `condition/Seasons` | `ModpackClientTest`, `winterNeedsSereneSeasons` | 0.5.1 |
| Spawn Animations (`spawnanimations`) | mob lezoucí ze země už má vzhled i sadu (je to tentýž mob, datapack ho jen posouvá) | nic | – | `ModpackClientTest` (snímky) | ověřeno 0.5.1 |
| Controlify (`controlify`) | obrazovka nastavení se otevře; ovládá ji Controlify sám (Cloth) | nic | – | `ModpackClientTest` (snímek) | ověřeno 0.5.1 |
| Entity Culling, ImmediatelyFast, FerriteCore, Lithium, ModernFix, MoreCulling, C2ME, Sodium Extra, Particle Core | nic se nemění, vzhledy a 3D části se kreslí | nic | – | `ModpackClientTest` + všechny klientské testy s `-PwithMods` | ověřeno 0.5.1 |
| Ecologics | zatím neověřeno: 2.8.0 padá vedle Farmer's Delight, v instanci je vypnutý | – | – | – | – |
| Complementary + Iris v celé testovací instanci | padá ve stínovém průchodu Sodium („Missing uniform SkySampler“), mimo kód tohoto modu; s menší sadou modů funguje | – | – | `CompatClientTest` shadery jen bez `-PwithMods` | zjištěno 0.5.1 |
| Xaero's World Map v celé testovací instanci | při zavření a otevření dalšího světa v testu se server zasekl v `xaero.map.MapProcessor.changeWorld` (hlídač ModernFix, 8 min), ne pokaždé; v testu s `-PwithMods` se vyřazuje `-PskipMods=xaeroworldmap-*.jar` | – | – | – | zjištěno 0.5.1 |
| Friends and Foes (`friendsandfoes`) | krab, tučňák a rascal dostanou vzhled podle místa: jejich kůže zůstane, přidají se 3D kusy z vanilla bloků a předměty (krab písečný na pláži / bahenní v mangrovech, tučňák zasněžený na sněžné pláži / s oblázkem na kamenitém břehu, rascal havíř v dole / zlatokop v badlands). Každý padá kousek svého. Ostatní mobové FaF žijí jen na jednom místě, zůstávají beze změny | data s `fabric:load_conditions` (`all_mods_loaded`), bez FaF se nenačtou; kosti jejich modelů (`main/body`) | `art/VariantKits.java` (`friendsAndFoes`), `LookCatalog.present` | `ModpackClientTest`; bez FaF `shippedVariantsLoad` (51) | 0.6.0 |

## 3 · S ostatními Meow mody

- **Fletching Table:** zabodnuté šípy se kreslí do stejného render state; model a kosti zůstávají vanilla, takže šípy sedí i na 3D částech a sadách.
- **Animal Genetics:** koně (`AbstractHorse`) vzhled nedostanou, patří Genetics.
- **Alchemy, Archaeology:** nic společného, jen se nepřekážejí (ověřeno v `-PwithMods`).

## 4 · Možná později

[Vydani/kompatibilita-plan.md](../Vydani/kompatibilita-plan.md) (EMI, REI, Just Enough Resources, EMI Loot), sady pro další vzhledy (nové návrhy přes výběrovou stránku).
