package com.planet_ink.coffee_mud.Libraries;

import java.util.ArrayList;
import java.util.List;

/**
 * Will hold the result of rolling multiple dice at once.
 * To be utilized in implementing PathfinderMath lib.
 */
public class RollResult {
    private int total;
    /**
     * Holds each element in the array is a tuple of 2 values
     * The first is the type of die
     * The second is its result
     */
    private ArrayList<ArrayList<Integer>> results;

    public RollResult(){}

    public int getTotal(){ return this.total; }
    public ArrayList<ArrayList<Integer>> getResults(){ return this.results; }

    // Calculates the current sum of stored values
    public void calculateTotal(){
        for (ArrayList<Integer> result : this.results)
            this.total += result.get(1);
    }

    public void addResult(int die, int result){
        this.results.add(new ArrayList<>(List.of(die,result)));
    }
}
