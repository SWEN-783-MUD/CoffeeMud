# Rat Mountain Odyssey

The route runs from the Village Square through the foothills, across the
Footbridge, and up to the Rat King's throne. It uses one shared run for Michael,
Kobe, Daniel, and Professor N.

## Local host

Run `python tools/run_rat_mountain.py` with JDK 17. The launcher builds an
isolated server, prints its Siplet address and local login file, and keeps both
listeners on loopback. Use `--accounts <path>` to provide a Java properties file
with passwords keyed by `Michael`, `Kobe`, `Daniel`, and `ProfessorN`. The
launcher otherwise generates passwords in the local run directory. Press
Ctrl+C in the host terminal to stop it.

The local launcher exempts `127.0.0.1` from CoffeeMud's connection throttling
so you can open and reconnect Siplet windows for all four heroes.

To restart an existing build from your own terminal, use
`python tools/run_rat_mountain.py --reuse-runtime <runtime-path>`.
This keeps the original ports and passwords. Each restart begins a fresh
dungeon run and retains the old demo database on disk.

Open `/siplet/rat-mountain-guide.html` on the same Siplet host for the
campaign map, command reference, and a link that opens the game in a new tab.

## Explore and fight

1. Form a party at the Village Square. The smithy is west and the schoolhouse
   is east. Professor N can `SAYTO SMITH TRAIL`, and Daniel can
   `SAYTO SCHOLAR TRAIL`. The innkeeper has directions via Market Lane and
   the North Commons.
2. Go north through Market Lane and the Trail Sign to the Foothill Fork.
   The west branch leads to the Ranger Shelter, where Michael can
   `SAYTO MUSICIAN TRAIL`. The east branch leads to the Stream Bank,
   where Kobe can `GET BLADE FROM CACHE`. Both routes meet at the Near Bank.
   Wield a reward before joining a fight to use its +1 damage bonus.
3. Go north from the Near Bank to the Footbridge. Use `SURVEY` to see
   the bridge lanes, water, rat posts and starting tiles. Use
   `EXPLORE AVOID NOTICE` for a Stealth initiative roll if desired.
   `KILL RAT` opens the encounter. During the fight, use `TACTICALMAP`,
   `STRIDE`, `STRIKE` with the target ID, and `ENDTURN`.
   The combat legend lists visible characters in initiative order and marks
   who is acting, who goes next, and whose turn has passed this round.
   The heroes use M, K, D, and P on the grid. Your own legend entry says
   "You." Professor N. signs in as `ProfessorN`.
4. Keep an ally within two legal steps to discourage the rats from
   converging on you. Professor N can `RAISESHIELD`. Daniel's staff can
   reach across a friendly bridge tile.
5. Defeat all three rats, each with 20 HP, to open the north exit to
   the Lower Switchback. The encounter preserves current HP and restores
   downed victors to 1 HP.
6. Go north through the Upper Switchback to the High Pass. The west path
   from the Lower Switchback loops through the Scree Shelf and Stone
   Windbreak before rejoining the climb.
7. At the High Pass, use `SURVEY` and `KILL RAT`. The 14-by-10 ledge has
   two lanes around a basalt outcrop, loose rubble that provides cover,
   and cliff edges you can't cross. Defeat all five 20 HP rats to open the
   gate north to the Summit Approach.
8. Head north to the Golden Rat Shrine. Gather at the Sacred Pool to the
   west and have one hero `DRINK POOL` to restore the HP of everyone in
   the room. Back at the shrine, the Bell Terrace is east and the Rat
   Temple is north. At the temple, try `SAYTO KEEPER TRAIL`.
9. Go north from the temple and use `SURVEY` in the throne room. The lava
   blocks movement. The golden statue blocks movement, sight, and melee
   through it. Use `KILL RAT KING` to begin the last fight.
10. The Rat King (48 HP) announces a randomly chosen hero. His five
    minions (12 HP each) pursue that hero until they fall unconscious,
    then pick another. The King stays at his throne and strikes up to
    10 feet away while guarded. After the last minion falls, he charges
    the standing hero with the lowest current HP.

A throne room victory or a confirmed wipe at any fight returns the cast
to the Village Square at full HP, restores starter gear and reward
locations, and resets all three encounters and the trail gates.

The Footbridge, High Pass, and throne room layouts are authored in
`resources/tactical/rat-mountain-footbridge.properties`,
`resources/tactical/rat-mountain-high-pass.properties`, and
`resources/tactical/rat-mountain-throne.properties`.
Terrain entries can name an optional glyph color after the terrain profile.
Siplet uses it for the glyph, while the plain-text map uses the same symbol
and the terrain name in its legend.
