package com.planet_ink.coffee_mud.core.tactical;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;

import com.planet_ink.coffee_mud.core.Directions;
import com.planet_ink.coffee_mud.core.tactical.GridEdge.Axis;

/** An authored tactical layout and its ordered lists of starting tiles. */
public final class TacticalRoomLayout
{
	private final TacticalLayout layout;
	private final Map<Integer, List<GridCoordinate>> entrances;
	private final Map<Integer, GridCoordinate> doorways;
	private final List<GridCoordinate> otherArrivals;
	private final List<GridCoordinate> npcStarts;

	private TacticalRoomLayout(final TacticalLayout layout, final Map<Integer, List<GridCoordinate>> entrances,
							   final Map<Integer, GridCoordinate> doorways, final List<GridCoordinate> otherArrivals,
							   final List<GridCoordinate> npcStarts)
	{
		this.layout = layout;
		this.entrances = Collections.unmodifiableMap(entrances);
		this.doorways = Collections.unmodifiableMap(doorways);
		this.otherArrivals = otherArrivals;
		this.npcStarts = npcStarts;
	}

	/**
	 * Reads a properties document with slash-separated terrain rows, optional
	 * tile definitions, walls, doorway tiles, and ordered starting areas for directional arrivals, other arrivals,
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
		final Map<Integer, GridCoordinate> doorways = new HashMap<>();
		for(final String key : properties.stringPropertyNames())
		{
			if(key.startsWith("entry."))
				entrances.put(Integer.valueOf(entryDirection(key.substring(6))), readStarts(properties, key, layout));
			else
			if(key.startsWith("door."))
			{
				final int direction = entryDirection(key.substring(5));
				final GridCoordinate tile = GridCoordinate.parse(properties.getProperty(key).trim());
				if(!boundaryDoorway(layout, tile, direction))
					throw new IllegalArgumentException(key + " must open onto a walkable boundary tile");
				doorways.put(Integer.valueOf(direction), tile);
			}
			else
			if(!key.startsWith("tile.") && !"terrain".equals(key) && !"walls".equals(key)
			&& !"arrivals".equals(key) && !"npcs".equals(key))
				throw new IllegalArgumentException("Unknown tactical room property " + key);
		}

		return new TacticalRoomLayout(layout, entrances, doorways, readStarts(properties, "arrivals", layout),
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
	 * Finds the tile beside a room doorway. Older layouts can use a boundary
	 * starting tile as the landmark when the doorway has no explicit coordinate.
	 * @param direction direction toward the adjacent room
	 * @return a mapped doorway tile if one exists for this direction
	 */
	public Optional<GridCoordinate> doorwayTile(final int direction)
	{
		final GridCoordinate tile = doorways.get(Integer.valueOf(direction));
		if(tile != null)
			return Optional.of(tile);
		return entranceStarts(direction).stream().filter(start -> boundaryDoorway(layout, start, direction)).findFirst();
	}

	/**
	 * Finds the exterior edge at the mapped doorway.
	 * @param direction direction toward the adjacent room
	 * @return doorway edge if the layout has a doorway tile
	 */
	public Optional<GridEdge> doorwayEdge(final int direction)
	{
		return doorwayTile(direction).map(tile -> edgeAt(tile, direction));
	}

	private static boolean boundaryDoorway(final TacticalLayout layout, final GridCoordinate tile, final int direction)
	{
		if(!layout.terrainAt(tile).filter(terrain -> !terrain.blocksMovement()).isPresent())
			return false;
		final int col = tile.column() + (direction == Directions.EAST ? 1 : direction == Directions.WEST ? -1 : 0);
		final int row = tile.row() + (direction == Directions.SOUTH ? 1 : direction == Directions.NORTH ? -1 : 0);
		return ((col < 0) || (row < 0) || !layout.contains(GridCoordinate.at(col, row)))
			&& !layout.hasWall(edgeAt(tile, direction));
	}

	private static GridEdge edgeAt(final GridCoordinate tile, final int direction)
	{
		if(direction == Directions.NORTH || direction == Directions.SOUTH)
			return GridEdge.at(tile.column(), tile.row() + (direction == Directions.SOUTH ? 1 : 0), Axis.HORIZONTAL);
		return GridEdge.at(tile.column() + (direction == Directions.EAST ? 1 : 0), tile.row(), Axis.VERTICAL);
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
		final Map<Character, GridTerrain> palette = readPalette(properties);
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
				{
					final GridTerrain terrain = palette.get(Character.valueOf(symbol));
					if(terrain == null)
						throw new IllegalArgumentException("Unknown terrain symbol " + symbol);
					builder.tile(GridCoordinate.at(column, row), terrain);
				}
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

	private static Map<Character, GridTerrain> readPalette(final Properties properties)
	{
		final Map<Character, GridTerrain> palette = new HashMap<>();
		final Map<String, GridTerrain> profiles = new HashMap<>();
		for(final GridTerrain terrain : new GridTerrain[] {GridTerrain.FLOOR, GridTerrain.LOW_OBSTACLE, GridTerrain.SOLID_OBSTACLE})
		{
			palette.put(Character.valueOf(terrain.symbol()), terrain);
			profiles.put(terrain.id(), terrain);
		}

		profiles.put("impassable", new GridTerrain("impassable", true, false, false));

		for(final String key : properties.stringPropertyNames())
		{
			if(!key.startsWith("tile."))
				continue;
			if(key.length() != 6)
				throw new IllegalArgumentException(key + " must name exactly one tile symbol");
			final char symbol = key.charAt(5);

			// T is the existing table glyph. Other letters and digits can mark combatants.
			if((symbol <= ' ') || (symbol > '~') || ((symbol != 'T') && Character.isLetterOrDigit(symbol))
			|| "_|-=+@*?\\/^".indexOf(symbol) >= 0)
				throw new IllegalArgumentException("Reserved tile symbol " + symbol);

			final String[] fields = properties.getProperty(key).split("\\|", -1);
			if(fields.length < 3 || fields.length > 4)
				throw new IllegalArgumentException(key + " requires an identifier, name, terrain profile, and optional color");
			final String id = fields[0].trim();
			final String name = fields[1].trim();
			if(!id.matches("[a-z][a-z0-9-]*") || name.isEmpty() || name.chars().anyMatch(Character::isISOControl)
			|| name.indexOf('^') >= 0)
				throw new IllegalArgumentException(key + " requires a lowercase identifier and a plain display name");
			final GridTerrain profile = profiles.get(fields[2].trim());
			if(profile == null)
				throw new IllegalArgumentException("Unknown terrain profile for " + key + ": " + fields[2].trim());

			final String color = fields.length == 4 ? fields[3].trim() : "";
			if(!color.isEmpty() && !color.equals("blue") && !color.equals("orange"))
				throw new IllegalArgumentException("Unknown terrain color for " + key + ": " + color);

			palette.put(Character.valueOf(symbol), new GridTerrain(id, name, symbol,
				profile.blocksMovement(), profile.blocksSight(), profile.blocksMelee(), profile.grantsLowCover(), color));
		}

		final Set<String> ids = new HashSet<>();
		for(final GridTerrain terrain : palette.values())
			if(!ids.add(terrain.id()))
				throw new IllegalArgumentException("Duplicate terrain identifier " + terrain.id());
		return palette;
	}

	private static int entryDirection(final String property)
	{
		switch(property)
		{
		case "north":
			return Directions.NORTH;
		case "south":
			return Directions.SOUTH;
		case "east":
			return Directions.EAST;
		case "west":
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
