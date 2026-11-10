package com.planet_ink.coffee_mud.Libraries.interfaces;


import com.planet_ink.coffee_mud.Libraries.Die;
import com.planet_ink.coffee_mud.Libraries.RollResult;

import java.util.ArrayList;

public interface PathfinderMath extends CMLibrary{

    /**
     * Main rolling function for Pathfinder calculations
     */
    public RollResult multiRoller(ArrayList<Die> dice, ArrayList<Integer> rolls, int modifier);
}
