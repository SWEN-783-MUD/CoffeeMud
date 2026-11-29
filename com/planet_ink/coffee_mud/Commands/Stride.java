package com.planet_ink.coffee_mud.Commands;

import java.util.List;

import com.planet_ink.coffee_mud.Combat.EncounterManager;
import com.planet_ink.coffee_mud.Combat.GeneralEncounter.StrideResult;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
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
		final Room room = mob.location();
		final EncounterManager manager = room == null ? null : room.getEncounterManager();
		if(manager == null)
		{
			mob.tell(L("You aren't in a tactical encounter here."));
			return false;
		}

		final StrideResult result = manager.stride(mob, destination);
		switch(result.status())
		{
		case MOVED:
			mob.tell(L("You Stride to @x1 (@x2 ft).", destination.label(), Integer.toString(result.distanceFeet())));
			TacticalMap.show(mob);
			break;
		case NO_ENCOUNTER:
			mob.tell(L("You aren't in a tactical encounter here."));
			break;
		case NOT_YOUR_TURN:
			mob.tell(L("Wait for your turn to Stride."));
			break;
		case CANNOT_MOVE:
			mob.tell(L("You can't Stride right now."));
			break;
		case ALREADY_THERE:
			mob.tell(L("You're already on @x1.", destination.label()));
			break;
		case INVALID_DESTINATION:
			mob.tell(L("You can't stand on @x1.", destination.label()));
			break;
		case OCCUPIED_DESTINATION:
			mob.tell(L("Someone is already on @x1.", destination.label()));
			break;
		case UNREACHABLE:
			mob.tell(L("You can't reach @x1 in one Stride.", destination.label()));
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
