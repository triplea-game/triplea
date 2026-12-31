# Map Features Change Log

A list of changes to map files that have occurred over time.
Caution, this list might not be complete, please let us know if there is anything missing.

## After 2.7

The host can let players buy units during combat move or non-combat move instead of right before or
after it, with a game option. In a new game, a scan of the map's XML decides how it starts. It looks
at everything from the end of a purchase to the end of the move after it, or where the purchase comes
after the move, from the end of that move to the purchase. The host sees the result as a note under the option,
and more when hovering over it:

| Note under the option | Hover text | Starts |
|---|---|---|
| Recommended for this map | Nothing in this map's rules happens between the two phases. | On |
| Recommended for this map | Some extra information may be visible while buying (AA losses, etc.), but this is deemed minor. | On |
| Not recommended for this map | Between the two phases, *reasons*. You can still turn it on. | Off |
| Unclear for this map | This map's XML has complex features. You can still turn it on. | Off |

The host sees at most three reasons, the most important ones first. They can be: another player can be asked to agree, an opponent can act, dice can be rolled, money can change,
production can change, resources can be spent, technology can be gained, technology can be rolled,
territories can change owner, unit stats can change, units can be added or removed, various rules can
change, what you can buy can change.

The minor case is for AA fire at planes that fly over, fuel costs, an ally's purchase, and triggers
and actions that don't match any of the reasons. The unclear case is for a kind of step that the scan
doesn't know. The scan runs when the map loads, so it doesn't see game options that the host changes
later.

Where the purchase comes after the move, the purchase window opens again with the units the player
planned if something in between changed the player's money, factories, what they can buy, their units
(on the map or waiting to be placed), or enemies in their territories. It also does after loading a game
saved in the purchase step. A change of unit stats doesn't open it. The hover text on such a map adds
"If your money, your units or what you can buy changed, the purchase window opens again before you
pay." after the reasons. On a map with both orders it also says "This map has purchases both before and
after a move, and all of them are merged."

To decide it yourself, add this line to the `<propertyList>`:

```xml
<property name="Merge Purchase and Move" value="false" editable="false"/>
```

- `value`: `true` to buy during the move, `false` to buy in the purchase step only.
- `editable`: `true` if the host can change it, starting from your value. The hover text then adds
  "This map turns it on (or off) by default." With `false`, or without it, the host isn't asked.

This only affects purchases that come right before or right after the same nation's combat move or
non-combat move. A map can mix them, even in one turn, and the property covers all of them. A purchase
between two moves goes with the one after it. Computer
players always buy in the purchase step. Where the purchase comes after the move, planes can't count
on carriers planned during that move, and repairs and money captured in that move wait for the
purchase step, all as without the option.

## 2.6

XML stays the same so that maps can work with 2.5, there are additional files that
now need to be created.

- map.yml file needs to be created and located at top-most folder of a map
- each 'xml' file needs a companion '.notes.html' file containing the game notes.
- description.html file should be created with a map, contains the download description
  that used to be present in 'triplea_maps.yaml'

If a map is set to have a min version of 2.6, then these fields can be deleted from the XML file:
- mapName
- gameName
- notes

## 2.5  and before

### XML Changes

- `<option name="isMechanized"` >> `<option name="isLandTransportable"`
- `<option name="isParatroop"` >> `<option name="isAirTransportable"`
- `="Battleships repair at beginning of round"` >> `="Units Repair Hits Start Turn"`
- `="Battleships repair at end of round"` >> `="Units Repair Hits End Turn"`
- `="conditionType" count="-reset-XOR"` >> `="conditionType" count="-reset-1"`
- `="conditionType" count="XOR"` >> `="conditionType" count="1"`
- `="conditionType" value="XOR"` >> `="conditionType" value="1"`
- `="isImpassible"` >> `="isImpassable"`
- `="isTwoHit" count="-reset-false"` >> `="hitPoints" count="-reset-1"`
- `="isTwoHit" count="-reset-true"` >> `="hitPoints" count="-reset-2"`
- `="isTwoHit" count="false"` >> `="hitPoints" count="1"`
- `="isTwoHit" count="true"` >> `="hitPoints" count="2"`
- `="isTwoHit" value="false"` >> `="hitPoints" count="1"`
- `="isTwoHit" value="true"` >> `="hitPoints" value="2"`
- `="Naval Bombard Casualties Return Fire Restricted"` >> `="Naval Bombard Casualties Return Fire"`
- `="occupiedTerrOf"` >> `="originalOwner"`
- `="SBR Affects Unit Production"` >> `="Damage From Bombing Done To Units Instead Of Territories"`
- `="turns"` >> `="rounds"`
- `="victoryCity" count="-reset-false"` >> `="victoryCity" count="-reset-0"`
- `="victoryCity" count="-reset-true"` >> `="victoryCity" count="-reset-1"`
- `="victoryCity" count="false"` >> `="victoryCity" count="0"`
- `="victoryCity" count="true"` >> `="victoryCity" count="1"`
- `="victoryCity" value="false"` >> `="victoryCity" value="0"`
- `="victoryCity" value="true"` >> `="victoryCity" value="1"`
- `attatchment` >> `attachment`
- `Attatchment` >> `Attachment`
- `attatchTo=` >> `attachTo=`

```
<property name="..." value="...">
   <number min="..." max="..."/>
</property>

>>

<property name="..." value="..." min="..." max="..."/>
```

### XML Deletions

Delete these tags (found under `<property>`)

- `<boolean/>`
- `<string/>`

### map.properties changes

- `color.Impassible=` >> `color.Impassable=`

### sound.properties and sound file changes

- .wav files need to be re-encoded as mp3 (128 or 168Kbps are preferred bit rates)
- all file names in sound.properties need to be updated to match the new '.mp3' suffix
  on sound files.

