package com.planet_ink.coffee_mud.Combat;

import java.util.Objects;

/** Execution result and resource usage, applied before shared turn follow-up. */
public final class ActionOutcome
{
	private final ValidationResult validation;
	private final boolean endTurn;
	private final boolean attack;
	private final int diagonalSteps;
	private final String feedback;

	/**
	 * Creates immutable execution metadata; resource application belongs to the resolver.
	 * @param validation success or rejection verdict
	 * @param endTurn whether shared follow-up should end the turn
	 * @param attack whether execution counts as an attack, including a miss
	 * @param diagonalSteps actual diagonal steps taken
	 * @param feedback optional success feedback
	 * @throws IllegalArgumentException if diagonal usage is negative
	 */
	private ActionOutcome(final ValidationResult validation, final boolean endTurn,
			final boolean attack, final int diagonalSteps, final String feedback)
	{
		this.validation=Objects.requireNonNull(validation,"validation");
		if(diagonalSteps<0)
			throw new IllegalArgumentException("Diagonal usage cannot be negative.");
		this.endTurn=endTurn;
		this.attack=attack;
		this.diagonalSteps=diagonalSteps;
		this.feedback=Objects.requireNonNull(feedback,"feedback");
	}

	/**
	 * Reports successful execution without attack or diagonal usage.
	 * @return successful outcome that leaves ordinary turn advancement to the resolver
	 */
	public static ActionOutcome completed()
	{
		return completed(false,0);
	}

	/**
	 * Reports the usage produced by a successfully executed activity.
	 * @param attack whether to increment the turn's attack count
	 * @param diagonalSteps actual diagonal steps to add to the turn's movement count
	 * @return successful outcome with the supplied usage
	 * @throws IllegalArgumentException if diagonalSteps is negative
	 */
	public static ActionOutcome completed(final boolean attack, final int diagonalSteps)
	{
		return completed(attack,diagonalSteps,"");
	}

	/**
	 * Reports successful execution with optional player feedback.
	 * @param attack whether to increment the turn's attack count
	 * @param diagonalSteps actual diagonal steps to add to the turn's movement count
	 * @param feedback localized success message, or the empty string
	 * @return successful outcome with the supplied usage and feedback
	 */
	public static ActionOutcome completed(final boolean attack, final int diagonalSteps, final String feedback)
	{
		return new ActionOutcome(ValidationResult.valid(),false,attack,diagonalSteps,feedback);
	}

	/**
	 * Requests turn completion after successful shared follow-up.
	 * This records intent only; it does not change the encounter directly.
	 * @return successful outcome requesting turn advancement
	 */
	public static ActionOutcome endTurn()
	{
		return new ActionOutcome(ValidationResult.valid(),true,false,0,"");
	}

	/**
	 * Reports rejection without any resource usage or turn completion request.
	 * @param validation failed prerequisite or execution verdict
	 * @return rejected outcome
	 * @throws IllegalArgumentException if validation represents success
	 */
	public static ActionOutcome rejected(final ValidationResult validation)
	{
		if(validation.isValid())
			throw new IllegalArgumentException("A rejected outcome requires failed validation.");
		return new ActionOutcome(validation,false,false,0,"");
	}

	/**
	 * Tests whether execution was accepted, independently of whether an attack hit.
	 * @return true when the outcome carries a valid verdict
	 */
	public boolean isSuccessful() { return validation.isValid(); }
	/**
	 * Returns the verdict and any feedback reason.
	 * @return non-null validation result
	 */
	public ValidationResult getValidation() { return validation; }
	/**
	 * Returns explicit turn-ending intent; exhaustion is handled separately.
	 * @return whether shared follow-up should end the acting participant's turn
	 */
	public boolean endsTurn() { return endTurn; }
	/**
	 * Returns attack usage for multiple-attack tracking; a miss still counts.
	 * @return whether this activity counts as one attack
	 */
	public boolean isAttack() { return attack; }
	/**
	 * Returns actual movement usage across this activity, not a proposed route.
	 * @return nonnegative diagonal steps added to the turn
	 */
	public int getDiagonalSteps() { return diagonalSteps; }
	/**
	 * Returns feedback produced by the action.
	 * @return success message if supplied, the rejection reason on failure, or empty
	 */
	public String getFeedback() { return isSuccessful()?feedback:validation.getReason(); }
}
