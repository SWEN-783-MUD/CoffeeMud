package com.planet_ink.coffee_mud.Commands;

import java.util.List;

import com.planet_ink.coffee_mud.Combat.EncounterManager;
import com.planet_ink.coffee_mud.Combat.TacticalEncounterText;
import com.planet_ink.coffee_mud.Combat.TacticalEncounterText.Display;
import com.planet_ink.coffee_mud.Common.interfaces.Climate;
import com.planet_ink.coffee_mud.Common.interfaces.Session;
import com.planet_ink.coffee_mud.Libraries.interfaces.CMFlagLibrary;
import com.planet_ink.coffee_mud.Libraries.interfaces.ProtocolLibrary.InProto;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.tactical.TacticalRoomLayout;

/** Shows the observable tactical terrain of the player's current exploration room. */
public class Survey extends StdCommand
{
	private final String[] access = I(new String[] {"SURVEY"});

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
			mob.tell(L("Use SURVEY to inspect the terrain here. See HELP SURVEY."));
			return false;
		}

		final Room room = mob.location();
		if((room == null) || !room.isInhabitant(mob))
			return false;

		final EncounterManager manager = room.getEncounterManager();
		if(mob.isInCombat() || ((manager != null) && manager.restricts(mob)))
		{
			mob.tell(L("Wait until the encounter ends to survey. Use TACTICALMAP to see your combat grid."));
			return false;
		}

		final CMFlagLibrary flags = CMLib.flags();
		if(!flags.canSee(mob) || !flags.canBeSeenBy(room, mob)
		|| ((room.getArea() != null) && (room.getArea().getClimateObj().weatherType(room) == Climate.WEATHER_FOG)))
		{
			mob.tell(L("You can't see the room well enough to survey it."));
			return false;
		}

		final TacticalRoomLayout authored;
		try
		{
			authored = CMLib.tacticalRooms().layoutFor(room).orElse(null);
		}
		catch(final IllegalStateException error)
		{
			mob.tell(L("The tactical layout here couldn't be loaded. You can still use LOOK."));
			return false;
		}
		if(authored == null)
		{
			mob.tell(L("There's no tactical layout to survey here. You can still use LOOK."));
			return false;
		}

		final Display view = TacticalEncounterText.surveyFor(mob, room, authored);
		if((mob.location() == room) && room.isInhabitant(mob))
		{
			final Session session = mob.session();
			if((session == null) || !session.isInlineAllowed(InProto.GMCP, "tacticalboard.survey", 1)
			|| !session.sendInlineCommand(InProto.GMCP, "tacticalboard.survey", view.packet(true)))
				mob.tell(view.text());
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
