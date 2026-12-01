package com.planet_ink.coffee_mud.Combat;

/**
 * Tracks joining separately from placement/initiative readiness.
 * Reaching the deadline closes admission; it does not prove that combat can
 * start. A blocked finalizer can be retried without reopening the window.
 *
 * <p>This object is mutable but not internally synchronized. Its owning
 * EncounterManager serializes all access with its monitor. The deadline uses
 * the manager's monotonic clock domain, not an epoch timestamp.</p>
 */
public final class EncounterSetup
{
	/** Setup progress, independent of GeneralEncounter's combat phase. */
	public enum Status {
		/** Initial admission window has not been explicitly closed. */
		JOINING,
		/** Admission is closed; a missing prerequisite may be supplied and retried. */
		BLOCKED,
		/** Admission is closed; setup cannot retry and must be cancelled. */
		FAILED,
		/** Prerequisites are satisfied and the manager may start round one. */
		READY
	}
	/** Provider boundary for setup dependencies not owned by the joining clock. */
	public interface Finalizer
	{
		/**
		 * Finalizes placement and initiative after admission has closed.
		 * Called under the manager monitor. Implementations must not activate
		 * the encounter or mutate membership; the manager owns that transition.
		 * A retry must reuse prior setup decisions rather than rerolling them.
		 * @param encounter pending encounter with its final admitted roster
		 * @return non-null READY, BLOCKED or FAILED result with an explanation
		 */
		Result finish(GeneralEncounter encounter);
	}
	/** Immutable prerequisite verdict returned by a finalizer. */
	public static final class Result
	{
		/** Verdict after closure; JOINING cannot be returned by a finalizer. */
		public final Status status;
		/** Provider explanation used by owner APIs and player notifications. */
		public final String reason;
		/**
		 * Creates a finalization verdict; construction has no lifecycle effects.
		 * @param status READY, BLOCKED or FAILED
		 * @param reason non-null explanation, which may be empty
		 * @throws IllegalArgumentException if status is null or JOINING
		 * @throws NullPointerException if reason is null
		 */
		public Result(final Status status, final String reason)
		{
			if((status==null)||(status==Status.JOINING))
				throw new IllegalArgumentException("Finalization requires a terminal setup result");
			this.status=status;
			this.reason=java.util.Objects.requireNonNull(reason,"reason");
		}
	}
	/** Exact owner identity checked by scheduled callbacks and lifecycle APIs. */
	public final GeneralEncounter encounter;
	/** Exclusive admission cutoff in the manager clock's millisecond domain. */
	public final long deadline;
	/** Explicit closure is permanent even when finalization remains blocked. */
	private boolean closed;
	/** Placeholder is masked by JOINING until closure, then replaced by the provider. */
	private Result result=new Result(Status.BLOCKED,"Joining window is open");
	/**
	 * Creates an open admission window with an immutable cutoff.
	 * @param encounter pending encounter owning this setup
	 * @param deadline exclusive cutoff using the manager's monotonic milliseconds
	 * @throws NullPointerException if encounter is null
	 */
	public EncounterSetup(final GeneralEncounter encounter, final long deadline)
	{
		this.encounter=java.util.Objects.requireNonNull(encounter,"encounter");
		this.deadline=deadline;
	}
	/**
	 * Checks the deadline even before the scheduled closure callback runs.
	 * A delayed callback therefore cannot admit an at-deadline or late arrival.
	 * @param now current time in the same clock domain as deadline
	 * @return true only while explicitly open and strictly before the cutoff
	 */
	public boolean accepts(final long now) { return !closed && now<deadline; }
	/**
	 * Reports explicit closure, which may lag clock expiration until the callback.
	 * Use accepts(now), rather than this flag alone, when admitting arrivals.
	 * @return whether the manager has permanently closed admission
	 */
	public boolean isClosed() { return closed; }
	/**
	 * Reports joining until explicit closure, then the latest provider verdict.
	 * This does not consult the clock or change state.
	 * @return observed setup progress
	 */
	public Status getStatus() { return closed?result.status:Status.JOINING; }
	/**
	 * Returns the provider explanation or the initial open-window placeholder.
	 * @return non-null diagnostic/feedback reason
	 */
	public String getReason() { return result.reason; }
	/**
	 * Permanently closes admission without invoking the provider or activating combat.
	 * Repeated closure is harmless; a blocked retry must never reopen admission.
	 * TODO MUD-3.6: future late admission must use a separate next-round boundary
	 * policy, not reset this flag or extend deadline. The current implementation
	 * has no late admission; EncounterSetupStubs.getLateJoinRound returns -1.
	 */
	public void close() { closed=true; }
	/**
	 * Stores a provider verdict without changing combat state or admission.
	 * The manager closes admission first, records this result, then activates READY.
	 * @param result non-null verdict from the setup finalizer
	 */
	public void record(final Result result) { this.result=java.util.Objects.requireNonNull(result,"result"); }
}
