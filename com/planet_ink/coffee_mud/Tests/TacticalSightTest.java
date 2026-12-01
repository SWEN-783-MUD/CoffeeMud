package com.planet_ink.coffee_mud.Tests;

import java.util.List;

import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.GridEdge;
import com.planet_ink.coffee_mud.core.tactical.GridEdge.Axis;
import com.planet_ink.coffee_mud.core.tactical.GridTerrain;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayout;
import com.planet_ink.coffee_mud.core.tactical.TacticalSight;

/** Exercises the sight outcomes agreed in the area-to-area reference. */
public class TacticalSightTest extends StdTest
{
	/** {@inheritDoc} */
	@Override
	public String ID()
	{
		return "TacticalSightTest";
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
			checkReferenceLayouts();
			checkSightTerrain();
			checkLongWall();
			return null;
		}
		catch(final AssertionError error)
		{
			return error.getMessage();
		}
	}

	private static void checkReferenceLayouts()
	{
		final TacticalLayout pillar = floor(3, 3).tile(tile("B2"), GridTerrain.SOLID_OBSTACLE).build();
		checkSight(pillar, "B3", "C2", true);
		checkSight(pillar, "B3", "B1", false);

		final TacticalLayout.Builder corner = floor(2, 2).wall(GridEdge.between(tile("A1"), tile("B1")));
		checkSight(corner.build(), "A2", "B1", true);
		checkSight(corner.wall(GridEdge.between(tile("B1"), tile("B2"))).build(), "A2", "B1", false);

		final TacticalLayout touching = floor(2, 2).tile(tile("A1"), GridTerrain.SOLID_OBSTACLE)
			.tile(tile("B2"), GridTerrain.SOLID_OBSTACLE).build();
		checkSight(touching, "A2", "B1", false);

		final TacticalLayout narrow = floor(4, 4).tile(tile("C2"), GridTerrain.SOLID_OBSTACLE)
			.tile(tile("C4"), GridTerrain.SOLID_OBSTACLE).build();
		checkSight(narrow, "A1", "D4", true);
	}

	private static void checkSightTerrain()
	{
		final TacticalLayout table = floor(1, 3).tile(tile("A2"), GridTerrain.LOW_OBSTACLE).build();
		checkSight(table, "A1", "A3", true);
		final GridTerrain mist = new GridTerrain("sight-test-mist", false, true, false);
		checkSight(floor(1, 3).tile(tile("A2"), mist).build(), "A1", "A3", false);
		checkSight(floor(1, 3).build(), "A1", "A4", false);
	}

	private static void checkLongWall()
	{
		final int length = 4000;
		final TacticalLayout.Builder builder = TacticalLayout.builder(length + 1, 2);
		for(int column = 0; column < length; column++)
		{
			builder.tile(GridCoordinate.at(column, 0), GridTerrain.FLOOR);
			builder.wall(GridEdge.at(column, 1, Axis.HORIZONTAL));
		}
		final GridCoordinate beyondWall = GridCoordinate.at(length, 1);
		builder.tile(beyondWall, GridTerrain.FLOOR);
		checkSight(builder.build(), "A1", beyondWall.label(), true);
	}

	private static void checkSight(final TacticalLayout layout, final String from, final String to, final boolean expected)
	{
		final TacticalSight sight = new TacticalSight(layout);
		if((sight.canSee(tile(from), tile(to)) != expected) || (sight.canSee(tile(to), tile(from)) != expected))
			throw new AssertionError("Expected sight " + expected + " between " + from + " and " + to + " in both directions");
	}

	private static TacticalLayout.Builder floor(final int width, final int height)
	{
		final TacticalLayout.Builder builder = TacticalLayout.builder(width, height);
		for(int row = 0; row < height; row++)
		{
			for(int column = 0; column < width; column++)
				builder.tile(GridCoordinate.at(column, row), GridTerrain.FLOOR);
		}
		return builder;
	}

	private static GridCoordinate tile(final String label)
	{
		return GridCoordinate.parse(label);
	}
}
