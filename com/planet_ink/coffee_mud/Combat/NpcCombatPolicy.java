package com.planet_ink.coffee_mud.Combat;

import com.planet_ink.coffee_mud.core.CMLib;

/**
 * Minimal deterministic NPC decision policy, independent of turn scheduling.
 * Selects the first conscious, legal opposing player target in enrollment order.
 * Future movement, target priorities and abilities belong here; validation and
 * spending still belong to action implementations and the shared resolver.
 */
public final class NpcCombatPolicy
{
	/**
	 * Chooses a legal prototype Strike, or End Turn when none is available.
	 * Selection has no effects and reserves no resources. The resolver rechecks
	 * prerequisites when executing the returned action under the encounter lock.
	 * @param encounter active encounter supplying the candidate roster
	 * @param actor NPC whose current turn is being evaluated
	 * @return non-null supported action; never a native combat command
	 */
	public EncounterAction chooseAction(final GeneralEncounter encounter, final EncounterParticipant actor)
	{
		for(final EncounterParticipant candidate : encounter.getParticipants())
		{
			if(candidate.getMob().isMonster() || CMLib.flags().isSleeping(candidate.getMob()))
				continue;
			final StrikeAction strike=new StrikeAction(candidate.getMob());
			if(strike.validate(encounter,actor).isValid())
				return strike;
		}
		return new EndTurnAction();
	}
}
