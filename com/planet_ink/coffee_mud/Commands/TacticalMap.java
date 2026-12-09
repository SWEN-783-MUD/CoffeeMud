package com.planet_ink.coffee_mud.Commands;

import java.util.List;

import com.planet_ink.coffee_mud.Combat.TacticalEncounterText;
import com.planet_ink.coffee_mud.Combat.TacticalEncounterView.SightMode;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;

/** Shows the current tactical board to one of its participants. */
public class TacticalMap extends StdCommand
{
	private final String[] access = I(new String[] {"TACTICALMAP"});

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
		if((commands.size() == 2) && commands.get(1).startsWith("#"))
		{
			mob.tell(TacticalEncounterText.targetTextFor(mob, commands.get(1))
				.orElseGet(() -> L("You can't see a combatant with that selector. Check TACTICALMAP.")));
			return false;
		}

		final SightMode selected;
		if(commands.size() == 1)
			selected = null;
		else
		if((commands.size() == 2) && "FULL".equalsIgnoreCase(commands.get(1)))
			selected = SightMode.FULL_BOARD;
		else
		if((commands.size() == 2) && "LIMITED".equalsIgnoreCase(commands.get(1)))
			selected = SightMode.LIMITED;
		else
		{
			mob.tell(L("Use TACTICALMAP, TACTICALMAP FULL, TACTICALMAP LIMITED, or a map selector such as TACTICALMAP #3."));
			return false;
		}

		if(!show(mob, selected))
			mob.tell(L("You don't have a tactical encounter map here. Use SURVEY to view the room layout before combat."));
		return false;
	}

	static boolean show(final MOB viewer)
	{
		return show(viewer, null);
	}

	private static boolean show(final MOB viewer, final SightMode selected)
	{
		final String view = TacticalEncounterText.textFor(viewer, selected).orElse(null);
		if(view == null)
			return false;
		viewer.tell(view);
		return true;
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
}
