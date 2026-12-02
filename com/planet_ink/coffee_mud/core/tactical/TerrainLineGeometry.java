package com.planet_ink.coffee_mud.core.tactical;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

import com.planet_ink.coffee_mud.core.tactical.GridEdge.Axis;

/** Exact straight-line geometry shared by terrain queries. */
final class TerrainLineGeometry
{
	enum Path
	{
		CLEAR_CENTER,
		PARTIAL,
		BLOCKED
	}

	private final TacticalLayout layout;
	private final Predicate<GridTerrain> blocksPath;
	private final List<Box> blockers = new ArrayList<>();

	TerrainLineGeometry(final TacticalLayout layout, final Predicate<GridTerrain> blocksPath)
	{
		this.layout = Objects.requireNonNull(layout, "layout");
		this.blocksPath = blocksPath;

		layout.tiles().forEach((tile, terrain) -> {
			if(blocksPath.test(terrain))
				blockers.add(Box.tile(tile));
		});

		addWalls(Axis.HORIZONTAL);
		addWalls(Axis.VERTICAL);
	}

	private void addWalls(final Axis axis)
	{
		final boolean horizontal = axis == Axis.HORIZONTAL;
		final List<GridEdge> edges = new ArrayList<>();
		for(final GridEdge edge : layout.walls())
		{
			if(edge.axis() == axis)
				edges.add(edge);
		}

		edges.sort(Comparator.comparingInt((GridEdge edge) -> horizontal ? edge.row() : edge.column())
			.thenComparingInt(edge -> horizontal ? edge.column() : edge.row()));

		int line = -1;
		int start = 0;
		int end = 0;
		// Contiguous edges have the same closed union as one segment.
		for(final GridEdge edge : edges)
		{
			final int fixed = horizontal ? edge.row() : edge.column();
			final int offset = horizontal ? edge.column() : edge.row();
			if((fixed != line) || (offset > end))
			{
				if(line >= 0)
					addWall(horizontal, line, start, end);
				line = fixed;
				start = offset;
			}
			end = offset + 1;
		}

		if(line >= 0)
			addWall(horizontal, line, start, end);
	}

	private void addWall(final boolean horizontal, final int line, final int start, final int end)
	{
		blockers.add(horizontal ? new Box(start, line, end, line) : new Box(line, start, line, end));
	}

	// Uses the same center segment as the solid terrain check, limited to tiles beside the defender.
	boolean crossesLowCover(final GridCoordinate from, final GridCoordinate to)
	{
		final Box source = Box.tile(from);
		final Box destination = Box.tile(to);
		for(int row = Math.max(0, to.row() - 1); row <= Math.min(layout.height() - 1, to.row() + 1); row++)
		{
			for(int column = Math.max(0, to.column() - 1); column <= Math.min(layout.width() - 1, to.column() + 1); column++)
			{
				final GridCoordinate tile = GridCoordinate.at(column, row);
				if(!tile.equals(to) && !tile.equals(from)
				&& layout.terrainAt(tile).map(GridTerrain::grantsLowCover).orElse(false).booleanValue()
				&& !centerLineClears(source, destination, Collections.singletonList(Box.tile(tile))))
					return true;
			}
		}
		return false;
	}

	Path classify(final GridCoordinate from, final GridCoordinate to)
	{
		if(layout.terrainAt(from).map(blocksPath::test).orElse(true).booleanValue()
		|| layout.terrainAt(to).map(blocksPath::test).orElse(true).booleanValue())
			return Path.BLOCKED;
		if(from.equals(to))
			return Path.CLEAR_CENTER;

		final Box source = Box.tile(from);
		final Box destination = Box.tile(to);
		final List<Box> relevant = new ArrayList<>();
		for(final Box blocker : blockers)
		{
			if(blocker.overlapsBounds(source, destination))
				relevant.add(blocker);
		}

		if(relevant.isEmpty() || centerLineClears(source, destination, relevant))
			return Path.CLEAR_CENTER;

		return hasOpenAngle(source, destination, relevant) ? Path.PARTIAL : Path.BLOCKED;
	}

	private static boolean hasOpenAngle(final Box source, final Box destination, final List<Box> relevant)
	{
		final Set<Vertex> corners = new HashSet<>();
		source.addCorners(corners);
		destination.addCorners(corners);
		for(final Box blocker : relevant)
			blocker.addCorners(corners);

		final List<Vertex> vertices = new ArrayList<>(corners);
		final TreeSet<Direction> events = new TreeSet<>();
		events.add(new Direction(0, 1));
		for(int first = 0; first < vertices.size(); first++)
		{
			final Vertex a = vertices.get(first);
			for(int second = first + 1; second < vertices.size(); second++)
			{
				final Vertex b = vertices.get(second);
				final long run = (long)b.x - a.x;
				final long rise = (long)b.y - a.y;
				if(run != 0)
					events.add(new Direction(run > 0 ? rise : -rise, Math.abs(run)));
			}
		}

		// The order of corner projections is fixed between consecutive event slopes.
		// A line with positive clearance lies in an open region, so one slope per
		// interval and one intercept per band suffice.
		final Direction lowest = events.first();
		if(bandClears(new Direction(lowest.rise - lowest.run, lowest.run), source, destination, relevant, vertices))
			return true;

		Direction previous = lowest;
		for(final Direction next : events.tailSet(lowest, false))
		{
			final Direction between = new Direction(previous.rise + next.rise, previous.run + next.run);
			if(bandClears(between, source, destination, relevant, vertices))
				return true;
			previous = next;
		}
		return bandClears(new Direction(previous.rise + previous.run, previous.run), source, destination, relevant, vertices);
	}

	private static boolean centerLineClears(final Box source, final Box target, final List<Box> blockers)
	{
		final long run = (long)target.xMin - source.xMin;
		final long rise = (long)target.yMin - source.yMin;
		if(run == 0)
		{
			final long x = 2L * source.xMin + 1;
			final long low = 2L * Math.min(source.yMin, target.yMin) + 1;
			final long high = 2L * Math.max(source.yMin, target.yMin) + 1;
			for(final Box blocker : blockers)
			{
				if((2L * blocker.xMin <= x) && (x <= 2L * blocker.xMax)
				&& (2L * blocker.yMin <= high) && (2L * blocker.yMax >= low))
					return false;
			}
			return true;
		}

		final Direction direction = new Direction(run > 0 ? rise : -rise, Math.abs(run));
		final long sourceX = 2L * source.xMin + 1;
		final long targetX = 2L * target.xMin + 1;
		final BigInteger doubledOffset = direction.offset(sourceX, 2L * source.yMin + 1);
		return segmentClears(direction, doubledOffset, direction.scaledX(sourceX), direction.scaledX(targetX), blockers);
	}

	private static boolean bandClears(final Direction direction, final Box source, final Box target,
									 final List<Box> blockers, final List<Vertex> vertices)
	{
		final Interval sourceOffsets = direction.offsets(source);
		final Interval targetOffsets = direction.offsets(target);
		final BigInteger low = sourceOffsets.low.max(targetOffsets.low);
		final BigInteger high = sourceOffsets.high.min(targetOffsets.high);
		if(low.compareTo(high) >= 0)
			return false;

		final TreeSet<BigInteger> cuts = new TreeSet<>();
		cuts.add(high);
		for(final Vertex corner : vertices)
		{
			final BigInteger cut = direction.offset(corner.x, corner.y);
			if((low.compareTo(cut) < 0) && (cut.compareTo(high) < 0))
				cuts.add(cut);
		}

		BigInteger previous = low;
		for(final BigInteger next : cuts)
		{
			if(lineClears(direction, previous.add(next), source, target, blockers))
				return true;
			previous = next;
		}
		return false;
	}

	private static boolean lineClears(final Direction direction, final BigInteger doubledOffset,
									 final Box source, final Box target, final List<Box> blockers)
	{
		final Interval from = direction.clip(source, doubledOffset);
		final Interval to = direction.clip(target, doubledOffset);
		// The line intersects each tile's open interior. Use the midpoint of
		// each intersection, keeping their x coordinates in doubled units.
		final BigInteger a = from.low.add(from.high);
		final BigInteger b = to.low.add(to.high);
		return segmentClears(direction, doubledOffset, a, b, blockers);
	}

	private static boolean segmentClears(final Direction direction, final BigInteger doubledOffset,
										final BigInteger a, final BigInteger b, final List<Box> blockers)
	{
		final BigInteger low = a.min(b);
		final BigInteger high = a.max(b);
		for(final Box blocker : blockers)
		{
			final Interval intersection = direction.clip(blocker, doubledOffset);
			if((intersection != null) && (intersection.low.shiftLeft(1).compareTo(high) <= 0)
			&& (intersection.high.shiftLeft(1).compareTo(low) >= 0))
				return false;
		}
		return true;
	}

	private static final class Direction implements Comparable<Direction>
	{
		final long rise;
		final long run;
		private final BigInteger p;
		private final BigInteger q;
		private final BigInteger xScale;

		Direction(final long rise, final long run)
		{
			this.rise = rise;
			this.run = run;
			p = BigInteger.valueOf(rise);
			q = BigInteger.valueOf(run);
			xScale = rise == 0 ? BigInteger.ONE : p.abs().shiftLeft(1);
		}

		@Override
		public int compareTo(final Direction other)
		{
			return p.multiply(other.q).compareTo(other.p.multiply(q));
		}

		BigInteger offset(final long x, final long y)
		{
			return q.multiply(BigInteger.valueOf(y)).subtract(p.multiply(BigInteger.valueOf(x)));
		}

		BigInteger scaledX(final long x)
		{
			return xScale.multiply(BigInteger.valueOf(x));
		}

		Interval offsets(final Box box)
		{
			return new Interval(offset(rise >= 0 ? box.xMax : box.xMin, box.yMin),
				offset(rise >= 0 ? box.xMin : box.xMax, box.yMax));
		}

		Interval clip(final Box box, final BigInteger doubledOffset)
		{
			final BigInteger minY = q.multiply(BigInteger.valueOf(2L * box.yMin));
			final BigInteger maxY = q.multiply(BigInteger.valueOf(2L * box.yMax));
			if(rise == 0)
			{
				if((doubledOffset.compareTo(minY) < 0) || (doubledOffset.compareTo(maxY) > 0))
					return null;
				return new Interval(BigInteger.valueOf(box.xMin), BigInteger.valueOf(box.xMax));
			}

			// Scale x by 2*abs(rise) so clipping an exact rational line needs no division.
			final BigInteger boxLeft = scaledX(box.xMin);
			final BigInteger boxRight = scaledX(box.xMax);
			final BigInteger enter = rise > 0 ? minY.subtract(doubledOffset) : doubledOffset.subtract(maxY);
			final BigInteger leave = rise > 0 ? maxY.subtract(doubledOffset) : doubledOffset.subtract(minY);
			final BigInteger low = boxLeft.max(enter);
			final BigInteger high = boxRight.min(leave);
			return low.compareTo(high) <= 0 ? new Interval(low, high) : null;
		}
	}

	private static final class Interval
	{
		final BigInteger low;
		final BigInteger high;

		Interval(final BigInteger low, final BigInteger high)
		{
			this.low = low;
			this.high = high;
		}
	}

	private static final class Box
	{
		final int xMin;
		final int yMin;
		final int xMax;
		final int yMax;

		Box(final int xMin, final int yMin, final int xMax, final int yMax)
		{
			this.xMin = xMin;
			this.yMin = yMin;
			this.xMax = xMax;
			this.yMax = yMax;
		}

		static Box tile(final GridCoordinate coordinate)
		{
			return new Box(coordinate.column(), coordinate.row(), coordinate.column() + 1, coordinate.row() + 1);
		}

		void addCorners(final Set<Vertex> corners)
		{
			corners.add(new Vertex(xMin, yMin));
			corners.add(new Vertex(xMin, yMax));
			corners.add(new Vertex(xMax, yMin));
			corners.add(new Vertex(xMax, yMax));
		}

		boolean overlapsBounds(final Box lhs, final Box rhs)
		{
			return (xMin <= Math.max(lhs.xMax, rhs.xMax)) && (xMax >= Math.min(lhs.xMin, rhs.xMin))
				&& (yMin <= Math.max(lhs.yMax, rhs.yMax)) && (yMax >= Math.min(lhs.yMin, rhs.yMin));
		}
	}

	private static final class Vertex
	{
		final int x;
		final int y;

		Vertex(final int x, final int y)
		{
			this.x = x;
			this.y = y;
		}

		@Override
		public boolean equals(final Object other)
		{
			if(!(other instanceof Vertex))
				return false;
			final Vertex vertex = (Vertex)other;
			return (x == vertex.x) && (y == vertex.y);
		}

		@Override
		public int hashCode()
		{
			return 31 * x + y;
		}
	}
}
