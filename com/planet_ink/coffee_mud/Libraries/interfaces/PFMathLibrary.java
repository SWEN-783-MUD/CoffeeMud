package com.planet_ink.coffee_mud.Libraries.interfaces;


import com.planet_ink.coffee_mud.Libraries.DegreeOfSuccess;
import com.planet_ink.coffee_mud.Libraries.Die;
import com.planet_ink.coffee_mud.Libraries.RollResult;

import java.util.ArrayList;

public interface PFMathLibrary extends CMLibrary{

    /**
     * Main rolling function for Pathfinder calculation
     * @param dice
     * @param rolls
     * @return
     */
    public RollResult multiRoller(ArrayList<Die> dice, ArrayList<Integer> rolls);

    /**
     * Calculates distance between 2 grid positions
     * Parameters to be determined
     * @return
     */
    public int gridDistance();

    /**
     * Calculates combat damage done to an encounter participant
     * @return
     */
    public int combatDamage();

    /**
     * Calculates the degree of success that a roll makes in regard to a check
     * @param
     * @param
     * @return
     */
    public DegreeOfSuccess successResolver(int roll, int check, boolean critSuccess, boolean critFail);
}
