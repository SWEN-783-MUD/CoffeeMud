# Epic 2 room geometry

MUD-2.2.1 gives teammates a shared Java model for the tiles and walls inside
one CoffeeMud room. The model lives in
`com.planet_ink.coffee_mud.core.tactical`. It uses Java 8 language features
and can be used without starting a CoffeeMud host.

## Build and query a layout

The builder starts with rectangular bounds and no tiles. Add terrain at each
playable coordinate. An omitted coordinate is outside the playable shape even
when it falls within the rectangle. An obstacle still occupies a tile.

```java
final GridCoordinate a1 = GridCoordinate.parse("A1");
final GridCoordinate b1 = GridCoordinate.parse("B1");
final GridCoordinate a2 = GridCoordinate.parse("A2");
final GridCoordinate b2 = GridCoordinate.parse("B2");

final TacticalLayout layout = TacticalLayout.builder(2, 2)
    .tile(a1, GridTerrain.FLOOR)
    .tile(b1, GridTerrain.FLOOR)
    .tile(a2, GridTerrain.SOLID_OBSTACLE)
    .wall(GridEdge.between(a1, b1))
    .build();
```

`layout.terrainAt(a2)` returns the solid obstacle. `layout.terrainAt(b2)`
is empty. `layout.isWithinBounds(b2)` is true and `layout.contains(b2)` is
false, so callers can distinguish an omitted square from a coordinate outside
the rectangle. `GridEdge.between(b1, a1)` queries the same wall as
`GridEdge.between(a1, b1)`. Use `GridEdge.at(...)` for a perimeter wall.

`GridCoordinate.parse` and `label()` round trip map and command coordinates.
Arrays or algorithms may use the zero-based indices, increasing east and
south. Every tile is five feet wide. The Java codec uses spreadsheet-style
columns past Z so the coordinate type can handle larger fixtures. Maximum
player-facing room dimensions remain a separate decision.

`TacticalLayoutText.render(layout)` returns plain text rows with coordinates,
terrain, and walls. An overload accepts a symbol function for custom terrain.
`TacticalLayoutTest` has complete guardroom and irregular-room examples.

## Check an ordinary step

`TerrainMovement.checkStep(layout, from, to)` checks terrain for one step
between neighboring coordinates. Both endpoints must be walkable. A straight
step needs a clear shared edge. A diagonal also needs both side tiles and
all four edges around the corner to be clear.

```java
final TerrainMovement.StepResult step = TerrainMovement.checkStep(layout, a1, b1);
// step.status() is BLOCKED_WALL and step.blockingEdge() identifies the partition.
```

Use `isAllowed()` to filter steps and `status()` for the reason. A terrain or
missing-square result identifies the tile. A wall result identifies the shared
edge. Legality is symmetric. If several features block a step, the result
identifies the first obstruction encountered by that check. Callers can use
these results when building routes and localizing player feedback.

## Check a proposed route

`TerrainMovement.checkRoute(layout, tiles, diagonalsTaken)` accepts the start
tile followed by at least one step. Pass the participant's current turn
diagonal count. Each straight step costs five feet. Diagonals cost five feet
after an even count and ten feet after an odd count. On open floor, the route
`A3 → B2 → C2 → D1` costs 20 feet and adds two diagonals to a fresh turn.

A clear route returns `distanceFeet()` and `diagonalsAfterRoute()`. A blocked
route returns `failedStepNumber()` and the step's `failure()`, which gives
the same detail as an individual step check. Step numbers start at 1 and
match the destination's zero-based index in the tile list. A blocked result
has no partial distance or updated count. The query can be used for previews.
The encounter action owns updating positions, diagonal counts, and actions
after checking occupancy and the character's movement allowance.

## Track per-encounter positions

Create one `EncounterOccupancy` per encounter and give it the encounter's
immutable layout. Use each participant's stable key, such as the
`EncounterParticipant` instance, so two characters with the same display
name can still be tracked independently.

```java
final EncounterOccupancy<EncounterParticipant> occupancy = new EncounterOccupancy<>(layout);
final EncounterOccupancy.Placement result = occupancy.place(participant, a1);
// If result is PLACED, positionOf(participant) returns a1 and occupantAt(a1) returns participant.
```

Placement requires an existing walkable tile with no occupant. Repeated
placement of the same participant reports `ALREADY_PLACED` and preserves
their original position. Missing squares, blocked terrain, and occupied
tiles have distinct results. Encounter setup selects the starting tiles.

## Preview a Stride

`StridePreview.checkRoute(occupancy, mover, steps, diagonalsTaken, passableOccupants)`
checks a caller-supplied route from the mover's current tile. Include the
first step through the destination in `steps`. The preview reads one
snapshot of positions. Supply the participant keys the mover can pass
under the encounter's rules, such as standing allies and party members
whose tiles remain occupied while unconscious. An occupied final tile
is legal only if the mover already occupies it.

Both sides and all terrain edges around a diagonal must be clear. One
side must also permit passage past creatures. A successful preview
returns the total feet and the resulting diagonal count. A rejection
reports the failing step and the terrain or participant tiles that
blocked it. The encounter action rechecks the route against current
positions and applies Speed and action limits before moving anyone.

## Component responsibilities

| Consumer | Uses | Owns |
| --- | --- | --- |
| Encounter setup | Authored layout and CoffeeMud arrival context | Who joins and where they start |
| Movement, sight, and Strike | Shared coordinates, terrain, and edges | The rules and results of each query or action |
| Map and authoring preview | Read-only layout queries and shared coordinate labels | The display and permitted information |
| Room authoring | Builder validation and terrain definitions | Saving and editing layouts |

A layout snapshot is immutable. Encounter occupancy belongs to each
encounter, so callers can share a layout even as participants move or when
authors build a replacement. Terrain definitions expose separate movement,
sight, and melee flags. A later caller can introduce a terrain definition
without modifying the layout or rendering algorithm.

## Load the live guardroom

`CMLib.tacticalRooms()` resolves the authored guardroom layout for a
CoffeeMud room. The library loads `resources/tactical/guardroom.properties`
when the host starts. To use it in a world, set the following JVM properties
to the actual encounter area name and guardroom ID.

```text
-Dcoffeemud.encounterArea=Training
-Dcoffeemud.tacticalGuardroomId=Training#12
```

The supplied layout assumes west and south approaches. Its `entry.west`
and `entry.south` lists use the direction back from the guardroom into
the hall. The first four west arrivals use A2, A3, A1, and A4 in order.
South arrivals start at C4. The `arrivals` list covers missing or
unmapped entry directions, and `npcs` gives the guard its own starting
area. Within the selected list, setup uses the first free tile for each
participant in encounter order. It refuses to open when a list runs out.

Manual opening and the party-entry handoff use the same managed setup.
After joining closes, the finalizer places the entire admitted roster before
round one begins in enrollment order. A room without a layout can still
start a non-tactical encounter. If the configured board cannot load or fit
everyone, setup reports the problem and releases the room without publishing
any positions.

The resource describes north-to-south terrain rows separated by slashes.
Use `.` for floor, `T` for a low obstacle, `#` for a solid obstacle,
and `_` for an omitted square. Each comma-separated `walls` entry names
a pair of adjacent coordinates. Starting lists are space-separated and
must reference walkable tiles. Optional `door.west` and `door.south` entries
give the map a doorway edge separate from the list of starting squares.
The tile must be walkable and open on that exterior edge. Replace `west`
or `south` with the appropriate cardinal direction.

Use `tile.<symbol>=<id>|<display name>|<profile>` to name a tile type in a
room. The profiles are `floor`, `low-obstacle`, and `solid-obstacle`.
For example, `tile.T=oak-table|Oak table|low-obstacle` names the table and
`tile.~=water|Water|low-obstacle` defines impassable water that allows sight.
The legend lists the terrain used in the room. Use a single printable
ASCII symbol distinct from character markers, walls, doors, and `_`.
The guardroom example uses a single room ID. The assignment manifest
below can map additional rooms.

## Assign layouts to more rooms

Set `-Dcoffeemud.tacticalRoomAssignments=tactical/rooms.properties` to load a
Java properties file under `resources/` at server startup. Each entry maps
a room ID to its layout resource relative to `resources/`.

```properties
Training#21 = tactical/guardroom.properties
Training#22 = tactical/default-room.properties
```

Room IDs are case insensitive. Escape spaces in keys as `\ ` if needed.
Assignments apply within the enabled encounter area. The legacy guardroom ID
takes precedence if configured. An invalid assignment gives a layout error for
that room, while other rooms can still use their own layout or the default.
Fix the authoring data and restart the host.

## Enable a default layout

To give other rooms in the configured encounter area a tactical board, add
`-Dcoffeemud.tacticalDefaultLayouts=true` to the server JVM. This uses
`resources/tactical/default-room.properties`, an open 7-by-7 board with
cardinal starts for the standard six-player party and separate NPC starts.
The configured guardroom retains its authored board. Rooms outside the
encounter area keep ordinary room behavior.

When the flag is off, an unassigned room has no tactical board. An assigned
layout that failed to load is reported as unavailable instead of using a
different board.

## Survey a room before combat

Use `SURVEY` in an observable room with a tactical layout. The command shares
the terrain and coordinates with `TACTICALMAP`. A `=` on a tile edge marks a
visible CoffeeMud exit. The doorway list gives the direction, destination, and
adjacent tile. Use `LOOK` for ordinary room details.

The survey marks visible enemies at their configured opening posts and lists
the possible starting squares for the doorway you used to enter the room.
Starting squares are tried in the listed order. Survey costs no actions and
leaves you in ordinary room exploration. During combat, `TACTICALMAP` shows the
visible doorways and current positions.

## Play the first movement turn

In the configured guardroom, use `KILL <guard name>` to open the encounter.
The party-entry trigger can also start it. The map is available after setup
places the final roster. Use `TACTICALMAP` to see or refresh the board.

Use `STRIDE <coordinate>` on the active turn. This guardroom uses a preset
Speed of 25 feet. The command finds a lowest-cost route, rechecks it against
the live board, spends one encounter action, and redraws the map. It can
cross standing party members and must finish on a free tile. A rejected
move leaves positions, actions, and diagonal usage intact. Ordinary room exits
are unavailable to participants while the tactical encounter is in progress.
After the encounter ends, continue exploring with the usual directional
commands.

This uses the merged Epic 3 initiation and turn-management rules. A living
teammate who is already in the room can be enrolled and placed even if they
are asleep or immobilized.
Stride, Strike, and End Turn use the same action resolver. Spending the
last action hands off to the next participant, including a scheduled guard
turn. Type `ENDTURN` to pass with actions remaining.

## Compare sight modes

The default guardroom playtest starts each viewer in Full Board.
`TACTICALMAP LIMITED` applies terrain sight from that viewer's tile.
`TACTICALMAP FULL` shows eligible participants regardless of terrain
sight. The selection lasts for the viewer's current encounter and costs
no actions. Both modes show the authored terrain and apply CoffeeMud's
existing visibility rules. Epic 3 detection and awareness remain separate.

Enter from the west and open the encounter at A2. The guard at E2 appears
in Full Board and is obscured by the pillar at C2 in Limited. In Limited,
`STRIDE A4` provides a viewing angle around the pillar, and the guard
reappears in the map and legend after the move.

`GeneralEncounter.tacticalView` supplies one filtered snapshot for the map,
legend, and turn label. The server omits unseen participant details from
that snapshot. Both modes keep the terrain in view. A turn belonging to
an unseen participant is labeled without a name.

`TacticalSight` checks open tile interiors against closed opaque tiles
and wall segments. The event search uses exact integer arithmetic for
the rational lines between terrain corners. It accepts any viewing angle
with positive clearance, including openings narrower than the points
sampled in the earlier demo. An omitted square is outside the playable
layout and carries no authored sight blocker of its own. Sight paths,
attack paths, and cover are separate rules.

## Check melee terrain for Strike

Call `GeneralEncounter.meleeTerrain(attacker, defender)` to evaluate the
participants' current tiles. For grid fixtures, use
`new TacticalMelee(layout).evaluate(attackerTile, defenderTile)`.
The query uses solid wall edges and the tiles' melee-blocking flags.

| Terrain result | Open attack path | Defender's terrain cover bonus |
| --- | --- | --- |
| `BLOCKED` | No | 0 |
| `CLEAR` | Yes, including the center-to-center segment | 0 |
| `PARTIAL_COVER` | Yes, through an off-center opening | +2 AC |

A center line that merely touches a wall endpoint or pillar corner still
counts as obstructed. A zero-width gap offers no open attack path.
The result stays the same in both sight modes. Low obstacles and ordinary
creatures are outside this terrain cover rule. Epic 3 checks target
eligibility and weapon reach, rejects blocked paths before rolling, and
applies the cover bonus to the defender's AC during Strike resolution.

## Play in Siplet

Open CoffeeMud's Siplet web client and connect normally. The current
encounter opens a tactical panel beside the feed on a wide viewport and
above it on a narrow one. Use the usual command input for `TACTICALMAP`,
sight mode changes, and `STRIDE`. The panel closes when the character
leaves the encounter or the connection closes.

Siplet advertises `Tactical 1` and `TacticalBoard 1` during GMCP negotiation.
`Tactical.Snapshot` sends the viewer's map in `text` and uses `active: false`
to clear the panel. It sends updates on the session heartbeat when the
view changes.

Clients that advertise `TacticalBoard 1` also receive the tile symbols and
the exact wall and visible doorway edges. `SURVEY` sends the same board
format through `TacticalBoard.Survey`, which Siplet displays in the feed.
Both views draw walls along the shared edges of square tiles. Plain-text
clients use the same viewer-permitted state in their text maps.

## Identify participants from the tactical map

The board uses `@` for you and capital letters for allies. Enemies use
their encounter IDs as markers, with `#` added to the ID in the legend.
The combat legend shows current and maximum HP for each combatant in
the viewer's map. The last visible map freezes those values at knockout.
Use `TACTICALMAP #3` for a visible combatant's name and coordinate or
`STRIKE #3` to attack that opponent. Movement and visibility changes
preserve the identifiers. A name shortcut such as `STRIKE Guard` works
when exactly one eligible opponent matches. If multiple eligible
opponents share a name, the command lists their IDs and tiles.

The guardroom starts in Full Board unless the server is started with
`-Dcoffeemud.tacticalLimitedSightByDefault=true`. Either setting allows
each player to choose the other mode for their current encounter.

### Occupancy after a combat outcome

When combat rules confirm knockout, `GeneralEncounter.setUnconscious`
updates the tactical view and allows teammates to move through the
still-occupied tile. A teammate may never finish their move there.
Ordinary sleep alone does not count as a knockout.
The downed player's own panel keeps the last board they could see and
shows whether the party is still fighting or waiting for a rescue. The
view locks its sight mode and clears when combat ends.

When combat rules confirm an enemy's defeat,
`GeneralEncounter.releaseDefeatedEnemy` frees the tile but keeps the
enemy in the roster and in permitted defeat feedback. Repeated release
is harmless. An explicit reset can create a fresh encounter with its
own positions. The APIs do not apply damage or advance the turn. Epic 3
action resolution must call them and handle those rules.

## Follow the encounter in a scrolling client

Clients without a subscribed tactical panel receive a map when their turn
starts. Between turns the session sends short turn, visible movement and outcome
updates on its existing heartbeat. Changes during the same heartbeat can
be combined into one update. The update uses the viewer's permitted state
and keeps unseen participants out of the text. `TACTICALMAP` remains a free
way to request the full current view. Strike feedback in both clients uses
the same sight mode. It names only combatants the viewer can see, and hit
messages report HP to the player who was hit.

## Verify

From the checkout root, run the CoffeeMud test group with JDK 17 and Python.

```powershell
python tests/run_tests.py --group tactical --skip-standalone
```

This checks the authored map, command-label round trip, shared walls from both
sides, missing squares, custom terrain, snapshot independence, and validation.
It also checks straight steps, clear diagonals, blocked side tiles, all four
wall positions at a corner, missing squares, and legality in both directions.
Route tests verify diagonal costs across Strides and rejection of blocked or
discontinuous routes without partial movement costs.
Occupancy tests verify independent encounters on shared terrain and that
rejected placements preserve the existing positions. Stride preview tests
cover ally passage, occupied destinations, diagonal clearance, and previews
before and after an occupancy change. The guardroom test verifies party
entry, manual opening, and over-capacity placement. It also uses the
registered commands to play a turn, reject illegal moves, and hand the
turn to the next participant. It checks both views before and after movement.
The same guardroom test checks that subscribed GMCP clients receive the
viewer-specific text and a clear message at encounter end.
The geometry tests cover the agreed pillar, wall, and narrow-opening cases
in both directions, along with open, covered, and blocked melee paths.
Run `python tests/run_tests.py --group encounter`
to exercise the integrated lifecycle and turn-resource tests.
