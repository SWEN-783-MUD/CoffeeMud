package com.planet_ink.coffee_mud.core.tactical;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

import com.planet_ink.coffee_mud.core.tactical.EncounterOccupancy.MovementSnapshot;
import com.planet_ink.coffee_mud.core.tactical.TerrainMovement.RouteResult;
import com.planet_ink.coffee_mud.core.tactical.TerrainMovement.StepResult;

/** Previews a supplied Stride route against terrain and encounter occupancy. */
public final class StridePreview
{
	/** The outcome of checking the proposed route. */
	public enum Status
	{
		/** The route clears terrain and occupants. */
		ALLOWED,
		/** The mover has no position on the board. */
		MOVER_UNPLACED,
		/** The step fails terrain, barrier, or adjacency checks. */
		TERRAIN_REJECTED,
		/** A participant blocks passage through an intermediate tile. */
		BLOCKED_PASSAGE,
		/** Another participant occupies the final tile. */
		OCCUPIED_DESTINATION,
		/** Neither of the two side tiles permits passage past its occupant. */
		BLOCKED_CREATURE_CORNER
	}

	/** The cost of a clear route or the reason and location of its rejection. */
	public static final class Result
	{
		private final Status status;
		private final RouteResult routeCost;
		private final int failedStepNumber;
		private final StepResult terrainFailure;
		private final List<GridCoordinate> blockingOccupantTiles;

		private Result(final Status status, final RouteResult routeCost, final int failedStepNumber,
					   final StepResult terrainFailure, final List<GridCoordinate> blockingOccupantTiles)
		{
			this.status = status;
			this.routeCost = routeCost;
			this.failedStepNumber = failedStepNumber;
			this.terrainFailure = terrainFailure;
			this.blockingOccupantTiles = blockingOccupantTiles;
		}

		/** @return whether the route clears terrain and participants */
		public boolean isAllowed()
		{
			return status == Status.ALLOWED;
		}

		/** @return the outcome or reason for rejection */
		public Status status()
		{
			return status;
		}

		/** @return the route cost in feet, or empty on rejection */
		public OptionalInt distanceFeet()
		{
			return isAllowed() ? routeCost.distanceFeet() : OptionalInt.empty();
		}

		/** @return the resulting turn diagonal count, or empty on rejection */
		public OptionalInt diagonalsAfterRoute()
		{
			return isAllowed() ? routeCost.diagonalsAfterRoute() : OptionalInt.empty();
		}

		/** @return the one-based step number, if a particular step failed */
		public OptionalInt failedStepNumber()
		{
			return failedStepNumber == 0 ? OptionalInt.empty() : OptionalInt.of(failedStepNumber);
		}

		/** @return the details of a failed terrain or adjacency check, if present */
		public Optional<StepResult> terrainFailure()
		{
			return Optional.ofNullable(terrainFailure);
		}

		/** @return the read-only list of tiles whose occupants blocked the failed step */
		public List<GridCoordinate> blockingOccupantTiles()
		{
			return blockingOccupantTiles;
		}
	}

	private StridePreview()
	{
	}

	/**
	 * Checks a route from the mover's current tile using one snapshot of its
	 * encounter positions. On a diagonal, both sides must clear terrain and
	 * at least one must permit passage past creatures. Only the mover may
	 * already occupy the route's final tile.
	 * @param <P> the encounter's participant key type
	 * @param encounter the encounter occupancy, including its authored layout
	 * @param mover the participant whose route to preview
	 * @param steps the proposed successive tiles, starting with the first step
	 * @param diagonalsTaken the count already taken this turn
	 * @param passableOccupants the participant keys allowed for intermediate passage under encounter rules
	 * @return the route result before speed, turn, and action checks
	 * @throws IllegalArgumentException if there are no steps or the diagonal count is negative
	 * @throws NullPointerException if an argument or a checked tile is null
	 * @throws ArithmeticException if a clear route's cost or count exceeds the integer range
	 */
	public static <P> Result checkRoute(final EncounterOccupancy<P> encounter, final P mover,
										final List<GridCoordinate> steps, final int diagonalsTaken,
										final Set<? extends P> passableOccupants)
	{
		Objects.requireNonNull(encounter, "encounter");
		Objects.requireNonNull(mover, "mover");
		Objects.requireNonNull(steps, "steps");
		Objects.requireNonNull(passableOccupants, "passableOccupants");
		if(steps.isEmpty())
			throw new IllegalArgumentException("A Stride requires at least one step");
		if(diagonalsTaken < 0)
			throw new IllegalArgumentException("The turn's diagonal count must be nonnegative");

		final MovementSnapshot<P> board = encounter.movementSnapshot(mover);
		if(board.start == null)
			return new Result(Status.MOVER_UNPLACED, null, 0, null, Collections.emptyList());

		final TacticalLayout layout = encounter.layout();
		final List<GridCoordinate> route = new ArrayList<>();
		route.add(board.start);
		route.addAll(steps);

		for(int number = 1; number < route.size(); number++)
		{
			final GridCoordinate from = route.get(number - 1);
			final GridCoordinate to = route.get(number);
			final Result rejection = checkStep(layout, board, mover, from, to, number, number == route.size() - 1,
				passableOccupants);
			if(rejection != null)
				return rejection;
		}

		return new Result(Status.ALLOWED, TerrainMovement.checkRoute(layout, route, diagonalsTaken),
			0, null, Collections.emptyList());
	}

	static <P> Result checkStep(final TacticalLayout layout, final MovementSnapshot<P> board, final P mover,
								final GridCoordinate from, final GridCoordinate to, final int number, final boolean lastStep,
								final Set<? extends P> passableOccupants)
	{
		final StepResult terrain = TerrainMovement.checkStep(layout, from, to);
		if(!terrain.isAllowed())
			return new Result(Status.TERRAIN_REJECTED, null, number, terrain, Collections.emptyList());

		// Passing through an ally is allowed mid-route. Another creature still blocks the destination.
		final P occupant = board.occupants.get(to);
		if(lastStep && (occupant != null) && !mover.equals(occupant))
			return new Result(Status.OCCUPIED_DESTINATION, null, number, null, Collections.singletonList(to));
		if(!lastStep && blocksPassage(occupant, mover, passableOccupants))
			return new Result(Status.BLOCKED_PASSAGE, null, number, null, Collections.singletonList(to));

		if(TerrainMovement.isDiagonal(from, to))
		{
			final GridCoordinate columnSide = GridCoordinate.at(to.column(), from.row());
			final GridCoordinate rowSide = GridCoordinate.at(from.column(), to.row());
			if(blocksPassage(board.occupants.get(columnSide), mover, passableOccupants)
			&& blocksPassage(board.occupants.get(rowSide), mover, passableOccupants))
			{
				return new Result(Status.BLOCKED_CREATURE_CORNER, null, number, null,
					Collections.unmodifiableList(Arrays.asList(columnSide, rowSide)));
			}
		}

		return null;
	}

	private static <P> boolean blocksPassage(final P occupant, final P mover, final Set<? extends P> passableOccupants)
	{
		return (occupant != null) && !mover.equals(occupant) && !passableOccupants.contains(occupant);
	}
}
