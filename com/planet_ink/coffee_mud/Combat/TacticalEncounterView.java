package com.planet_ink.coffee_mud.Combat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayout;

/** The encounter information permitted for one viewer at a single point in time. */
public final class TacticalEncounterView
{
	/** The terrain sight rule selected for the viewer. */
	public enum SightMode
	{
		/** Shows eligible participants across the board. */
		FULL_BOARD,
		/** Shows eligible participants with sight clearance from the viewer. */
		LIMITED
	}

	/** The visible name, marker, and tile of a participant. */
	public static final class Combatant
	{
		private final char marker;
		private final String name;
		private final GridCoordinate tile;

		Combatant(final char marker, final String name, final GridCoordinate tile)
		{
			this.marker = marker;
			this.name = name;
			this.tile = tile;
		}

		/** @return the participant's map and legend marker */
		public char marker()
		{
			return marker;
		}

		/** @return the name the viewer is allowed to read */
		public String name()
		{
			return name;
		}

		/** @return the participant's visible location */
		public GridCoordinate tile()
		{
			return tile;
		}

		/** @return whether this participant is the viewer */
		public boolean isViewer()
		{
			return marker == '@';
		}
	}

	private final TacticalLayout layout;
	private final SightMode sightMode;
	private final List<Combatant> combatants;
	private final int round;
	private final boolean activeTurn;
	private final Combatant visibleTurn;
	private final int viewerActions;

	TacticalEncounterView(final TacticalLayout layout, final SightMode sightMode, final List<Combatant> combatants,
						  final int round, final boolean activeTurn, final Combatant visibleTurn, final int viewerActions)
	{
		this.layout = layout;
		this.sightMode = sightMode;
		this.combatants = Collections.unmodifiableList(new ArrayList<>(combatants));
		this.round = round;
		this.activeTurn = activeTurn;
		this.visibleTurn = visibleTurn;
		this.viewerActions = viewerActions;
	}

	/** @return the authored terrain visible in both sight modes */
	public TacticalLayout layout()
	{
		return layout;
	}

	/** @return the configured sight mode for this view */
	public SightMode sightMode()
	{
		return sightMode;
	}

	/** @return the read-only list used by both the map and legend */
	public List<Combatant> combatants()
	{
		return combatants;
	}

	/** @return the current round number, or zero before the first active turn */
	public int round()
	{
		return round;
	}

	/** @return whether there is an active turn, even when its participant is unseen */
	public boolean hasActiveTurn()
	{
		return activeTurn;
	}

	/** @return the active participant when their identity is visible */
	public Optional<Combatant> visibleTurn()
	{
		return Optional.ofNullable(visibleTurn);
	}

	/** @return the viewer's remaining actions during their active turn */
	public OptionalInt viewerActions()
	{
		return viewerActions < 0 ? OptionalInt.empty() : OptionalInt.of(viewerActions);
	}
}
