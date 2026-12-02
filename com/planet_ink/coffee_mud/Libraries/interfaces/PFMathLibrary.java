package com.planet_ink.coffee_mud.Libraries.interfaces;


import com.planet_ink.coffee_mud.Libraries.DamageType;
import com.planet_ink.coffee_mud.Libraries.DegreeOfSuccess;
import com.planet_ink.coffee_mud.Libraries.Die;
import com.planet_ink.coffee_mud.Libraries.RollResult;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;

/**
 * PFMathLibrary contains functions useful/required for implementing
 * Pathfinder math logic. This logic system will be the basis of various gameplay implementations
 * such as combat and movement
 *
 * @author Daniel Arcega
 *
 */
public interface PFMathLibrary extends CMLibrary{

    /**
     * Main rolling function for Pathfinder calculation
     * @param dice contains the types of dice to be rolled
     * @param rolls contains the number of times each type of dice is rolled
     * @return  RollResult, which contains a breakdown of each roll and their total sum
     */
    public RollResult multiRoller(ArrayList<Die> dice, ArrayList<Integer> rolls);


    /**
     * Calculates combat damage done to an encounter participant
     * @param damageRoll the rolled attack damage
     * @param modifiers the sum-total modifier to be added to the attack
     * @param type the type of damage being applied
     * @param IWR a list of damage types and whether the targeted creature
     *             resists, is weak to, or is immune to them.
     * @return
     */
    public int combatDamage(int damageRoll, ArrayList<Integer> modifiers,
                            DamageType type, Map<DamageType,Float> IWR);

    /**
     * Calculates the degree of success that a roll makes in regard to a check
     * @param roll the number value of the roll
     * @param modifiers the modifiers to be added to the roll
     * @param check the value that the roll value is checked against
     * @return one of 4 degrees of success
     */
    public DegreeOfSuccess successResolver(int roll, ArrayList<Integer> modifiers, int check);
}
