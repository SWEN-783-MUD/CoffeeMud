package com.planet_ink.coffee_mud.Combat;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import com.planet_ink.coffee_mud.Combat.TacticalEncounterText.Snapshot;
import com.planet_ink.coffee_mud.Combat.TacticalEncounterView.Combatant;
import com.planet_ink.coffee_mud.Combat.TacticalEncounterView.ParticipantStatus;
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
		if(view.viewerUnconscious())
			return (last == null || !last.viewerUnconscious() || last.awaitingRescue() != view.awaitingRescue()) ? current.text() : "";
		if(view.viewerActions().isPresent()
		&& ((last == null) || !last.viewerActions().isPresent() || (last.round() != view.round())))
			return current.text();

		final StringBuilder messages = new StringBuilder();
		if(last != null && last.sightMode() == view.sightMode())
			appendChanges(messages, last, view);
		if(view.hasActiveTurn() && !view.viewerActions().isPresent() && turnChanged(last, view))
		{
			final String name = view.visibleTurn().map(Combatant::name)
				.orElseGet(() -> CMLib.lang().L("Unseen participant"));
			messages.append(CMLib.lang().L("Round @x1 | Turn: @x2", Integer.toString(view.round()), name));
			view.visibleNext().ifPresent(next -> messages.append(CMLib.lang().L(" | Next: @x1",
				next.isViewer() ? CMLib.lang().L("You") : next.name())));
			messages.append("\n\r");
		}
		return current.isCurrent() ? messages.toString() : "";
	}

	private static void appendChanges(final StringBuilder messages, final TacticalEncounterView last,
									final TacticalEncounterView view)
	{
		final Map<String, Combatant> seen = new HashMap<>();
		for(final Combatant participant : last.combatants())
			seen.put(participant.selector(), participant);

		// Describe changes only for combatants the viewer saw in both snapshots.
		for(final Combatant participant : view.combatants())
		{
			final Combatant before = seen.get(participant.selector());
			if(before == null)
				continue;

			if(before.status() != participant.status())
			{
				if(participant.status() == ParticipantStatus.DEFEATED)
					messages.append(CMLib.lang().L("@x1 [@x2] was defeated.\n\r", participant.name(), participant.selector()));
				else
				if(participant.status() == ParticipantStatus.UNCONSCIOUS)
					messages.append(CMLib.lang().L("@x1 [@x2] fell unconscious.\n\r", participant.name(), participant.selector()));
			}
			else
			if(!participant.isViewer() && participant.occupiesTile() && !participant.tile().equals(before.tile()))
			{
				messages.append(CMLib.lang().L("@x1 [@x2] moved to @x3.\n\r", participant.name(),
					participant.selector(), participant.tile().label()));
			}
		}
	}

	private static boolean turnChanged(final TacticalEncounterView last, final TacticalEncounterView view)
	{
		if((last == null) || !last.hasActiveTurn() || (last.round() != view.round()))
			return true;

		final String before = last.visibleTurn().map(Combatant::selector).orElse(null);
		final String now = view.visibleTurn().map(Combatant::selector).orElse(null);
		return !Objects.equals(before, now);
	}
}
