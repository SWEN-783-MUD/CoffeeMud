package com.planet_ink.coffee_mud.Tests;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.tactical.EncounterOccupancy;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.GridEdge;
import com.planet_ink.coffee_mud.core.tactical.GridTerrain;
import com.planet_ink.coffee_mud.core.tactical.StridePreview;
import com.planet_ink.coffee_mud.core.tactical.StridePreview.Result;
import com.planet_ink.coffee_mud.core.tactical.StridePreview.Status;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayout;
import com.planet_ink.coffee_mud.core.tactical.TerrainMovement;

/** Exercises ordinary Stride previews through and around occupied tiles. */
public class StridePreviewTest extends StdTest
{
	private static final String MOVER = "mover";
	private static final String ALLY = "ally";
	private static final String ENEMY = "enemy";
	private static final GridCoordinate A1 = GridCoordinate.parse("A1");
	private static final GridCoordinate A2 = GridCoordinate.parse("A2");
	private static final GridCoordinate B1 = GridCoordinate.parse("B1");
	private static final GridCoordinate B2 = GridCoordinate.parse("B2");
	private static final GridCoordinate C1 = GridCoordinate.parse("C1");

	/** {@inheritDoc} */
	@Override
	public String ID()
	{
		return "StridePreviewTest";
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
			checkCorridor();
			checkDiagonal();
			checkTerrain();
			return null;
		}
		catch(final AssertionError error)
		{
			return error.getMessage();
		}
	}

	private static void checkCorridor()
	{
		final TacticalLayout corridor = TacticalLayout.builder(3, 1).tile(A1, GridTerrain.FLOOR)
			.tile(B1, GridTerrain.FLOOR).tile(C1, GridTerrain.FLOOR).build();
		final EncounterOccupancy<String> encounter = new EncounterOccupancy<>(corridor);
		final List<GridCoordinate> route = Arrays.asList(B1, C1);
		checkRejected(StridePreview.checkRoute(encounter, MOVER, route, 0, Collections.emptySet()),
			Status.MOVER_UNPLACED, 0);
		place(encounter, MOVER, A1);
		place(encounter, ALLY, B1);
		checkCost(StridePreview.checkRoute(encounter, MOVER, route, 1, Collections.singleton(ALLY)), 10, 1);
		if(!A1.equals(encounter.positionOf(MOVER).orElse(null)) || !B1.equals(encounter.positionOf(ALLY).orElse(null))
		|| encounter.occupantAt(C1).isPresent())
			throw new AssertionError("An allowed preview must preserve the mover, ally, and empty destination");

		checkRejected(StridePreview.checkRoute(encounter, MOVER, Collections.singletonList(B1), 0,
			Collections.singleton(ALLY)), Status.OCCUPIED_DESTINATION, 1, B1);
		checkRejected(StridePreview.checkRoute(encounter, MOVER, route, 0, Collections.emptySet()),
			Status.BLOCKED_PASSAGE, 1, B1);
		checkCost(StridePreview.checkRoute(encounter, MOVER, Arrays.asList(B1, A1), 0,
			Collections.singleton(ALLY)), 10, 0);

		place(encounter, ENEMY, C1);
		checkRejected(StridePreview.checkRoute(encounter, MOVER, route, 1, Collections.singleton(ALLY)),
			Status.OCCUPIED_DESTINATION, 2, C1);
		if(!A1.equals(encounter.positionOf(MOVER).orElse(null)) || !ENEMY.equals(encounter.occupantAt(C1).orElse(null)))
			throw new AssertionError("A rejected preview must preserve the mover and the new occupant");

		final EncounterOccupancy<String> blocked = new EncounterOccupancy<>(corridor);
		place(blocked, MOVER, A1);
		place(blocked, ENEMY, B1);
		checkRejected(StridePreview.checkRoute(blocked, MOVER, route, 0, Collections.singleton(ALLY)),
			Status.BLOCKED_PASSAGE, 1, B1);
	}

	private static void checkDiagonal()
	{
		final EncounterOccupancy<String> encounter = new EncounterOccupancy<>(corner().build());
		place(encounter, MOVER, A1);
		final List<GridCoordinate> route = Collections.singletonList(B2);
		checkCost(StridePreview.checkRoute(encounter, MOVER, route, 0, Collections.emptySet()), 5, 1);
		place(encounter, ENEMY, B1);
		checkCost(StridePreview.checkRoute(encounter, MOVER, route, 1, Collections.emptySet()), 10, 2);
		place(encounter, ALLY, A2);
		checkCost(StridePreview.checkRoute(encounter, MOVER, route, 1, Collections.singleton(ALLY)), 10, 2);
		checkRejected(StridePreview.checkRoute(encounter, MOVER, route, 1, Collections.emptySet()),
			Status.BLOCKED_CREATURE_CORNER, 1, B1, A2);

		final EncounterOccupancy<String> twoEnemies = new EncounterOccupancy<>(corner().build());
		place(twoEnemies, MOVER, A1);
		place(twoEnemies, ENEMY, B1);
		place(twoEnemies, "second enemy", A2);
		checkRejected(StridePreview.checkRoute(twoEnemies, MOVER, route, 0, Collections.singleton(ALLY)),
			Status.BLOCKED_CREATURE_CORNER, 1, B1, A2);

		if(!B1.equals(twoEnemies.release(ENEMY).orElse(null)) || twoEnemies.release(ENEMY).isPresent())
			throw new AssertionError("Releasing a defeated actor should clear only its tile");
		checkCost(StridePreview.checkRoute(twoEnemies, MOVER, route, 0, Collections.emptySet()), 5, 1);
		place(twoEnemies, ENEMY, B1);
		checkRejected(StridePreview.checkRoute(twoEnemies, MOVER, route, 0, Collections.emptySet()),
			Status.BLOCKED_CREATURE_CORNER, 1, B1, A2);

		place(encounter, "destination ally", B2);
		checkRejected(StridePreview.checkRoute(encounter, MOVER, route, 0, Collections.singleton("destination ally")),
			Status.OCCUPIED_DESTINATION, 1, B2);
	}

	private static void checkTerrain()
	{
		final GridEdge wall = GridEdge.between(A2, B2);
		final EncounterOccupancy<String> encounter = new EncounterOccupancy<>(corner().wall(wall).build());
		place(encounter, MOVER, A1);
		place(encounter, ENEMY, B1);
		place(encounter, ALLY, A2);
		final Result blocked = StridePreview.checkRoute(encounter, MOVER, Collections.singletonList(B2),
			0, Collections.singleton(ALLY));
		checkRejected(blocked, Status.TERRAIN_REJECTED, 1);
		if(!wall.equals(blocked.terrainFailure().flatMap(TerrainMovement.StepResult::blockingEdge).orElse(null)))
			throw new AssertionError("Passable creatures cannot override a wall along the corner");
	}

	private static TacticalLayout.Builder corner()
	{
		return TacticalLayout.builder(2, 2).tile(A1, GridTerrain.FLOOR).tile(B1, GridTerrain.FLOOR)
			.tile(A2, GridTerrain.FLOOR).tile(B2, GridTerrain.FLOOR);
	}

	private static void place(final EncounterOccupancy<String> encounter, final String participant, final GridCoordinate tile)
	{
		if(encounter.place(participant, tile) != EncounterOccupancy.Placement.PLACED)
			throw new AssertionError("Could not place " + participant + " at " + tile);
	}

	private static void checkCost(final Result result, final int feet, final int diagonals)
	{
		if(!result.isAllowed() || result.failedStepNumber().isPresent()
		|| (result.distanceFeet().orElse(-1) != feet) || (result.diagonalsAfterRoute().orElse(-1) != diagonals))
			throw new AssertionError("Expected " + feet + " feet and " + diagonals + " diagonals, got " + result.status()
				+ " with " + result.distanceFeet() + " feet and " + result.diagonalsAfterRoute() + " diagonals");
	}

	private static void checkRejected(final Result result, final Status status, final int step, final GridCoordinate... tiles)
	{
		if(result.isAllowed() || (result.status() != status) || (result.failedStepNumber().orElse(0) != step)
		|| result.distanceFeet().isPresent() || result.diagonalsAfterRoute().isPresent()
		|| !result.blockingOccupantTiles().equals(Arrays.asList(tiles)))
			throw new AssertionError("Expected " + status + " at step " + step + ", got " + result.status()
				+ " at " + result.failedStepNumber() + " with blockers " + result.blockingOccupantTiles());
	}
}
