# Plán kompatibility s dalšími mody

Stav k 13. 12. 2026. Všechny body jsou pro MC 26.4 Fabric a ověřené na Modrinthu, že tam mod pro 26.4 existuje. Spolupráce je vždy volitelná: mod se načte i bez nich (`suggests` + `isModLoaded`).

Hotovo:
- **JEI** (0.3.0): kategorie „Vzhledy mobů“, vajíčka vzhledů v seznamu.
- **0.4.0**: Jade + WTHIT (vzhled, místo, schopnost pod mobem), LambDynamicLights (6 svítících vzhledů, horník nejvíc), Mod Menu + Cloth Config (nastavení), EMF/ETF + Fresh Animations (3 režimy v nastavení, výchozí = náš vzhled na jejich modelu), Sodium + Iris se shaderem (ověřeno testem), Xaero's Minimap / World Map a JourneyMap (vlastní ikona na radaru).

- **0.4.1**: řádky v Jade/WTHIT podle stylu série (Standard 3.7: název šedě, místo tmavě šedě, schopnost „✦ “ tmavě tyrkysově, nejvýš 4 řádky). Tagy `c:` (S6-A): mod nemá vlastní předměty (vajíčka vzhledů jsou vanilla vajíčka s daty a v JEI je chceme), takže do tagů předmětů `c:` nic nepatří; tagy biomů už berou `#c:is_*`.

## Možná později

Mody, které pro 26.4 Fabric zatím nevyšly (ověřeno 13. 12. 2026). Dopředu se pro ně nic nepíše, viz Standard 3.7.

| Mod | Co by se udělalo |
|---|---|
| EMI | Nejdřív ověřit, jestli EMI samo načte náš JEI plugin (JEMI). Vlastní plugin psát jen tam, kde něco chybí (S4-A). |
| REI | Totéž: nejdřív ověřit, jestli REI načte JEI plugin, a doplnit jen to, co chybí (S4-A). |
| Just Enough Resources | Co který vzhled padá a kde se objevuje, v seznamu receptů. |
| EMI Loot | Drop vzhledů v EMI, až vyjde EMI. |

## Jen hlídat

- **Mody na biomy** (Terralith, Biomes O' Plenty a další): naše tagy biomů už obsahují obecné tagy `#c:is_*`, takže jejich pouště, sníh a džungle by měly fungovat. Ověřit jednou ve hře.
- **Vzhledy z datapacků v JEI**: JEI ukazuje jen vzhledy přibalené v modu, protože klient nedostává schopnosti ani loot ze serveru. Šlo by doplnit synchronizací ze serveru, až to bude potřeba.

## Celá série

Pravidla pro celou sérii (výběr `SERIE S1-A … S7-B`) jsou ve Standardu, bod 3.7. Nová verze jde do hlavní instance i do testovací „Meow Enhancements – kompatibilita“. Společný test (S7-B) dělá uživatel ručně podle scénářů ve Standardu.
