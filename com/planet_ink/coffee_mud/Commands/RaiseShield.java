package com.planet_ink.coffee_mud.Commands;

import java.util.List;

import com.planet_ink.coffee_mud.Combat.ActionOutcome;
import com.planet_ink.coffee_mud.Combat.RaiseShieldAction;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMLib;

/** Submits Raise a Shield through the shared encounter action service. */
public class RaiseShield extends StdCommand
{
	private final String[] access = I(new String[] {"RAISESHIELD"});

	/** {@inheritDoc} */
	@Override
	public String[] getAccessWords()
	{
		return access;
	}

	/** {@inheritDoc} */
	@Override
	public boolean execute(final MOB mob, final List<String> commands, final int metaFlags)
	{
		if(commands.size() != 1)
		{
			mob.tell(L("Usage: RAISESHIELD"));
			return false;
		}

		final ActionOutcome outcome = CMLib.encounters().submit(mob, new RaiseShieldAction());
		mob.tell(outcome.getFeedback());
		return false;
	}

	/** {@inheritDoc} */
	@Override
	public double actionsCost(final MOB mob, final List<String> commands)
	{
		return 0.0;
	}

	/** {@inheritDoc} */
	@Override
	public double combatActionsCost(final MOB mob, final List<String> commands)
	{
		return 0.0;
	}

	/** {@inheritDoc} */
	@Override
	public boolean canBeOrdered()
	{
		return false;
	}
}
