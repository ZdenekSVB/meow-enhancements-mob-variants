# Meow Enhancements — Mob Variants

Mobové vypadají jinak podle toho, kde se objeví: biom (poušť, sníh, džungle…) i místo (hloubka, strop nad hlavou, struktura).

## Standard Meow Enhancements

Společná pravidla celé série jsou v repu standardu: `../Meow Enhancements - Standard/README.md` (GitHub `ZdenekSVB/meow-enhancements-standard`). Patří sem priority, technický základ, hratelnost, stavba GUI, texty, návrhy, testy, vydávání a git. Vzorem je Fletching Table. Tento soubor obsahuje jen pravidla navíc pro tento mod. Když se se standardem rozchází, platí standard, pokud tu výjimka není výslovně uvedená. Nové obecné pravidlo patří do standardu, ne sem.

## Kompatibilita s ostatními Meow mody (vždy dodržet)

Všechny mody ve složce `Meow Enhancements` musí jít nainstalovat a hrát spolu v jedné instanci.

- **Stejné verze** jako ostatní mody: Minecraft `26.4`, Fabric Loader `0.20.1`, Fabric API `0.169.3+26.4`, Java 25, Loom `1.20.2`, Gradle wrapper `9.9.4`. Když se zvedá verze, zvedá se ve všech modech najednou.
- **Vlastní jmenný prostor**: mod id `meow_variants`, balíček `dev.meow.variants`, všechny registry, data, textury, lang klíče, mixiny a podmínky spawnu pod `meow_variants`. Nikdy nepřepisovat vanilla soubory (`assets/minecraft/...`, `data/minecraft/...`).
- **Žádný mod nevyžaduje jiný Meow mod.** Spolupráce jen volitelně (`suggests` ve `fabric.mod.json`, kontrola `FabricLoader.isModLoaded`).
- **Koně patří Animal Genetics** (`meow_genetics`). Když je nainstalovaný, `VariantPicker` koním (`AbstractHorse`) variantu nepřiřadí. Varianty pro koně sem nepřidávat.
- **Fletching Table** (`meow_fletching`) kreslí zabodnuté šípy v `LivingEntityRenderer.submit` a ukládá si data do stejného render state. Tady se mění jen textura těla, model a kosti zůstávají vanilla — nové varianty proto nesmí měnit model, jinak šípy nesednou.
- **Jeden mixin, žádný renderer mobů.** Textura se mění na jediném místě (`LivingEntityRenderer.getRenderType`, `@ModifyExpressionValue`), takže to funguje pro vanilla i cizí moby a nepere se s jinými mody. Nepřidávat mixiny do `CreeperRenderer`, `ZombieRenderer` apod.
- **Data mobů** přes Fabric Data Attachment API (`meow_variants:variant`, persistentní + sync). Po odinstalaci modu mobové prostě vypadají vanilla.

## Jak to funguje

- Varianta = soubor `data/<namespace>/meow_variants/mob_variant/<mob>/<místo>/<vzhled>.json` (synchronizovaný dynamický registr, jde přidat datapackem):
  `entity`, `asset_id` (→ `textures/<cesta>.png`), volitelně `baby_asset_id` a `chance`, `spawn_conditions` ve stejném formátu jako vanilla varianty vlka/krávy.
- Víc vzhledů na jednom místě = víc souborů se stejnými podmínkami a prioritou (hra mezi nimi vybírá náhodně). Mumie (`zombie/mummy/*`) mají jen `minecraft:structure` `minecraft:desert_pyramid` s prioritou 3; zombie v poušti zůstává vanilla.
- Podmínky: vanilla `minecraft:biome`, `minecraft:structure`, `minecraft:moon_brightness` + vlastní `meow_variants:height` (`min_y`/`max_y`), `meow_variants:sky` (`visible`), `meow_variants:all_of`, `meow_variants:not`.
- Vybírá se jednou, když mob poprvé vstoupí do světa (`ServerEntityEvents.ENTITY_LOAD`): nejvyšší priorita vyhrává, mezi stejnými náhodně. `meow_variants:none` = mob už byl posouzen a zůstává vanilla.
- Biomy přes vlastní tagy `data/meow_variants/tags/worldgen/biome/` (obsahují i volitelné `#c:is_*`, takže fungují s mody na biomy).
- Mládě bez `baby_asset_id` zůstává vanilla (mláďata mají vlastní rozložení textury).
- Když klient texturu nemá, vykreslí se vanilla vzhled (žádná fialovo-černá).
- Zkoušení ve hře: `/meow_variants set <cíl> <varianta>`, `reset <cíl>`, `reroll <cíl>`.
- Schopnosti, loot a zvuky (jen server, volitelné pole varianty): `abilities` (id z `VariantAbilities`, např. `meow_variants:freezing_hit`), `loot_table` (padá při smrti navíc k vanilla lootu; každý vzhled kousek toho, z čeho je – výběr dropů 2026-12-13, skalní věž jako jediná zlatý ingot z creeperů) a `sounds` (`hurt`, `death`, `step`, `ambient`; libovolné sound event id, hraje se navíc k vanilla hlasu). Běží přes Fabric eventy ve `VariantEffects` (žádný mixin): výbuch creepera se pozná při `ENTITY_UNLOAD` (DISCARDED + nafouknutý), zásah přes `AFTER_DAMAGE`, tikající schopnosti a kroky jen u mobů, které je mají. Síla „znatelná“ (výběr 2026-12-11): efekty úrovně II na 5–8 s. Výběr schopností je u každého vzhledu zvlášť podle toho, z čeho je.
- Kreativní záložka „Meow – Vzhledy mobů“ (`VariantCreativeTab`): vajíčko pro každý vzhled z registru (i z datapacků), vzhled se uloží do `fabric:attachments` v `entity_data`, takže ho picker nepřepíše. Názvy v lang: `meow_variants.look.<mob>.<místo>.<vzhled>`, místa `meow_variants.place.<místo>`; nový vzhled potřebuje i řádky v `cs_cz` a `en_us`.

## Kompatibilita s jinými mody

- **JEI** (volitelné, `suggests`): plugin `client/jei/MeowVariantsJeiPlugin` přes Fabric entrypoint `jei_mod_plugin`, kompiluje se jen proti JEI API (`clientCompileOnly`). Kategorie „Vzhledy mobů“ (`LookCategory`) = vajíčko, místo, schopnost a drop každého vzhledu; vajíčka mají podle vzhledu vlastní subtyp. Data čte `LookCatalog` přímo z přibalených souborů modu (klient ze serveru schopnosti ani loot nedostává), takže vzhledy z datapacků v JEI nejsou. Popisy schopností: lang `meow_variants.ability.<id>` v `cs_cz` i `en_us`, nová schopnost potřebuje oba řádky (hlídá test).
- Ostatní volitelné mody mají každý svou třídu v `client/compat` a svůj vstup; kompiluje se jen proti jejich API (`clientCompileOnly`), do JARu se nebalí:
  - **Jade** (entrypoint `jade`, `JadePlugin`) a **WTHIT** (`waila_plugins.json`, `WthitPlugin`): pod mobem vzhled, místo a schopnosti (`LookTooltip`).
  - **LambDynamicLights** (`lambdynlights:initializer`, `DynamicLights`): svítí podle pole `light` (0–15) ve vzhledu; pole jde i klientovi (`NETWORK_CODEC`).
  - **Entity Model Features / ETF** (`CustomModels`, `EmfHooks`): když mob má cizí model (Fresh Animations), nastavení `customModels` rozhodne: `ALL` náš vzhled na jejich modelu, `VANILLA` EMF kreslí moba se vzhledem vanilla modelem, `THEIRS` jen jejich.
  - **Xaero's Minimap / World Map**: definice ikon v `assets/xaerominimap/entity/icon/definition/minecraft/*.json` ukazují na `XaeroIcons.variant`, takže každý vzhled má na radaru svou ikonu.
  - **JourneyMap** (entrypoint `journeymap`, `JourneyMapRadar`): ikona na radaru = obličej vzhledu `textures/entity_icon/<mob>/<místo>/<vzhled>.png`, generuje ji `art/VariantArt.java`.
  - **Mod Menu + Cloth Config** (Cloth přibalený přes `include`, jako ve Fletching): `VariantConfigScreen`, soubor `config/meow-mob-variants.json` (`VariantConfig`). Část „svět“ čte server (šance, schopnosti, zvuky, drop, kteří mobové), část „vzhled“ jen klient.
  - **Serene Seasons** (P5-A): podmínka `meow_variants:winter` (`condition/Seasons`, API čte reflexí, bez SS vždy false); sněžné vzhledy ji mají jako druhou podmínku spolu se `sky`, takže v zimě přijdou i mimo sníh. V tropických biomech SS zima není.
  - **Friends and Foes** (P7, výběr FAF A 2026-12-13): krab, tučňák a rascal mají po jednom vzhledu na svá dvě místa (`mob_variant/crab|penguin|rascal/...`). Bez vlastní textury (jejich kůže má licenci CC BY-NC-ND, nesmí se šířit upravená), vzhled jsou jen 3D kusy z `art/VariantKits.java` (`friendsAndFoes`) na jejich kostech; `ExtrasLayer` umí vnořené kosti (`main/body`). Soubory mají `fabric:load_conditions` `fabric:all_mods_loaded` `friendsandfoes`, takže se bez FaF nenačtou, a `LookCatalog` je bez FaF vynechá. Bez FaF je vzhledů 51, s ním 57.
  - **Biomes O' Plenty** (P12-A): stačí naše tagy biomů (`#c:is_*`, `#minecraft:is_badlands/jungle/nether`); hlídá `ModpackClientTest`.
- Přehled všech funkcí a chování s mody: `Dokumentace/funkce.md` (Standard 3.8), mění se ve stejném commitu jako kód.
- `./gradlew runClientGameTest -PwithMods` spustí klientské testy se všemi mody testovací instance (`../.meow-tools/testmods-26.4`, bez vlastního JARu a `formations-*`, další jde vyřadit `-PskipMods=vzor.jar`, Xaero's World Map vyřazovat: v testu se občas zasekne při změně světa); `ModpackClientTest` pak ověří BoP, Serene Seasons, Spawn Animations, Controlify a optimalizační mody. Shadery se v tomhle režimu netestují (padají v Sodium mimo tento mod).
- `CompatClientTest` (klientský test) spustí hru se Sodium, Iris + Complementary Reimagined, EMF/ETF + Fresh Animations, LambDynamicLights, Jade, WTHIT, Xaero a JourneyMap; balíčky stáhne `runClientGameTest` z Modrinthu (kontrola SHA1).

## Textury a návrhy vzhledu

Vzhledy se kreslí při buildu přes vanilla texturu podle návrhů v `art/VariantArt.java`: přebarvení + detaily (oblečení, vzory, porost). V repu tak nejsou žádné pixely od Mojangu. Ručně nakreslená textura na stejné cestě v `src/client/resources/assets/meow_variants/textures/entity/<mob>/<místo>/<vzhled>.png` má přednost a návrh se přeskočí.

- Pokrývky hlavy u zombie a skeletona se kreslí do vrstvy `hat` vanilla modelu (nepotřebují nový model).
- `extra(...)` v návrhu = část, která z vanilla modelu vyčnívá (kaktus, krystal, krempa). Build ji podle `Bone` u moba převede na 3D kostičky připnuté k částem vanilla modelu (`assets/meow_variants/extras/entity/<mob>/<místo>/<vzhled>.json`, `extrasJson()`, formát `{"bones":{"head":[{"motion","pivot","boxes":[[x,y,z,w,h,d,rgb,glow]]}]}}`): pixel přes část modelu = 1 px před její plochou; pixel mimo = vyčnívá z nejbližší části jako kulatý kus (průřez podle šířky, vzor jde dokola, aby z boku nebyl roztažený pruh); u pavouka (pohled shora) kus roste nahoru; plná řada přes celou šířku části a dál (krempa) = obepne ji dokola. Za `extra(...)` jde `.sway()` (kývá se), `.pulse()` (pulzuje) a `.flat()` (leží naplocho, leknín). `.glowing(barvy…)` = ty barvy svítí ve tmě: na kostičkách i v textuře (`<vzhled>_glow.png`, kreslí se jako oči pavouka). Textury dostávají při buildu světlo a stín (`lightAndShade`, nahoře světlejší, dole tmavší). Ve hře to kreslí `ExtrasLayer` (Fabric `LivingEntityRenderLayerRegistrationCallback`, bílá textura `extras_white.png` obarvená po kouscích) — model zůstává vanilla, takže šípy z Fletching Table sedí. Mláďata extras nemají.
- **Sady (kity)** (výběr STAVBA A, 2026-12-13): vzhled může mít několik sad kusů a předmětů a každý mob nosí jednu z nich, vybranou podle UUID (stejně na všech klientech, nic se nesynchronizuje). Sadu píše `art/VariantKits.java` při buildu (`generateVariantKits`) do `extras/entity/<vzhled>/kit_<n>.json` + `textures/entity/<vzhled>/kit_<n>_extras.png`. Kusy jsou z celých pixelů s texturami vanilla bloků z client JARu, nic přes skin a nic skrz tělo. Nástroje jsou skutečné předměty (`items`: na kosti, nebo `hand` = drží je jako zbraň, když má ruku prázdnou). Sada nahrazuje vlastní kusy vzhledu. Zatím má sady jen horník (5). `KitClientTest` vyfotí 5 horníků, každého v jiné sadě.
- Mládě dostává jen přebarvení (`colour`), detaily (`detail`) jsou kreslené na rozložení dospělé textury.

`./gradlew previewVariantArt` → `Navrhy/vyber-variant.html` (klikací výběr, dole se skládá kód, který uživatel pošle zpět) a `Navrhy/navrhy-varianty.png` (totéž jako obrázek). Stránka se skládá ze šablony `art/vyber-sablona.html`.

Výběr je hotový (2026-12-05): `designs()` vrací 51 vybraných vzhledů, každý ve vlastní metodě (`look(mob, místo, název)`; soubor = název bez diakritiky). Kola výběru a nevybrané návrhy jsou smazané (v gitu do commitu `ef0ab41`). Stránka `vyber-variant.html` je teď jen přehled. Styl platí dál: méně dětské a barevné, víc reálné a přírodní podle oblasti. K tomu je `material(blok, síla, Cover, plochy)`: položí přes moba skutečnou vanilla texturu bloku z client JARu (písek, mech, bláto, kámen…) a nechá mu vlastní stínování. Nepoužívat šedé textury, které hra barví až za běhu (listí, tráva, liány, lekníny). Nové vzhledy zase nejdřív přes klikací stránku s volbami.

## Testování

Uživatel během práce pracuje na počítači dál — build a testy jen přes Gradle na pozadí, ve hře testuje uživatel sám.

Java není v PATH. Build běží se stejným JDK a Gradle cache jako Fletching Table:
`JAVA_HOME=%LOCALAPPDATA%/Temp/meow-fletching-26/jdk-25.0.5.1+2`, `GRADLE_USER_HOME=%LOCALAPPDATA%/Temp/meow-fletching-26/gradle-cache`, pak `./gradlew build` a `./gradlew runGameTest` (serverové testy v `src/gametest`, bez okna). `./gradlew runClientGameTest` spustí hru se skutečným JEI ve skrytém okně a bez zvuku (`HiddenWindowMixin`, `JeiClientTest`), snímky v `build/run/clientGameTest/screenshots`.

## Návrhy

Každé rozhodnutí předkládat jako volby A / B / C (+ jiné). U designu vždy aspoň 3 varianty, každá s jiným přístupem; málo textu, vanilla styl s mírnou ruční nedokonalostí. Jen přebarvit vanilla texturu nestačí.

Výběr vzhledů dávat jako klikací stránku v `Navrhy/` (stejně jako u Fletching Table): uživatel si zakliká, co se mu líbí, a pošle kód ze spodní lišty. Kód: `mob: místo A+C, místo X, místo ?` — víc písmen = ve hře se střídají, `X` = nic z toho, chce tři jiné návrhy, `?` = nerozhodnuto.

Kolik vzhledů (zadání uživatele 2026-12-05): každé místo podle biomu má mít zatím 2 odlišné vzhledy. Místo podle struktury (pyramida) má jeden vzhled (mumie) a jen jeho menší obměny.
