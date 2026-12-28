# Code design

Much of the existing code breaks these rules. Follow them in new code and in the code you change,
even when the code around it does not. Restructuring beyond the change at hand is a separate PR.

- **Reuse or remove first.** Before adding a method, class or option, search all modules for code
  that already does part of the job. Prefer deleting, then extending, then merging near-copies;
  add something new last.
- **Shell: the control flow of an operation is in one method.** It shows the order, the conditions
  and the loops. It asks the core for answers instead of working them out inline.
- **Core: the logic is in functions that return a value and change nothing.** They do not modify
  parameters or fields, and do not touch the delegate bridge, UI, I/O, clock, randomness or locks.
  They may call each other as deeply as is useful.
- **Effects: a helper of the shell performs one effect**, such as sending a notification. It makes
  no game decision and does not start the next step of the flow. `void` methods belong here and in
  the shell, not in the core.
- **Everything a core function reads is in its parameter list.** Pass plain values: numbers, names,
  sets, small records. Where that takes too much unpacking, pass game objects and the parts of the
  game state that are read (`GameMap`, `GameProperties`, `RelationshipTracker`), but not `GameData`,
  and do not call `getData()` on a unit, territory or player. Calling an existing helper that does
  so (many in `Matches`) is fine.
- **Prefer deep functions:** a small signature that hides a lot of logic. If the body says no more
  than the name, keep it where it is used, as a named local variable
  (`final boolean isTrade = ...`).
- **Group classes by feature, not by layer.** Put a new class in the package of its feature, next to
  the classes that change together with it; its Swing UI goes in the same package in `game-headed`.
  Move an existing class only when you are changing it anyway, and never one that is
  `Serializable`: save games depend on its package.
- **Test the core with real values**, without mocks or a loaded map. The shell needs only a few
  tests.

The shape to aim for:

```java
void attemptAction(PoliticalAction action) {
  if (!canAfford(action.cost(), funds)) { // core
    notifyNotEnoughMoney(action); // effect
    return;
  }
  charge(action);
  for (Question question : acceptanceQuestions(action, allies)) { // core: who is asked what
    if (!ask(question)) {
      notifyRejected(action);
      return;
    }
  }
  changeRelationships(action);
}
```
