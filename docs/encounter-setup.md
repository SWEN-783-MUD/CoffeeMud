# Encounter setup

Production initiation now starts managed setup in `EncounterManager`. The opening attack remains a setup trigger and is not replayed.

- Nearby online teammates receive a joining notification. The initial proximity rule is an adjacent room in the same Area object; Area identity is a temporary instance boundary until dungeon instance identifiers exist.
- `coffeemud.encounterJoinSeconds` configures the joining window (default 15 seconds; zero closes immediately). If nobody eligible is outside, setup skips the countdown.
- The monotonic deadline is fixed at creation. Repeated triggers and arrivals do not extend it. Completed movement reports may enroll current party arrivals strictly before the deadline. Approach is captured from the accepted arrival; duplicate membership is rejected. Participant reads return immutable snapshots.
- Late joining is deliberately unsupported in this implementation. Arrivals at or after the deadline never enroll, including when a scheduler callback is delayed. Entering the physical room does not grant participation. The separate paused rescue path described below is the only post-setup admission exception.
- Pending participants cannot perform room-message actions involving hands, movement, magic or hostility. Information and chat remain available. This is a room-message guard, not a complete audit of commands which mutate state directly.
- Admission closure and activation are separate. A setup finalizer supplies placement and initiative prerequisites and returns READY, BLOCKED with a reason, or FAILED with a reason. Only READY starts round one and grants the first participant actions.
- The default finalizer places the complete roster if the room has a tactical layout. It publishes the board after every participant has a valid tile. An unconfigured room can still start a non-tactical encounter. Round one starts at the deadline, or immediately if no countdown is needed, in enrollment order. Preset validation, equipment snapshots, and rolled initiative remain future integration work.
- `setSetupFinalizer` installs a provider; `finishSetup` explicitly retries blocked setup after the deadline. FAILED setup reports its reason and releases the room. `cancelSetup` resets exploration activities and frees a pending room slot. These are server APIs, not player commands.
- CoffeeMUD's scheduler runs the deadline callback. Every callback checks original setup and encounter identity. Cancellation/replacement makes old callbacks harmless. Setup timing is separate from rescue timing and future turn timers.

`trySetEncounter` remains a low-level registration API for fixtures/owners that manage their own setup. Production opening paths use managed setup. Resource/actions processing remains synchronous and separate from joining deadlines.

Validation: `python tests/run_tests.py --group encounter --skip-standalone` with JDK 17. `EncounterSetupTest` uses an injected monotonic clock and scheduler, with real party commands and room movement, to test strict admission boundaries without sleeping.

## Explicit numeric stubs

`Combat/EncounterSetupStubs.java` is a placeholder provider used by tests. It documents future initiative and late-admission integration:

- `getStartingColumn(participant)` and `getStartingRow(participant)` each return `0` as test coordinates. They do not assign a tile or check occupancy.
- `getInitiative(participant)` returns `10` as a test total. It does not roll dice or change turn order.
- `getLateJoinRound(encounter)` returns `-1`, meaning unsupported. A future late-join policy would admit at a separate next-round boundary; it must never reopen initial admission.

The placeholder `finish` returns READY so tests can exercise the turn loop using enrollment order. Production setup uses the authored starting areas for tactical placement. Initiative still uses enrollment order.

## Prototype Strike

`STRIKE <target>` submits `StrikeAction` through the same command/library/resolver path as ENDTURN. It requires an active encounter, the actor's current turn, and a visible, physically attackable, enrolled opponent in the same room (players versus NPCs). Player targeting follows the selected tactical sight mode. A guessed concealed name gets the same response as an unknown name. Each accepted Strike costs one encounter action, increments attack count and deals one HP. Spending the third action advances the turn through the shared resolver. Native MOB action credits are not charged.

`StrikeRulesStubs.isWithinReach` returns true and `getDamage` returns one; every valid prototype Strike hits. Their Javadocs describe future position/reach validation, attack rolls, multiple-attack penalties and damage calculations. Invalid targets and rejected position checks have no HP/resource effects. HP clamps at zero and installs encounter unconsciousness; a knocked-out target rejects further Strikes. The manager checks automatic victory after resolution commits. HP effects are direct encounter-owned mutations; no native weapon attack/death resolution, XP or loot is dispatched.

Each player sees the names of combatants visible to them. A hit involving one visible combatant refers to the other anonymously. Only the target receives their own HP.

## Basic NPC turns (MUD-3.7)

`EncounterManager` schedules a one-use `NpcTurnController` through the engine scheduler after activation, resume, or player action resolution. Each task captures the encounter, NPC wrapper and round; manager-held ticket identity additionally prevents duplicate execution and invalidates pre-pause work on resume. Every callback rechecks room ownership and active-turn identity under manager-then-encounter locks. Consecutive NPC turns use separate callbacks rather than recursively running inside a player's command.

`NpcCombatPolicy` chooses the first conscious, visible, living, enrolled opposing player for whom Strike validates. NPCs use the same `ActionResolver`, one-action Strike, prototype damage and attack-count bookkeeping as players. A new decision is made after each action, so a downed target is not struck repeatedly. If no legal Strike exists, the NPC submits End Turn. Rejection, displacement or native inability to act causes a bounded fallback and an owner-driven skip when voluntary End Turn cannot validate. An unexpected callback error releases the NPC turn before propagating to the scheduler logger. Returning control to a player sends a turn notification.

Positive-HP player and NPC participants are temporary opposing sides; explicit faction/team modeling is not yet implemented. Downed/destroyed participants are skipped when the manager continues turns, and zero-HP actors cannot submit ordinary actions. If every enrolled player is down, the manager resolves defeat unless an eligible conscious outside teammate remains. With an eligible rescuer it pauses in AWAITING_RESCUE and opens the fixed rescue window described below. Victory and player recovery are described below; the entire MUD-3.7 story is not yet complete. Tactical reach and damage calculations still use their documented stubs.

Owners using low-level direct turn mutations must call `continueTurns` to synchronize scheduled work; production command submissions and managed lifecycle entry points do this automatically. The player command library still rejects NPC callers, so NPC behavior cannot impersonate a player submission.

## Victory and encounter knockout (MUD-3.7 / MUD-3.9)

`EncounterHealth` records zero-HP unconsciousness through `Prop_EncounterKnockout`. The effect adds derived sleeping/immobile flags without overwriting base dispositions, changing party membership, moving the character or dispatching native death. It blocks movement, manual waking, preparation actions and native healing/damage/death messages while permitting informational command paths. Knocked-out actors cannot resolve encounter actions, even if unrelated code later changes their HP. It stays in place during the awaiting-rescue pause.

The room manager synchronizes tactical occupancy as it processes knockouts. A downed player stays on their tile. Allies can pass through that tile, and everyone needs a free destination. A defeated NPC frees its tile, with its last position retained for the visible defeat entry.

The native resting HP-regeneration bridge skips enrolled encounter actors and characters retaining the knockout effect. Thus native out-of-combat recovery cannot heal combatants during turns or silently revive a defeated NPC after the room slot clears. Mana and movement regeneration are unchanged.

After an action, `EncounterManager.continueTurns` records knockouts, checks for a roster containing players and hostile NPCs, and automatically resolves victory if no hostile is standing. Victory is checked before a party-down pause and can also complete an already paused fight if its final hostile subsequently goes down. It recovers only enrolled downed players to exactly one HP, removes only their encounter knockout effect, preserves conscious players' current HP, and uses normal completion to reset exploration activity, discard remaining actions, invalidate NPC work and release the room. Unrelated sleep/other effects are not removed. Generic administrative completion does not imply victory or perform recovery.

Defeated NPCs retain zero HP and knockout, remain in their rooms, do not yield native corpses/XP, and cannot reopen an encounter or regenerate. No authored terrain, exits or earlier room progress is reset by victory. This health/effect state is runtime-only alongside encounters; durable encounter/outcome persistence across a server restart is not implemented. Explicit world resets/respawns remain separate from victory.

`EncounterHealth.recoverPlayer` is shared by victory and defeat. A successful rescue grants no recovery to players already knocked out; they remain unconscious until the eventual outcome.

`EncounterRecoveryStubs.getDungeonEntrance(encounterRoom)` is the defeat destination boundary. For now it returns the global `START` room from `coffeemud.ini` (`New Area#0` in this checkout), rather than a character-specific recall/start room. It performs no recovery or movement. Real dungeon-instance entrance lookup will replace this stub; an unresolved destination returns null and must be handled before defeat relocation commits.

## Defeat and retry (MUD-3.10)

When every enrolled player is down and at least one hostile remains standing, the manager checks live online party rosters for conscious outside teammates in the same Area object (the temporary dungeon-instance boundary). An eligible rescuer opens the fixed rescue window described below. If no eligible rescuer exists, defeat resolves immediately. A later owner check may resolve a paused fight if its last eligible rescuer leaves/becomes unavailable; otherwise the deadline guarantees resolution. Ordinary late joining remains disabled.

`EncounterEnemySnapshot` captures the original room and full maximum HP of exactly the enrolled enemies at registration, before damage/displacement. Defeat validates the shared entrance and every enemy snapshot/player object before changing health or placement. It then resets those NPCs, including enemies defeated earlier in this attempt, clears their encounter KO effects, and restores their original rooms and captured full HP. A retry opens a new encounter and places the reset enemies on a fresh board using the room's authored starts. Native-dead/destroyed NPCs are reported as an unavailable reset snapshot rather than silently recreated.

Only enrolled downed players recover to one HP and move to the shared entrance stub; personal recall rooms are ignored. Transport does not bring followers or mounts, party membership stays intact, and outside teammates are not moved or healed. Standard completion discards actions, resets enrolled exploration activity, invalidates NPC callbacks, clears snapshots and frees the room for a retry. Inventory and XP are untouched. Earlier cleared enemies, room terrain and exits are outside the reset scope.

If the entrance or a reset prerequisite cannot be resolved, defeat recovery stays paused and reports the reason without partially healing, resetting or transporting anyone. After fixing the prerequisite, `continueTurns`/`finishDefeat` can retry the outcome. Repeated successful outcome checks and stale callbacks cannot repeat recovery or reset a replacement encounter. Generic administrative completion remains separate from outcome resolution.

## Rescue window (MUD-3.10)

When all enrolled players are down but a conscious online teammate remains outside in the same Area, the manager pauses combat and opens one rescue window. `coffeemud.encounterRescueSeconds` defaults to 15. Outside candidates receive the fight's room description and remaining seconds; enrolled players are told they remain unconscious. The monotonic deadline is fixed. Repeated checks do not restart it or repeat notifications. Ordinary actions and NPC callbacks cannot act during the pause.

`EncounterRescueWindow` identity binds its engine callback to this opportunity. Early callbacks reschedule only the original remaining duration. At expiry the regular prevalidated defeat path runs even if eligible outsiders still exist. An invalid entrance/reset prerequisite can block that commit, but expiry remains permanent: a late rescuer cannot reopen it or undo defeat. Fixing the prerequisite allows an owner retry. Completion, cancellation, replacement and successful rescue invalidate old callbacks.

Only completed directional movement into the encounter room can rescue. The manager checks the source connection, Area boundary, live party eligibility, consciousness, session/position revision and the strict deadline under the party character lock. An arrival accepted exactly at or after the cutoff loses to expiry even if the timer is delayed. Multiple valid arrivals in the same completed batch join together; duplicate/stale reports cannot grant membership twice.

Accepted rescuers capture their arrival approach and use the authored starting tiles for that entrance. The entire batch must fit on free tiles. If it cannot fit, the encounter stays paused and they can try another entrance before the deadline. `GeneralEncounter.resumeWithRescuers` preserves existing participant order and knockout effects, discards frozen action budgets and starts a new round. With equal stub initiative, rescuers append in arrival order; rolled initiative insertion remains future work. Existing downed participants remain unconscious and are skipped; standing participants get their ordinary turns/resources. The initial joining window never reopens. Administrative `resumeEncounter` cannot bypass a managed rescue window.

If the party later goes down again, another window may open for other conscious outside teammates. It has a new identity and fixed deadline; the first window's stale callback cannot expire it. Ordinary late joining during active combat remains disabled.
