package com.planet_ink.coffee_mud.Combat;

/**
 * One scheduled NPC action, bound to exact room ownership, participant and round.
 * The manager retains this object's identity as a one-use scheduling ticket.
 * Duplicate callbacks and callbacks from replaced, paused or previous turns
 * cannot act. No global AI thread pool or player-command impersonation is used.
 */
public final class NpcTurnController implements Runnable
{
	/** Room owner that validates and executes this task. */
	private final EncounterManager manager;
	/** Encounter identity captured before scheduling. */
	public final GeneralEncounter encounter;
	/** Exact participant wrapper expected to own the NPC turn. */
	public final EncounterParticipant actor;
	/** Round disambiguates a later turn belonging to the same NPC. */
	public final int round;

	/**
	 * Captures the actor's current turn while its manager and encounter monitors are held.
	 * @param manager owning room manager
	 * @param encounter owned active encounter
	 * @param actor current NPC participant
	 */
	public NpcTurnController(final EncounterManager manager, final GeneralEncounter encounter,
			final EncounterParticipant actor)
	{
		this.manager=manager;
		this.encounter=encounter;
		this.actor=actor;
		this.round=encounter.getRound();
	}

	/** Checks the captured turn while the manager holds the encounter monitor. */
	boolean isCurrentTurn()
	{
		return encounter.getState()==GeneralEncounter.State.ACTIVE
			&& encounter.getCurrentParticipant()==actor && encounter.getRound()==round;
	}

	/** Returns to the manager so every callback rechecks ownership before effects. */
	@Override public void run()
	{
		manager.runNpcTurn(this);
	}
}
