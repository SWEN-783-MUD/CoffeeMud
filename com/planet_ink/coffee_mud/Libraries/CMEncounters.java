package com.planet_ink.coffee_mud.Libraries;

import com.planet_ink.coffee_mud.Combat.Encounter;
import com.planet_ink.coffee_mud.Combat.EncounterManager;
import com.planet_ink.coffee_mud.Combat.EncounterParticipant;
import com.planet_ink.coffee_mud.Combat.GeneralEncounter;
import com.planet_ink.coffee_mud.Combat.ActionOutcome;
import com.planet_ink.coffee_mud.Combat.ActionRequest;
import com.planet_ink.coffee_mud.Combat.ActionResolver;
import com.planet_ink.coffee_mud.Combat.EncounterAction;
import com.planet_ink.coffee_mud.Combat.EndTurnAction;
import com.planet_ink.coffee_mud.Combat.ValidationResult;
import com.planet_ink.coffee_mud.Combat.ValidationResult.Code;
import com.planet_ink.coffee_mud.Libraries.interfaces.EncounterLibrary;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;

/**
 * Bridges player commands to room-owned encounters and the shared action resolver.
 * It stores no encounter registry: the actor's current room is authoritative.
 * Player submissions acquire the manager before the encounter monitor. The
 * NPC controller uses the same resolver behind its manager-owned entry point.
 */
public class CMEncounters extends StdLibrary implements EncounterLibrary
{
	private final ActionResolver resolver=new ActionResolver();

	/**
	 * Returns the engine registry identifier for this encounter service.
	 * @return CMEncounters
	 */
	@Override
	public String ID()
	{
		return "CMEncounters";
	}

	/**
	 * Finds the encounter-owned wrapper by MOB identity, not character display name.
	 * Returning the existing wrapper preserves its saved approach and resource state.
	 * @param encounter encounter whose membership snapshot is searched
	 * @param actor exact character object being looked up
	 * @return enrolled wrapper, or null
	 */
	private EncounterParticipant participant(final GeneralEncounter encounter, final MOB actor)
	{
		for(final EncounterParticipant member : encounter.getParticipants())
		{
			if(member.getMob()==actor)
				return member;
		}
		return null;
	}

	/**
	 * Looks up enrollment in the actor's current room without reserving ownership.
	 * Both room habitation and participant identity must match. This observation can
	 * become stale; submission rechecks it under the manager monitor.
	 * @param actor character to look up, or null
	 * @return room's general encounter enrolling actor, or null
	 */
	@Override
	public GeneralEncounter getEncounter(final MOB actor)
	{
		final Room room=actor==null?null:actor.location();
		if(room==null)
			return null;
		final EncounterManager manager=room.getEncounterManager();
		if(manager==null)
			return null;
		final Encounter current=manager.getEncounter();
		if(!(current instanceof GeneralEncounter) || !room.isInhabitant(actor))
			return null;
		final GeneralEncounter encounter=(GeneralEncounter)current;
		return participant(encounter,actor)==null?null:encounter;
	}

	/**
	 * Adapts the shared EndTurnAction outcome to the original command result enum.
	 * The zero-cost built-in action has no action-specific rejection categories;
	 * common resolver categories have matching EndTurnResult names.
	 * @param actor player asking to end their turn
	 * @return ENDED or the corresponding shared prerequisite rejection
	 */
	@Override
	public EndTurnResult endTurn(final MOB actor)
	{
		// Keep the convenience API on the same validation/resource path as commands.
		final Code code=submit(actor,new EndTurnAction()).getValidation().getCode();
		return code==Code.VALID?EndTurnResult.ENDED:EndTurnResult.valueOf(code.name());
	}

	/**
	 * Builds an entry-point rejection before invoking the resolver.
	 * @param code shared failure category
	 * @param reason explanation for command feedback
	 * @return failed outcome with no usage
	 */
	private ActionOutcome reject(final Code code, final String reason)
	{
		return ActionOutcome.rejected(ValidationResult.rejected(code,reason));
	}

	/**
	 * Synchronously resolves a player action against their current room encounter.
	 * The manager lock stabilizes room ownership while the encounter lock stabilizes
	 * phase, participant identity and budget. Location is rechecked after acquiring
	 * the manager to reject movement races. Each submission creates a fresh one-use
	 * request; this entry point does not queue actions or provide delayed turn tokens.
	 * @param actor player character submitting the activity; NPCs are rejected here
	 * @param action immutable activity parameters and callbacks
	 * @return execution outcome or the first rejected prerequisite
	 */
	@Override
	public ActionOutcome submit(final MOB actor, final EncounterAction action)
	{
		if((actor==null) || actor.isMonster() || (actor.playerStats()==null))
			return reject(Code.NOT_PLAYER,"Only player characters can submit encounter commands.");
		if(action==null)
			return reject(Code.INVALID_ACTION,"No encounter action was supplied.");
		final Room room=actor.location();
		if(room==null)
			return reject(Code.NO_ENCOUNTER,"You are not in an encounter here.");
		final EncounterManager manager=room.getEncounterManager();
		if(manager==null)
			return reject(Code.NO_ENCOUNTER,"You are not in an encounter here.");
		// Never reverse this order: setup/lifecycle operations also start at the manager.
		synchronized(manager)
		{
			final Encounter current=manager.getEncounter();
			if(!(current instanceof GeneralEncounter) || (actor.location()!=room) || !room.isInhabitant(actor))
				return reject(Code.NO_ENCOUNTER,"You are not in an encounter here.");
			final GeneralEncounter encounter=(GeneralEncounter)current;
			synchronized(encounter)
			{
				final EncounterParticipant member=participant(encounter,actor);
				if(member==null)
					return reject(Code.NOT_PARTICIPANT,"You are not participating in this encounter.");
				try
				{
					return resolver.resolve(new ActionRequest(encounter,member,action));
				}
				finally
				{
					// The resolver has released its guard; schedule a new NPC turn if needed.
					manager.continueTurns(encounter);
				}
			}
		}
	}
}
