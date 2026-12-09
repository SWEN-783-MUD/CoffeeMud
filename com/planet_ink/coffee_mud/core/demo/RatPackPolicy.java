package com.planet_ink.coffee_mud.core.demo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;

import com.planet_ink.coffee_mud.Combat.EncounterAction;
import com.planet_ink.coffee_mud.Combat.EncounterHealth;
import com.planet_ink.coffee_mud.Combat.EncounterParticipant;
import com.planet_ink.coffee_mud.Combat.GeneralEncounter;
import com.planet_ink.coffee_mud.Combat.NpcCombatPolicy;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayout;
import com.planet_ink.coffee_mud.core.tactical.TerrainMovement;

/** Common rats converge on the most isolated hero and otherwise use ordinary NPC targeting. */
final class RatPackPolicy
{
	private final NpcCombatPolicy movement = new NpcCombatPolicy();

	EncounterAction chooseAction(final GeneralEncounter encounter, final EncounterParticipant rat)
	{
		final TacticalLayout layout = encounter.tacticalLayout().orElse(null);
		if(layout == null)
			return movement.chooseAction(encounter, rat);

		final List<EncounterParticipant> heroes = new ArrayList<>();
		final Map<EncounterParticipant, GridCoordinate> places = new HashMap<>();
		for(final EncounterParticipant member : encounter.getParticipants())
		{
			if(member.getMob().isMonster() || member.getMob().amDead() || member.getMob().amDestroyed()
			|| member.getMob().location() != rat.getMob().location() || member.getMob().curState().getHitPoints() <= 0
			|| EncounterHealth.isKnockedOut(member.getMob()) || CMLib.flags().isSleeping(member.getMob()))
				continue;

			encounter.positionOf(member).ifPresent(tile -> {
				heroes.add(member);
				places.put(member, tile);
			});
		}

		EncounterParticipant focus = null;
		int furthest = 2;
		for(final EncounterParticipant hero : heroes)
		{
			final Map<GridCoordinate, Integer> steps = walkDistances(layout, places.get(hero));
			int nearest = Integer.MAX_VALUE;
			for(final EncounterParticipant ally : heroes)
				if(ally != hero)
					nearest = Math.min(nearest, steps.getOrDefault(places.get(ally), Integer.MAX_VALUE).intValue());

			// Equal isolation keeps roster order, so every rat picks the same hero.
			if(nearest > furthest)
			{
				furthest = nearest;
				focus = hero;
			}
		}
		return movement.chooseAction(encounter, rat, focus == null ? heroes : Collections.singletonList(focus));
	}

	private Map<GridCoordinate, Integer> walkDistances(final TacticalLayout layout, final GridCoordinate start)
	{
		final Queue<GridCoordinate> pending = new ArrayDeque<>();
		final Map<GridCoordinate, Integer> steps = new HashMap<>();
		pending.add(start);
		steps.put(start, Integer.valueOf(0));
		while(!pending.isEmpty())
		{
			final GridCoordinate from = pending.remove();
			final int nextDistance = steps.get(from).intValue() + 1;
			for(int row = Math.max(0, from.row() - 1); row <= Math.min(layout.height() - 1, from.row() + 1); row++)
			{
				for(int col = Math.max(0, from.column() - 1); col <= Math.min(layout.width() - 1, from.column() + 1); col++)
				{
					final GridCoordinate to = GridCoordinate.at(col, row);
					if(!steps.containsKey(to) && TerrainMovement.checkStep(layout, from, to).isAllowed())
					{
						steps.put(to, Integer.valueOf(nextDistance));
						pending.add(to);
					}
				}
			}
		}
		return steps;
	}
}
