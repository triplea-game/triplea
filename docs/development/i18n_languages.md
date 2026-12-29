# Translating the UI (*i18n*)

The player chooses the language in Settings > UI Theme > Language. English is the default; German,
French, Italian and Simplified Chinese are marked as beta until a native speaker has reviewed them. A text without a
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
Italian with *tu*, Simplified Chinese addresses the player with 你. Buttons and menu items use the infinitive in German and French and the imperative
in Italian (*Speichern*, *Enregistrer*, *Salva*). Simplified Chinese uses plain verb phrases (*保存*).

| English           | German               | French                     | Italian                   | Simplified Chinese |
|-------------------|----------------------|----------------------------|---------------------------|-------------------|
| game (being played) | Spiel              | partie                     | partita                   | 对局 |
| game (on a map)   | Spiel                | jeu                        | gioco                     | 游戏 |
| map               | Karte                | carte                      | mappa                     | 地图 |
| save game         | Spielstand           | sauvegarde                 | salvataggio               | 存档 |
| player            | Spieler              | joueur                     | giocatore                 | 玩家 |
| host              | Host                 | hôte                       | host                      | 主机 |
| lobby             | Lobby                | lobby                      | lobby                     | 大厅 |
| turn              | Zug                  | tour                       | turno                     | 回合 |
| round             | Runde                | manche                     | round                     | 轮次 |
| phase             | Phase                | phase                      | fase                      | 阶段 |
| unit              | Einheit              | unité                      | unità                     | 单位 |
| territory         | Gebiet               | territoire                 | territorio                | 领土 |
| sea zone          | Seezone              | zone maritime              | zona di mare              | 海区 |
| capital           | Hauptstadt           | capitale                   | capitale                  | 首都 |
| victory city      | Siegstadt            | ville de victoire          | città della vittoria      | 胜利城市 |
| production units (PUs) | Produktionseinheiten (PE) | unités de production (UP) | unità di produzione (UP) | 生产单位（PU） |
| factory           | Fabrik               | usine                      | fabbrica                  | 工厂 |
| purchase          | Einkauf              | achat                      | acquisto                  | 购买 |
| combat move       | Kampfbewegung        | mouvement de combat        | movimento di combattimento | 战斗移动 |
| non-combat move   | Nichtkampfbewegung   | mouvement sans combat      | movimento non di combattimento | 非战斗移动 |
| battle            | Schlacht             | combat                     | battaglia                 | 战斗 |
| battle calculator | Schlachtrechner      | calculateur de bataille    | calcolatore di battaglia  | 战斗计算器 |
| attacker, defender | Angreifer, Verteidiger | attaquant, défenseur    | attaccante, difensore     | 进攻方、防守方 |
| casualties        | Verluste             | pertes                     | perdite                   | 伤亡 |
| hit               | Treffer              | touche                     | colpo                     | 命中 |
| hit points        | Trefferpunkte        | points de vie              | punti ferita              | 生命值 |
| retreat           | Rückzug              | retraite                   | ritirata                  | 撤退 |
| submerge          | abtauchen            | plonger                    | immergersi                | 下潜 |
| scramble          | Alarmstart           | décollage d'urgence        | decollo d'emergenza       | 紧急升空 |
| bombard           | beschießen           | bombarder                  | bombardare                | 炮击 |
| strategic bombing raid | strategischer Bombenangriff | bombardement stratégique | bombardamento strategico | 战略轰炸 |
| anti-aircraft (AA) | Flugabwehr (Flak)   | antiaérien (DCA)           | contraerea (AA)           | 防空炮（AA） |
| transport         | Transporter          | transport                  | trasporto                 | 运输船 |
| amphibious assault | amphibischer Angriff | assaut amphibie           | assalto anfibio           | 两栖进攻 |
| placement         | Platzierung          | placement                  | piazzamento               | 部署 |
| dice, roll        | Würfel, Wurf         | dés, jet                   | dadi, tiro                | 骰子、掷骰 |
| low luck          | Low Luck             | Low Luck                   | Low Luck                  | 低运气 |
| technology        | Technologie          | technologie                | tecnologia                | 科技 |
| politics          | Politik              | politique                  | politica                  | 政治 |
| alliance          | Allianz              | alliance                   | alleanza                  | 联盟 |
| neutral           | neutral              | neutre                     | neutrale                  | 中立 |
| skin (map)        | Skin                 | skin                       | skin                      | 皮肤 |
| AI                | KI                   | IA                         | IA                        | AI |
| Play by Forum (PBF) | Per Forum spielen  | Jouer par forum            | Gioca via forum           | 论坛对局（PBF） |
| Play by Email (PBEM) | Per E-Mail spielen | Jouer par e-mail          | Gioca via e-mail          | 邮件对局（PBEM） |
