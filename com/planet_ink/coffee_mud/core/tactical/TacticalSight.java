package com.planet_ink.coffee_mud.core.tactical;

/** Tests area-to-area sight through a fixed layout's opaque terrain and edge walls. */
public final class TacticalSight
{
	private final TerrainLineGeometry geometry;

	/**
	 * Prepares sight blockers from the immutable layout. Ordinary occupants
	 * are independent of terrain and do not affect sight.
	 * @param layout the authored layout to query
	 */
	public TacticalSight(final TacticalLayout layout)
	{
		geometry = new TerrainLineGeometry(layout, GridTerrain::blocksSight);
	}

	/**
	 * Checks for a straight viewing line with positive clearance between
	 * the interiors of two tiles. Touching or crossing a closed blocker
	 * invalidates a line. Both endpoints must be authored, nonopaque tiles.
	 * @param viewer the source tile
	 * @param target the target tile
	 * @return whether terrain permits sight between those tiles
	 */
	public boolean canSee(final GridCoordinate viewer, final GridCoordinate target)
	{
		return geometry.classify(viewer, target) != TerrainLineGeometry.Path.BLOCKED;
	}
}
