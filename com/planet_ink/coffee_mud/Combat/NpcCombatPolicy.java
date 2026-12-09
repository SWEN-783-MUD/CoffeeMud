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
		return chooseAction(encounter, actor, encounter.getParticipants());
	}

	/**
	 * Applies ordinary Strike and Stride decisions to a room policy's eligible targets.
	 * @param encounter active encounter supplying the board
	 * @param actor NPC whose current turn is being evaluated
	 * @param candidates permitted target wrappers, in priority order for ties
	 * @return a shared encounter action
	 */
	public EncounterAction chooseAction(final GeneralEncounter encounter, final EncounterParticipant actor,
										final List<EncounterParticipant> candidates)
	{
		return chooseAction(encounter, actor, candidates, true);
	}

	/**
	 * Applies ordinary NPC targeting while optionally keeping the actor at its post.
	 * @param encounter active encounter supplying the board
	 * @param actor NPC whose current turn is being evaluated
	 * @param candidates permitted targets, in priority order for ties
	 * @param mayStride whether the NPC can approach if no immediate strike is legal
	 * @return a shared encounter action
	 */
	public EncounterAction chooseAction(final GeneralEncounter encounter, final EncounterParticipant actor,
										final List<EncounterParticipant> candidates, final boolean mayStride)
	{
		final GridCoordinate origin = encounter.positionOf(actor).orElse(null);
		final List<GridCoordinate> targets = new ArrayList<>();
		StrikeAction attack = null;
		int nearest = Integer.MAX_VALUE;
		for(final EncounterParticipant candidate : candidates)
		{
			if(candidate.getMob().isMonster() || CMLib.flags().isSleeping(candidate.getMob()))
				continue;

			final StrikeAction strike = new StrikeAction(candidate.getMob());
			if(!strike.validateTarget(encounter, actor).isValid())
				continue;
			if(origin == null && strike.validate(encounter, actor).isValid())
				return strike;

			final GridCoordinate tile = encounter.positionOf(candidate).orElse(null);
			if(tile == null || origin == null)
				continue;
			targets.add(tile);

			final int distance = MeleeStrikeRules.distanceFeet(origin, tile);
			if(distance < nearest && strike.validate(encounter, actor).isValid())
			{
				nearest = distance;
				attack = strike;
			}
		}
		if(attack != null)
			return attack;

		if(mayStride && !targets.isEmpty())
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
