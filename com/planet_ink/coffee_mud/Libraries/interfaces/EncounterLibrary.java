package com.planet_ink.coffee_mud.Libraries.interfaces;

import com.planet_ink.coffee_mud.Combat.GeneralEncounter;
import com.planet_ink.coffee_mud.Combat.EncounterAction;
import com.planet_ink.coffee_mud.Combat.ActionOutcome;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;

/**
 * Player command boundary for room-owned encounter lookup and immediate actions.
 * Implementations recheck room ownership and enrollment before resolving effects.
 * This service does not maintain a second registry, queue delayed actions, or
 * select NPC behavior; those responsibilities belong to their encounter owners.
 */
public interface EncounterLibrary extends CMLibrary
{
	/** Outcome of a player's request to end their current turn. */
	public enum EndTurnResult
	{
		/** The shared resolver ended the participant's turn. */
		ENDED,
		/** Only player characters may submit command requests here. */
		NOT_PLAYER,
		/** The actor has no matching encounter in their current room. */
		NO_ENCOUNTER,
		/** The room encounter does not enroll the actor. */
		NOT_PARTICIPANT,
		/** Setup has not activated combat yet. */
		PENDING,
		/** Combat is paused awaiting a rescue decision. */
		PAUSED,
		/** The encounter has already ended. */
		COMPLETED,
		/** The actor does not own the active turn. */
		NOT_YOUR_TURN,
		/** The actor fails native ability-to-act prerequisites. */
		UNABLE_TO_ACT,
		/** A callback attempted another submission during action resolution. */
		RESOLUTION_IN_PROGRESS
	}

	/**
	 * Finds the general encounter enrolling this character in their current room.
	 * This room-scoped lookup does not establish cross-room enrollment tracking.
	 * @param actor the character to look up
	 * @return the enrolling encounter, or null
	 */
	public GeneralEncounter getEncounter(MOB actor);

	/**
	 * Resolves an immediate player action under the room and encounter locks.
	 * Common and action-specific prerequisites are checked before execution.
	 * No request is queued or retained for replay.
	 * @param actor the player submitting the action
	 * @param action the action and its parameters
	 * @return the resolution outcome or a rejection with its reason
	 */
	public ActionOutcome submit(MOB actor, EncounterAction action);

	/**
	 * Convenience entry point submitting EndTurnAction through the shared resolver.
	 * @param actor the player requesting to end their turn
	 * @return the result, for the command to translate into player feedback
	 */
	public EndTurnResult endTurn(MOB actor);
}
