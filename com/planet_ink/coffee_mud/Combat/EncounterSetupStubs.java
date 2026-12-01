package com.planet_ink.coffee_mud.Combat;

/**
 * Explicit placeholders for setup rules whose tactical dependencies are missing.
 * Numeric methods return deterministic test values only: they do not place a
 * character, roll dice, sort initiative or admit a late arrival. In particular,
 * several participants can receive the same placeholder coordinates; these
 * values must never be treated as a valid occupied tactical grid.
 *
 * <p>The default finalizer remains BLOCKED until real providers replace these
 * placeholders. Keeping that boundary prevents test numbers from silently
 * becoming production combat rules.</p>
 */
public final class EncounterSetupStubs implements EncounterSetup.Finalizer
{
	/**
	 * Supplies a test column without reading or changing tactical placement.
	 * TODO MUD-3.3: derive a starting tile from the saved entry direction, room
	 * terrain and occupancy. Validate the entire placement before committing it;
	 * no actor may overlap another actor or occupy an impassable tile. If the
	 * preferred entry tile is unavailable, choose a legal fallback tile.
	 * Row and column must eventually come from one placement decision, rather
	 * than two independent selections that could disagree.
	 * @param participant participant whose saved approach will inform real placement
	 * @return fixed test column zero; not an assigned or validated coordinate
	 */
	public int getStartingColumn(final EncounterParticipant participant)
	{
		return 0;
	}

	/**
	 * Supplies a test row without reading or changing tactical placement.
	 * TODO MUD-3.3: return the row from the same validated placement decision
	 * used by getStartingColumn, using the tactical grid/terrain provider. Cache
	 * the committed decision so retrying blocked setup does not relocate actors.
	 * @param participant participant whose starting tile will be selected
	 * @return fixed test row zero; not an assigned or validated coordinate
	 */
	public int getStartingRow(final EncounterParticipant participant)
	{
		return 0;
	}

	/**
	 * Supplies a test initiative total without rolling or changing turn order.
	 * TODO MUD-3.3: roll Perception initiative from the participant's fixed preset,
	 * or Stealth for eligible Avoid Notice approaches. Resolve awareness against
	 * each observer separately; a failed stealth check must not add an unrelated
	 * initiative penalty. Store one result per participant, resolve ties using
	 * the chosen initiative policy and finalize order before round one starts.
	 * Repeated finalization attempts must reuse the roll instead of rerolling.
	 * @param participant participant whose preset and saved approach will supply the roll
	 * @return fixed test initiative total ten; not a rolled initiative result
	 */
	public int getInitiative(final EncounterParticipant participant)
	{
		return 10;
	}

	/**
	 * Marks late admission as unavailable; it does not enqueue or enroll anyone.
	 * The initial joining deadline permanently closes initial-round admission.
	 * TODO MUD-3.6: if late joining is introduced in a later implementation,
	 * validate the arrival's instance, party eligibility and legal placement,
	 * then schedule admission at the next round boundary without interrupting
	 * the active turn. Preserve existing initiative and reject duplicates/stale
	 * arrivals. That must be a separate admission path: never reopen or extend
	 * the initial joining window. Rescue admission has its own paused lifecycle.
	 * @param encounter encounter whose future round boundary would be considered
	 * @return minus one, meaning late admission is unsupported in this implementation
	 */
	public int getLateJoinRound(final GeneralEncounter encounter)
	{
		return -1;
	}

	/**
	 * Keeps setup blocked while only placeholder numbers are available.
	 * TODO MUD-3.3: replace this provider with real placement and initiative
	 * integration, returning READY only after both decisions are committed.
	 * The numeric methods above intentionally have no production side effects.
	 * @param encounter pending encounter with its final initial-admission roster
	 * @return BLOCKED with an explanation of the missing real providers
	 */
	@Override
	public EncounterSetup.Result finish(final GeneralEncounter encounter)
	{
		return new EncounterSetup.Result(EncounterSetup.Status.BLOCKED,
			"Starting placement and initiative providers are not implemented.");
	}
}
