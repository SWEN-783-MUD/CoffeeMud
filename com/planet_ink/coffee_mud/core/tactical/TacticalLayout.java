package com.planet_ink.coffee_mud.core.tactical;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import com.planet_ink.coffee_mud.core.tactical.GridEdge.Axis;

/** The immutable authored terrain and walls inside one tactical room. */
public final class TacticalLayout
{
	/** The width and height of a tactical tile, in feet. */
	public static final int TILE_FEET = 5;

	private final int width;
	private final int height;
	private final Map<GridCoordinate, GridTerrain> tiles;
	private final Set<GridEdge> walls;

	private TacticalLayout(final Builder builder)
	{
		width = builder.width;
		height = builder.height;
		tiles = Collections.unmodifiableMap(new HashMap<GridCoordinate, GridTerrain>(builder.tiles));
		walls = Collections.unmodifiableSet(new HashSet<GridEdge>(builder.walls));
	}

	/**
	 * Starts a layout with rectangular bounds. Only explicitly added tiles
	 * belong to the room.
	 * @param width the bounding width in tiles
	 * @param height the bounding height in tiles
	 * @return a builder for a room within those bounds
	 * @throws IllegalArgumentException if either dimension is less than one
	 */
	public static Builder builder(final int width, final int height)
	{
		return new Builder(width, height);
	}

	/** @return the bounding width in tiles */
	public int width()
	{
		return width;
	}

	/** @return the bounding height in tiles */
	public int height()
	{
		return height;
	}

	/**
	 * Checks the bounding rectangle, including omitted tiles within it.
	 * @param coordinate the coordinate to check
	 * @return whether the coordinate lies within the declared bounds
	 */
	public boolean isWithinBounds(final GridCoordinate coordinate)
	{
		return (coordinate.column() < width) && (coordinate.row() < height);
	}

	/**
	 * Checks whether a tile belongs to this room, including solid terrain.
	 * @param coordinate the coordinate to check
	 * @return whether a tile was authored at that coordinate
	 */
	public boolean contains(final GridCoordinate coordinate)
	{
		return tiles.containsKey(Objects.requireNonNull(coordinate, "coordinate"));
	}

	/**
	 * Looks up the authored terrain at a coordinate.
	 * @param coordinate the coordinate to read
	 * @return the terrain, or empty for omitted and out-of-bounds tiles
	 */
	public Optional<GridTerrain> terrainAt(final GridCoordinate coordinate)
	{
		return Optional.ofNullable(tiles.get(Objects.requireNonNull(coordinate, "coordinate")));
	}

	/**
	 * Checks for a wall on a shared edge, including the room perimeter.
	 * @param edge the edge to look up
	 * @return whether the edge has an authored wall
	 */
	public boolean hasWall(final GridEdge edge)
	{
		return walls.contains(Objects.requireNonNull(edge, "edge"));
	}

	Map<GridCoordinate, GridTerrain> tiles()
	{
		return tiles;
	}

	/** @return the immutable set of authored wall edges */
	public Set<GridEdge> walls()
	{
		return walls;
	}

	/** Assembles a layout and produces independent, read-only snapshots. */
	public static final class Builder
	{
		private final int width;
		private final int height;
		private final Map<GridCoordinate, GridTerrain> tiles = new HashMap<GridCoordinate, GridTerrain>();
		private final Set<GridEdge> walls = new HashSet<GridEdge>();

		private Builder(final int width, final int height)
		{
			if((width < 1) || (height < 1))
				throw new IllegalArgumentException("Grid dimensions must be positive");
			this.width = width;
			this.height = height;
		}

		/**
		 * Adds a tile or replaces its terrain in this builder.
		 * @param coordinate the tile coordinate within the layout bounds
		 * @param terrain the terrain assigned to that tile
		 * @return this builder
		 * @throws IllegalArgumentException if the coordinate lies outside the bounds
		 */
		public Builder tile(final GridCoordinate coordinate, final GridTerrain terrain)
		{
			if((coordinate.column() >= width) || (coordinate.row() >= height))
				throw new IllegalArgumentException("Tile " + coordinate + " is outside the layout bounds");
			tiles.put(coordinate, Objects.requireNonNull(terrain, "terrain"));
			return this;
		}

		/**
		 * Adds a wall. The layout validates its neighboring tiles at build time.
		 * @param edge the shared edge to mark as a solid wall
		 * @return this builder
		 */
		public Builder wall(final GridEdge edge)
		{
			walls.add(Objects.requireNonNull(edge, "edge"));
			return this;
		}

		/**
		 * Freezes the current terrain and walls.
		 * @return an immutable layout independent of subsequent builder changes
		 * @throws IllegalArgumentException if the layout is empty or a wall borders no authored tile
		 */
		public TacticalLayout build()
		{
			if(tiles.isEmpty())
				throw new IllegalArgumentException("A layout requires at least one tile");

			for(final GridEdge edge : walls)
			{
				final int column = edge.column();
				final int row = edge.row();
				final boolean touchesTile = contains(column, row)
						|| ((edge.axis() == Axis.VERTICAL) ? contains(column - 1, row) : contains(column, row - 1));
				if(!touchesTile)
					throw new IllegalArgumentException("Wall borders no room tile: " + edge);
			}

			return new TacticalLayout(this);
		}

		private boolean contains(final int column, final int row)
		{
			return (column >= 0) && (row >= 0) && (column < width) && (row < height)
				&& tiles.containsKey(GridCoordinate.at(column, row));
		}
	}
}
