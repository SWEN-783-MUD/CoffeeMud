package com.planet_ink.coffee_mud.core.tactical;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Tracks the positions of participants in one encounter on a fixed layout.
 * Each placement and lookup is atomic.
 * @param <P> the encounter's participant key type, with stable equality and hashing
 */
public final class EncounterOccupancy<P>
{
	static final class MovementSnapshot<P>
	{
		final GridCoordinate start;
		final Map<GridCoordinate, P> occupants;

		MovementSnapshot(final GridCoordinate start, final Map<GridCoordinate, P> occupants)
		{
			this.start = start;
			this.occupants = Collections.unmodifiableMap(new HashMap<>(occupants));
		}
	}

	/** The outcome of trying to assign a participant an initial tile. */
	public enum Placement
	{
		/** The participant now occupies the requested tile. */
		PLACED,
		/** The participant already occupies a tile. */
		ALREADY_PLACED,
		/** The requested square is outside the playable layout. */
		MISSING_TILE,
		/** The terrain of the requested tile blocks ordinary movement. */
		BLOCKED_TERRAIN,
		/** Another participant occupies the requested tile. */
		OCCUPIED
	}

	private final TacticalLayout layout;
	private final Map<P, GridCoordinate> positions = new HashMap<P, GridCoordinate>();
	private final Map<GridCoordinate, P> occupants = new HashMap<GridCoordinate, P>();

	/**
	 * Creates an empty occupancy map for an encounter.
	 * @param layout the immutable layout used by this encounter
	 */
	public EncounterOccupancy(final TacticalLayout layout)
	{
		this.layout = Objects.requireNonNull(layout, "layout");
	}

	/** @return the layout used for placement and terrain queries */
	public TacticalLayout layout()
	{
		return layout;
	}

	/**
	 * Assigns an unplaced participant to a walkable, unoccupied tile. On
	 * rejection, all existing positions are preserved.
	 * @param participant the participant's key
	 * @param tile the proposed starting tile
	 * @return the placement outcome
	 */
	public synchronized Placement place(final P participant, final GridCoordinate tile)
	{
		Objects.requireNonNull(participant, "participant");
		Objects.requireNonNull(tile, "tile");
		if(positions.containsKey(participant))
			return Placement.ALREADY_PLACED;

		final GridTerrain terrain = layout.terrainAt(tile).orElse(null);
		if(terrain == null)
			return Placement.MISSING_TILE;
		if(terrain.blocksMovement())
			return Placement.BLOCKED_TERRAIN;
		if(occupants.containsKey(tile))
			return Placement.OCCUPIED;

		positions.put(participant, tile);
		occupants.put(tile, participant);
		return Placement.PLACED;
	}

	/**
	 * Looks up a participant's current tile.
	 * @param participant the participant's key
	 * @return the coordinate, or empty if the participant has no position
	 */
	public synchronized Optional<GridCoordinate> positionOf(final P participant)
	{
		return Optional.ofNullable(positions.get(Objects.requireNonNull(participant, "participant")));
	}

	/**
	 * Looks up the participant occupying a tile.
	 * @param tile the coordinate to query
	 * @return the occupant, or empty if no participant occupies the coordinate
	 */
	public synchronized Optional<P> occupantAt(final GridCoordinate tile)
	{
		return Optional.ofNullable(occupants.get(Objects.requireNonNull(tile, "tile")));
	}

	/**
	 * Commits the endpoint of an already-validated move.
	 * @param participant the mover's key
	 * @param from the expected current tile
	 * @param to the proposed final tile
	 * @return whether the mover still starts at the expected tile and can occupy the endpoint
	 */
	public synchronized boolean relocate(final P participant, final GridCoordinate from, final GridCoordinate to)
	{
		Objects.requireNonNull(participant, "participant");
		Objects.requireNonNull(from, "from");

		final GridTerrain terrain = layout.terrainAt(to).orElse(null);
		if(!from.equals(positions.get(participant)) || occupants.containsKey(to)
		|| (terrain == null) || terrain.blocksMovement())
			return false;

		occupants.remove(from);
		positions.put(participant, to);
		occupants.put(to, participant);
		return true;
	}

	/**
	 * Releases a participant's tile so it can be used for another placement or move.
	 * @param participant the participant whose occupancy ends
	 * @return the previous tile, or empty if the participant was already unplaced
	 */
	public synchronized Optional<GridCoordinate> release(final P participant)
	{
		final GridCoordinate tile = positions.remove(Objects.requireNonNull(participant, "participant"));
		if(tile != null)
			occupants.remove(tile);
		return Optional.ofNullable(tile);
	}

	synchronized MovementSnapshot<P> movementSnapshot(final P participant)
	{
		return new MovementSnapshot<>(positions.get(participant), occupants);
	}
}
