package com.planet_ink.coffee_mud.Combat;

import java.util.Objects;

import com.planet_ink.coffee_mud.Common.interfaces.CharStats;
import com.planet_ink.coffee_mud.Items.interfaces.Item;
import com.planet_ink.coffee_mud.Items.interfaces.Shield;
import com.planet_ink.coffee_mud.Items.interfaces.Weapon;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;

/** Immutable encounter statistics and equipment captured when a participant is admitted. */
public final class CombatProfile
{
	/** Melee attack and damage values used by an enrolled participant. */
	public static final class WeaponProfile
	{
		/** Maximum melee distance in feet. */
		public final int reachFeet;
		/** Flat modifier to the attack roll, before turn penalties. */
		public final int attackBonus;
		/** Number and size of the dice rolled for a hit. */
		public final int damageDice;
		public final int damageDieSides;
		/** Flat modifier added to the rolled damage. */
		public final int damageBonus;

		/**
		 * Defines one melee attack for the encounter.
		 * @param reachFeet positive reach in feet
		 * @param attackBonus modifier to the d20 attack roll
		 * @param damageDice positive number of dice
		 * @param damageDieSides positive sides per die
		 * @param damageBonus modifier added once to the damage dice
		 */
		public WeaponProfile(final int reachFeet, final int attackBonus, final int damageDice,
							 final int damageDieSides, final int damageBonus)
		{
			if(reachFeet <= 0 || damageDice <= 0 || damageDieSides <= 0)
				throw new IllegalArgumentException("Reach and damage dice must be positive.");
			this.reachFeet = reachFeet;
			this.attackBonus = attackBonus;
			this.damageDice = damageDice;
			this.damageDieSides = damageDieSides;
			this.damageBonus = damageBonus;
		}
	}

	/** Maximum HP at admission. Current HP remains on the CoffeeMud character. */
	public final int maxHitPoints;
	/** Base target number for an attack. */
	public final int armorClass;
	/** Movement allowance in feet per Stride. */
	public final int speedFeet;
	/** Initiative modifiers for normal and careful approaches. */
	public final int perception;
	public final int stealth;
	/** Dexterity score used for initiative ties. */
	public final int dexterity;
	/** Weapon or unarmed attack ready at admission. */
	public final WeaponProfile weapon;
	/** Whether the participant has a shield ready to raise. */
	public final boolean hasShield;

	/**
	 * Defines the fixed encounter stats for a character or authored preset.
	 * @param maxHitPoints positive maximum HP
	 * @param armorClass positive base Armor Class
	 * @param speedFeet nonnegative feet per Stride
	 * @param perception modifier for ordinary initiative
	 * @param stealth modifier for Avoid Notice initiative
	 * @param dexterity score used to break initiative ties
	 * @param weapon melee profile
	 * @param hasShield whether a shield is equipped
	 */
	public CombatProfile(final int maxHitPoints, final int armorClass, final int speedFeet,
						 final int perception, final int stealth, final int dexterity,
						 final WeaponProfile weapon, final boolean hasShield)
	{
		if(maxHitPoints <= 0 || armorClass <= 0 || speedFeet < 0)
			throw new IllegalArgumentException("Invalid encounter HP, Armor Class or speed.");
		this.maxHitPoints = maxHitPoints;
		this.armorClass = armorClass;
		this.speedFeet = speedFeet;
		this.perception = perception;
		this.stealth = stealth;
		this.dexterity = dexterity;
		this.weapon = Objects.requireNonNull(weapon, "weapon");
		this.hasShield = hasShield;
	}

	/**
	 * Captures the milestone defaults for an existing CoffeeMud character.
	 * The wielded item selects melee reach and damage die. Exploration modifiers
	 * derive from Wisdom and Dexterity, while encounter AC and speed use fixed defaults.
	 * @param mob character to snapshot
	 * @return fixed stats for this admission
	 */
	public static CombatProfile capture(final MOB mob)
	{
		final int wisdom = mob.charStats().getStat(CharStats.STAT_WISDOM);
		final int dexterity = mob.charStats().getStat(CharStats.STAT_DEXTERITY);
		final Item wielded = mob.fetchWieldedItem();
		final boolean armed = wielded instanceof Weapon;
		final boolean staff = armed && ((Weapon)wielded).weaponClassification() == Weapon.CLASS_STAFF;
		final WeaponProfile weapon = new WeaponProfile(staff ? 10 : 5, armed ? 5 : 3, 1, armed ? 6 : 4, 0);
		final boolean shield = mob.fetchHeldItem() instanceof Shield || wielded instanceof Shield;

		return new CombatProfile(Math.max(1, mob.maxState().getHitPoints()), 14, 25,
			Math.floorDiv(wisdom - 10, 2), Math.floorDiv(dexterity - 10, 2), dexterity, weapon, shield);
	}
}
