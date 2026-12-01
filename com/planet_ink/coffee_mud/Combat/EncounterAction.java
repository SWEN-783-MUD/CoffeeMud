package com.planet_ink.coffee_mud.Combat;

/**
 * An action and its immutable, action-specific parameters. The resolver owns
 * common validation, resource spending, and turn advancement. Implementations
 * must not spend resources or advance turns themselves.
 */
public interface EncounterAction
{
	/**
	 * Declares the cost captured once by the resolver before validation.
	 * It must not spend resources or depend on mutation during execute.
	 * @return nonnegative encounter action cost; End Turn is free
	 */
	public int getActionCost();

	/**
	 * Runs action-specific pre-use checks after shared actor/turn/budget checks.
	 * Validation must be free of effects: rejection consumes neither resources nor
	 * turn advancement. Missing tactical providers should produce an explicit reason.
	 * @param encounter active encounter being acted in
	 * @param participant validated current participant identity
	 * @return non-null valid verdict or rejection explaining the unmet prerequisite
	 */
	public ValidationResult validate(GeneralEncounter encounter, EncounterParticipant participant);

	/**
	 * Applies validated effects before shared resource debit and post-use.
	 * A rejected outcome must leave state unchanged. Unexpected exceptions propagate
	 * without automatic rollback. Use room messages selectively for world effects
	 * and vetoes; a CMMsg is synchronous routing, not an action queue.
	 * @param encounter active encounter whose effects are being changed
	 * @param participant validated current participant performing the activity
	 * @return non-null execution verdict and actual attack/diagonal usage
	 */
	public ActionOutcome execute(GeneralEncounter encounter, EncounterParticipant participant);

	/**
	 * Applies optional follow-up after usage is committed, before turn advancement.
	 * The default does nothing. Even if this callback throws, the resolver finishes
	 * an exhausted or explicitly ended turn when the original turn still exists.
	 * @param encounter encounter whose follow-up is being applied
	 * @param participant participant that executed the activity
	 * @param outcome successful execution metadata already charged to resources
	 */
	public default void postUse(final GeneralEncounter encounter, final EncounterParticipant participant,
			final ActionOutcome outcome)
	{
	}
}
