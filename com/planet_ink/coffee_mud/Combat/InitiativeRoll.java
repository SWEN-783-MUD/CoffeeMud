package com.planet_ink.coffee_mud.Combat;

import java.util.Comparator;
import java.util.function.IntUnaryOperator;

import com.planet_ink.coffee_mud.core.party.ExplorationContext;
import com.planet_ink.coffee_mud.core.party.ExplorationContext.Activity;

/** One initiative result retained across rounds, including the modifier used at admission. */
final class InitiativeRoll
{
	// List.sort is stable, so equal totals and Dexterity retain admission order.
	static final Comparator<InitiativeRoll> ORDER = Comparator
		.comparingInt(InitiativeRoll::total).thenComparingInt(roll -> roll.dexterity).reversed();

	final boolean usedStealth;
	final int die;
	final int modifier;
	final int dexterity;

	InitiativeRoll(final EncounterParticipant participant, final IntUnaryOperator dice)
	{
		final ExplorationContext approach = participant.getApproach();
		final CombatProfile profile = participant.getProfile();
		usedStealth = !participant.getMob().isMonster() && approach != null && approach.activity == Activity.AVOID_NOTICE;
		die = dice.applyAsInt(20);
		modifier = usedStealth ? profile.stealth : profile.perception;
		dexterity = profile.dexterity;
	}

	int total()
	{
		return die + modifier;
	}
}
