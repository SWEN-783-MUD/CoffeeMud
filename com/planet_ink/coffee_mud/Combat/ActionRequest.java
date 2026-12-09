package com.planet_ink.coffee_mud.Combat;

import java.util.Objects;

/**
 * One immediate action attempt. This is not a queued or originating-turn token.
 * A request is consumed even when validation fails; retries need a new request.
 */
public final class ActionRequest
{
	private final GeneralEncounter encounter;
	private final EncounterParticipant participant;
	private final EncounterAction action;
	private boolean claimed;

	/**
	 * Binds an action attempt to the exact encounter and participant objects.
	 * Construction does not validate membership or reserve resources. Resolve it
	 * immediately; it carries no turn identifier for delayed queue processing.
	 * @param encounter encounter to resolve against
	 * @param participant participant wrapper owned by that encounter
	 * @param action activity and its parameters
	 * @throws NullPointerException if any argument is null
	 */
	public ActionRequest(final GeneralEncounter encounter, final EncounterParticipant participant,
			final EncounterAction action)
	{
		this.encounter=Objects.requireNonNull(encounter,"encounter");
		this.participant=Objects.requireNonNull(participant,"participant");
		this.action=Objects.requireNonNull(action,"action");
	}

	/**
	 * Returns the encounter captured when the attempt was created.
	 * @return target encounter, never null
	 */
	public GeneralEncounter getEncounter() { return encounter; }
	/**
	 * Returns the original participant identity used for enrollment checks.
	 * @return requesting participant, never null
	 */
	public EncounterParticipant getParticipant() { return participant; }
	/**
	 * Returns the action implementation for this attempt.
	 * @return action and its captured parameters, never null
	 */
	public EncounterAction getAction() { return action; }

	/**
	 * Atomically consumes this attempt before any validation or effects.
	 * A failed validation or callback does not release the claim; retrying requires
	 * a new request. Public visibility supports CoffeeMUD's separate class loaders.
	 * @return true only for the first caller
	 */
	public synchronized boolean claim()
	{
		if(claimed)
			return false;
		claimed=true;
		return true;
	}
}
