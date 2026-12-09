package com.planet_ink.coffee_mud.core.demo;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntUnaryOperator;
import java.util.stream.Collectors;

import com.planet_ink.coffee_mud.Combat.EncounterAction;
import com.planet_ink.coffee_mud.Combat.EncounterHealth;
import com.planet_ink.coffee_mud.Combat.EncounterParticipant;
import com.planet_ink.coffee_mud.Combat.GeneralEncounter;
import com.planet_ink.coffee_mud.Combat.NpcCombatPolicy;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMLib;

/** Coordinates the shared minion target and the Rat King's two phases. */
final class RatCourtPolicy
{
	private final MOB king;
	private final IntUnaryOperator dice;
	private final NpcCombatPolicy combat = new NpcCombatPolicy();
	private EncounterParticipant marked;
	private boolean hunting;

	RatCourtPolicy(final MOB king, final IntUnaryOperator dice)
	{
		this.king = king;
		this.dice = dice;
	}

	void begin(final GeneralEncounter encounter)
	{
		hunting = false;
		mark(encounter, "The Rat King points at @x1. 'Minions, take them down!'");
	}

	EncounterAction chooseAction(final GeneralEncounter encounter, final EncounterParticipant actor)
	{
		if(actor.getMob() != king)
		{
			// Keep the same target through turns and rounds until that hero is down.
			if(marked == null || !EncounterHealth.isStanding(marked))
				mark(encounter, "The minions turn on @x1!");
			return combat.chooseAction(encounter, actor,
				marked == null ? Collections.emptyList() : Collections.singletonList(marked));
		}

		final List<EncounterParticipant> heroes = standingHeroes(encounter);
		final boolean guarded = encounter.getParticipants().stream()
			.anyMatch(member -> member.getMob().isMonster() && member.getMob() != king && EncounterHealth.isStanding(member));
		if(guarded)
			return combat.chooseAction(encounter, actor, heroes, false);

		if(!hunting)
		{
			hunting = true;
			announce(encounter, "The last minion falls. The Rat King charges!", null);
		}

		final EncounterParticipant weakest = heroes.stream()
			.min(Comparator.comparingInt(hero -> hero.getMob().curState().getHitPoints())).orElse(null);
		return combat.chooseAction(encounter, actor,
			weakest == null ? Collections.emptyList() : Collections.singletonList(weakest));
	}

	private List<EncounterParticipant> standingHeroes(final GeneralEncounter encounter)
	{
		return encounter.getParticipants().stream()
			.filter(member -> !member.getMob().isMonster() && member.getMob().location() == king.location()
				&& EncounterHealth.isStanding(member))
			.collect(Collectors.toList());
	}

	private void mark(final GeneralEncounter encounter, final String message)
	{
		final List<EncounterParticipant> heroes = standingHeroes(encounter);
		marked = heroes.isEmpty() ? null : heroes.get(heroes.size() == 1 ? 0 : dice.applyAsInt(heroes.size()) - 1);
		if(marked != null)
			announce(encounter, message, marked.getMob());
	}

	private void announce(final GeneralEncounter encounter, final String message, final MOB target)
	{
		for(final EncounterParticipant hero : standingHeroes(encounter))
		{
			final MOB viewer = hero.getMob();
			viewer.tell(target == null ? CMLib.lang().L(message)
				: CMLib.lang().L(message, target == viewer ? CMLib.lang().L("you") : target.name(viewer)));
		}
	}
}
