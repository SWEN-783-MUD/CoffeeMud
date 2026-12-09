package com.planet_ink.coffee_mud.Combat;

import java.util.Objects;

import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.party.ExplorationContext;

/**
 * Represents a player or NPC participating in an encounter.
 * Holds the saved exploration approach and resources for the current turn.
 * Resource mutation methods are public for CoffeeMud's separate class loaders.
 * Callers should use GeneralEncounter to validate and spend turn resources.
 */
public class EncounterParticipant
{
	/** The player or NPC represented by this participant. */
	private final MOB mob;
	/** Stats and equipment fixed at enrollment. */
	private final CombatProfile profile;
	/** Encounter-only budget; not synchronized with CoffeeMUD's native actions. */
	private int actionsRemaining;
	/** Successful activity executions classified as attacks, including misses. */
	private int attackCount;
	/** Actual diagonal steps across all movement activities in the current turn. */
	private int diagonalCount;
	/** Shield defense lasts until this participant starts another turn. */
	private boolean shieldRaised;

	/** Immutable arrival/activity snapshot; subsequent exploration changes cannot reroll it. */
	private final ExplorationContext approach;

	/**
	 * Creates a participant for the given player or NPC.
	 *
	 * @param mob the player or NPC participating in the encounter
	 * @throws NullPointerException if mob is null
	 */
	public EncounterParticipant(final MOB mob)
	{
		this(mob,null);
	}

	/**
	 * Captures a participant and the approach used for encounter setup.
	 *
	 * @param mob the character participating
	 * @param approach the saved room entry, or null if none was supplied
	 */
	public EncounterParticipant(final MOB mob, final ExplorationContext approach)
	{
		this(mob, approach, CombatProfile.capture(Objects.requireNonNull(mob, "mob")));
	}

	/**
	 * Creates a participant with an explicit encounter profile.
	 * @param mob participating character
	 * @param approach saved room entry, or null if none was supplied
	 * @param profile fixed encounter stats and equipment
	 */
	public EncounterParticipant(final MOB mob, final ExplorationContext approach, final CombatProfile profile)
	{
		this.mob = Objects.requireNonNull(mob, "mob");
		this.approach = approach;
		this.profile = Objects.requireNonNull(profile, "profile");
	}

	/** @return this participant's admission stats and equipment */
	public CombatProfile getProfile()
	{
		return profile;
	}

	/**
	 * Returns the player or NPC represented by this participant.
	 *
	 * @return the participating player or NPC
	 */
	public MOB getMob()
	{
		return mob;
	}

	/**
	 * Reads the approach recorded at setup. Later activity changes leave it intact.
	 *
	 * @return the saved approach, or null when there was none
	 */
	public ExplorationContext getApproach()
	{
		return approach;
	}

	/**
	 * Reads this encounter's action budget, independent of native MOB action credits.
	 * @return unspent actions, initially zero and reset to three on beginTurn
	 */
	public synchronized int getActionsRemaining()
	{
		return actionsRemaining;
	}

	/**
	 * Reads attack usage accumulated across all activities in this turn.
	 * A legal attack increments this even when it misses; the counter supports
	 * multiple-attack penalties when Strike is implemented.
	 * @return attacks recorded since the most recent beginTurn
	 */
	public synchronized int getAttackCount()
	{
		return attackCount;
	}

	/**
	 * Reads diagonal movement usage accumulated across activities in this turn.
	 * Keeping this across Strides permits alternating diagonal distance costs;
	 * starting another movement action must not reset it.
	 * @return diagonal steps recorded since the most recent beginTurn
	 */
	public synchronized int getDiagonalCount()
	{
		return diagonalCount;
	}

	/** @return the current shield bonus to AC, or zero with the shield down */
	public synchronized int shieldArmorBonus()
	{
		return shieldRaised ? 2 : 0;
	}

	synchronized void raiseShield()
	{
		shieldRaised = true;
	}

	/**
	 * Grants three encounter actions and resets attack and diagonal usage.
	 * Called by the encounter when assigning turn ownership, not by an action.
	 * This does not update native MOB action credits or compute initiative.
	 */
	public synchronized void beginTurn()
	{
		actionsRemaining=3;
		attackCount=0;
		diagonalCount=0;
		shieldRaised=false;
	}

	/**
	 * Discards remaining encounter actions without resetting usage counters.
	 * Counts remain observable until the next beginTurn; this method does not choose
	 * the next participant. GeneralEncounter owns turn advancement.
	 */
	public synchronized void endTurn()
	{
		actionsRemaining=0;
	}

	/**
	 * Applies a resource debit already validated by the owning encounter.
	 * This deliberately performs no phase/ownership/budget validation; ordinary
	 * activity callers must go through the resolver rather than this mutation hook.
	 * @param cost validated nonnegative action debit
	 * @param attack whether to increment attack usage once, regardless of hit or miss
	 * @param diagonalSteps validated nonnegative actual diagonal movement usage
	 */
	public synchronized void spendActions(final int cost, final boolean attack, final int diagonalSteps)
	{
		actionsRemaining-=cost;
		if(attack)
			attackCount++;
		diagonalCount+=diagonalSteps;
	}
}
