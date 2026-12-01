# Encounter setup

Production initiation now starts managed setup in `EncounterManager`. The opening attack remains a setup trigger and is not replayed.

- Nearby online teammates receive a joining notification. The initial proximity rule is an adjacent room in the same Area object; Area identity is a temporary instance boundary until dungeon instance identifiers exist.
- `coffeemud.encounterJoinSeconds` configures the joining window (default 15 seconds; zero closes immediately). If nobody eligible is outside, setup skips the countdown.
- The monotonic deadline is fixed at creation. Repeated triggers and arrivals do not extend it. Completed movement reports may enroll current party arrivals strictly before the deadline. Approach is captured from the accepted arrival; duplicate membership is rejected. Participant reads return immutable snapshots.
- Late joining is deliberately unsupported in this implementation. Arrivals at or after the deadline never enroll, including when a scheduler callback is delayed. Entering the physical room does not grant participation.
- Pending participants cannot perform room-message actions involving hands, movement, magic or hostility. Information and chat remain available. This is a room-message guard, not a complete audit of commands which mutate state directly.
- Admission closure and activation are separate. A setup finalizer supplies placement and initiative prerequisites and returns READY, BLOCKED with a reason, or FAILED with a reason. Only READY starts round one and grants the first participant actions.
- The default temporary finalizer returns READY using placeholder setup: equal initiative retains enrollment order, and no tactical tile assignment occurs. Round one starts at the joining deadline, or immediately when no countdown is needed. Preset validation, equipment snapshots, real placement and rolled initiative remain future integration work. Complete tactical action rules and rescue/defeat resolution are still required for end-to-end combat.
- `setSetupFinalizer` installs a provider; `finishSetup` explicitly retries blocked setup after the deadline. FAILED setup cannot retry. `cancelSetup` resets exploration activities and frees a pending room slot. These are server APIs, not player commands.
- CoffeeMUD's scheduler runs the deadline callback. Every callback checks original setup and encounter identity. Cancellation/replacement makes old callbacks harmless. Setup timing is separate from future turn timers and rescue timers.

`trySetEncounter` remains a low-level registration API for fixtures/owners that manage their own setup. Production opening paths use managed setup. Resource/actions processing remains synchronous and separate from joining deadlines.

Validation: `python tests/run_tests.py --group encounter --skip-standalone` with JDK 17. `EncounterSetupTest` uses an injected monotonic clock and scheduler, with real party commands and room movement, to test strict admission boundaries without sleeping.

## Explicit numeric stubs

`Combat/EncounterSetupStubs.java` is the default temporary finalizer and documents the future placement, initiative and late-admission integration:

- `getStartingColumn(participant)` and `getStartingRow(participant)` each return `0` as test coordinates. They do not assign a tile or check occupancy.
- `getInitiative(participant)` returns `10` as a test total. It does not roll dice or change turn order.
- `getLateJoinRound(encounter)` returns `-1`, meaning unsupported. A future late-join policy would admit at a separate next-round boundary; it must never reopen initial admission.

These numeric methods deliberately return constants without effects. The temporary `finish` returns READY to exercise the turn loop using enrollment order; the coordinates do not create a valid tactical grid. Replace this permissive provider with real prerequisite validation when placement and initiative become available. Explicit BLOCKED/FAILED providers remain supported.

## Prototype Strike

`STRIKE <target>` submits `StrikeAction` through the same command/library/resolver path as ENDTURN. It requires an active encounter, the actor's current turn, and a visible, physically attackable, enrolled opponent in the same room (players versus NPCs). Each accepted Strike costs one encounter action, increments attack count and deals one HP. Spending the third action advances the turn through the shared resolver. Native MOB action credits are not charged.

`StrikeRulesStubs.isWithinReach` returns true and `getDamage` returns one; every valid prototype Strike hits. Their Javadocs describe future position/reach validation, attack rolls, multiple-attack penalties and damage calculations. Invalid targets and rejected position checks have no HP/resource effects. HP clamps at zero and installs encounter unconsciousness; a knocked-out target rejects further Strikes. The manager checks automatic victory after resolution commits. HP effects are direct encounter-owned mutations; no native weapon attack/death resolution, XP or loot is dispatched.

## Basic NPC turns (MUD-3.7)

`EncounterManager` schedules a one-use `NpcTurnController` through the engine scheduler after activation, resume, or player action resolution. Each task captures the encounter, NPC wrapper and round; manager-held ticket identity additionally prevents duplicate execution and invalidates pre-pause work on resume. Every callback rechecks room ownership and active-turn identity under manager-then-encounter locks. Consecutive NPC turns use separate callbacks rather than recursively running inside a player's command.

`NpcCombatPolicy` chooses the first conscious, visible, living, enrolled opposing player for whom Strike validates. NPCs use the same `ActionResolver`, one-action Strike, prototype damage and attack-count bookkeeping as players. A new decision is made after each action, so a downed target is not struck repeatedly. If no legal Strike exists, the NPC submits End Turn. Rejection, displacement or native inability to act causes a bounded fallback and an owner-driven skip when voluntary End Turn cannot validate. An unexpected callback error releases the NPC turn before propagating to the scheduler logger. Returning control to a player sends a turn notification.

Positive-HP player and NPC participants are temporary opposing sides; explicit faction/team modeling is not yet implemented. Downed/destroyed participants are skipped when the manager continues turns, and zero-HP actors cannot submit ordinary actions. If every enrolled player is down, the manager pauses in AWAITING_RESCUE rather than looping forever through NPC-only rounds. Actual rescue eligibility, countdown and defeat resolution remain unfinished. Victory and player recovery are described below; the entire MUD-3.7 story is not yet complete. Tactical reach and damage calculations still use their documented stubs.

Owners using low-level direct turn mutations must call `continueTurns` to synchronize scheduled work; production command submissions and managed lifecycle entry points do this automatically. The player command library still rejects NPC callers, so NPC behavior cannot impersonate a player submission.

## Victory and encounter knockout (MUD-3.7 / MUD-3.9)

`EncounterHealth` records zero-HP unconsciousness through `Prop_EncounterKnockout`. The effect adds derived sleeping/immobile flags without overwriting base dispositions, changing party membership, moving the character or dispatching native death. It blocks movement, manual waking, preparation actions and native healing/damage/death messages while permitting informational command paths. Knocked-out actors cannot resolve encounter actions, even if unrelated code later changes their HP. It stays in place during the awaiting-rescue pause.

The native resting HP-regeneration bridge skips enrolled encounter actors and characters retaining the knockout effect. Thus native out-of-combat recovery cannot heal combatants during turns or silently revive a defeated NPC after the room slot clears. Mana and movement regeneration are unchanged.

After an action, `EncounterManager.continueTurns` records knockouts, checks for a roster containing players and hostile NPCs, and automatically resolves victory if no hostile is standing. Victory is checked before a party-down pause and can also complete an already paused fight if its final hostile subsequently goes down. It recovers only enrolled downed players to exactly one HP, removes only their encounter knockout effect, preserves conscious players' current HP, and uses normal completion to reset exploration activity, discard remaining actions, invalidate NPC work and release the room. Unrelated sleep/other effects are not removed. Generic administrative completion does not imply victory or perform recovery.

Defeated NPCs retain zero HP and knockout, remain in their rooms, do not yield native corpses/XP, and cannot reopen an encounter or regenerate. No authored terrain, exits or earlier room progress is reset by victory. This health/effect state is runtime-only alongside encounters; durable encounter/outcome persistence across a server restart is not implemented. Explicit world resets/respawns remain separate from victory.

Rescue deadlines, defeat recovery/entrance relocation and encounter-enemy reset are still future work. `EncounterHealth.recoverPlayer` is reusable by future defeat handling; the current all-players-down path continues to pause without granting recovery.

`EncounterRecoveryStubs.getDungeonEntrance(encounterRoom)` is the future defeat destination boundary. For now it returns the global `START` room from `coffeemud.ini` (`New Area#0` in this checkout), rather than a character-specific recall/start room. It performs no recovery or movement. Real dungeon-instance entrance lookup will replace this stub; an unresolved destination returns null and must be handled before defeat relocation commits.
