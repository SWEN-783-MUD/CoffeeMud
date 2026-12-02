package com.planet_ink.coffee_mud.core.tactical;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.Predicate;

import com.planet_ink.coffee_mud.core.tactical.EncounterOccupancy.MovementSnapshot;

/** Finds a lowest-cost ordinary Stride route within one movement allowance. */
public final class StridePathfinder
{
	private static final class Node
	{
		final GridCoordinate tile;
		final int parity;
		final int feet;
		final long order;
		final Node previous;

		Node(final GridCoordinate tile, final int parity, final int feet, final long order, final Node previous)
		{
			this.tile = tile;
			this.parity = parity;
			this.feet = feet;
			this.order = order;
			this.previous = previous;
		}
	}

	private StridePathfinder()
	{
	}

	/**
	 * Searches one snapshot of encounter positions. The state of a candidate
	 * includes diagonal parity because it determines the cost of the next diagonal.
	 * @param <P> the participant key type
	 * @param encounter the encounter occupancy and layout
	 * @param mover the participant attempting the move
	 * @param destination the requested final tile
	 * @param diagonalsTaken the diagonal count so far this turn
	 * @param maxFeet the maximum distance of this Stride in feet
	 * @param passableOccupants the participants the mover may cross
	 * @return the route's steps, excluding the start, or an empty list when no move is possible
	 */
	public static <P> List<GridCoordinate> find(final EncounterOccupancy<P> encounter, final P mover,
			final GridCoordinate destination, final int diagonalsTaken, final int maxFeet,
			final Set<? extends P> passableOccupants)
	{
		if(!encounter.layout().contains(destination))
			return Collections.emptyList();

		return findNearest(encounter, mover, destination::equals, diagonalsTaken, maxFeet, passableOccupants);
	}

	/**
	 * Finds the lowest-cost route to an unoccupied tile matching a destination condition.
	 * Use a board-wide allowance to plan beyond a single Stride, then validate each actual move.
	 * @param <P> participant key type
	 * @param encounter current board
	 * @param mover participant taking the route
	 * @param destination tests whether a free tile satisfies the movement goal
	 * @param diagonalsTaken diagonal steps already used this turn
	 * @param maxFeet search distance in feet
	 * @param passableOccupants participants that may be crossed
	 * @return route excluding the start, or an empty list when no matching destination is reachable
	 */
	public static <P> List<GridCoordinate> findNearest(final EncounterOccupancy<P> encounter, final P mover,
			final Predicate<GridCoordinate> destination, final int diagonalsTaken, final int maxFeet,
			final Set<? extends P> passableOccupants)
	{
		if((diagonalsTaken < 0) || (maxFeet < 0))
			throw new IllegalArgumentException("Diagonal count and movement allowance must be nonnegative");

		final MovementSnapshot<P> board = encounter.movementSnapshot(mover);
		final TacticalLayout layout = encounter.layout();
		if(board.start == null)
			return Collections.emptyList();

		// Keep two costs per tile because the next diagonal depends on how many came before it.
		final Map<GridCoordinate, Node[]> best = new HashMap<>();
		final PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingInt((Node node) -> node.feet)
			.thenComparingLong(node -> node.order));
		long order = 0;
		final Node start = new Node(board.start, diagonalsTaken & 1, 0, order++, null);
		best.put(start.tile, new Node[2]);
		best.get(start.tile)[start.parity] = start;
		open.add(start);

		while(!open.isEmpty())
		{
			final Node current = open.remove();
			if(best.get(current.tile)[current.parity] != current)
				continue;
			if(current.previous != null && !board.occupants.containsKey(current.tile) && destination.test(current.tile))
				return stepsTo(current);

			for(int row = Math.max(0, current.tile.row() - 1); row <= Math.min(layout.height() - 1, current.tile.row() + 1); row++)
			{
				for(int column = Math.max(0, current.tile.column() - 1);
					column <= Math.min(layout.width() - 1, current.tile.column() + 1); column++)
				{
					final GridCoordinate next = GridCoordinate.at(column, row);
					if(next.equals(current.tile))
						continue;

					final boolean diagonal = TerrainMovement.isDiagonal(current.tile, next);
					final int cost = TerrainMovement.stepCost(diagonal, current.parity);
					if(cost > maxFeet - current.feet)
						continue;
					final int feet = current.feet + cost;
					final int parity = diagonal ? 1 - current.parity : current.parity;
					final Node[] candidates = best.get(next);
					if((candidates != null) && (candidates[parity] != null) && (candidates[parity].feet <= feet))
						continue;

					if(StridePreview.checkStep(layout, board, mover, current.tile, next, 1,
						false, passableOccupants) != null)
						continue;

					final Node node = new Node(next, parity, feet, order++, current);
					best.computeIfAbsent(next, tile -> new Node[2])[parity] = node;
					open.add(node);
				}
			}
		}
		return Collections.emptyList();
	}

	private static List<GridCoordinate> stepsTo(final Node end)
	{
		final List<GridCoordinate> steps = new ArrayList<>();
		for(Node node = end; node.previous != null; node = node.previous)
			steps.add(node.tile);
		Collections.reverse(steps);
		return Collections.unmodifiableList(steps);
	}
}
