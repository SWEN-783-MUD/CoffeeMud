package com.planet_ink.coffee_mud.Commands;

import java.util.List;
import java.util.StringJoiner;

import com.planet_ink.coffee_mud.Combat.EncounterManager;
import com.planet_ink.coffee_mud.Combat.TacticalEncounterText;
import com.planet_ink.coffee_mud.Common.interfaces.Climate;
import com.planet_ink.coffee_mud.Exits.interfaces.Exit;
import com.planet_ink.coffee_mud.Libraries.interfaces.CMFlagLibrary;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.Directions;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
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

		final StringBuilder view = new StringBuilder(L("^HTactical survey^N\n\r"));
		view.append(TacticalEncounterText.renderTerrain(authored.layout()));
		appendEntrances(view, room, mob, authored);

		if((mob.location() == room) && room.isInhabitant(mob))
			mob.tell(view.toString());
		return false;
	}

	private void appendEntrances(final StringBuilder view, final Room room, final MOB viewer,
								 final TacticalRoomLayout authored)
	{
		final Directions.DirType directionType = CMLib.flags().getDirType(room);
		boolean found = false;
		for(final int direction : Directions.DISPLAY_CODES())
		{
			final List<GridCoordinate> starts = authored.entranceStarts(direction);
			if(starts.isEmpty())
				continue;

			// Authored starts only appear if the exit itself is observable from this room.
			final Room destination = room.getRoomInDir(direction);
			final Exit exit = room.getExitInDir(direction);
			if((destination == null) || (exit == null) || !CMLib.flags().canBeSeenBy(exit, viewer)
			|| (exit.viewableText(viewer, destination).length() == 0))
				continue;

			if(!found)
			{
				view.append(L("\n\r^HKnown entrances^N\n\r"));
				found = true;
			}
			final StringJoiner labels = new StringJoiner(", ");
			for(final GridCoordinate tile : starts)
				labels.add(tile.label());
			view.append(L("@x1: @x2\n\r", CMLib.directions().getDirectionName(direction, directionType),
				labels.toString()));
		}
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
