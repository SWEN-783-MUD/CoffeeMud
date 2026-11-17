package com.planet_ink.coffee_mud.Libraries;

import com.planet_ink.coffee_mud.Libraries.interfaces.PFMathLibrary;
import com.planet_ink.coffee_mud.core.CMLib;

import java.util.ArrayList;

public class PFMath extends StdLibrary implements PFMathLibrary {
    @Override
    public RollResult multiRoller(ArrayList<Die> diceList, ArrayList<Integer> rolls) {
        //TODO: Add rejection of incorrect die types
        RollResult outcome = new RollResult();
        for(int i = 0; i < diceList.size(); i++ )
        {
            for(int j = 0; j < rolls.get(i); j++)
            {
                int result = CMLib.dice().roll(1,diceList.get(i).getValue(),0);
                outcome.addResult(diceList.get(i), result);
            }
        }
        return outcome;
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
    public DegreeOfSuccess successResolver(int roll, int check, boolean critSuccess, boolean critFail) {
        int degree;
        if(roll - check >= 10)
            degree = 3;
        else if(roll - check >= 0)
            degree = 2;
        else if(roll - check > -10)
            degree = 1;
        else
            degree = 0;

        if (critSuccess && degree < 3)
            degree += 1;
        if (critFail && degree > 0)
            degree -= 1;


        return DegreeOfSuccess.values()[degree];
    }
}
