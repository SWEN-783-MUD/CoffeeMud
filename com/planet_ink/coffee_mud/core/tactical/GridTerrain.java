package com.planet_ink.coffee_mud.core.tactical;

/** A terrain definition with independent movement, sight, and melee properties. */
public final class GridTerrain
{
	/** Open floor. */
	public static final GridTerrain FLOOR = new GridTerrain("floor", "Floor", '.', false, false, false);
	/** Furniture such as a low table. */
	public static final GridTerrain LOW_OBSTACLE = new GridTerrain("low-obstacle", "Low obstacle", 'T', true, false, false, true);
	/** Solid structures such as a pillar. */
	public static final GridTerrain SOLID_OBSTACLE = new GridTerrain("solid-obstacle", "Solid obstacle", '#', true, true, true);

	private final String id;
	private final String displayName;
	private final char symbol;
	private final boolean blocksMovement;
	private final boolean blocksSight;
	private final boolean blocksMelee;
	private final boolean lowCover;
	private final String glyphColor;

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
		this(id, id, '?', blocksMovement, blocksSight, blocksMelee);
	}

	/**
	 * Defines a terrain type with its map label, glyph, and independent spatial rules.
	 * @param id the stable terrain identifier
	 * @param displayName the name shown in the terrain legend
	 * @param symbol the fixed-width map character
	 * @param blocksMovement whether movement is blocked
	 * @param blocksSight whether sight is blocked
	 * @param blocksMelee whether melee paths are blocked
	 */
	public GridTerrain(final String id, final String displayName, final char symbol,
					   final boolean blocksMovement, final boolean blocksSight, final boolean blocksMelee)
	{
		this(id, displayName, symbol, blocksMovement, blocksSight, blocksMelee, false);
	}

	/**
	 * Defines a terrain type with independent obstruction and low-cover properties.
	 * @param id stable terrain identifier
	 * @param displayName name shown in the terrain legend
	 * @param symbol fixed-width map character
	 * @param blocksMovement whether movement is blocked
	 * @param blocksSight whether sight is blocked
	 * @param blocksMelee whether a melee path is blocked
	 * @param lowCover whether it grants adjacent cover on a crossed melee line
	 */
	public GridTerrain(final String id, final String displayName, final char symbol, final boolean blocksMovement,
					   final boolean blocksSight, final boolean blocksMelee, final boolean lowCover)
	{
		this(id, displayName, symbol, blocksMovement, blocksSight, blocksMelee, lowCover, "");
	}

	// Authored glyph colors come from the tactical palette and only affect presentation.
	GridTerrain(final String id, final String displayName, final char symbol, final boolean blocksMovement,
				final boolean blocksSight, final boolean blocksMelee, final boolean lowCover, final String glyphColor)
	{
		if((id == null) || id.trim().isEmpty())
			throw new IllegalArgumentException("Terrain requires an identifier");
		if((displayName == null) || displayName.trim().isEmpty())
			throw new IllegalArgumentException("Terrain requires a display name");
		this.id = id;
		this.displayName = displayName;
		this.symbol = symbol;
		this.blocksMovement = blocksMovement;
		this.blocksSight = blocksSight;
		this.blocksMelee = blocksMelee;
		this.lowCover = lowCover;
		this.glyphColor = glyphColor;
	}

	/** @return the stable terrain identifier */
	public String id()
	{
		return id;
	}

	/** @return the name shown in the terrain legend */
	public String displayName()
	{
		return displayName;
	}

	/** @return the fixed-width map character */
	public char symbol()
	{
		return symbol;
	}

	/** @return the optional client palette color, or an empty string */
	public String glyphColor()
	{
		return glyphColor;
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

	/** @return whether this tile grants cover when it lies in front of an adjacent defender */
	public boolean grantsLowCover()
	{
		return lowCover;
	}

	/** @return whether a melee path through this terrain is obstructed */
	public boolean blocksMelee()
	{
		return blocksMelee;
	}
}
