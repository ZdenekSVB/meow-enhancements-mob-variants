# Meow Enhancements — Mob Variants

Mobové vypadají jinak podle toho, kde se objeví: biom (poušť, sníh, džungle…) i místo (hloubka, strop nad hlavou, struktura).

## Standard Meow Enhancements

Společná pravidla celé série jsou v repu standardu: `../Meow Enhancements - Standard/README.md` (GitHub `ZdenekSVB/meow-enhancements-standard`). Patří sem priority, technický základ, hratelnost, stavba GUI, texty, návrhy, testy, vydávání a git. Vzorem je Fletching Table. Tento soubor obsahuje jen pravidla navíc pro tento mod. Když se se standardem rozchází, platí standard, pokud tu výjimka není výslovně uvedená. Nové obecné pravidlo patří do standardu, ne sem.

## Kompatibilita s ostatními Meow mody (vždy dodržet)

Všechny mody ve složce `Meow Enhancements` musí jít nainstalovat a hrát spolu v jedné instanci.

- **Stejné verze** jako ostatní mody: Minecraft `26.3`, Fabric Loader `0.20.1`, Fabric API `0.166.2+26.3`, Java 25, Loom `1.19.4`, Gradle wrapper `9.8.2`. Když se zvedá verze, zvedá se ve všech modech najednou.
- **Vlastní jmenný prostor**: mod id `meow_variants`, balíček `dev.meow.variants`, všechny registry, data, textury, lang klíče, mixiny a podmínky spawnu pod `meow_variants`. Nikdy nepřepisovat vanilla soubory (`assets/minecraft/...`, `data/minecraft/...`).
- **Žádný mod nevyžaduje jiný Meow mod.** Spolupráce jen volitelně (`suggests` ve `fabric.mod.json`, kontrola `FabricLoader.isModLoaded`).
- **Koně patří Animal Genetics** (`meow_genetics`). Když je nainstalovaný, `VariantPicker` koním (`AbstractHorse`) variantu nepřiřadí. Varianty pro koně sem nepřidávat.
- **Fletching Table** (`meow_fletching`) kreslí zabodnuté šípy v `LivingEntityRenderer.submit` a ukládá si data do stejného render state. Tady se mění jen textura těla, model a kosti zůstávají vanilla — nové varianty proto nesmí měnit model, jinak šípy nesednou.
- **Jeden mixin, žádný renderer mobů.** Textura se mění na jediném místě (`LivingEntityRenderer.getRenderType`, `@ModifyExpressionValue`), takže to funguje pro vanilla i cizí moby a nepere se s jinými mody. Nepřidávat mixiny do `CreeperRenderer`, `ZombieRenderer` apod.
- **Data mobů** přes Fabric Data Attachment API (`meow_variants:variant`, persistentní + sync). Po odinstalaci modu mobové prostě vypadají vanilla.

## Jak to funguje

- Varianta = soubor `data/<namespace>/meow_variants/mob_variant/<mob>/<jméno>.json` (synchronizovaný dynamický registr, jde přidat datapackem):
  `entity`, `asset_id` (→ `textures/<cesta>.png`), volitelně `baby_asset_id` a `chance`, `spawn_conditions` ve stejném formátu jako vanilla varianty vlka/krávy.
- Podmínky: vanilla `minecraft:biome`, `minecraft:structure`, `minecraft:moon_brightness` + vlastní `meow_variants:height` (`min_y`/`max_y`), `meow_variants:sky` (`visible`), `meow_variants:all_of`, `meow_variants:not`.
- Vybírá se jednou, když mob poprvé vstoupí do světa (`ServerEntityEvents.ENTITY_LOAD`): nejvyšší priorita vyhrává, mezi stejnými náhodně. `meow_variants:none` = mob už byl posouzen a zůstává vanilla.
- Biomy přes vlastní tagy `data/meow_variants/tags/worldgen/biome/` (obsahují i volitelné `#c:is_*`, takže fungují s mody na biomy).
- Mládě bez `baby_asset_id` zůstává vanilla (mláďata mají vlastní rozložení textury).
- Když klient texturu nemá, vykreslí se vanilla vzhled (žádná fialovo-černá).
- Zkoušení ve hře: `/meow_variants set <cíl> <varianta>`, `reset <cíl>`, `reroll <cíl>`.

## Textury a návrhy vzhledu

Vzhledy se kreslí při buildu přes vanilla texturu podle návrhů v `art/VariantArt.java`: přebarvení + detaily (oblečení, vzory, porost). V repu tak nejsou žádné pixely od Mojangu. Ručně nakreslená textura na stejné cestě v `src/client/resources/assets/meow_variants/textures/entity/<mob>/<jméno>.png` má přednost a návrh se přeskočí.

- Pokrývky hlavy u zombie a skeletona se kreslí do vrstvy `hat` vanilla modelu (nepotřebují nový model).
- `extra(...)` v návrhu = část, která z vanilla modelu vyčnívá (květ, krempa, krystal). **Zatím je jen v náhledu, ve hře se nekreslí** — potřebuje vlastní vrstvu připnutou na část modelu (bez změny vanilla modelu, kvůli šípům z Fletching Table).
- Mládě dostává jen přebarvení (`colour`), detaily (`detail`) jsou kreslené na rozložení dospělé textury.

`./gradlew previewVariantArt` → `Navrhy/vyber-variant.html` (klikací výběr, dole se skládá kód, který uživatel pošle zpět) a `Navrhy/navrhy-varianty.png` (totéž jako obrázek). Stránka se skládá ze šablony `art/vyber-sablona.html`.

Kola výběru ve `VariantArt.java`: `designs()` = A (zatím jediné, co se píše do modu), `approaches()` = B a C, `secondRound()` = D, E, F, `thirdRound()` = G, H, I, `fourthRound()` = J, K, L, `fifthRound()` = M, N, O, `sixthRound()` = P, Q, R, `seventhRound()` = S, T, U, `eighthRound()` = V, W, Y, `ninthRound()` = creeper sníh a džungle znovu, `tenthRound()` = creeper džungle (písmena navazují v daném místě, tady G H I a J K L; `REJECTED` = dřív nabídnuté, které uživatel odmítl dodatečně) (písmeno X se přeskakuje, na stránce znamená „nic z toho“ – `LETTERS`, `letter()`, `index()`); `KEPT` drží, co už uživatel vybral, `ON_OFFER_FROM` od kterého písmene se v místě ještě nabízí starší návrhy (po X jen nové), `SKIPPED` místa, kde variantu nechce vůbec (zombie v poušti – při přenosu do modu tam žádnou variantu nedávat a původní smazat). 4. kolo je pro místa odmítnutá třikrát (zombie, enderman): mění tvar moba (výrůstky, kosti a díry, zvířecí vzor), ne jen povrch. Na stránce jde místo i vynechat (`–`, v kódu „vynechat“). Stránka ukazuje vybrané zeleně a nabízí jen to, co ještě chybí (nejnovější kolo, a z minulého jen tam, kde nechal „?“). Od 3. kola platí styl: méně dětské a barevné, víc reálné a přírodní podle oblasti. K tomu je `material(blok, síla, Cover, plochy)`: položí přes moba skutečnou vanilla texturu bloku z client JARu (písek, mech, bláto, kámen…) a nechá mu vlastní stínování. Nepoužívat šedé textury, které hra barví až za běhu (listí, tráva, liány, lekníny). Po dokončení výběru přenést vybrané návrhy do `designs()` (víc vzhledů na jedno místo = víc souborů se stejnou prioritou) a nevybrané smazat.

## Testování

Uživatel během práce pracuje na počítači dál — build a testy jen přes Gradle na pozadí, ve hře testuje uživatel sám.

Java není v PATH. Build běží se stejným JDK a Gradle cache jako Fletching Table:
`JAVA_HOME=%LOCALAPPDATA%/Temp/meow-fletching-26/jdk-25.0.5.1+2`, `GRADLE_USER_HOME=%LOCALAPPDATA%/Temp/meow-fletching-26/gradle-cache`, pak `./gradlew build` a `./gradlew runGameTest` (serverové testy v `src/gametest`, bez okna).

## Návrhy

Každé rozhodnutí předkládat jako volby A / B / C (+ jiné). U designu vždy aspoň 3 varianty, každá s jiným přístupem; málo textu, vanilla styl s mírnou ruční nedokonalostí. Jen přebarvit vanilla texturu nestačí.

Výběr vzhledů dávat jako klikací stránku v `Navrhy/` (stejně jako u Fletching Table): uživatel si zakliká, co se mu líbí, a pošle kód ze spodní lišty. Kód: `mob: místo A+C, místo X, místo ?` — víc písmen = ve hře se střídají, `X` = nic z toho, chce tři jiné návrhy, `?` = nerozhodnuto.

Kolik vzhledů (zadání uživatele 2026-12-05): každé místo podle biomu má mít zatím 2 odlišné vzhledy. Místo podle struktury (pyramida) má jeden vzhled (mumie) a jen jeho menší obměny.
