package com.planet_ink.coffee_mud.Combat;

/**
 * One fixed rescue opportunity owned and synchronized by a room manager.
 * Expiration remains recorded even if defeat recovery is blocked by configuration:
 * a late arrival must not undo the already expired outcome. Identity, rather than
 * a global timer ID, distinguishes a later rescue window in the same encounter.
 */
public final class EncounterRescueWindow
{
	/** Encounter whose combat is paused for this rescue opportunity. */
	public final GeneralEncounter encounter;
	/** Exclusive cutoff in the manager's monotonic millisecond clock domain. */
	public final long deadline;
	/** Permanent expiry marker; blocked defeat retries must not reopen admission. */
	private boolean expired;

	/**
	 * Captures a fixed cutoff without scheduling work or changing combat state.
	 * @param encounter paused encounter owning this window
	 * @param deadline exclusive monotonic millisecond cutoff
	 */
	public EncounterRescueWindow(final GeneralEncounter encounter, final long deadline)
	{
		this.encounter=encounter;
		this.deadline=deadline;
	}

	/**
	 * Checks admission independently of whether the scheduled callback ran yet.
	 * @param now current monotonic time
	 * @return true only strictly before the cutoff and before permanent expiry
	 */
	public boolean accepts(final long now) { return !expired && now<deadline; }

	/** Permanently records expiry without performing the owner's defeat commit. */
	public void expire() { expired=true; }
}
