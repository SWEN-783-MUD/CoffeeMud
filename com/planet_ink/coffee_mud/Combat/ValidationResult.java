package com.planet_ink.coffee_mud.Combat;

import java.util.Objects;

/** A shared prerequisite verdict, with a reason suitable for player feedback. */
public final class ValidationResult
{
	/** Stable categories shared by resolver verdicts, commands and host fixtures. */
	public enum Code
	{
		/** All prerequisites passed; an executed attack can still miss. */
		VALID,
		/** The player-only entry point received a nonplayer or invalid actor. */
		NOT_PLAYER,
		/** No matching general encounter exists in the actor's current room. */
		NO_ENCOUNTER,
		/** The actor or participant wrapper is not enrolled in that encounter. */
		NOT_PARTICIPANT,
		/** Joining or prerequisite finalization has not activated combat. */
		PENDING,
		/** The encounter is awaiting rescue and cannot process ordinary actions. */
		PAUSED,
		/** Combat has ended and cannot accept further actions. */
		COMPLETED,
		/** Another participant owns the active turn. */
		NOT_YOUR_TURN,
		/** Native alive/awake/mobile/unbound checks do not permit acting. */
		UNABLE_TO_ACT,
		/** Declared cost exceeds the remaining encounter action budget. */
		INSUFFICIENT_ACTIONS,
		/** The activity is missing or declares an invalid resource request. */
		INVALID_ACTION,
		/** Action-specific prerequisites or execution rejected the attempt. */
		REJECTED,
		/** This exact one-use request has already been claimed. */
		ALREADY_PROCESSED,
		/** A nested action was submitted while another action was resolving. */
		RESOLUTION_IN_PROGRESS
	}

	private final Code code;
	private final String reason;

	/**
	 * Captures an immutable verdict. Factories enforce rejection-specific invariants.
	 * @param code machine-readable category
	 * @param reason player-facing explanation, empty for success
	 */
	private ValidationResult(final Code code, final String reason)
	{
		this.code=Objects.requireNonNull(code,"code");
		this.reason=Objects.requireNonNull(reason,"reason");
	}

	/**
	 * Creates the shared success verdict without a rejection message.
	 * @return valid result with an empty reason
	 */
	public static ValidationResult valid()
	{
		return new ValidationResult(Code.VALID,"");
	}

	/**
	 * Creates a rejection that callers can translate into command feedback.
	 * @param code failure category, never VALID
	 * @param reason nonblank explanation of the failed prerequisite
	 * @return failed verdict
	 * @throws IllegalArgumentException if code is VALID or reason is blank/null
	 */
	public static ValidationResult rejected(final Code code, final String reason)
	{
		if((code==Code.VALID)||(reason==null)||reason.trim().isEmpty())
			throw new IllegalArgumentException("Rejection requires a failure code and reason.");
		return new ValidationResult(code,reason);
	}

	/**
	 * Tests the category rather than interpreting the feedback string.
	 * @return true only for VALID
	 */
	public boolean isValid() { return code==Code.VALID; }
	/**
	 * Returns the stable category used by commands and tests.
	 * @return non-null verdict code
	 */
	public Code getCode() { return code; }
	/**
	 * Returns feedback supplied by the validation owner.
	 * @return rejection reason, or an empty string on success
	 */
	public String getReason() { return reason; }
}
