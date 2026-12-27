# Battle Triggers

A trigger normally fires before or after a step of the game sequence. A battle trigger fires
during a single battle instead: before it, before each of its rounds, or after it. It uses the
same trigger attachment and the same effects as every other trigger.

Battle triggers need the game property `Use Triggers` set to `true`, and like every trigger they
need at least one condition. A rules attachment without options is always met.

## When

| `when` value | Fires |
|---|---|
| `before:eachBattle` | Once, before the first round of a battle. |
| `before:eachBattleRound` | Before each round of a battle, the first one included. |
| `after:eachBattle` | Once, when the fighting is over and before the territory changes hands. |

`after:eachBattleRound` does not exist; use `before:eachBattleRound` for the next round and
`after:eachBattle` for the end. A trigger may list several `when` values.

A battle fires the triggers of its attacker and of its defender, no others. In a land battle the
defender is the owner of the territory, even if only units of an ally defend it. In a sea battle
it is the enemy player with the most units there.

## Which battles

Without the option `eachBattle`, the trigger fires in every battle of its player. `eachBattle`
narrows that down:

```xml
<option name="eachBattle" value="attacker:defender:battleRound:territory1:territory2"/>
```

- `attacker`, `defender`: a player name or `any`.
- `battleRound`: `any`, a round such as `1`, or a range such as `2-4`. For `before:eachBattle`
  the round is 1, for `after:eachBattle` it is the round the battle ended in.
- territories: `any`, or one or more territory names.

`eachBattle` has no effect on a trigger without a battle `when`.

## Examples

### An effect after a battle

China gets 2 PUs after every battle that Japan starts against it, whoever wins. The trigger
belongs to the defender and is narrowed down by attacker and defender.

```xml
<attachment name="conditionAttachmentAlways" attachTo="Chinese" javaClass="games.strategy.triplea.attachments.RulesAttachment" type="player"/>
<attachment name="triggerAttachmentPartisanFunds" attachTo="Chinese" javaClass="games.strategy.triplea.attachments.TriggerAttachment" type="player">
  <option name="conditions" value="conditionAttachmentAlways"/>
  <option name="when" value="after:eachBattle"/>
  <option name="eachBattle" value="Japanese:Chinese:any:any"/>
  <option name="resource" value="PUs"/>
  <option name="resourceCount" value="2"/>
</attachment>
```

### A change from a later round on, in some territories

German armour attacks on a 2 instead of a 3 from the third round of a battle that Germany starts
in Russia or Caucasus. One trigger lowers the value before round 3, one restores it after the
battle. The second one also fires after a battle that ended earlier, where it changes nothing.

```xml
<attachment name="conditionAttachmentAlways" attachTo="Germans" javaClass="games.strategy.triplea.attachments.RulesAttachment" type="player"/>
<attachment name="triggerAttachmentAttritionOn" attachTo="Germans" javaClass="games.strategy.triplea.attachments.TriggerAttachment" type="player">
  <option name="conditions" value="conditionAttachmentAlways"/>
  <option name="when" value="before:eachBattleRound"/>
  <option name="eachBattle" value="Germans:any:3:Russia:Caucasus"/>
  <option name="unitType" value="armour"/>
  <option name="unitProperty" value="attack" count="2"/>
</attachment>
<attachment name="triggerAttachmentAttritionOff" attachTo="Germans" javaClass="games.strategy.triplea.attachments.TriggerAttachment" type="player">
  <option name="conditions" value="conditionAttachmentAlways"/>
  <option name="when" value="after:eachBattle"/>
  <option name="eachBattle" value="Germans:any:any:Russia:Caucasus"/>
  <option name="unitType" value="armour"/>
  <option name="unitProperty" value="attack" count="3"/>
</attachment>
```

## Limits

- The effects are the ordinary trigger effects. They are not tied to the battle: a changed unit
  property stays changed until another trigger changes it back, and it applies to every player
  that uses the unit type.
- Do not add, remove or change the owner of units in the battle territory from a battle trigger;
  the running battle does not notice.
- Only normal battles fire them. Air battles, bombing raids and battles that end without a fight
  (one side has no combat units) do not.
- The battle calculator and the AI apply only battle triggers that change nothing but
  attachments: the property options such as `unitProperty`, and `support`. They skip a battle
  trigger that has a `chance` or any other effect, `activateTrigger` included. They also do not
  apply a property that is only reset
  (`-reset-` without a new value). The "bounded context" battle calculator ignores battle
  triggers.
- The battle calculator and the AI always start their simulated battles with round 1, also when
  the AI estimates the rest of a running battle: `before:eachBattle` and the triggers of the
  first rounds count again there.
- If the dice roll for a `chance` is interrupted (a player loses the connection), the resumed
  battle rolls again and goes on. If the interruption comes later, while the triggers are being
  applied, the rest of that one trigger call is left out.
- In the history, the battle shows a second "Battle in ..." entry after a battle trigger fired.
- A battle that was already running in a save game from an older version fires none.
