package com.planet_ink.coffee_mud.Libraries;

import com.planet_ink.coffee_mud.Libraries.interfaces.PFMathLibrary;
import com.planet_ink.coffee_mud.core.CMLib;

import java.util.ArrayList;
import java.util.Map;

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


    /**
     * TODO: In the future, there is potential usefulness for an attack/spell class that
     *  can contain relevant information such as its damage rolls and damage type
     * TODO: Add logic to differentiate between melee, ranged, and spell attacks, potentially
     *  in a different, higher method that calls this one
     * TODO: Maybe add logic to return if an attack is resisted or immuned, or maybe
     *  leave that to the encounter
     *
     *  TODO ASAP: After reading up on pathfinder rules,
     *   immunities, weaknesses, and resistances need to be handled differently
     * As is, this function only calculates damage done to a particular enemy based on a roll
     *  and its weaknesses/resistances
     * This function does not handle defensive saves against spells
     *
     */
    @Override
    public int combatDamage(int damageRoll, ArrayList<Integer> modifiers,
                            DamageType type, Map<DamageType,Float> IWR) {
        int totalDamage = damageRoll;
        for(int modifier : modifiers)
            totalDamage += modifier;
        if (IWR.containsKey(type)) totalDamage *= IWR.get(type);

        return totalDamage;
    }

    /**
     * TODO: There are spells and abilities that can affect degrees of success
     * While they are outside of milestone 1, it might be necessary to adjust this
     * in the future to account for them
     *
     * 12/2/2026 - DA
     */
    @Override
    public DegreeOfSuccess successResolver(int roll, ArrayList<Integer> modifiers, int check) {
        int degree;
        int total = roll;
        for(int modifier : modifiers)
            total += modifier;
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
