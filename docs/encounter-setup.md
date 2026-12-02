# Encounter setup

Production initiation now starts managed setup in `EncounterManager`. The opening attack remains a setup trigger and is not replayed.

- Nearby online teammates receive a joining notification. The initial proximity rule is an adjacent room in the same Area object; Area identity is a temporary instance boundary until dungeon instance identifiers exist.
- `coffeemud.encounterJoinSeconds` configures the joining window (default 15 seconds; zero closes immediately). If nobody eligible is outside, setup skips the countdown.
- The monotonic deadline is fixed at creation. Repeated triggers and arrivals do not extend it. Completed movement reports may enroll current party arrivals strictly before the deadline. Approach is captured from the accepted arrival; duplicate membership is rejected. Participant reads return immutable snapshots.
- Late joining is deliberately unsupported in this implementation. Arrivals at or after the deadline never enroll, including when a scheduler callback is delayed. Entering the physical room does not grant participation. The separate paused rescue path described below is the only post-setup admission exception.
- Pending participants cannot perform room-message actions involving hands, movement, magic or hostility. Information and chat remain available. This is a room-message guard, not a complete audit of commands which mutate state directly.
- Admission closure and activation are separate. A setup finalizer supplies placement and initiative prerequisites and returns READY, BLOCKED with a reason, or FAILED with a reason. Only READY starts round one and grants the first participant actions.
- The default finalizer places the complete roster if the room has a tactical layout. It publishes the board after every participant has a valid tile. An unconfigured room can still start a non-tactical encounter. Round one starts when ready, at the deadline or immediately if no countdown is needed. Placement uses enrollment order. Combat uses initiative order, so rolling initiative preserves existing map markers and target IDs.
- `setSetupFinalizer` installs a provider; `finishSetup` explicitly retries blocked setup after the deadline. FAILED setup reports its reason and releases the room. `cancelSetup` resets exploration activities and frees a pending room slot. These are server APIs, not player commands.
- CoffeeMUD's scheduler runs the deadline callback. Every callback checks original setup and encounter identity. Cancellation/replacement makes old callbacks harmless. Setup timing is separate from rescue timing and future turn timers.

`trySetEncounter` remains a low-level registration API for fixtures/owners that manage their own setup. Production opening paths use managed setup. Resource/actions processing remains synchronous and separate from joining deadlines.

Validation: `python tests/run_tests.py --group encounter --skip-standalone` with JDK 17. `EncounterSetupTest` uses an injected monotonic clock and scheduler, with real party commands and room movement, to test strict admission boundaries without sleeping.

## Combat profiles and initiative

- Admission captures the exploration approach and an immutable `CombatProfile` for each participant. The profile defines maximum HP, AC, speed, initiative modifiers, Dexterity, melee reach, attack and damage dice, and access to a shield. Current HP lives on the character.
- The room can provide authored stats through `EncounterManager.setCombatProfiles`. Existing characters use milestone defaults of AC 14 and 25 feet per Stride, Perception from Wisdom, and Stealth from Dexterity. Equipped melee weapons and shields are checked at admission. A staff gives 10-foot reach. Other attacks use 5-foot reach. Authors configure a character's native maximum and starting HP when creating the character.
- After successful placement, each participant rolls d20 plus Perception. Players who joined with Avoid Notice roll Stealth instead. Ties use Dexterity, then roster order. The results stay with the participants across rounds. Players see the die, modifier, and total at the opening. Rescuers roll on admission to the new round.
- Direct activation for low-level owners and fixtures uses the supplied order.

## Strike and Raise a Shield

- `STRIKE <name | #target-id>` uses the action resolver. It requires a visible enrolled opponent in the same room. In a tactical encounter, weapon reach and an open attack path are checked before a Strike spends an action. Terrain checks and the viewer's identification of the target are separate. An ally between the attacker and target does not block melee by itself.
- A legal Strike rolls d20 plus the profile's attack bonus with penalties of 0, -5, and -10 on successive attacks that turn. Meeting AC hits. Reaching at least AC + 10 crits. A margin of -10 or worse is a critical miss. A natural 20 raises the degree by one and a natural 1 lowers it by one. A miss still spends the action and increments the attack count.
- A hit applies the profile's dice and flat damage. A critical hit doubles their sum. The shared resolver records usage, and the encounter owns HP, knockout, and victory. Strike does not send a native attack or death message.
- A crossed low obstacle beside the defender grants +2 AC when a melee path is open. Existing partial cover from walls or solid terrain also grants +2. Terrain with the `impassable` profile, such as water, blocks movement and provides no cover.
- `RAISESHIELD` spends one action for +2 AC with an equipped shield. The bonus expires when the owner's next turn begins. Use the larger of the cover and shield bonuses.
- Strike feedback identifies only actors the viewer is allowed to see. The attacker gets the attack roll and result. The target gets their own remaining HP. The tactical view shows current turn, the viewer's remaining actions, and the next standing participant if visible.

## NPC turns (MUD-3.7)

`EncounterManager` schedules one-use `NpcTurnController` callbacks through the engine scheduler. Each task captures the encounter, NPC and round. The manager rechecks its ticket, room ownership and active turn under manager-then-encounter locks. Consecutive NPC turns use separate callbacks.

`NpcCombatPolicy` first looks for a valid Strike. Otherwise it searches for the nearest free tile from which it could Strike an eligible player, using the same walls, terrain, diagonal costs, and occupancy as ordinary Stride. The NPC strides as far as it can along that route, then checks again with the remaining actions. When it has no legal action, it ends its turn. A rejected action or an incapacitated NPC also has a bounded fallback so a failed decision cannot strand the round.

Players and NPCs use the same resolver and action budget. Native combat actions stay separate. Players and NPCs form the two encounter sides for this milestone. Owners using low-level direct turn mutations must call `continueTurns` to coordinate outcomes and scheduling. Production submissions and managed lifecycle entry points do this automatically.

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

Accepted rescuers capture their arrival approach and use the authored starting tiles for that entrance. The entire batch must fit on free tiles. If it cannot fit, the encounter stays paused and they can try another entrance before the deadline. `GeneralEncounter.resumeWithRescuers` preserves existing participant order and knockout effects, discards frozen action budgets and starts a new round. In a managed encounter, rescuers roll initiative and are inserted by total and Dexterity. Existing participants keep their original rolls and roster IDs. Existing downed participants remain unconscious and are skipped; standing participants get their ordinary turns/resources. The initial joining window never reopens. Administrative `resumeEncounter` cannot bypass a managed rescue window.

If the party later goes down again, another window may open for other conscious outside teammates. It has a new identity and fixed deadline; the first window's stale callback cannot expire it. Ordinary late joining during active combat remains disabled.
