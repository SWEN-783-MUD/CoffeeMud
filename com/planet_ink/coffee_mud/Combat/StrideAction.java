package com.planet_ink.coffee_mud.Combat;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.planet_ink.coffee_mud.Combat.ValidationResult.Code;
import com.planet_ink.coffee_mud.Libraries.interfaces.PartyLibrary;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.party.PartyStore.PartySnapshot;
import com.planet_ink.coffee_mud.core.tactical.EncounterOccupancy;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.GridEdge;
import com.planet_ink.coffee_mud.core.tactical.GridEdge.Axis;
import com.planet_ink.coffee_mud.core.tactical.GridTerrain;
import com.planet_ink.coffee_mud.core.tactical.StridePathfinder;
import com.planet_ink.coffee_mud.core.tactical.StridePreview;
import com.planet_ink.coffee_mud.core.tactical.TerrainMovement;
import com.planet_ink.coffee_mud.core.tactical.TerrainMovement.StepResult;

/** Moves the acting participant to a legal tile through the shared action resolver. */
public final class StrideAction implements EncounterAction
{
	private final GridCoordinate destination;

	/**
	 * Captures a destination for one Stride attempt.
	 * @param destination requested endpoint on the tactical board
	 */
	public StrideAction(final GridCoordinate destination)
	{
		this.destination = Objects.requireNonNull(destination, "destination");
	}

	/** @return one encounter action */
	@Override
	public int getActionCost()
	{
		return 1;
	}

	/** {@inheritDoc} */
	@Override
	public ValidationResult validate(final GeneralEncounter encounter, final EncounterParticipant participant)
	{
		final EncounterOccupancy<EncounterParticipant> occupancy = encounter.tacticalOccupancy();
		if(occupancy == null)
			return ValidationResult.rejected(Code.NO_ENCOUNTER, CMLib.lang().L("You aren't in a tactical encounter here."));

		final GridCoordinate start = occupancy.positionOf(participant).orElse(null);
		if((start == null) || !CMLib.flags().isStanding(participant.getMob()))
			return ValidationResult.rejected(Code.UNABLE_TO_ACT, CMLib.lang().L("You can't Stride right now."));
		if(start.equals(destination))
			return ValidationResult.rejected(Code.REJECTED, CMLib.lang().L("You're already on @x1.", destination.label()));

		final GridTerrain terrain = occupancy.layout().terrainAt(destination).orElse(null);
		if((terrain == null) || terrain.blocksMovement())
			return ValidationResult.rejected(Code.REJECTED, CMLib.lang().L("You can't stand on @x1.", destination.label()));
		if(occupancy.occupantAt(destination).isPresent())
			return ValidationResult.rejected(Code.REJECTED, CMLib.lang().L("Someone is already on @x1.", destination.label()));
		return ValidationResult.valid();
	}

	/** {@inheritDoc} */
	@Override
	public ActionOutcome execute(final GeneralEncounter encounter, final EncounterParticipant participant)
	{
		final EncounterOccupancy<EncounterParticipant> occupancy = encounter.tacticalOccupancy();
		final GridCoordinate start = occupancy.positionOf(participant).get();
		final Set<EncounterParticipant> passable = passableAllies(encounter, participant);
		final int diagonals = participant.getDiagonalCount();
		final int speed = participant.getProfile().speedFeet;
		final List<GridCoordinate> steps = StridePathfinder.find(occupancy, participant, destination, diagonals, speed,
			passable);
		if(steps.isEmpty())
			return unreachable(TerrainMovement.checkStep(occupancy.layout(), start, destination));

		// Check the complete route before committing the endpoint. The resolver records the actual usage.
		final StridePreview.Result preview = StridePreview.checkRoute(occupancy, participant, steps, diagonals, passable);
		if(!preview.isAllowed() || (preview.distanceFeet().getAsInt() > speed))
			return unreachable(null);

		final ActionOutcome moved = ActionOutcome.completed(false, preview.diagonalsAfterRoute().getAsInt() - diagonals,
			CMLib.lang().L("You Stride to @x1 (@x2 ft).", destination.label(), Integer.toString(preview.distanceFeet().getAsInt())));
		return occupancy.relocate(participant, start, destination) ? moved : unreachable(null);
	}

	static Set<EncounterParticipant> passableAllies(final GeneralEncounter encounter, final EncounterParticipant mover)
	{
		final MOB actor = mover.getMob();
		final Set<EncounterParticipant> passable = new HashSet<>();
		if(actor.isMonster())
		{
			for(final EncounterParticipant ally : encounter.getParticipants())
				if(ally != mover && ally.getMob().isMonster() && ally.getMob().location() == actor.location()
				&& encounter.canPassAlly(ally))
					passable.add(ally);
			return passable;
		}

		final PartyLibrary parties = CMLib.parties();
		parties.commitEncounterChange(() -> {
			final PartySnapshot party = parties.findParty(actor);
			if(party == null)
				return false;
			for(final EncounterParticipant ally : encounter.getParticipants())
			{
				final MOB character = ally.getMob();
				if((ally == mover) || (character.location() != actor.location()) || !encounter.canPassAlly(ally))
					continue;

				final PartySnapshot allyParty = parties.findParty(character);
				if((allyParty != null) && (allyParty.getId() == party.getId()))
					passable.add(ally);
			}
			return true;
		});
		return passable;
	}

	private ActionOutcome unreachable(final StepResult direct)
	{
		final String summary = CMLib.lang().L("You can't reach @x1 in one Stride.", destination.label());
		final String obstacle = direct == null ? "" : directObstacle(direct);
		final String feedback = obstacle.isEmpty() ? summary : obstacle + "\n\r" + summary;
		return ActionOutcome.rejected(ValidationResult.rejected(Code.REJECTED, feedback));
	}

	private String directObstacle(final StepResult direct)
	{
		switch(direct.status())
		{
		case BLOCKED_WALL:
		{
			final GridEdge edge = direct.blockingEdge().get();
			final GridCoordinate first = GridCoordinate.at(edge.column() - (edge.axis() == Axis.VERTICAL ? 1 : 0),
				edge.row() - (edge.axis() == Axis.HORIZONTAL ? 1 : 0));
			final GridCoordinate second = GridCoordinate.at(edge.column(), edge.row());
			return CMLib.lang().L("A wall between @x1 and @x2 blocks the direct step to @x3.",
				first.label(), second.label(), destination.label());
		}
		case BLOCKED_TERRAIN:
			return CMLib.lang().L("The direct step to @x1 is blocked by terrain at @x2.",
				destination.label(), direct.blockingTile().get().label());
		case MISSING_TILE:
			return CMLib.lang().L("The direct step to @x1 needs room beside it at @x2.",
				destination.label(), direct.blockingTile().get().label());
		default:
			return "";
		}
	}
}
