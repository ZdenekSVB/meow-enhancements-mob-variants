# Plán kompatibility s dalšími mody

Stav k 13. 12. 2026. Všechny body jsou pro MC 26.4 Fabric a ověřené na Modrinthu, že tam mod pro 26.4 existuje. Spolupráce je vždy volitelná: mod se načte i bez nich (`suggests` + `isModLoaded`).

Hotovo:
- **JEI** (0.3.0): kategorie „Vzhledy mobů“, vajíčka vzhledů v seznamu.
- **0.4.0**: Jade + WTHIT (vzhled, místo, schopnost pod mobem), LambDynamicLights (6 svítících vzhledů, horník nejvíc), Mod Menu + Cloth Config (nastavení), EMF/ETF + Fresh Animations (3 režimy v nastavení, výchozí = náš vzhled na jejich modelu), Sodium + Iris se shaderem (ověřeno testem), Xaero's Minimap / World Map a JourneyMap (vlastní ikona na radaru).

## Bez rozhodnutí, jen hlídat

- **EMI / REI**: pro 26.4 zatím nevyšly. EMI umí načíst JEI plugin, takže po vydání stačí ověřit. REI má vlastní API, plugin by se doplnil, až vyjde.
- **Mody na biomy** (Terralith, Biomes O' Plenty a další): naše tagy biomů už obsahují obecné tagy `#c:is_*`, takže jejich pouště, sníh a džungle by měly fungovat. Ověřit jednou ve hře.
- **Vzhledy z datapacků v JEI**: JEI ukazuje jen vzhledy přibalené v modu, protože klient nedostává schopnosti ani loot ze serveru. Šlo by doplnit synchronizací ze serveru, až to bude potřeba.

## Celá série

Stejný seznam (JEI, Jade/WTHIT, Mod Menu, EMF/ETF) se týká i ostatních Meow modů. Pro sjednocení by pravidla patřila do Standardu, podobně jako je tam stavba GUI.
