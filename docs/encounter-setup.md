# Encounter setup

Production initiation now starts managed setup in `EncounterManager`. The opening attack remains a setup trigger and is not replayed.

- Nearby online teammates receive a joining notification. The initial proximity rule is an adjacent room in the same Area object; Area identity is a temporary instance boundary until dungeon instance identifiers exist.
- `coffeemud.encounterJoinSeconds` configures the joining window (default 15 seconds; zero closes immediately). If nobody eligible is outside, setup skips the countdown.
- The monotonic deadline is fixed at creation. Repeated triggers and arrivals do not extend it. Completed movement reports may enroll current party arrivals strictly before the deadline. Approach is captured from the accepted arrival; duplicate membership is rejected. Participant reads return immutable snapshots.
- Late joining is deliberately unsupported in this implementation. Arrivals at or after the deadline never enroll, including when a scheduler callback is delayed. Entering the physical room does not grant participation.
- Pending participants cannot perform room-message actions involving hands, movement, magic or hostility. Information and chat remain available. This is a room-message guard, not a complete audit of commands which mutate state directly.
- Admission closure and activation are separate. A setup finalizer supplies placement and initiative prerequisites and returns READY, BLOCKED with a reason, or FAILED with a reason. Only READY starts round one and grants the first participant actions.
- The default finalizer explicitly reports missing placement and initiative providers. Thus encounters still cannot be played end to end; a countdown does not bypass those requirements. Preset validation, equipment snapshots, tactical placement and initiative ordering are integration work still required. Providers must finalize those prerequisites before reporting READY.
- `setSetupFinalizer` installs a provider; `finishSetup` explicitly retries blocked setup after the deadline. FAILED setup cannot retry. `cancelSetup` resets exploration activities and frees a pending room slot. These are server APIs, not player commands.
- CoffeeMUD's scheduler runs the deadline callback. Every callback checks original setup and encounter identity. Cancellation/replacement makes old callbacks harmless. Setup timing is separate from future turn timers and rescue timers.

`trySetEncounter` remains a low-level registration API for fixtures/owners that manage their own setup. Production opening paths use managed setup. Resource/actions processing remains synchronous and separate from joining deadlines.

Validation: `python tests/run_tests.py --group encounter --skip-standalone` with JDK 17. `EncounterSetupTest` uses an injected monotonic clock and scheduler, with real party commands and room movement, to test strict admission boundaries without sleeping.

## Explicit numeric stubs

`Combat/EncounterSetupStubs.java` is the default blocked finalizer and documents the future placement, initiative and late-admission integration:

- `getStartingColumn(participant)` and `getStartingRow(participant)` each return `0` as test coordinates. They do not assign a tile or check occupancy.
- `getInitiative(participant)` returns `10` as a test total. It does not roll dice or change turn order.
- `getLateJoinRound(encounter)` returns `-1`, meaning unsupported. A future late-join policy would admit at a separate next-round boundary; it must never reopen initial admission.

These methods deliberately return constants without effects. Their numbers are not consumed as valid setup decisions. The default `finish` remains BLOCKED until real providers replace the placeholders.
