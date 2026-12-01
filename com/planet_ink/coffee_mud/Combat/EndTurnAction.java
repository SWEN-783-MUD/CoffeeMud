package com.planet_ink.coffee_mud.Combat;

/** Requests shared turn-end processing without consuming an action. */
public final class EndTurnAction implements EncounterAction
{
	/**
	 * Makes voluntary turn completion free in encounter resource accounting.
	 * @return zero
	 */
	@Override
	public int getActionCost() { return 0; }

	/**
	 * Adds no prerequisites beyond the resolver's shared enrollment and turn checks.
	 * @param encounter active encounter validated by the resolver
	 * @param participant current participant validated by the resolver
	 * @return valid verdict
	 */
	@Override
	public ValidationResult validate(final GeneralEncounter encounter, final EncounterParticipant participant)
	{
		return ValidationResult.valid();
	}

	/**
	 * Requests shared turn completion without directly changing turn ownership.
	 * The resolver performs advancement after post-use and discards unused actions.
	 * @param encounter active encounter being acted in
	 * @param participant participant ending their own turn
	 * @return successful outcome requesting turn completion
	 */
	@Override
	public ActionOutcome execute(final GeneralEncounter encounter, final EncounterParticipant participant)
	{
		return ActionOutcome.endTurn();
	}
}
