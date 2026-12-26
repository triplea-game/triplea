# Error Handling And Logging

This document describes the desired general strategy for error handling in TripleA.

In short, TripleA is a thick client, we need to try to handle errors as much as possible
and when we cannot, the audience for the error message is the game-playing user. Errors
generally should be true game crashes, not just the unhappy path of code. For example,
if a user has no network, does not select the right file type, those are not errors.

Error and warning messages are intended for users, should be  quite descriptive in telling
them what happened (in non-technical language) and what they can do to fix the problem.
Most users will assume any message they receive means they need to restart the app,
so try to help them out as much as possible.

## Reporting a problem

Use `Report` (`org.triplea.report`), not a logger. Choose by who needs to know:

| Call | Use it when | The player sees |
|---|---|---|
| `Report.failed("save the game", exception)` | An action failed and we cannot tell why | What failed, with a "Report To TripleA" button |
| `Report.bug("No step node found")` | Something happened that never should | The same |
| `Report.tellPlayer("Port 3300 is in use.", "Close other TripleA games, then try again.")` | We know what is wrong and it is not a bug: no network, the wrong file type, an invalid map | What happened and how to fix it |
| `Report.log("Extracting {}", zip)` | Only a developer would want to know | Nothing: it goes to the log file |

If an exception led to `Report.tellPlayer`, also write it to the log file: `Report.log("Cannot open the port", exception)`.

When the exception, or one that caused it, is a known problem that the user can fix, like a full disk,
the dialog says what is wrong and how to fix it. It has no button then, unless the problem may also be
a bug, like running out of memory. `KnownCause` lists these problems.

Older code still calls a logger (`@Slf4j`). There `log.error` opens the dialog with the report button,
`log.warn` opens the dialog without it, and `log.info` only writes to the log file. Replace these calls
with `Report` in the code you change.
