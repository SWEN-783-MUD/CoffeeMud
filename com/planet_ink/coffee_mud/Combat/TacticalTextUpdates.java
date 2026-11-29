package com.planet_ink.coffee_mud.Combat;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import com.planet_ink.coffee_mud.Combat.TacticalEncounterText.Snapshot;
import com.planet_ink.coffee_mud.Combat.TacticalEncounterView.Combatant;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMLib;

/** Tracks the latest permitted encounter view for one scrolling-text session. */
public final class TacticalTextUpdates
{
	private Snapshot previous;

	/** Forgets the last view when the session switches presentation or logs out. */
	public void clear()
	{
		previous = null;
	}

	/**
	 * Reports the viewer's new turn or concise changes to the visible fight.
	 * @param viewer the character currently using the session
	 * @return text for this viewer, or an empty string when there is no update
	 */
	public String poll(final MOB viewer)
	{
		final Snapshot current = viewer == null ? null : TacticalEncounterText.snapshotFor(viewer, null);
		final Snapshot before = previous;
		previous = current;
		if(current == null)
			return "";

		final TacticalEncounterView view = current.view;
		final TacticalEncounterView last = before != null && current.sameEncounter(before) ? before.view : null;
		if(view.viewerActions().isPresent()
		&& ((last == null) || !last.viewerActions().isPresent() || (last.round() != view.round())))
			return current.text();

		final StringBuilder messages = new StringBuilder();
		if(last != null && last.sightMode() == view.sightMode())
			appendMoves(messages, last, view);
		if(view.hasActiveTurn() && !view.viewerActions().isPresent() && turnChanged(last, view))
		{
			final String name = view.visibleTurn().map(Combatant::name)
				.orElseGet(() -> CMLib.lang().L("Unseen participant"));
			messages.append(CMLib.lang().L("Round @x1 | Turn: @x2\n\r", Integer.toString(view.round()), name));
		}
		return current.isCurrent() ? messages.toString() : "";
	}

	private static void appendMoves(final StringBuilder messages, final TacticalEncounterView last,
									final TacticalEncounterView view)
	{
		final Map<Character, Combatant> seen = new HashMap<>();
		for(final Combatant participant : last.combatants())
			seen.put(Character.valueOf(participant.marker()), participant);

		// Only describe moves between positions this viewer was permitted to see.
		for(final Combatant participant : view.combatants())
		{
			if(participant.isViewer())
				continue;
			final Combatant before = seen.get(Character.valueOf(participant.marker()));
			if((before != null) && !participant.tile().equals(before.tile()))
			{
				messages.append(CMLib.lang().L("@x1 [@x2] moved to @x3.\n\r", participant.name(),
					String.valueOf(participant.marker()), participant.tile().label()));
			}
		}
	}

	private static boolean turnChanged(final TacticalEncounterView last, final TacticalEncounterView view)
	{
		if((last == null) || !last.hasActiveTurn() || (last.round() != view.round()))
			return true;

		final Character before = last.visibleTurn().map(Combatant::marker).orElse(null);
		final Character now = view.visibleTurn().map(Combatant::marker).orElse(null);
		return !Objects.equals(before, now);
	}
}
