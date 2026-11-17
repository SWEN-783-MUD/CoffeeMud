package com.planet_ink.coffee_mud.Libraries;

public enum Die {
    D4(4),
    D6(6),
    D8(8),
    D10(10),
    D12(12),
    D20(20),
    D100(100)
    ;

    private final int value;
    Die(int i) {
        this.value = i;
    }

    public int dieValue(){ return this.value; }
}
