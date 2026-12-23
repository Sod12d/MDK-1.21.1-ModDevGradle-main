package com.starforge;

public enum Tier {
    //   label    baseSlots maxUpg intervalMult amountMult energyMult
    MK1("Mk I",   1, 4, 1.0,  1, 1.0),
    MK2("Mk II",  3, 6, 0.5,  2, 1.5),
    MK3("Mk III", 5, 8, 0.25, 4, 2.5);

    public final String label;
    public final int baseSlots;
    public final int maxUpgrades;
    public final double intervalMult;
    public final long amountMult;
    public final double energyMult;

    Tier(String label, int baseSlots, int maxUpgrades, double intervalMult, long amountMult, double energyMult) {
        this.label = label;
        this.baseSlots = baseSlots;
        this.maxUpgrades = maxUpgrades;
        this.intervalMult = intervalMult;
        this.amountMult = amountMult;
        this.energyMult = energyMult;
    }
}
