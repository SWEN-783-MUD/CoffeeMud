package com.planet_ink.coffee_mud.Combat;

/** Fixed admission deadline and the boundary to placement/initiative providers.
 * Mutations are serialized by the owning EncounterManager.
 */
public final class EncounterSetup
{
	public enum Status { JOINING, BLOCKED, FAILED, READY }
	public interface Finalizer
	{
		/** Validate/finalize placement and initiative before returning READY.
		 * Must not activate the encounter or mutate membership.
		 */
		Result finish(GeneralEncounter encounter);
	}
	public static final class Result
	{
		public final Status status;
		public final String reason;
		public Result(final Status status, final String reason)
		{
			if((status==null)||(status==Status.JOINING))
				throw new IllegalArgumentException("Finalization requires a terminal setup result");
			this.status=status;
			this.reason=java.util.Objects.requireNonNull(reason,"reason");
		}
	}
	public final GeneralEncounter encounter;
	public final long deadline;
	private boolean closed;
	private Result result=new Result(Status.BLOCKED,"Joining window is open");
	public EncounterSetup(final GeneralEncounter encounter, final long deadline)
	{
		this.encounter=java.util.Objects.requireNonNull(encounter,"encounter");
		this.deadline=deadline;
	}
	public boolean accepts(final long now) { return !closed && now<deadline; }
	public boolean isClosed() { return closed; }
	public Status getStatus() { return closed?result.status:Status.JOINING; }
	public String getReason() { return result.reason; }
	public void close() { closed=true; }
	public void record(final Result result) { this.result=java.util.Objects.requireNonNull(result,"result"); }
}
