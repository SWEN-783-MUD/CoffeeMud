package com.planet_ink.coffee_mud.Tests;

import java.util.List;

import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.GridEdge;
import com.planet_ink.coffee_mud.core.tactical.GridTerrain;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayout;
import com.planet_ink.coffee_mud.core.tactical.TacticalMelee;
import com.planet_ink.coffee_mud.core.tactical.TacticalMelee.Result;
import com.planet_ink.coffee_mud.core.tactical.TacticalSight;

/** Checks melee terrain paths and exact center-line cover. */
public class TacticalMeleeTest extends StdTest
{
	/** {@inheritDoc} */
	@Override
	public String ID()
	{
		return "TacticalMeleeTest";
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
			checkPillar();
			checkWalls();
			checkIndependentTerrainProperties();
			return null;
		}
		catch(final AssertionError error)
		{
			return error.getMessage();
		}
	}

	private static void checkPillar()
	{
		final TacticalMelee pillar = new TacticalMelee(floor(3, 3).tile(tile("B2"), GridTerrain.SOLID_OBSTACLE).build());
		checkPath(pillar, "B3", "C2", Result.PARTIAL_COVER, true, 2);
		checkPath(pillar, "C3", "C2", Result.CLEAR, true, 0);
		checkPath(pillar, "B3", "B1", Result.BLOCKED, false, 0);

		final TacticalMelee touching = new TacticalMelee(floor(2, 2).tile(tile("A1"), GridTerrain.SOLID_OBSTACLE)
			.tile(tile("B2"), GridTerrain.SOLID_OBSTACLE).build());
		checkPath(touching, "A2", "B1", Result.BLOCKED, false, 0);

		final TacticalMelee narrow = new TacticalMelee(floor(4, 4).tile(tile("C2"), GridTerrain.SOLID_OBSTACLE)
			.tile(tile("C4"), GridTerrain.SOLID_OBSTACLE).build());
		checkPath(narrow, "A1", "D4", Result.PARTIAL_COVER, true, 2);
	}

	private static void checkWalls()
	{
		final GridEdge partition = GridEdge.between(tile("A1"), tile("B1"));
		checkPath(new TacticalMelee(floor(2, 1).wall(partition).build()), "A1", "B1", Result.BLOCKED, false, 0);

		final TacticalLayout.Builder corner = floor(2, 2).wall(partition);
		checkPath(new TacticalMelee(corner.build()), "A2", "B1", Result.PARTIAL_COVER, true, 2);
		corner.wall(GridEdge.between(tile("B1"), tile("B2")));
		checkPath(new TacticalMelee(corner.build()), "A2", "B1", Result.BLOCKED, false, 0);
	}

	private static void checkIndependentTerrainProperties()
	{
		final TacticalLayout table = floor(3, 1).tile(tile("B1"), GridTerrain.LOW_OBSTACLE).build();
		checkPath(new TacticalMelee(table), "A1", "C1", Result.PARTIAL_COVER, true, 2);

		final TacticalMelee distantTable = new TacticalMelee(floor(4, 1).tile(tile("B1"), GridTerrain.LOW_OBSTACLE).build());
		if(distantTable.evaluate(tile("A1"), tile("D1")) != Result.CLEAR
		|| distantTable.evaluate(tile("D1"), tile("A1")) != Result.PARTIAL_COVER)
			throw new AssertionError("The low obstacle should protect only the defender adjacent to it");
		checkPath(new TacticalMelee(table), "A1", "D1", Result.BLOCKED, false, 0);

		final GridTerrain fog = new GridTerrain("melee-test-fog", false, true, false);
		final TacticalLayout fogBank = floor(3, 1).tile(tile("B1"), fog).build();
		if(new TacticalSight(fogBank).canSee(tile("A1"), tile("C1")))
			throw new AssertionError("The fog should screen sight");
		checkPath(new TacticalMelee(fogBank), "A1", "C1", Result.CLEAR, true, 0);

		final GridTerrain grate = new GridTerrain("melee-test-grate", true, false, true);
		final TacticalLayout grating = floor(3, 1).tile(tile("B1"), grate).build();
		if(!new TacticalSight(grating).canSee(tile("A1"), tile("C1")))
			throw new AssertionError("The grate should permit sight");
		checkPath(new TacticalMelee(grating), "A1", "C1", Result.BLOCKED, false, 0);
	}

	private static void checkPath(final TacticalMelee melee, final String from, final String to, final Result expected,
								  final boolean open, final int bonus)
	{
		final Result result = melee.evaluate(tile(from), tile(to));
		if((result != expected) || (result.hasOpenPath() != open) || (result.armorClassBonus() != bonus)
		|| (melee.evaluate(tile(to), tile(from)) != expected))
			throw new AssertionError("Expected melee " + expected + " between " + from + " and " + to + ", got " + result);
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
