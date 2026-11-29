package com.planet_ink.coffee_mud.Tests;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.GridEdge;
import com.planet_ink.coffee_mud.core.tactical.GridTerrain;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayout;
import com.planet_ink.coffee_mud.core.tactical.TerrainMovement;
import com.planet_ink.coffee_mud.core.tactical.TerrainMovement.RouteResult;
import com.planet_ink.coffee_mud.core.tactical.TerrainMovement.Status;
import com.planet_ink.coffee_mud.core.tactical.TerrainMovement.StepResult;

/** Exercises terrain passage, strict corner clearance, and route costs. */
public class TerrainMovementTest extends StdTest
{
	private static final GridCoordinate A1 = GridCoordinate.parse("A1");
	private static final GridCoordinate A2 = GridCoordinate.parse("A2");
	private static final GridCoordinate B1 = GridCoordinate.parse("B1");
	private static final GridCoordinate B2 = GridCoordinate.parse("B2");

	/** {@inheritDoc} */
	@Override
	public String ID()
	{
		return "TerrainMovementTest";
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
			checkWalledCorridor();
			checkMultiTileBarrier();
			checkCornerClearance();
			checkIrregularRoom();
			checkRouteCosts();
			checkBlockedRoutes();
			checkInvalidRoutes();
			return null;
		}
		catch(final AssertionError error)
		{
			return error.getMessage();
		}
	}

	private static void checkGuardroom()
	{
		final GridCoordinate a3 = GridCoordinate.parse("A3");
		final GridCoordinate b3 = GridCoordinate.parse("B3");
		final GridCoordinate c1 = GridCoordinate.parse("C1");
		final GridTerrain mist = new GridTerrain("mist", false, true, true);
		final GridEdge partition = GridEdge.between(A1, B1);
		final TacticalLayout guardroom = TacticalLayout.builder(3, 3)
			.tile(A1, GridTerrain.FLOOR).tile(B1, GridTerrain.FLOOR).tile(c1, GridTerrain.FLOOR)
			.tile(A2, mist).tile(B2, GridTerrain.SOLID_OBSTACLE)
			.tile(a3, GridTerrain.LOW_OBSTACLE).tile(b3, GridTerrain.FLOOR)
			.wall(partition).build();

		checkBothWays(guardroom, A1, A2, Status.ALLOWED, null, null);
		checkBothWays(guardroom, B1, c1, Status.ALLOWED, null, null);
		checkBothWays(guardroom, A1, B1, Status.BLOCKED_WALL, null, partition);
		checkBothWays(guardroom, A2, B2, Status.BLOCKED_TERRAIN, B2, null);
		checkBothWays(guardroom, A2, a3, Status.BLOCKED_TERRAIN, a3, null);
		checkBothWays(guardroom, A1, c1, Status.NON_ADJACENT, null, null);
		checkBothWays(guardroom, A1, A1, Status.NON_ADJACENT, null, null);
	}

	private static void checkWalledCorridor()
	{
		final GridCoordinate c1 = GridCoordinate.parse("C1");
		final GridCoordinate c2 = GridCoordinate.parse("C2");
		final GridCoordinate b3 = GridCoordinate.parse("B3");
		final GridEdge north = GridEdge.between(B1, B2);
		final GridEdge south = GridEdge.between(B2, b3);
		final TacticalLayout corridor = openFloor(3, 3)
			.wall(GridEdge.between(A1, A2)).wall(north).wall(GridEdge.between(c1, c2))
			.wall(GridEdge.between(A2, GridCoordinate.parse("A3"))).wall(south)
			.wall(GridEdge.between(c2, GridCoordinate.parse("C3"))).build();

		checkBothWays(corridor, A2, B2, Status.ALLOWED, null, null);
		checkBothWays(corridor, B2, c2, Status.ALLOWED, null, null);
		checkBothWays(corridor, B2, B1, Status.BLOCKED_WALL, null, north);
		checkBothWays(corridor, B2, b3, Status.BLOCKED_WALL, null, south);
		checkStatus(corridor, A2, B1, Status.BLOCKED_WALL);
		checkStatus(corridor, B1, A2, Status.BLOCKED_WALL);
	}

	private static void checkMultiTileBarrier()
	{
		final GridCoordinate c1 = GridCoordinate.parse("C1");
		final GridCoordinate c2 = GridCoordinate.parse("C2");
		final GridCoordinate a3 = GridCoordinate.parse("A3");
		final GridCoordinate b3 = GridCoordinate.parse("B3");
		final GridCoordinate c3 = GridCoordinate.parse("C3");
		final TacticalLayout barrier = openFloor(3, 3)
			.tile(B1, GridTerrain.SOLID_OBSTACLE).tile(B2, GridTerrain.SOLID_OBSTACLE).build();

		checkBothWays(barrier, A1, B1, Status.BLOCKED_TERRAIN, B1, null);
		checkBothWays(barrier, A2, B2, Status.BLOCKED_TERRAIN, B2, null);
		checkCost(TerrainMovement.checkRoute(barrier, Arrays.asList(A1, A2, a3, b3, c3, c2, c1), 0), 30, 0);
	}

	private static void checkCornerClearance()
	{
		final TacticalLayout open = openFloor(2, 2).build();
		checkBothWays(open, A1, B2, Status.ALLOWED, null, null);
		checkBothWays(open, B1, A2, Status.ALLOWED, null, null);

		final TacticalLayout table = openFloor(2, 2).tile(B1, GridTerrain.LOW_OBSTACLE).build();
		checkBothWays(table, A1, B2, Status.BLOCKED_TERRAIN, B1, null);
		checkBothWays(table, A1, A2, Status.ALLOWED, null, null);
		checkBothWays(table, A2, B2, Status.ALLOWED, null, null);

		final TacticalLayout pillar = openFloor(2, 2).tile(A2, GridTerrain.SOLID_OBSTACLE).build();
		checkBothWays(pillar, A1, B2, Status.BLOCKED_TERRAIN, A2, null);

		final TacticalLayout blockedSides = openFloor(2, 2).tile(A2, GridTerrain.SOLID_OBSTACLE)
			.tile(B1, GridTerrain.LOW_OBSTACLE).build();
		checkStatus(blockedSides, A1, B2, Status.BLOCKED_TERRAIN);
		checkStatus(blockedSides, B2, A1, Status.BLOCKED_TERRAIN);

		final GridEdge[] cornerEdges = {
			GridEdge.between(A1, B1), GridEdge.between(B1, B2),
			GridEdge.between(A1, A2), GridEdge.between(A2, B2)
		};
		for(final GridEdge edge : cornerEdges)
		{
			final TacticalLayout wall = openFloor(2, 2).wall(edge).build();
			checkBothWays(wall, A1, B2, Status.BLOCKED_WALL, null, edge);
			checkBothWays(wall, B1, A2, Status.BLOCKED_WALL, null, edge);
		}
	}

	private static void checkIrregularRoom()
	{
		final TacticalLayout layout = TacticalLayout.builder(2, 2)
			.tile(A1, GridTerrain.FLOOR).tile(A2, GridTerrain.FLOOR).tile(B2, GridTerrain.FLOOR).build();
		checkBothWays(layout, A1, B1, Status.MISSING_TILE, B1, null);
		checkBothWays(layout, A1, B2, Status.MISSING_TILE, B1, null);
		checkBothWays(layout, A1, A2, Status.ALLOWED, null, null);
		checkBothWays(layout, A2, B2, Status.ALLOWED, null, null);

		final GridCoordinate c2 = GridCoordinate.parse("C2");
		checkBothWays(layout, B2, c2, Status.MISSING_TILE, c2, null);
	}

	private static void checkRouteCosts()
	{
		final TacticalLayout floor = openFloor(5, 5).build();
		final List<GridCoordinate> diagonals = Arrays.asList(A1, B2, GridCoordinate.parse("C3"),
			GridCoordinate.parse("D4"), GridCoordinate.parse("E5"));
		checkCost(TerrainMovement.checkRoute(floor, diagonals, 0), 30, 4);

		final GridCoordinate a3 = GridCoordinate.parse("A3");
		final GridCoordinate c2 = GridCoordinate.parse("C2");
		final GridCoordinate d1 = GridCoordinate.parse("D1");
		final List<GridCoordinate> mixed = Arrays.asList(a3, B2, c2, d1);
		checkCost(TerrainMovement.checkRoute(floor, mixed, 0), 20, 2);

		final RouteResult firstStride = TerrainMovement.checkRoute(floor, Arrays.asList(a3, B2), 0);
		checkCost(firstStride, 5, 1);
		final int diagonalsTaken = firstStride.diagonalsAfterRoute().getAsInt();
		final List<GridCoordinate> secondStride = Arrays.asList(B2, c2, d1);
		checkCost(TerrainMovement.checkRoute(floor, secondStride, diagonalsTaken), 15, 2);
		checkCost(TerrainMovement.checkRoute(floor, secondStride, 0), 10, 1);
		checkCost(TerrainMovement.checkRoute(floor, secondStride, 2), 10, 3);
		checkCost(TerrainMovement.checkRoute(floor, secondStride, diagonalsTaken), 15, 2);
		checkCost(TerrainMovement.checkRoute(floor, Arrays.asList(A1, B1, B2), 1), 10, 1);
	}

	private static void checkBlockedRoutes()
	{
		final GridCoordinate a3 = GridCoordinate.parse("A3");
		final GridCoordinate c2 = GridCoordinate.parse("C2");
		final GridEdge partition = GridEdge.between(B2, c2);
		final TacticalLayout room = openFloor(3, 3).wall(partition).build();
		final RouteResult blocked = TerrainMovement.checkRoute(room, Arrays.asList(a3, B2, c2), 0);
		if(blocked.isAllowed() || blocked.distanceFeet().isPresent() || blocked.diagonalsAfterRoute().isPresent()
		|| (blocked.failedStepNumber().orElse(0) != 2))
			throw new AssertionError("A wall on the second step should reject the whole route without a partial cost");
		final StepResult failure = blocked.failure().orElse(null);
		if((failure == null) || (failure.status() != Status.BLOCKED_WALL))
			throw new AssertionError("The rejected route should report the wall as the cause");
		checkBlocker(failure, null, partition);
		checkCost(TerrainMovement.checkRoute(room, Arrays.asList(a3, B2), 0), 5, 1);

		final RouteResult jump = TerrainMovement.checkRoute(room, Arrays.asList(a3, c2), 0);
		if((jump.failedStepNumber().orElse(0) != 1)
		|| (jump.failure().map(StepResult::status).orElse(null) != Status.NON_ADJACENT))
			throw new AssertionError("A route should identify a jump between nonadjacent tiles as an invalid step");
	}

	private static void checkInvalidRoutes()
	{
		final TacticalLayout room = openFloor(2, 2).build();
		rejectRoute(() -> TerrainMovement.checkRoute(room, Collections.emptyList(), 0), "An empty route should be rejected");
		rejectRoute(() -> TerrainMovement.checkRoute(room, Collections.singletonList(A1), 0),
			"A route with only the starting tile should be rejected");
		rejectRoute(() -> TerrainMovement.checkRoute(room, Arrays.asList(A1, B2), -1),
			"A negative diagonal count should be rejected");
	}

	private static void checkCost(final RouteResult result, final int feet, final int diagonals)
	{
		if(!result.isAllowed() || result.failure().isPresent() || result.failedStepNumber().isPresent()
		|| (result.distanceFeet().orElse(-1) != feet) || (result.diagonalsAfterRoute().orElse(-1) != diagonals))
			throw new AssertionError("Expected " + feet + " feet and " + diagonals + " total diagonals, got "
				+ result.distanceFeet() + " and " + result.diagonalsAfterRoute());
	}

	private static void rejectRoute(final Runnable action, final String message)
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

	private static TacticalLayout.Builder openFloor(final int width, final int height)
	{
		final TacticalLayout.Builder floor = TacticalLayout.builder(width, height);
		for(int row = 0; row < height; row++)
		{
			for(int column = 0; column < width; column++)
				floor.tile(GridCoordinate.at(column, row), GridTerrain.FLOOR);
		}
		return floor;
	}

	private static void checkBothWays(final TacticalLayout layout, final GridCoordinate from, final GridCoordinate to,
									  final Status expected, final GridCoordinate tile, final GridEdge edge)
	{
		checkBlocker(checkStatus(layout, from, to, expected), tile, edge);
		checkBlocker(checkStatus(layout, to, from, expected), tile, edge);
	}

	private static StepResult checkStatus(final TacticalLayout layout, final GridCoordinate from, final GridCoordinate to,
									  final Status expected)
	{
		final StepResult result = TerrainMovement.checkStep(layout, from, to);
		if((result.status() != expected) || (result.isAllowed() != (expected == Status.ALLOWED)))
			throw new AssertionError(from + " to " + to + " should return " + expected + ", got " + result.status());
		return result;
	}

	private static void checkBlocker(final StepResult result, final GridCoordinate tile, final GridEdge edge)
	{
		if(!Objects.equals(result.blockingTile().orElse(null), tile))
			throw new AssertionError("Expected blocking tile " + tile + ", got " + result.blockingTile());
		if(!Objects.equals(result.blockingEdge().orElse(null), edge))
			throw new AssertionError("Expected blocking edge " + edge + ", got " + result.blockingEdge());
	}
}
