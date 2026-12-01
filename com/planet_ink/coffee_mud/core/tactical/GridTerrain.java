package com.planet_ink.coffee_mud.core.tactical;

/** A terrain definition with independent movement, sight, and melee properties. */
public final class GridTerrain
{
	/** Open floor. */
	public static final GridTerrain FLOOR = new GridTerrain("floor", false, false, false);
	/** Furniture such as a low table. */
	public static final GridTerrain LOW_OBSTACLE = new GridTerrain("low-obstacle", true, false, false);
	/** Solid structures such as a pillar. */
	public static final GridTerrain SOLID_OBSTACLE = new GridTerrain("solid-obstacle", true, true, true);

	private final String id;
	private final boolean blocksMovement;
	private final boolean blocksSight;
	private final boolean blocksMelee;

	/**
	 * Defines terrain with explicit behavior for each type of spatial query.
	 * @param id the stable identifier used by authoring and presentation code
	 * @param blocksMovement whether this terrain normally prevents movement
	 * @param blocksSight whether this terrain normally obstructs sight
	 * @param blocksMelee whether this terrain normally obstructs melee paths
	 * @throws IllegalArgumentException if the identifier is blank or missing
	 */
	public GridTerrain(final String id, final boolean blocksMovement, final boolean blocksSight,
					   final boolean blocksMelee)
	{
		if((id == null) || id.trim().isEmpty())
			throw new IllegalArgumentException("Terrain requires an identifier");
		this.id = id;
		this.blocksMovement = blocksMovement;
		this.blocksSight = blocksSight;
		this.blocksMelee = blocksMelee;
	}

	/** @return the stable terrain identifier */
	public String id()
	{
		return id;
	}

	/** @return whether ordinary movement is blocked */
	public boolean blocksMovement()
	{
		return blocksMovement;
	}

	/** @return whether sight is obstructed */
	public boolean blocksSight()
	{
		return blocksSight;
	}

	/** @return whether a melee path through this terrain is obstructed */
	public boolean blocksMelee()
	{
		return blocksMelee;
	}
}
