package com.planet_ink.coffee_mud.core.tactical;

import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/** Evaluates ordinary ground movement against the room's terrain and barriers. */
public final class TerrainMovement
{
	/** The outcome of a step check. */
	public enum Status
	{
		/** The step clears the terrain. */
		ALLOWED,
		/** The coordinates must be distinct neighbors. */
		NON_ADJACENT,
		/** A required square is outside the playable layout. */
		MISSING_TILE,
		/** The terrain of a required tile prevents movement. */
		BLOCKED_TERRAIN,
		/** A wall blocks a required edge crossing. */
		BLOCKED_WALL
	}

	/** The outcome and location of the first obstruction, if present. */
	public static final class StepResult
	{
		private final Status status;
		private final GridCoordinate blockingTile;
		private final GridEdge blockingEdge;

		private StepResult(final Status status, final GridCoordinate blockingTile, final GridEdge blockingEdge)
		{
			this.status = status;
			this.blockingTile = blockingTile;
			this.blockingEdge = blockingEdge;
		}

		/** @return whether the step clears the room's terrain and barriers */
		public boolean isAllowed()
		{
			return status == Status.ALLOWED;
		}

		/** @return the outcome or reason the step is blocked */
		public Status status()
		{
			return status;
		}

		/** @return the missing or blocked tile, if the check found one */
		public Optional<GridCoordinate> blockingTile()
		{
			return Optional.ofNullable(blockingTile);
		}

		/** @return the blocked edge, if the check found one */
		public Optional<GridEdge> blockingEdge()
		{
			return Optional.ofNullable(blockingEdge);
		}
	}

	/** The cost of a clear route or the first step that prevents it. */
	public static final class RouteResult
	{
		private final int distanceFeet;
		private final int diagonalsAfterRoute;
		private final int failedStepNumber;
		private final StepResult failure;

		private RouteResult(final int distanceFeet, final int diagonalsAfterRoute, final int failedStepNumber,
							final StepResult failure)
		{
			this.distanceFeet = distanceFeet;
			this.diagonalsAfterRoute = diagonalsAfterRoute;
			this.failedStepNumber = failedStepNumber;
			this.failure = failure;
		}

		/** @return whether every step clears the room's terrain and barriers */
		public boolean isAllowed()
		{
			return failure == null;
		}

		/** @return the total cost in feet for a clear route, or empty for a blocked route */
		public OptionalInt distanceFeet()
		{
			return isAllowed() ? OptionalInt.of(distanceFeet) : OptionalInt.empty();
		}

		/** @return the turn's diagonal count after a clear route, or empty for a blocked route */
		public OptionalInt diagonalsAfterRoute()
		{
			return isAllowed() ? OptionalInt.of(diagonalsAfterRoute) : OptionalInt.empty();
		}

		/** @return the one-based number of the failed step, or empty for a clear route */
		public OptionalInt failedStepNumber()
		{
			return isAllowed() ? OptionalInt.empty() : OptionalInt.of(failedStepNumber);
		}

		/** @return the failed step's reason and obstruction, or empty for a clear route */
		public Optional<StepResult> failure()
		{
			return Optional.ofNullable(failure);
		}
	}

	private static final StepResult CLEAR = new StepResult(Status.ALLOWED, null, null);
	private static final StepResult NON_ADJACENT = new StepResult(Status.NON_ADJACENT, null, null);

	private TerrainMovement()
	{
	}

	/**
	 * Checks one step between walkable tiles. Straight steps cross one shared edge.
	 * Diagonal steps require both side tiles and all four edges around the corner
	 * to be clear. When several features block a step, the reported blocker can
	 * differ by direction. The legality is the same in both directions.
	 * @param layout the room's authored terrain and walls
	 * @param from the current tile
	 * @param to the proposed neighboring tile
	 * @return a terrain-only result, independent of occupancy and movement costs
	 */
	public static StepResult checkStep(final TacticalLayout layout, final GridCoordinate from, final GridCoordinate to)
	{
		Objects.requireNonNull(layout, "layout");
		Objects.requireNonNull(from, "from");
		Objects.requireNonNull(to, "to");

		final int columns = Math.abs(to.column() - from.column());
		final int rows = Math.abs(to.row() - from.row());
		if((columns > 1) || (rows > 1) || ((columns == 0) && (rows == 0)))
			return NON_ADJACENT;

		final StepResult source = checkTile(layout, from);
		if(!source.isAllowed())
			return source;
		final StepResult destination = checkTile(layout, to);
		if(!destination.isAllowed())
			return destination;

		if((columns == 0) || (rows == 0))
			return checkEdge(layout, from, to);

		// Check both routes around the corner to cover all four wall edges.
		final GridCoordinate columnSide = GridCoordinate.at(to.column(), from.row());
		final StepResult columnClearance = checkCornerSide(layout, from, columnSide, to);
		if(!columnClearance.isAllowed())
			return columnClearance;
		final GridCoordinate rowSide = GridCoordinate.at(from.column(), to.row());
		return checkCornerSide(layout, from, rowSide, to);
	}

	/**
	 * Checks a proposed route without changing the layout or turn state. Each
	 * straight step costs five feet. Diagonal steps alternate between five and
	 * ten feet using the number of diagonals already taken this turn. The
	 * result reports the entire route's cost or the first failed step.
	 * @param layout the room's authored terrain and walls
	 * @param route the starting tile followed by one or more proposed steps
	 * @param diagonalsTaken the nonnegative number of diagonals already taken this turn
	 * @return the terrain-only result, before occupancy and action checks
	 * @throws IllegalArgumentException if the route has no steps or the count is negative
	 * @throws NullPointerException if the layout, route, or a checked coordinate is null
	 * @throws ArithmeticException if a successful cost or diagonal count exceeds the integer range
	 */
	public static RouteResult checkRoute(final TacticalLayout layout, final List<GridCoordinate> route,
										 final int diagonalsTaken)
	{
		Objects.requireNonNull(layout, "layout");
		Objects.requireNonNull(route, "route");
		if(route.size() < 2)
			throw new IllegalArgumentException("A route requires a starting tile and at least one step");
		if(diagonalsTaken < 0)
			throw new IllegalArgumentException("The turn's diagonal count must be nonnegative");

		final Iterator<GridCoordinate> tiles = route.iterator();
		GridCoordinate from = tiles.next();
		long distance = 0;
		long diagonals = diagonalsTaken;

		for(int stepNumber = 1; tiles.hasNext(); stepNumber++)
		{
			final GridCoordinate to = tiles.next();
			final StepResult step = checkStep(layout, from, to);
			if(!step.isAllowed())
				return new RouteResult(0, 0, stepNumber, step);

			final boolean diagonal = isDiagonal(from, to);
			distance += stepCost(diagonal, diagonals);
			if(diagonal)
				diagonals++;
			from = to;
		}

		return new RouteResult(Math.toIntExact(distance), Math.toIntExact(diagonals), 0, null);
	}

	/**
	 * Checks whether a step changes both its row and column.
	 * @param from starting tile
	 * @param to adjacent destination tile
	 * @return whether this is a diagonal step
	 */
	public static boolean isDiagonal(final GridCoordinate from, final GridCoordinate to)
	{
		return (from.column() != to.column()) && (from.row() != to.row());
	}

	/**
	 * Returns the feet charged for one ordinary step.
	 * @param diagonal whether the step changes both row and column
	 * @param diagonalsTaken previous diagonal steps taken this turn
	 * @return five feet for cardinal moves, alternating five and ten for diagonals
	 */
	public static int stepCost(final boolean diagonal, final long diagonalsTaken)
	{
		return diagonal && ((diagonalsTaken & 1) != 0) ? 2 * TacticalLayout.TILE_FEET : TacticalLayout.TILE_FEET;
	}

	private static StepResult checkCornerSide(final TacticalLayout layout, final GridCoordinate from,
											  final GridCoordinate side, final GridCoordinate to)
	{
		final StepResult sideTile = checkTile(layout, side);
		if(!sideTile.isAllowed())
			return sideTile;
		final StepResult nearEdge = checkEdge(layout, from, side);
		if(!nearEdge.isAllowed())
			return nearEdge;
		return checkEdge(layout, side, to);
	}

	private static StepResult checkTile(final TacticalLayout layout, final GridCoordinate tile)
	{
		final GridTerrain terrain = layout.terrainAt(tile).orElse(null);
		if(terrain == null)
			return new StepResult(Status.MISSING_TILE, tile, null);
		if(terrain.blocksMovement())
			return new StepResult(Status.BLOCKED_TERRAIN, tile, null);
		return CLEAR;
	}

	private static StepResult checkEdge(final TacticalLayout layout, final GridCoordinate from, final GridCoordinate to)
	{
		final GridEdge edge = GridEdge.between(from, to);
		if(layout.hasWall(edge))
			return new StepResult(Status.BLOCKED_WALL, null, edge);
		return CLEAR;
	}
}
