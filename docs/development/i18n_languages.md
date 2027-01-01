# Translating the UI (*i18n*)

The player chooses the language in Settings > Appearance > Language. English is the default; German,
French and Italian are marked as beta until a native speaker has reviewed them. A text without a
translation is shown in English, so a language does not have to be complete.

## Where the texts are

`game-app/game-core/src/main/resources/i18n/<area>.properties` has the English texts of an area of
the UI, `<area>_de.properties` the German ones, and so on. The files are UTF-8: write `é`, not
`\u00E9`. The area is also the first part of the key:

```java
new JLabel(I18n.text("startup.SetupPanel.name.Lbl"));
I18n.text("startup.PlayerSelectorRow.btn.Alliances.Tltp", allianceName);
```

## Adding or changing a text

- `common.properties` has the standard buttons and labels, like *Cancel*. Use it only for the same
  word in the same role; another language may need two words where English has one.
- Add the key to the English file and use it in the code as one complete string literal. A test
  compares the keys in the code with the files, so it needs to see the whole key.
- The key of a game option is `settings.GameProperty.` and its name without spaces, and its English
  text is the name. It needs no change in the code.
- Add the translations you can. `just translation-gaps` lists the missing ones.
- When you change the meaning of an English text, change its translations or delete them.
- Write whole sentences with placeholders (`%s`, `%d`), not fragments joined in the code: the word
  order differs between languages. A translation can reorder placeholders as `%2$s ... %1$s`.
- Use separate keys for singular and plural (`...unit.one`, `...unit.many`).
- With arguments, a percent sign is written `%%`; without arguments, `%`.

## What stays English

- Everything that is saved or sent to other players: history, player type labels, property names,
  chat commands. Others may use another language. To show such a value in the UI, translate it where
  it is displayed, like `PlayerTypes.getDisplayName`.
- Names from maps: units, territories, players, technologies, game notes.
- Logs, exceptions, error reports, map maker tools and the texts of bots.

Do not call `I18n.text` in a static field or an enum constructor that `ClientSetting` can load: that
happens before the language is set. Keep the key there and get the text when it is displayed.

## Terms

Use these for the same thing everywhere. German addresses the player with *du*, French with *vous*,
Italian with *tu*. Buttons and menu items use the infinitive in German and French and the imperative
in Italian (*Speichern*, *Enregistrer*, *Salva*).

| English           | German               | French                     | Italian                   |
|-------------------|----------------------|----------------------------|---------------------------|
| game (being played) | Spiel              | partie                     | partita                   |
| game (on a map)   | Spiel                | jeu                        | gioco                     |
| map               | Karte                | carte                      | mappa                     |
| save game         | Spielstand           | sauvegarde                 | salvataggio               |
| player            | Spieler              | joueur                     | giocatore                 |
| host              | Host                 | hôte                       | host                      |
| lobby             | Lobby                | lobby                      | lobby                     |
| turn              | Zug                  | tour                       | turno                     |
| round             | Runde                | manche                     | round                     |
| phase             | Phase                | phase                      | fase                      |
| unit              | Einheit              | unité                      | unità                     |
| territory         | Gebiet               | territoire                 | territorio                |
| sea zone          | Seezone              | zone maritime              | zona di mare              |
| capital           | Hauptstadt           | capitale                   | capitale                  |
| victory city      | Siegstadt            | ville de victoire          | città della vittoria      |
| production units (PUs) | Produktionseinheiten (PE) | unités de production (UP) | unità di produzione (UP) |
| factory           | Fabrik               | usine                      | fabbrica                  |
| purchase          | Einkauf              | achat                      | acquisto                  |
| combat move       | Kampfbewegung        | mouvement de combat        | movimento di combattimento |
| non-combat move   | Nichtkampfbewegung   | mouvement sans combat      | movimento non di combattimento |
| battle            | Schlacht             | combat                     | battaglia                 |
| battle calculator | Schlachtrechner      | calculateur de bataille    | calcolatore di battaglia  |
| attacker, defender | Angreifer, Verteidiger | attaquant, défenseur    | attaccante, difensore     |
| casualties        | Verluste             | pertes                     | perdite                   |
| hit               | Treffer              | touche                     | colpo                     |
| hit points        | Trefferpunkte        | points de vie              | punti ferita              |
| retreat           | Rückzug              | retraite                   | ritirata                  |
| submerge          | abtauchen            | plonger                    | immergersi                |
| scramble          | Alarmstart           | décollage d'urgence        | decollo d'emergenza       |
| bombard           | beschießen           | bombarder                  | bombardare                |
| strategic bombing raid | strategischer Bombenangriff | bombardement stratégique | bombardamento strategico |
| anti-aircraft (AA) | Flugabwehr (Flak)   | antiaérien (DCA)           | contraerea (AA)           |
| transport         | Transporter          | transport                  | trasporto                 |
| amphibious assault | amphibischer Angriff | assaut amphibie           | assalto anfibio           |
| placement         | Platzierung          | placement                  | piazzamento               |
| dice, roll        | Würfel, Wurf         | dés, jet                   | dadi, tiro                |
| low luck          | Low Luck             | Low Luck                   | Low Luck                  |
| technology        | Technologie          | technologie                | tecnologia                |
| politics          | Politik              | politique                  | politica                  |
| alliance          | Allianz              | alliance                   | alleanza                  |
| neutral           | neutral              | neutre                     | neutrale                  |
| skin (map)        | Skin                 | skin                       | skin                      |
| AI                | KI                   | IA                         | IA                        |
| Play by Forum (PBF) | Per Forum spielen  | Jouer par forum            | Gioca via forum           |
| Play by Email (PBEM) | Per E-Mail spielen | Jouer par e-mail          | Gioca via e-mail          |
