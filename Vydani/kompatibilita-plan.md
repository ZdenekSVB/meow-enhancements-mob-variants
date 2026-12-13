# Plán kompatibility s dalšími mody

Stav k 13. 12. 2026. Všechny body jsou pro MC 26.4 Fabric a ověřené na Modrinthu, že tam mod pro 26.4 existuje. Spolupráce je vždy volitelná: mod se načte i bez nich (`suggests` + `isModLoaded`).

Hotovo: **JEI** (verze 0.3.0). Kategorie „Vzhledy mobů“: vajíčko, místo, schopnost a drop každého vzhledu. U předmětu (U) ukáže, které vzhledy ho shazují. Vajíčka vzhledů jsou v seznamu JEI jako samostatné předměty.

## K rozhodnutí

| # | Mod (26.4) | Co by to dělalo | Volby | Práce |
|---|---|---|---|---|
| 1 | **Jade** 26.4.1, **WTHIT** 22.1 | Při pohledu na moba ukáže jeho vzhled, místo a schopnost (např. „Zombie – ledovec · zásah zmrazí“) | A obojí · B jen Jade · C nic | malá |
| 2 | **Entity Model Features + Entity Texture Features** (a s nimi oblíbený balíček **Fresh Animations**) | Mění modely a textury zombie, kostlivců, creeperů, pavouků a endermanů. Naše textury mají rozložení podle vanilla modelu a 3D kusy sedí na vanilla částech, takže na cizím modelu můžou vypadat rozbitě. | A u moba s cizím modelem vzhled vypnout (zůstane jejich) · B jen textura, bez 3D kusů · C nechat a jen napsat do popisu | střední, nutný test ve hře |
| 3 | **LambDynamicLights** 4.14 | Svítící vzhledy svítí i do okolí | A jen horník (lampa) · B všechny svítící (krystalový, lišejník, ametystový, svítící pavouk, houbový, horník) · C nic | malá |
| 4 | **Mod Menu** 22 + nastavení | Obrazovka nastavení: šance vzhledu, vypnout schopnosti / zvuky / 3D kusy / drop, zapnout jen některé moby | A Cloth Config přibalený v modu (jako Fletching) · B YACL · C bez nastavení | střední |
| 5 | **Sodium** 0.9.4 + **Iris** 1.12 (shadery) | Jen ověřit, že svícení (render typ „eyes“) a 3D kusy fungují i se shadery | A otestovat a opravit · B zatím ne | malá |

## Bez rozhodnutí, jen hlídat

- **EMI / REI**: pro 26.4 zatím nevyšly. EMI umí načíst JEI plugin, takže po vydání stačí ověřit. REI má vlastní API, plugin by se doplnil, až vyjde.
- **Mody na biomy** (Terralith, Biomes O' Plenty a další): naše tagy biomů už obsahují obecné tagy `#c:is_*`, takže jejich pouště, sníh a džungle by měly fungovat. Ověřit jednou ve hře.
- **Xaero's Minimap**: radar kreslí moby podle jejich modelu, nic dělat netřeba.
- **Vzhledy z datapacků v JEI**: JEI ukazuje jen vzhledy přibalené v modu, protože klient nedostává schopnosti ani loot ze serveru. Šlo by doplnit synchronizací ze serveru, až to bude potřeba.

## Celá série

Stejný seznam (JEI, Jade/WTHIT, Mod Menu, EMF/ETF) se týká i ostatních Meow modů. Pro sjednocení by pravidla patřila do Standardu, podobně jako je tam stavba GUI.
