package com.planet_ink.coffee_mud.core.tactical;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import com.planet_ink.coffee_mud.core.Directions;

/** An authored tactical layout and its ordered lists of starting tiles. */
public final class TacticalRoomLayout
{
	private final TacticalLayout layout;
	private final Map<Integer, List<GridCoordinate>> entrances;
	private final List<GridCoordinate> otherArrivals;
	private final List<GridCoordinate> npcStarts;

	private TacticalRoomLayout(final TacticalLayout layout, final Map<Integer, List<GridCoordinate>> entrances,
							   final List<GridCoordinate> otherArrivals, final List<GridCoordinate> npcStarts)
	{
		this.layout = layout;
		this.entrances = Collections.unmodifiableMap(entrances);
		this.otherArrivals = otherArrivals;
		this.npcStarts = npcStarts;
	}

	/**
	 * Reads a properties document with slash-separated terrain rows, optional
	 * walls, and ordered starting areas for directional arrivals, other arrivals,
	 * and NPCs. Every starting coordinate must be a walkable tile.
	 * @param source the authored room text
	 * @return a validated room layout and its starting areas
	 * @throws IllegalArgumentException if the authored data is invalid
	 */
	public static TacticalRoomLayout parse(final String source)
	{
		final Properties properties = new Properties();
		try
		{
			properties.load(new StringReader(source));
		}
		catch(final IOException e)
		{
			throw new IllegalArgumentException("Cannot read tactical room properties", e);
		}

		final TacticalLayout layout = readLayout(properties);
		final Map<Integer, List<GridCoordinate>> entrances = new HashMap<>();
		for(final String key : properties.stringPropertyNames())
		{
			if(key.startsWith("entry."))
				entrances.put(Integer.valueOf(entryDirection(key)), readStarts(properties, key, layout));
			else
			if(!"terrain".equals(key) && !"walls".equals(key) && !"arrivals".equals(key) && !"npcs".equals(key))
				throw new IllegalArgumentException("Unknown tactical room property " + key);
		}

		return new TacticalRoomLayout(layout, entrances, readStarts(properties, "arrivals", layout),
			readStarts(properties, "npcs", layout));
	}

	/** @return the immutable terrain and walls */
	public TacticalLayout layout()
	{
		return layout;
	}

	/**
	 * Returns the authored starting area for a specific entrance.
	 * @param entrySide the direction back through the doorway from this room
	 * @return read-only starting tiles, or an empty list if this side has no authored area
	 */
	public List<GridCoordinate> entranceStarts(final int entrySide)
	{
		return entrances.getOrDefault(Integer.valueOf(entrySide), Collections.emptyList());
	}

	/**
	 * Finds the ordered starting tiles for the participant's approach.
	 * @param entrySide the CoffeeMud direction back through the entry into the room
	 * @param npc whether the participant uses an NPC starting area
	 * @return the ordered tiles, using the generic arrival area for an unmapped entry
	 */
	public List<GridCoordinate> startsFor(final int entrySide, final boolean npc)
	{
		return npc ? npcStarts : entrances.getOrDefault(Integer.valueOf(entrySide), otherArrivals);
	}

	private static TacticalLayout readLayout(final Properties properties)
	{
		final String[] rows = properties.getProperty("terrain", "").trim().split("/", -1);
		final int width = rows[0].length();
		final TacticalLayout.Builder builder = TacticalLayout.builder(width, rows.length);

		for(int row = 0; row < rows.length; row++)
		{
			if(rows[row].length() != width)
				throw new IllegalArgumentException("Terrain rows must have equal widths");

			for(int column = 0; column < width; column++)
			{
				final char symbol = rows[row].charAt(column);
				if(symbol != '_')
					builder.tile(GridCoordinate.at(column, row), readTerrain(symbol));
			}
		}

		final String walls = properties.getProperty("walls", "").trim();
		if(!walls.isEmpty())
		{
			for(final String description : walls.split(",", -1))
			{
				final String[] ends = description.split(":", -1);
				if(ends.length != 2)
					throw new IllegalArgumentException("Expected two neighboring coordinates for wall " + description);
				builder.wall(GridEdge.between(GridCoordinate.parse(ends[0]), GridCoordinate.parse(ends[1])));
			}
		}

		return builder.build();
	}

	private static GridTerrain readTerrain(final char symbol)
	{
		switch(symbol)
		{
		case '.':
			return GridTerrain.FLOOR;
		case 'T':
			return GridTerrain.LOW_OBSTACLE;
		case '#':
			return GridTerrain.SOLID_OBSTACLE;
		default:
			throw new IllegalArgumentException("Unknown terrain symbol " + symbol);
		}
	}

	private static int entryDirection(final String property)
	{
		switch(property)
		{
		case "entry.north":
			return Directions.NORTH;
		case "entry.south":
			return Directions.SOUTH;
		case "entry.east":
			return Directions.EAST;
		case "entry.west":
			return Directions.WEST;
		default:
			throw new IllegalArgumentException("Unknown entrance " + property);
		}
	}

	private static List<GridCoordinate> readStarts(final Properties properties, final String key, final TacticalLayout layout)
	{
		final String value = properties.getProperty(key, "").trim();
		if(value.isEmpty())
			throw new IllegalArgumentException("No starting tiles for " + key);

		final Set<GridCoordinate> starts = new LinkedHashSet<>();
		for(final String label : value.split("\\s+"))
		{
			final GridCoordinate tile = GridCoordinate.parse(label);
			final GridTerrain terrain = layout.terrainAt(tile).orElse(null);
			if((terrain == null) || terrain.blocksMovement())
				throw new IllegalArgumentException(key + " starts on missing or blocked tile " + tile);
			if(!starts.add(tile))
				throw new IllegalArgumentException(key + " lists starting tile " + tile + " twice");
		}
		return Collections.unmodifiableList(new ArrayList<>(starts));
	}
}
