package com.planet_ink.coffee_mud.core.tactical;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** An immutable tile coordinate within one tactical room layout. */
public final class GridCoordinate
{
	private static final Pattern LABEL = Pattern.compile("([A-Za-z]+)([1-9][0-9]*)");
	private final int column;
	private final int row;

	private GridCoordinate(final int column, final int row)
	{
		this.column = column;
		this.row = row;
	}

	/**
	 * Creates a coordinate with zero-based indices, increasing east and south.
	 * @param column the zero-based column index
	 * @param row the zero-based row index
	 * @return a coordinate, independent of the bounds of any layout
	 * @throws IllegalArgumentException if either index is negative or cannot be represented as a one-based index
	 */
	public static GridCoordinate at(final int column, final int row)
	{
		if((column < 0) || (row < 0) || (column == Integer.MAX_VALUE) || (row == Integer.MAX_VALUE))
			throw new IllegalArgumentException("Grid indices must be between 0 and " + (Integer.MAX_VALUE - 1));
		return new GridCoordinate(column, row);
	}

	/**
	 * Parses a map label such as B3. Letter case and surrounding whitespace do
	 * not affect the result.
	 * @param label the lettered column followed by a positive row number
	 * @return the coordinate represented by the label
	 * @throws IllegalArgumentException if the label is missing, malformed, or out of numeric range
	 */
	public static GridCoordinate parse(final String label)
	{
		if(label == null)
			throw new IllegalArgumentException("Missing grid coordinate");

		final Matcher match = LABEL.matcher(label.trim());
		if(!match.matches())
			throw new IllegalArgumentException("Expected a coordinate such as B3");

		long columnNumber = 0;
		final String letters = match.group(1).toUpperCase(Locale.ROOT);
		for(int i = 0; i < letters.length(); i++)
		{
			columnNumber = columnNumber * 26 + (letters.charAt(i) - 'A' + 1);
			if(columnNumber > Integer.MAX_VALUE)
				throw new IllegalArgumentException("Grid column is too large");
		}

		try
		{
			return at((int)columnNumber - 1, Integer.parseInt(match.group(2)) - 1);
		}
		catch(final NumberFormatException e)
		{
			throw new IllegalArgumentException("Grid row is too large", e);
		}
	}

	/** @return the zero-based column index, increasing east */
	public int column()
	{
		return column;
	}

	/** @return the zero-based row index, increasing south */
	public int row()
	{
		return row;
	}

	/** @return the canonical map label, such as B3 */
	public String label()
	{
		return columnLabel(column) + (row + 1);
	}

	static String columnLabel(final int column)
	{
		final StringBuilder letters = new StringBuilder();
		for(int number = column + 1; number > 0; number /= 26)
		{
			number--;
			letters.append((char)('A' + number % 26));
		}
		return letters.reverse().toString();
	}

	/** {@inheritDoc} */
	@Override
	public boolean equals(final Object other)
	{
		if(!(other instanceof GridCoordinate))
			return false;
		final GridCoordinate coordinate = (GridCoordinate)other;
		return (column == coordinate.column) && (row == coordinate.row);
	}

	/** {@inheritDoc} */
	@Override
	public int hashCode()
	{
		return 31 * column + row;
	}

	/** @return the canonical map label */
	@Override
	public String toString()
	{
		return label();
	}
}
