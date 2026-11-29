package com.planet_ink.coffee_mud.core.tactical;

import java.util.Objects;

/** An immutable unit-length boundary on the tile grid, shared by both sides. */
public final class GridEdge
{
	/** The direction of an edge from its northwestern endpoint. */
	public enum Axis
	{
		/** The edge extends one tile east. */
		HORIZONTAL,
		/** The edge extends one tile south. */
		VERTICAL
	}

	private final int column;
	private final int row;
	private final Axis axis;

	private GridEdge(final int column, final int row, final Axis axis)
	{
		this.column = column;
		this.row = row;
		this.axis = axis;
	}

	/**
	 * Creates an edge from a grid vertex. Vertex (0, 0) is the northwest corner
	 * of tile A1. This form can also address walls on the room's perimeter.
	 * @param column the zero-based vertex column
	 * @param row the zero-based vertex row
	 * @param axis the direction from the vertex
	 * @return the edge at that grid vertex
	 * @throws IllegalArgumentException if either vertex index is negative
	 */
	public static GridEdge at(final int column, final int row, final Axis axis)
	{
		if((column < 0) || (row < 0))
			throw new IllegalArgumentException("Grid vertex indices must be nonnegative");
		return new GridEdge(column, row, Objects.requireNonNull(axis, "axis"));
	}

	/**
	 * Creates the same shared edge regardless of which neighboring tile comes first.
	 * @param first one of the adjacent tile coordinates
	 * @param second the other adjacent tile coordinate
	 * @return the edge between the two tiles
	 * @throws IllegalArgumentException if the tiles do not share an edge
	 */
	public static GridEdge between(final GridCoordinate first, final GridCoordinate second)
	{
		if((first.row() == second.row()) && (Math.abs(first.column() - second.column()) == 1))
			return at(Math.max(first.column(), second.column()), first.row(), Axis.VERTICAL);
		if((first.column() == second.column()) && (Math.abs(first.row() - second.row()) == 1))
			return at(first.column(), Math.max(first.row(), second.row()), Axis.HORIZONTAL);
		throw new IllegalArgumentException("Tiles " + first + " and " + second + " do not share an edge");
	}

	/** @return the zero-based vertex column */
	public int column()
	{
		return column;
	}

	/** @return the zero-based vertex row */
	public int row()
	{
		return row;
	}

	/** @return the direction in which the edge extends */
	public Axis axis()
	{
		return axis;
	}

	/** {@inheritDoc} */
	@Override
	public boolean equals(final Object other)
	{
		if(!(other instanceof GridEdge))
			return false;
		final GridEdge edge = (GridEdge)other;
		return (column == edge.column) && (row == edge.row) && (axis == edge.axis);
	}

	/** {@inheritDoc} */
	@Override
	public int hashCode()
	{
		return 31 * (31 * column + row) + axis.hashCode();
	}

	/** @return an orientation and vertex for authoring diagnostics */
	@Override
	public String toString()
	{
		return axis + " edge at vertex (" + column + ", " + row + ")";
	}
}
