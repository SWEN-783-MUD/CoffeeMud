package com.planet_ink.coffee_mud.Commands;

import java.util.List;

import com.planet_ink.coffee_mud.Combat.ActionOutcome;
import com.planet_ink.coffee_mud.Combat.StrideAction;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;

/** Moves the active participant to a tactical destination for one action. */
public class Stride extends StdCommand
{
	private final String[] access = I(new String[] {"STRIDE"});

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
		if(commands.size() != 2)
		{
			mob.tell(L("Use STRIDE with a map coordinate, such as STRIDE D4. See HELP STRIDE."));
			return false;
		}

		final GridCoordinate destination;
		try
		{
			destination = GridCoordinate.parse(commands.get(1));
		}
		catch(final IllegalArgumentException error)
		{
			mob.tell(L("Use a map coordinate such as D4. Use TACTICALMAP to see the board."));
			return false;
		}

		final ActionOutcome outcome = CMLib.encounters().submit(mob, new StrideAction(destination));
		switch(outcome.getValidation().getCode())
		{
		case VALID:
			mob.tell(outcome.getFeedback());
			TacticalMap.show(mob);
			break;
		case NO_ENCOUNTER:
		case NOT_PARTICIPANT:
			mob.tell(L("You aren't in a tactical encounter here."));
			break;
		case NOT_YOUR_TURN:
			mob.tell(L("Wait for your turn to Stride."));
			break;
		case PENDING:
			mob.tell(L("Wait until encounter setup finishes."));
			break;
		case PAUSED:
			mob.tell(L("Combat is paused awaiting rescue."));
			break;
		case UNABLE_TO_ACT:
			mob.tell(L("You can't Stride right now."));
			break;
		default:
			mob.tell(outcome.getFeedback());
			break;
		}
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
