package com.planet_ink.coffee_mud.Libraries;

import java.util.ArrayList;
import java.util.List;

/**
 * Will hold the result of rolling multiple dice at once.
 * To be utilized in implementing PathfinderMath lib.
 */
public class RollResult {

    private int total;
    private ArrayList<DieResult> results;

    public RollResult(){
        this.total = 0;
        this.results = new ArrayList<DieResult>();
    }

    public int getTotal(){ return this.total; }
    public ArrayList<DieResult> getResults(){ return this.results; }

    // Calculates the current sum of stored values
    public void calculateTotal(){
        for (DieResult result : this.results)
            this.total += result.result();
    }

    public void addResult(Die die, int result){
        this.results.add(new DieResult(die, result));
        this.calculateTotal();
    }

    @Override
    public String toString() {
        String breakdown = "{";
        for(DieResult result : this.results){
            breakdown += ", " + result.toString() + ": " + result.result();
        }
        return breakdown + "}";
    }
}
