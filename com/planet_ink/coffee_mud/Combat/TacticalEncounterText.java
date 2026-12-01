package com.planet_ink.coffee_mud.Combat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;

import com.planet_ink.coffee_mud.Combat.TacticalEncounterView.Combatant;
import com.planet_ink.coffee_mud.Combat.TacticalEncounterView.SightMode;
import com.planet_ink.coffee_mud.Common.interfaces.Climate;
import com.planet_ink.coffee_mud.Exits.interfaces.Exit;
import com.planet_ink.coffee_mud.Libraries.interfaces.CMFlagLibrary;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.Directions;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayout;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayoutText;
import com.planet_ink.coffee_mud.core.tactical.TacticalRoomLayout;

/** Formats tactical terrain and an encounter participant's permitted view. */
public final class TacticalEncounterText
{
	private TacticalEncounterText()
	{
	}

	/**
	 * Formats the viewer's permitted tactical map in their current room.
	 * @param viewer the character viewing the encounter
	 * @param selectedMode a new mode, or null to use the selected mode
	 * @return the permitted view, or empty when the viewer has no live tactical encounter here
	 */
	public static Optional<String> textFor(final MOB viewer, final SightMode selectedMode)
	{
		final Snapshot snapshot = snapshotFor(viewer, selectedMode);
		if(snapshot == null)
			return Optional.empty();

		final String text = snapshot.text();
		return text.isEmpty() ? Optional.empty() : Optional.of(text);
	}

	/**
	 * Describes a currently visible combatant by their tactical-map selector.
	 * @param viewer the character viewing the encounter
	 * @param selector the selector from the map legend
	 * @return the combatant's permitted description, or empty if unavailable
	 */
	public static Optional<String> targetTextFor(final MOB viewer, final String selector)
	{
		final Snapshot snapshot = snapshotFor(viewer, null);
		if(snapshot == null)
			return Optional.empty();

		final Combatant target = snapshot.view.visibleTarget(selector).orElse(null);
		if((target == null) || !snapshot.isCurrent())
			return Optional.empty();
		return Optional.of(CMLib.lang().L("@x1 [@x2] is at @x3.", target.name(), target.selector(), target.tile().label()));
	}

	static Snapshot snapshotFor(final MOB viewer, final SightMode selectedMode)
	{
		final Room room = viewer.location();
		final EncounterManager manager = room == null ? null : room.getEncounterManager();
		final Encounter current = manager == null ? null : manager.getEncounter();
		if(!(current instanceof GeneralEncounter) || !room.isInhabitant(viewer))
			return null;

		final GeneralEncounter encounter = (GeneralEncounter)current;
		final TacticalEncounterView view = encounter.tacticalView(viewer, selectedMode).orElse(null);
		if(view == null)
			return null;

		final Snapshot snapshot = new Snapshot(viewer, room, manager, encounter, view);
		return snapshot.isCurrent() ? snapshot : null;
	}

	static final class Snapshot
	{
		private final MOB viewer;
		private final Room room;
		private final EncounterManager manager;
		private final GeneralEncounter encounter;
		final TacticalEncounterView view;

		Snapshot(final MOB viewer, final Room room, final EncounterManager manager,
				 final GeneralEncounter encounter, final TacticalEncounterView view)
		{
			this.viewer = viewer;
			this.room = room;
			this.manager = manager;
			this.encounter = encounter;
			this.view = view;
		}

		boolean isCurrent()
		{
			return (manager.getEncounter() == encounter) && (encounter.getState() != GeneralEncounter.State.COMPLETED)
				&& (viewer.location() == room) && room.isInhabitant(viewer);
		}

		boolean sameEncounter(final Snapshot other)
		{
			return (encounter == other.encounter) && (viewer == other.viewer);
		}

		String text()
		{
			final String text = render(view, view.viewerUnconscious() ? "" : renderKnownEntrances(encounter.roomLayout(), room, viewer));

			// A room change or encounter completion can invalidate a view during rendering.
			return isCurrent() ? text : "";
		}
	}

	/**
	 * Formats the room terrain and legend without participant markers.
	 * @param layout the room's authored geometry
	 * @return the terrain text using CoffeeMud line endings
	 */
	public static String renderTerrain(final TacticalLayout layout)
	{
		final StringBuilder out = new StringBuilder();
		appendTerrain(out, TacticalLayoutText.render(layout));
		return out.toString();
	}

	/**
	 * Lists the authored areas of exits the viewer can currently observe.
	 * @param authored the room layout used for survey or encounter setup
	 * @param room the viewer's current room
	 * @param viewer the character viewing the room
	 * @return a localized list with CoffeeMud line endings, or an empty string
	 */
	public static String renderKnownEntrances(final TacticalRoomLayout authored, final Room room, final MOB viewer)
	{
		final CMFlagLibrary flags = CMLib.flags();
		if(!flags.canSee(viewer) || !flags.canBeSeenBy(room, viewer)
		|| ((room.getArea() != null) && (room.getArea().getClimateObj().weatherType(room) == Climate.WEATHER_FOG)))
			return "";

		final Directions.DirType directionType = flags.getDirType(room);
		final StringBuilder exits = new StringBuilder();
		for(final int direction : Directions.DISPLAY_CODES())
		{
			final List<GridCoordinate> starts = authored.entranceStarts(direction);
			if(starts.isEmpty())
				continue;

			// Authored starts only appear if the exit itself is observable from this room.
			final Room destination = room.getRoomInDir(direction);
			final Exit exit = room.getExitInDir(direction);
			if((destination == null) || (exit == null) || !flags.canBeSeenBy(exit, viewer)
			|| (exit.viewableText(viewer, destination).length() == 0))
				continue;

			if(exits.length() == 0)
				exits.append(CMLib.lang().L("\n\r^HKnown entrances^N\n\r"));
			final StringJoiner labels = new StringJoiner(", ");
			for(final GridCoordinate tile : starts)
				labels.add(tile.label());
			exits.append(CMLib.lang().L("@x1: @x2\n\r", CMLib.directions().getDirectionName(direction, directionType),
				labels.toString()));
		}
		return exits.toString();
	}

	private static String render(final TacticalEncounterView view, final String entrances)
	{
		final Map<GridCoordinate, Character> markers = new HashMap<>();
		final StringBuilder roster = new StringBuilder();
		for(final Combatant combatant : view.combatants())
		{
			if(combatant.occupiesTile())
				markers.put(combatant.tile(), Character.valueOf(combatant.marker()));
			final String name = combatant.isViewer() ? CMLib.lang().L("You") : combatant.name();
			if(combatant.occupiesTile())
				roster.append(CMLib.lang().L("@x1  @x2 [@x3]", String.valueOf(combatant.marker()), name, combatant.tile().label()));
			else
				roster.append(CMLib.lang().L("   @x1 [@x2]", name, combatant.tile().label()));
			if(!combatant.isViewer())
				roster.append(" (").append(combatant.selector()).append(')');

			switch(combatant.status())
			{
			case UNCONSCIOUS:
				roster.append(CMLib.lang().L(" (unconscious)"));
				break;
			case DEFEATED:
				roster.append(CMLib.lang().L(" (defeated)"));
				break;
			default:
				break;
			}
			roster.append("\n\r");
		}

		final StringBuilder out = new StringBuilder(CMLib.lang().L("^HTactical map^N\n\r"));
		out.append(view.sightMode() == SightMode.LIMITED ? CMLib.lang().L("Sight: Limited") : CMLib.lang().L("Sight: Full Board"))
			.append("\n\r");

		if(view.viewerUnconscious())
		{
			out.append(CMLib.lang().L("Unconscious | Last visible map\n\r"));
			out.append(view.awaitingRescue() ? CMLib.lang().L("Waiting for rescue.\n\r")
				: CMLib.lang().L("Waiting for the fight to end.\n\r"));
		}
		appendTerrain(out, TacticalLayoutText.renderWithMarkers(view.layout(), markers));
		if(!entrances.isEmpty())
			out.append(entrances).append("\n\r");
		out.append(roster);

		if(view.hasActiveTurn())
		{
			final String round = Integer.toString(view.round());
			if(view.viewerActions().isPresent())
				out.append(CMLib.lang().L("\n\rRound @x1 | Your turn | Actions: @x2 | Stride: @x3 ft",
					round, Integer.toString(view.viewerActions().getAsInt()), Integer.toString(StrideAction.SPEED_FEET)));
			else
				out.append(CMLib.lang().L("\n\rRound @x1 | Turn: @x2", round,
					view.visibleTurn().map(Combatant::name).orElseGet(() -> CMLib.lang().L("Unseen participant"))));
		}
		return out.toString().trim();
	}

	private static void appendTerrain(final StringBuilder out, final List<String> lines)
	{
		for(final String line : lines)
			out.append(line).append("\n\r");
		out.append(CMLib.lang().L("\n\r. Floor   T Low obstacle   # Solid obstacle   | - Wall\n\r"));
	}
}
