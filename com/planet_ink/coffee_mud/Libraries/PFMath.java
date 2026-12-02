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
    public int combatDamage() {
        return 0;
    }

    /**
     * TODO: There are spells and abilities that can affect degrees of success
     * While they are outside of milestone 1, it might be necessary to adjust this
     * in the future to account for them
     *
     * 12/2/2026 - DA
     */
    @Override
    public DegreeOfSuccess successResolver(int roll, int modifier, int check) {
        int degree;
        int total = roll + modifier;
        if(total - check >= 10)
            degree = 3;
        else if(total - check >= 0)
            degree = 2;
        else if(total - check > -10)
            degree = 1;
        else
            degree = 0;

        //Apply natural 20 and natural 1 rule
        if(roll == 20) degree++;
        else if (roll == 1) degree--;

        return DegreeOfSuccess.values()[degree];
    }
}
