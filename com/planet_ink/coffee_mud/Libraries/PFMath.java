package com.planet_ink.coffee_mud.Libraries;

import com.planet_ink.coffee_mud.Libraries.interfaces.PFMathLibrary;

import java.util.ArrayList;

public class PFMath extends StdLibrary implements PFMathLibrary {
    @Override
    public RollResult multiRoller(ArrayList<Die> dice, ArrayList<Integer> rolls, int modifier) {
        return null;
    }

    @Override
    public int gridDistance() {
        return 0;
    }

    @Override
    public int combatDamage() {
        return 0;
    }

    @Override
    public DegreeOfSuccess successResolver(int roll, int check) {
        return null;
    }
}
