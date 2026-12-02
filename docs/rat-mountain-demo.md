# Rat Mountain Odyssey

The first route runs from the Village Square through the foothills to the
Footbridge. It uses one shared run for Michael, Kobe, Daniel, and Professor N.

## Local host

Run `python tools/run_rat_mountain.py` with JDK 17. The launcher builds an
isolated server, prints its Siplet address and local login file, and keeps both
listeners on loopback. Use `--accounts <path>` to provide a Java properties file
with passwords keyed by `Michael`, `Kobe`, `Daniel`, and `ProfessorN`. The
launcher otherwise generates passwords in the local run directory. Press
Ctrl+C in the host terminal to stop it.

To restart an existing build from your own terminal, use
`python tools/run_rat_mountain.py --reuse-runtime <runtime-path>`.
This keeps the original ports and passwords. Each restart begins a fresh
dungeon run and retains the old demo database on disk.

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
4. Keep an ally within two legal steps to discourage the rats from
   converging on you. Professor N can `RAISESHIELD`. Daniel's staff can
   reach across a friendly bridge tile.
5. Defeat all three rats, each with 20 HP, to open the north exit to
   the Lower Switchback. The encounter preserves current HP and restores
   downed victors to 1 HP. A confirmed wipe returns the cast to the Village
   Square at full HP, restores starter gear and rewards, and resets all
   three rats.

The Footbridge layout is authored in `resources/tactical/rat-mountain-footbridge.properties`.
Terrain entries can name an optional glyph color after the terrain profile.
Siplet uses it for the glyph, while the plain-text map uses the same symbol
and the terrain name in its legend.
