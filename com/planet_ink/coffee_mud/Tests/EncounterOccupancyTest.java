package com.planet_ink.coffee_mud.Tests;

import java.util.List;

import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.tactical.EncounterOccupancy;
import com.planet_ink.coffee_mud.core.tactical.EncounterOccupancy.Placement;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.GridEdge;
import com.planet_ink.coffee_mud.core.tactical.GridTerrain;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayout;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayoutText;

/** Exercises encounter-local positions and placement conflicts on shared terrain. */
public class EncounterOccupancyTest extends StdTest
{
	private static final GridCoordinate A1 = GridCoordinate.parse("A1");
	private static final GridCoordinate A2 = GridCoordinate.parse("A2");
	private static final GridCoordinate B1 = GridCoordinate.parse("B1");
	private static final GridCoordinate B2 = GridCoordinate.parse("B2");
	private static final GridCoordinate C1 = GridCoordinate.parse("C1");
	private static final GridCoordinate C2 = GridCoordinate.parse("C2");

	/** {@inheritDoc} */
	@Override
	public String ID()
	{
		return "EncounterOccupancyTest";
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
			final TacticalLayout guardroom = TacticalLayout.builder(3, 2)
				.tile(A1, GridTerrain.FLOOR).tile(B1, GridTerrain.FLOOR).tile(B2, GridTerrain.FLOOR)
				.tile(A2, GridTerrain.LOW_OBSTACLE).tile(C2, GridTerrain.SOLID_OBSTACLE)
				.wall(GridEdge.between(A1, B1)).build();
			checkIndependentEncounters(guardroom);
			checkRejectedPlacements(guardroom);
			return null;
		}
		catch(final AssertionError error)
		{
			return error.getMessage();
		}
	}

	private static void checkIndependentEncounters(final TacticalLayout layout)
	{
		final List<String> initialMap = TacticalLayoutText.render(layout);
		final EncounterOccupancy<String> first = new EncounterOccupancy<String>(layout);
		final EncounterOccupancy<String> second = new EncounterOccupancy<String>(layout);
		if((first.layout() != layout) || (second.layout() != layout))
			throw new AssertionError("Both encounters should use the same authored layout");

		checkPlacement(first, "guard", A1, Placement.PLACED);
		if(second.positionOf("guard").isPresent() || second.occupantAt(A1).isPresent())
			throw new AssertionError("Placing someone in the first encounter should leave the second empty");
		checkPlacement(second, "guard", B1, Placement.PLACED);
		checkPlacement(second, "scout", A1, Placement.PLACED);
		checkPosition(first, "guard", A1);
		checkPosition(second, "guard", B1);
		checkPosition(second, "scout", A1);
		if(first.positionOf("scout").isPresent() || first.occupantAt(B1).isPresent())
			throw new AssertionError("The second encounter's placements should leave the first unchanged");
		if(!second.relocate("guard", B1, B2))
			throw new AssertionError("The second encounter should be able to move its guard south");
		checkPosition(first, "guard", A1);
		checkPosition(second, "guard", B2);
		if(first.occupantAt(B2).isPresent() || second.occupantAt(B1).isPresent())
			throw new AssertionError("Moving the guard must change occupancy only in the second encounter");
		if(!initialMap.equals(TacticalLayoutText.render(layout)))
			throw new AssertionError("Placement and movement should preserve the authored map");
	}

	private static void checkRejectedPlacements(final TacticalLayout layout)
	{
		final EncounterOccupancy<String> occupancy = new EncounterOccupancy<String>(layout);
		checkPlacement(occupancy, "guard", A1, Placement.PLACED);
		checkPlacement(occupancy, "guard", A1, Placement.ALREADY_PLACED);
		checkPlacement(occupancy, "guard", B1, Placement.ALREADY_PLACED);
		checkPlacement(occupancy, "scout", A1, Placement.OCCUPIED);
		checkPlacement(occupancy, "scout", A2, Placement.BLOCKED_TERRAIN);
		checkPlacement(occupancy, "scout", C2, Placement.BLOCKED_TERRAIN);
		checkPlacement(occupancy, "scout", C1, Placement.MISSING_TILE);
		final GridCoordinate d2 = GridCoordinate.parse("D2");
		checkPlacement(occupancy, "scout", d2, Placement.MISSING_TILE);

		checkPosition(occupancy, "guard", A1);
		if(occupancy.positionOf("scout").isPresent())
			throw new AssertionError("A rejected placement should leave the participant unplaced");
		for(final GridCoordinate tile : new GridCoordinate[] {B1, A2, C2, C1, d2})
		{
			if(occupancy.occupantAt(tile).isPresent())
				throw new AssertionError("A rejected placement should leave " + tile + " unoccupied");
		}

		checkPlacement(occupancy, "scout", B1, Placement.PLACED);
		checkPosition(occupancy, "scout", B1);
		checkPosition(occupancy, "guard", A1);
	}

	private static void checkPlacement(final EncounterOccupancy<String> occupancy, final String participant,
									   final GridCoordinate tile, final Placement expected)
	{
		final Placement actual = occupancy.place(participant, tile);
		if(actual != expected)
			throw new AssertionError("Placing " + participant + " at " + tile + " should return " + expected + ", got " + actual);
	}

	private static void checkPosition(final EncounterOccupancy<String> occupancy, final String participant,
									  final GridCoordinate tile)
	{
		if(!tile.equals(occupancy.positionOf(participant).orElse(null)))
			throw new AssertionError(participant + " should be at " + tile);
		if(!participant.equals(occupancy.occupantAt(GridCoordinate.parse(tile.label())).orElse(null)))
			throw new AssertionError(tile + " should be occupied by " + participant);
	}
}
