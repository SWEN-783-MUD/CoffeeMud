package com.planet_ink.coffee_mud.Combat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.planet_ink.coffee_mud.Combat.TacticalEncounterView.Combatant;
import com.planet_ink.coffee_mud.Combat.TacticalEncounterView.SightMode;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayout;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayoutText;

/** Formats tactical terrain and an encounter participant's permitted view. */
public final class TacticalEncounterText
{
	private TacticalEncounterText()
	{
	}

	/**
	 * Looks up the viewer's tactical view in their current room.
	 * @param viewer the character viewing the encounter
	 * @param selectedMode a new mode, or null to use the selected mode
	 * @return the permitted view, or empty when the viewer has no live tactical encounter here
	 */
	public static Optional<TacticalEncounterView> viewFor(final MOB viewer, final SightMode selectedMode)
	{
		final Room room = viewer.location();
		final EncounterManager manager = room == null ? null : room.getEncounterManager();
		final Encounter current = manager == null ? null : manager.getEncounter();
		if(!(current instanceof GeneralEncounter) || !room.isInhabitant(viewer))
			return Optional.empty();

		final Optional<TacticalEncounterView> view = ((GeneralEncounter)current).tacticalView(viewer, selectedMode);

		// Travel or encounter completion may have invalidated the view while it was being built.
		return (manager.getEncounter() == current) && (viewer.location() == room) && room.isInhabitant(viewer)
			? view : Optional.empty();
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
	 * Formats the board, legend, and turn line with CoffeeMud presentation codes.
	 * @param view the viewer's permitted snapshot
	 * @return the same text used by the tactical map command and browser panel
	 */
	public static String render(final TacticalEncounterView view)
	{
		final Map<GridCoordinate, Character> markers = new HashMap<>();
		final StringBuilder roster = new StringBuilder();
		for(final Combatant combatant : view.combatants())
		{
			markers.put(combatant.tile(), Character.valueOf(combatant.marker()));
			final String name = combatant.isViewer() ? CMLib.lang().L("You") : combatant.name();
			roster.append(CMLib.lang().L("@x1  @x2 [@x3]", String.valueOf(combatant.marker()), name, combatant.tile().label()))
				.append("\n\r");
		}

		final StringBuilder out = new StringBuilder(CMLib.lang().L("^HTactical map^N\n\r"));
		out.append(view.sightMode() == SightMode.LIMITED ? CMLib.lang().L("Sight: Limited") : CMLib.lang().L("Sight: Full Board"))
			.append("\n\r");

		appendTerrain(out, TacticalLayoutText.renderWithMarkers(view.layout(), markers));
		out.append(roster);

		if(view.hasActiveTurn())
		{
			final String round = Integer.toString(view.round());
			if(view.viewerActions().isPresent())
				out.append(CMLib.lang().L("\n\rRound @x1 | Your turn | Actions: @x2 | Stride: @x3 ft",
					round, Integer.toString(view.viewerActions().getAsInt()), Integer.toString(EncounterManager.TACTICAL_SPEED_FEET)));
			else
				out.append(CMLib.lang().L("\n\rRound @x1 | Turn: @x2", round,
					view.visibleTurn().map(Combatant::name).orElseGet(() -> CMLib.lang().L("Unseen participant"))));
		}
		return out.toString();
	}

	private static void appendTerrain(final StringBuilder out, final List<String> lines)
	{
		for(final String line : lines)
			out.append(line).append("\n\r");
		out.append(CMLib.lang().L("\n\r. Floor   T Low obstacle   # Solid obstacle   | - Wall\n\r"));
	}
}
