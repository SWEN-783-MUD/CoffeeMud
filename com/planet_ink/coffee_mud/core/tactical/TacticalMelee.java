package com.planet_ink.coffee_mud.core.tactical;

/** Evaluates terrain paths and partial cover against a melee Strike. */
public final class TacticalMelee
{
	/** The terrain outcome for a proposed melee attack. */
	public enum Result
	{
		/** Every straight attack path intersects or touches a blocker. */
		BLOCKED(false, 0),
		/** The path between tile centers is clear. */
		CLEAR(true, 0),
		/** A path is open and terrain between the participants gives the defender cover. */
		PARTIAL_COVER(true, 2);

		private final boolean openPath;
		private final int armorClassBonus;

		Result(final boolean openPath, final int armorClassBonus)
		{
			this.openPath = openPath;
			this.armorClassBonus = armorClassBonus;
		}

		/** @return whether terrain permits at least one straight attack path with positive clearance */
		public boolean hasOpenPath()
		{
			return openPath;
		}

		/** @return the defender's partial terrain cover bonus for an open path, or zero otherwise */
		public int armorClassBonus()
		{
			return armorClassBonus;
		}
	}

	private final TerrainLineGeometry geometry;

	/**
	 * Prepares solid wall edges and melee-blocking tiles for path and cover checks.
	 * @param layout the immutable authored layout
	 */
	public TacticalMelee(final TacticalLayout layout)
	{
		geometry = new TerrainLineGeometry(layout, GridTerrain::blocksMelee);
	}

	/**
	 * Checks terrain between the attacker's and defender's tiles. Partial
	 * cover applies when an open attack path exists and a wall or
	 * melee-blocking tile touches or crosses the center-to-center segment, or
	 * that segment crosses low cover beside the defender.
	 * The caller supplies target eligibility and weapon reach.
	 * @param attacker the attacker's tile
	 * @param defender the defender's tile
	 * @return the terrain path and cover result
	 */
	public Result evaluate(final GridCoordinate attacker, final GridCoordinate defender)
	{
		switch(geometry.classify(attacker, defender))
		{
		case CLEAR_CENTER:
			return geometry.crossesLowCover(attacker, defender) ? Result.PARTIAL_COVER : Result.CLEAR;
		case PARTIAL:
			return Result.PARTIAL_COVER;
		case BLOCKED:
		default:
			return Result.BLOCKED;
		}
	}
}
