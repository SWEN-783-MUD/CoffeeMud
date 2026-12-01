package com.planet_ink.coffee_mud.Commands;

import java.util.List;
import com.planet_ink.coffee_mud.Combat.ActionOutcome;
import com.planet_ink.coffee_mud.Combat.EndTurnAction;
import com.planet_ink.coffee_mud.Libraries.interfaces.EncounterLibrary;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMLib;

/**
 * Player-facing adapter for voluntarily ending the current encounter turn.
 * Parsing and feedback live here; shared validation, unused-action discard and
 * advancement live in the library/resolver/encounter. No room message or legacy
 * combat action debit is required to rotate encounter-owned turn state.
 */
public class EndTurn extends StdCommand
{
	private final String[] access=I(new String[] {"ENDTURN"});

	/**
	 * Exposes the player command keyword to CoffeeMUD's command parser.
	 * @return registered ENDTURN keyword
	 */
	@Override
	public String[] getAccessWords() { return access; }

	/**
	 * Obtains the shared service; fixtures may override it with an isolated service.
	 * @return encounter library used for this command invocation
	 */
	protected EncounterLibrary encounters() { return CMLib.encounters(); }

	/**
	 * Validates syntax and translates shared action verdicts into player feedback.
	 * ENDTURN is a StdCommand, not a room CMMsg. It delegates turn ownership and
	 * resource rules to the encounter library instead of changing them directly.
	 * @param mob character issuing the command
	 * @param commands parsed command words, including ENDTURN
	 * @param metaFlags engine invocation flags
	 * @return false under the standard command completion convention
	 */
	@Override
	public boolean execute(final MOB mob, final List<String> commands, final int metaFlags)
	{
		if(commands.size()!=1)
		{
			mob.tell(L("Usage: ENDTURN"));
			return false;
		}
		final ActionOutcome outcome=encounters().submit(mob,new EndTurnAction());
		switch(outcome.getValidation().getCode())
		{
		case VALID: mob.tell(L("You ended your turn.")); break;
		case NOT_PLAYER: mob.tell(L("Only player characters can use ENDTURN.")); break;
		case NO_ENCOUNTER: mob.tell(L("You are not in an encounter here.")); break;
		case NOT_PARTICIPANT: mob.tell(L("You are not participating in this encounter.")); break;
		case PENDING: mob.tell(L("Wait until encounter setup finishes.")); break;
		case PAUSED: mob.tell(L("Combat is paused awaiting rescue.")); break;
		case COMPLETED: mob.tell(L("This encounter has already ended.")); break;
		case NOT_YOUR_TURN: mob.tell(L("Wait for your turn.")); break;
		case UNABLE_TO_ACT: mob.tell(L("You cannot act right now.")); break;
		default: mob.tell(outcome.getValidation().getReason()); break;
		}
		return false;
	}

	/**
	 * Avoids charging native exploration action credits for an encounter command.
	 * Encounter resources are accounted for separately by the shared resolver.
	 * @param mob character invoking the command
	 * @param commands parsed command words
	 * @return zero native action cost
	 */
	@Override
	public double actionsCost(final MOB mob, final List<String> commands) { return 0.0; }

	/**
	 * Avoids charging the legacy combat budget for encounter turn completion.
	 * @param mob character invoking the command
	 * @param commands parsed command words
	 * @return zero native combat action cost
	 */
	@Override
	public double combatActionsCost(final MOB mob, final List<String> commands) { return 0.0; }

	/**
	 * Prevents ordered/follower commands from ending another character's turn.
	 * @return false
	 */
	@Override
	public boolean canBeOrdered() { return false; }
}
