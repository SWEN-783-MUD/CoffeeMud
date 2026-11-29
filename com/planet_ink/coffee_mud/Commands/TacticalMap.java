package com.planet_ink.coffee_mud.Commands;

import java.util.List;

import com.planet_ink.coffee_mud.Combat.TacticalEncounterText;
import com.planet_ink.coffee_mud.Combat.TacticalEncounterView;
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
			mob.tell(L("Use TACTICALMAP, TACTICALMAP FULL, or TACTICALMAP LIMITED."));
			return false;
		}

		if(!show(mob, selected))
			mob.tell(L("You don't have a tactical encounter map here."));
		return false;
	}

	static boolean show(final MOB viewer)
	{
		return show(viewer, null);
	}

	private static boolean show(final MOB viewer, final SightMode selected)
	{
		final TacticalEncounterView view = TacticalEncounterText.viewFor(viewer, selected).orElse(null);
		if(view == null)
			return false;
		viewer.tell(TacticalEncounterText.render(view));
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
