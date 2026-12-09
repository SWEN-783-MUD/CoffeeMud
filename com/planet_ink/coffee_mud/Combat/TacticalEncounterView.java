package com.planet_ink.coffee_mud.Combat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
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

	/** A status included in the permitted tactical view. */
	public enum ParticipantStatus
	{
		/** An ordinary participant on the grid. */
		PRESENT,
		/** A player whose square remains occupied after knockout. */
		UNCONSCIOUS,
		/** An enemy whose square was released. Its tile is historical. */
		DEFEATED
	}

	/** The visible identity, tile, and health snapshot of a participant. */
	public static final class Combatant
	{
		private final int rosterSlot;
		private final int turnIndex;
		private final boolean viewer;
		private final char marker;
		private final String name;
		private final GridCoordinate tile;
		private final ParticipantStatus status;
		private final int hitPoints;
		private final int maxHitPoints;

		Combatant(final int rosterSlot, final int turnIndex, final boolean viewer, final char marker, final String name,
				  final GridCoordinate tile, final ParticipantStatus status, final int hitPoints, final int maxHitPoints)
		{
			this.rosterSlot = rosterSlot;
			this.turnIndex = turnIndex;
			this.viewer = viewer;
			this.marker = marker;
			this.name = name;
			this.tile = tile;
			this.status = status;
			this.hitPoints = hitPoints;
			this.maxHitPoints = maxHitPoints;
		}

		/** @return the participant's map and legend marker */
		public char marker()
		{
			return marker;
		}

		/** @return the stable selector printed by the tactical map */
		public String selector()
		{
			return "#" + Integer.toString(rosterSlot, 36);
		}

		int rosterIndex()
		{
			return rosterSlot - 1;
		}

		Combatant unconscious()
		{
			return new Combatant(rosterSlot, turnIndex, viewer, marker, name, tile, ParticipantStatus.UNCONSCIOUS, 0, maxHitPoints);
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

		/** @return whether the participant occupies their displayed tile */
		public boolean occupiesTile()
		{
			return status != ParticipantStatus.DEFEATED;
		}

		/** @return the visible tactical status */
		public ParticipantStatus status()
		{
			return status;
		}

		/** @return current HP when the view was captured */
		public int hitPoints()
		{
			return hitPoints;
		}

		/** @return maximum HP when the view was captured */
		public int maxHitPoints()
		{
			return maxHitPoints;
		}

		/** @return whether this participant is the viewer */
		public boolean isViewer()
		{
			return viewer;
		}
	}

	private final TacticalLayout layout;
	private final SightMode sightMode;
	private final List<Combatant> combatants;
	private final int round;
	private final int currentTurnIndex;
	private final Combatant visibleTurn;
	private final Combatant visibleNext;
	private final int viewerActions;
	private final int viewerSpeedFeet;
	private final boolean viewerUnconscious;
	private final boolean awaitingRescue;

	TacticalEncounterView(final TacticalLayout layout, final SightMode sightMode, final List<Combatant> combatants,
						  final int round, final int currentTurnIndex, final Combatant visibleTurn, final Combatant visibleNext,
						  final int viewerActions, final int viewerSpeedFeet,
						  final boolean viewerUnconscious, final boolean awaitingRescue)
	{
		this.layout = layout;
		this.sightMode = sightMode;
		this.combatants = Collections.unmodifiableList(new ArrayList<>(combatants));
		this.round = round;
		this.currentTurnIndex = currentTurnIndex;
		this.visibleTurn = visibleTurn;
		this.visibleNext = visibleNext;
		this.viewerActions = viewerActions;
		this.viewerSpeedFeet = viewerSpeedFeet;
		this.viewerUnconscious = viewerUnconscious;
		this.awaitingRescue = awaitingRescue;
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

	/** @return the read-only list in stable roster order */
	public List<Combatant> combatants()
	{
		return combatants;
	}

	List<Combatant> combatantsInTurnOrder()
	{
		final List<Combatant> ordered = new ArrayList<>(combatants);
		ordered.sort(Comparator.comparingInt(combatant -> combatant.turnIndex));
		return ordered;
	}

	boolean turnHasPassed(final Combatant combatant)
	{
		return hasActiveTurn() && combatant.turnIndex >= 0 && combatant.turnIndex < currentTurnIndex;
	}

	/**
	 * Resolves a selector among the other combatants the viewer can see now.
	 * @param selector the selector printed by the map
	 * @return the visible combatant, or empty for an unknown or concealed selector
	 */
	public Optional<Combatant> visibleTarget(final String selector)
	{
		if(viewerUnconscious)
			return Optional.empty();

		for(final Combatant combatant : combatants)
		{
			if(!combatant.isViewer() && combatant.occupiesTile() && combatant.selector().equalsIgnoreCase(selector))
				return Optional.of(combatant);
		}
		return Optional.empty();
	}

	/** @return whether the map shows a downed viewer's last visible positions */
	public boolean viewerUnconscious()
	{
		return viewerUnconscious;
	}

	/** @return whether the fight has paused to allow a teammate to rescue the party */
	public boolean awaitingRescue()
	{
		return awaitingRescue;
	}

	/** @return the current round number, or zero before the first active turn */
	public int round()
	{
		return round;
	}

	/** @return whether there is an active turn, even when its participant is unseen */
	public boolean hasActiveTurn()
	{
		return currentTurnIndex >= 0;
	}

	/** @return the active participant when their identity is visible */
	public Optional<Combatant> visibleTurn()
	{
		return Optional.ofNullable(visibleTurn);
	}

	/** @return the next standing participant when their identity is visible */
	public Optional<Combatant> visibleNext()
	{
		return Optional.ofNullable(visibleNext);
	}

	/** @return the viewer's movement allowance in feet per Stride */
	public int viewerSpeedFeet()
	{
		return viewerSpeedFeet;
	}

	/** @return the viewer's remaining actions during their active turn */
	public OptionalInt viewerActions()
	{
		return viewerActions < 0 ? OptionalInt.empty() : OptionalInt.of(viewerActions);
	}
}
