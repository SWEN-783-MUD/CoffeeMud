package com.planet_ink.coffee_mud.Combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.tactical.EncounterOccupancy;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.StridePathfinder;
import com.planet_ink.coffee_mud.core.tactical.TerrainMovement;

/** Default NPC decisions. Target selection and movement planning leave action execution to the resolver. */
public final class NpcCombatPolicy
{
	/**
	 * Strikes a legal target, approaches a reachable opponent, or ends the turn.
	 * A new choice is made after every action using current positions and resources.
	 * @param encounter active encounter supplying the roster and board
	 * @param actor NPC whose current turn is being evaluated
	 * @return a shared encounter action
	 */
	public EncounterAction chooseAction(final GeneralEncounter encounter, final EncounterParticipant actor)
	{
		final List<GridCoordinate> targets = new ArrayList<>();
		for(final EncounterParticipant candidate : encounter.getParticipants())
		{
			if(candidate.getMob().isMonster() || CMLib.flags().isSleeping(candidate.getMob()))
				continue;

			final StrikeAction strike = new StrikeAction(candidate.getMob());
			if(strike.validate(encounter, actor).isValid())
				return strike;
			if(strike.validateTarget(encounter, actor).isValid())
				encounter.positionOf(candidate).ifPresent(targets::add);
		}

		if(!targets.isEmpty())
		{
			final GridCoordinate destination = approach(encounter, actor, targets);
			if(destination != null)
				return new StrideAction(destination);
		}
		return new EndTurnAction();
	}

	private GridCoordinate approach(final GeneralEncounter encounter, final EncounterParticipant actor,
									final List<GridCoordinate> targets)
	{
		final EncounterOccupancy<EncounterParticipant> board = encounter.tacticalOccupancy();
		final GridCoordinate start = board.positionOf(actor).orElse(null);
		final int speed = actor.getProfile().speedFeet;
		if(start == null || speed == 0 || !CMLib.flags().isStanding(actor.getMob()))
			return null;

		// Search once for the nearest square from which any eligible opponent can be struck.
		final Set<EncounterParticipant> passable = StrideAction.passableAllies(encounter, actor);
		final int reach = actor.getProfile().weapon.reachFeet;
		int diagonals = actor.getDiagonalCount();
		final List<GridCoordinate> path = StridePathfinder.findNearest(board, actor,
			from -> targets.stream().anyMatch(to -> MeleeStrikeRules.distanceFeet(from, to) <= reach
				&& encounter.meleeTerrain(from, to).hasOpenPath()), diagonals, Integer.MAX_VALUE, passable);

		GridCoordinate previous = start;
		GridCoordinate destination = null;
		int feet = 0;
		for(final GridCoordinate step : path)
		{
			final boolean diagonal = TerrainMovement.isDiagonal(previous, step);
			feet += TerrainMovement.stepCost(diagonal, diagonals);
			if(feet > speed)
				break;

			if(!board.occupantAt(step).isPresent())
				destination = step;
			if(diagonal)
				diagonals++;
			previous = step;
		}
		return destination;
	}
}
