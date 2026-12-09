package com.planet_ink.coffee_mud.Tests;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.GridEdge;
import com.planet_ink.coffee_mud.core.tactical.GridEdge.Axis;
import com.planet_ink.coffee_mud.core.tactical.GridTerrain;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayout;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayoutText;
import com.planet_ink.coffee_mud.core.tactical.TacticalRoomLayout;

/** Exercises the shared coordinate and layout contract through authored maps. */
public class TacticalLayoutTest extends StdTest
{
	/** {@inheritDoc} */
	@Override
	public String ID()
	{
		return "TacticalLayoutTest";
	}

	/** {@inheritDoc} */
	@Override
	public String[] getTestGroups()
	{
		return new String[] {"all", "tactical"};
	}

	/** {@inheritDoc} */
	@Override
	public String doTest(final MOB mob, final int metaFlags, final String what, final List<String> commands)
	{
		try
		{
			checkGuardroom();
			checkIrregularShapeAndSnapshots();
			checkRoomPalette();
			checkInvalidInput();
			return null;
		}
		catch(final AssertionError error)
		{
			return error.getMessage();
		}
	}

	private static void checkGuardroom()
	{
		final TacticalLayout.Builder builder = TacticalLayout.builder(3, 3);
		for(int row = 0; row < 3; row++)
		{
			for(int column = 0; column < 3; column++)
				builder.tile(GridCoordinate.at(column, row), GridTerrain.FLOOR);
		}

		final GridCoordinate pillar = GridCoordinate.parse("B2");
		final GridCoordinate table = GridCoordinate.parse("A3");
		final GridCoordinate west = GridCoordinate.parse("A1");
		final GridCoordinate east = GridCoordinate.parse("B1");
		final GridEdge partition = GridEdge.between(west, east);
		final GridEdge northWall = GridEdge.at(0, 0, Axis.HORIZONTAL);
		final TacticalLayout layout = builder.tile(pillar, GridTerrain.SOLID_OBSTACLE)
			.tile(table, GridTerrain.LOW_OBSTACLE).wall(partition).wall(northWall).build();

		final List<String> map = TacticalLayoutText.render(layout);
		check(map.equals(Arrays.asList("   A B C", "   -", "1  .|. .", "2  . # .", "3  T . .")),
			"Guardroom map should render the north wall, shared partition, pillar, and table at their coordinates. Got " + map);
		final String mapLabel = "" + map.get(0).charAt(5) + map.get(3).charAt(0);
		check(GridCoordinate.parse(mapLabel).equals(pillar), "The rendered pillar label should resolve to its authored tile.");
		check(layout.hasWall(GridEdge.between(east, west)), "Both sides should read the same partition.");
		check(layout.hasWall(northWall), "A perimeter wall should be available to the same edge query.");
		check(layout.contains(pillar) && layout.terrainAt(pillar).get().blocksMelee(),
			"A solid pillar occupies a tile and blocks melee.");
		final GridTerrain low = layout.terrainAt(table).get();
		check(low.blocksMovement() && !low.blocksSight() && !low.blocksMelee(),
			"A low obstacle blocks movement without obstructing sight or melee.");

		final TacticalLayout continuousWall = builder.wall(GridEdge.at(1, 0, Axis.HORIZONTAL)).build();
		final GridEdge doorway = GridEdge.at(2, 0, Axis.HORIZONTAL);
		final List<String> edges = TacticalLayoutText.renderWithMarkers(continuousWall, Collections.emptyMap(),
			Collections.singleton(doorway));
		check(edges.get(1).equals("   --- ="),
			"Adjacent walls should connect and the doorway should sit separately under its column. Got " + edges);
	}

	private static void checkIrregularShapeAndSnapshots()
	{
		final GridCoordinate a1 = GridCoordinate.parse("A1");
		final GridCoordinate a2 = GridCoordinate.parse("A2");
		final GridCoordinate b2 = GridCoordinate.parse("B2");
		final GridCoordinate omitted = GridCoordinate.parse("B1");
		final GridTerrain mist = new GridTerrain("fog-fixture", false, true, false);
		final TacticalLayout.Builder builder = TacticalLayout.builder(2, 2)
			.tile(a1, GridTerrain.FLOOR).tile(a2, GridTerrain.FLOOR).tile(b2, GridTerrain.FLOOR);
		final TacticalLayout layout = builder.build();
		final TacticalLayout edited = builder.tile(omitted, mist).build();
		check(layout.isWithinBounds(omitted) && !layout.contains(omitted) && !layout.terrainAt(omitted).isPresent(),
			"The missing corner is within the rectangle and outside playable space.");
		check(layout.contains(b2) && !layout.terrainAt(b2).get().blocksMovement(), "The neighboring floor stays usable.");
		check(TacticalLayoutText.render(layout).equals(Arrays.asList("   A B", "1  .", "2  . .")),
			"The missing corner stays blank on the map.");
		check(edited.terrainAt(omitted).orElse(null) == mist && !layout.contains(omitted),
			"Extending a builder should create an independent snapshot with its custom terrain.");
		check(TacticalLayoutText.render(edited, terrain -> Character.valueOf(terrain == mist ? '~' : '.'))
				.get(1).equals("1  . ~"), "A caller can supply a symbol for new terrain without changing layout code.");
	}

	private static void checkRoomPalette()
	{
		final String source = "terrain=.T%%_\narrivals=A1\nnpcs=A1\n"
			+ "tile.T=oak-table|Oak table|low-obstacle\n"
			+ "tile.%=supply-crate|Supply crate|low-obstacle\n"
			+ "tile.#=pillar|Stone pillar|solid-obstacle\n";
		final TacticalLayout layout = TacticalRoomLayout.parse(source).layout();
		final GridTerrain table = layout.terrainAt(GridCoordinate.parse("B1")).get();
		final GridTerrain crate = layout.terrainAt(GridCoordinate.parse("C1")).get();
		check(table.blocksMovement() && crate.blocksMovement() && !table.blocksSight() && !crate.blocksSight()
			&& !table.blocksMelee() && !crate.blocksMelee(), "Named tiles should inherit the same low obstacle rules");
		check(TacticalLayoutText.render(layout).get(1).equals("1  . T % %")
			&& TacticalLayoutText.legendTerrain(layout).equals(Arrays.asList(crate, GridTerrain.FLOOR, table))
			&& table.displayName().equals("Oak table") && crate.displayName().equals("Supply crate"),
			"Only used terrain should appear in the legend, with a distinct glyph and name for each type");
		reject(() -> TacticalRoomLayout.parse(source + "tile.A=ambiguous|Ambiguous|floor"),
			"A tile definition should reject a combatant marker");
		reject(() -> TacticalRoomLayout.parse(source + "tile.@=ambiguous|Ambiguous|floor"),
			"A tile definition should reject the self marker");
		reject(() -> TacticalRoomLayout.parse(source + "tile.~=wave|Wave|unknown"),
			"A tile definition should require a known terrain profile");
	}

	private static void checkInvalidInput()
	{
		check(GridCoordinate.at(1, 2).equals(GridCoordinate.parse(" b3 ")), "Command coordinates should ignore case and surrounding spaces.");
		check("AA1".equals(GridCoordinate.at(26, 0).label())
			&& GridCoordinate.parse("AA1").equals(GridCoordinate.at(26, 0)), "Column conversion should round trip beyond Z.");
		reject(() -> GridCoordinate.parse("A0"), "A zero row should be rejected.");
		reject(() -> GridCoordinate.parse("A2147483648"), "An overflowing row should be rejected.");
		reject(() -> GridCoordinate.parse("ZZZZZZZZZZZZZZZ1"), "An overflowing column should be rejected.");
		reject(() -> GridEdge.between(GridCoordinate.parse("A1"), GridCoordinate.parse("B2")),
			"Diagonal neighbors should have no shared edge.");
		reject(() -> TacticalLayout.builder(2, 2).tile(GridCoordinate.parse("C1"), GridTerrain.FLOOR),
			"A tile outside the bounds should be rejected.");
		reject(() -> TacticalLayout.builder(2, 2).tile(GridCoordinate.parse("A1"), GridTerrain.FLOOR)
			.wall(GridEdge.at(2, 1, Axis.VERTICAL)).build(), "A wall bordering only omitted or outside space should be rejected.");
	}

	private static void check(final boolean condition, final String message)
	{
		if(!condition)
			throw new AssertionError(message);
	}

	private static void reject(final Runnable action, final String message)
	{
		try
		{
			action.run();
		}
		catch(final IllegalArgumentException expected)
		{
			return;
		}
		throw new AssertionError(message);
	}
}
