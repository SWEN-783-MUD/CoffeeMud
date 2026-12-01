package com.planet_ink.coffee_mud.Commands;

import java.util.List;
import com.planet_ink.coffee_mud.Combat.ActionOutcome;
import com.planet_ink.coffee_mud.Combat.StrikeAction;
import com.planet_ink.coffee_mud.Libraries.interfaces.EncounterLibrary;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.CMParms;

/** Parses STRIKE and delegates rules/effects to the same submission path as ENDTURN. */
public class Strike extends StdCommand
{
	private final String[] access=I(new String[] {"STRIKE"});

	/** @return the registered STRIKE command keyword */
	@Override public String[] getAccessWords() { return access; }

	/** @return shared encounter service; overridable by command fixtures */
	protected EncounterLibrary encounters() { return CMLib.encounters(); }

	/**
	 * Resolves a room target name and immediately submits an immutable target action.
	 * No native weapon-attack message or legacy combat action is generated.
	 * @param mob character issuing the command
	 * @param commands parsed words including STRIKE and a target name
	 * @param metaFlags engine invocation flags
	 * @return false after immediate command handling
	 */
	@Override public boolean execute(final MOB mob, final List<String> commands, final int metaFlags)
	{
		if(commands.size()<2)
		{
			mob.tell(L("Usage: STRIKE <target>"));
			return false;
		}
		final MOB target=mob.location()==null?null:mob.location().fetchInhabitant(CMParms.combine(commands,1));
		final ActionOutcome outcome=encounters().submit(mob,new StrikeAction(target));
		if(!outcome.isSuccessful())
			mob.tell(outcome.getValidation().getReason());
		return false;
	}

	/**
	 * @param mob actor
	 * @param commands parsed words
	 * @return zero native exploration cost
	 */
	@Override public double actionsCost(final MOB mob, final List<String> commands) { return 0.0; }

	/**
	 * @param mob actor
	 * @param commands parsed words
	 * @return zero native combat cost
	 */
	@Override public double combatActionsCost(final MOB mob, final List<String> commands) { return 0.0; }

	/** @return false; other actors cannot order a participant's Strike */
	@Override public boolean canBeOrdered() { return false; }
}
