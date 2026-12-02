package com.planet_ink.coffee_mud.core.tactical;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

import com.planet_ink.coffee_mud.core.MiniJSON.JSONObject;
import com.planet_ink.coffee_mud.core.tactical.GridEdge.Axis;

/** A plain text view of authored terrain, suitable for fixtures and map previews. */
public final class TacticalLayoutText
{
	private TacticalLayoutText()
	{
	}

	/**
	 * Draws a north-up map with the symbols defined by its terrain.
	 * @param layout the room layout to draw
	 * @return read-only map lines without client-specific line terminators
	 */
	public static List<String> render(final TacticalLayout layout)
	{
		return renderWithMarkers(layout, Collections.emptyMap());
	}

	/**
	 * Draws the default terrain map with single-character markers on authored tiles.
	 * @param layout the room layout to draw
	 * @param markers the visible markers keyed by their tiles
	 * @return read-only map lines without client-specific line terminators
	 */
	public static List<String> renderWithMarkers(final TacticalLayout layout, final Map<GridCoordinate, Character> markers)
	{
		return renderWithMarkers(layout, markers, Collections.emptySet());
	}

	/**
	 * Draws terrain, participant markers and doorway edges visible to the viewer.
	 * @param layout immutable room geometry
	 * @param markers character markers on room tiles
	 * @param doorways visible doorway edges
	 * @return read-only map lines without client-specific line terminators
	 */
	public static List<String> renderWithMarkers(final TacticalLayout layout,
							final Map<GridCoordinate, Character> markers, final Set<GridEdge> doorways)
	{
		return render(layout, TacticalLayoutText::defaultSymbol, markers, doorways);
	}

	private static Character defaultSymbol(final GridTerrain terrain)
	{
		return Character.valueOf(terrain.symbol());
	}

	/**
	 * Lists the terrain symbols present on this board, in a stable display order.
	 * @param layout the room layout shown by the view
	 * @return one definition per visible terrain symbol
	 */
	public static List<GridTerrain> legendTerrain(final TacticalLayout layout)
	{
		final Map<Character, GridTerrain> entries = new TreeMap<>();
		for(final GridTerrain terrain : layout.tiles().values())
			entries.putIfAbsent(Character.valueOf(terrain.symbol()), terrain);
		return new ArrayList<>(entries.values());
	}

	/**
	 * Exports the same permitted tiles and markers with edges at exact grid vertices.
	 * @param layout the room layout
	 * @param markers the visible markers keyed by their tiles
	 * @param doorways the visible doorway edges
	 * @return the board data for a client that draws the shared tile edges
	 */
	public static JSONObject board(final TacticalLayout layout, final Map<GridCoordinate, Character> markers,
								  final Set<GridEdge> doorways)
	{
		final String[] columns = new String[layout.width()];
		for(int col = 0; col < columns.length; col++)
			columns[col] = GridCoordinate.columnLabel(col);

		final String[] rows = new String[layout.height()];
		for(int row = 0; row < rows.length; row++)
		{
			final StringBuilder tiles = new StringBuilder(layout.width());
			for(int col = 0; col < layout.width(); col++)
				tiles.append(tileSymbol(layout, markers, GridCoordinate.at(col, row), TacticalLayoutText::defaultSymbol));
			rows[row] = tiles.toString();
		}

		final JSONObject board = new JSONObject();
		board.put("columns", columns);
		board.put("rows", rows);
		board.put("walls", edgeVertices(layout.walls()));
		board.put("doors", edgeVertices(doorways));

		final JSONObject colors = new JSONObject();
		for(final GridTerrain terrain : legendTerrain(layout))
			if(!terrain.glyphColor().isEmpty())
				colors.put(String.valueOf(terrain.symbol()), terrain.glyphColor());
		if(!colors.isEmpty())
			board.put("colors", colors);
		return board;
	}

	private static Object[] edgeVertices(final Set<GridEdge> edges)
	{
		return edges.stream().map(edge -> new Object[] {Integer.valueOf(edge.column()), Integer.valueOf(edge.row()),
			Boolean.valueOf(edge.axis() == Axis.VERTICAL)}).toArray();
	}

	private static char tileSymbol(final TacticalLayout layout, final Map<GridCoordinate, Character> markers,
								  final GridCoordinate tile, final Function<GridTerrain, Character> symbol)
	{
		return layout.terrainAt(tile).map(terrain -> markers.getOrDefault(tile, symbol.apply(terrain)))
			.orElse(Character.valueOf(' ')).charValue();
	}

	/**
	 * Draws a north-up map with symbols supplied by the caller. Missing squares
	 * are blank and walls use horizontal and vertical edge marks.
	 * @param layout the room layout to draw
	 * @param symbol a function that returns one fixed-width display character for each terrain type
	 * @return read-only map lines without client-specific line terminators
	 */
	public static List<String> render(final TacticalLayout layout, final Function<GridTerrain, Character> symbol)
	{
		return render(layout, symbol, Collections.emptyMap(), Collections.emptySet());
	}

	private static List<String> render(final TacticalLayout layout, final Function<GridTerrain, Character> symbol,
									   final Map<GridCoordinate, Character> markers, final Set<GridEdge> doorways)
	{
		Objects.requireNonNull(layout, "layout");
		Objects.requireNonNull(symbol, "symbol");
		Objects.requireNonNull(markers, "markers");

		final int cellWidth = GridCoordinate.columnLabel(layout.width() - 1).length();
		final int rowWidth = Integer.toString(layout.height()).length();
		final List<String> lines = new ArrayList<String>();

		final StringBuilder header = new StringBuilder();
		append(header, ' ', rowWidth + 2);
		for(int column = 0; column < layout.width(); column++)
		{
			final String label = GridCoordinate.columnLabel(column);
			header.append(label);
			append(header, ' ', cellWidth - label.length() + 1);
		}
		lines.add(withoutTrailingSpaces(header));

		for(int row = 0; row < layout.height(); row++)
		{
			addHorizontalEdges(layout, row, cellWidth, rowWidth, doorways, lines);

			final String label = Integer.toString(row + 1);
			final StringBuilder line = new StringBuilder();
			append(line, ' ', rowWidth - label.length());
			line.append(label).append(' ');

			for(int column = 0; column < layout.width(); column++)
			{
				line.append(edgeSymbol(layout, doorways, GridEdge.at(column, row, Axis.VERTICAL), '|'));
				final GridCoordinate tile = GridCoordinate.at(column, row);
				line.append(tileSymbol(layout, markers, tile, symbol));
				append(line, ' ', cellWidth - 1);
			}

			line.append(edgeSymbol(layout, doorways, GridEdge.at(layout.width(), row, Axis.VERTICAL), '|'));
			lines.add(withoutTrailingSpaces(line));
		}

		addHorizontalEdges(layout, layout.height(), cellWidth, rowWidth, doorways, lines);
		return Collections.unmodifiableList(lines);
	}

	private static void addHorizontalEdges(final TacticalLayout layout, final int row,
										   final int cellWidth, final int rowWidth, final Set<GridEdge> doorways, final List<String> lines)
	{
		final StringBuilder line = new StringBuilder();
		append(line, ' ', rowWidth + 2);
		char previous = ' ';
		for(int column = 0; column < layout.width(); column++)
		{
			final char edge = edgeSymbol(layout, doorways, GridEdge.at(column, row, Axis.HORIZONTAL), '-');
			if(column > 0)
				line.append((previous == '-') && (edge == '-') ? '-' : ' ');

			// Connect adjacent wall segments and align each doorway with its tile label.
			line.append(edge);
			append(line, edge == '-' ? '-' : ' ', cellWidth - 1);
			previous = edge;
		}

		final String edges = withoutTrailingSpaces(line);
		if(!edges.isEmpty())
			lines.add(edges);
	}

	private static char edgeSymbol(final TacticalLayout layout, final Set<GridEdge> doorways,
								   final GridEdge edge, final char wall)
	{
		if(doorways.contains(edge))
			return '=';
		return layout.hasWall(edge) ? wall : ' ';
	}

	private static void append(final StringBuilder text, final char value, final int count)
	{
		for(int i = 0; i < count; i++)
			text.append(value);
	}

	private static String withoutTrailingSpaces(final StringBuilder text)
	{
		int end = text.length();
		while((end > 0) && (text.charAt(end - 1) == ' '))
			end--;
		return text.substring(0, end);
	}
}
