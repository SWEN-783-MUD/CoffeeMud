package com.planet_ink.coffee_mud.core.demo;

import com.planet_ink.coffee_mud.Combat.CombatProfile.WeaponProfile;

/** The four fixed Rat Mountain characters and their equipment presets. */
public enum RatMountainHero
{
	/** Bard with a dueling blade. */
	MICHAEL("Michael", "Bard", 15, 15, 25, 5, 3, 12, "Rapier", "dueling blade",
		"Wayfarer's dueling blade", new WeaponProfile(5, 5, 1, 6, 1)),
	/** Thief with extra movement and strong Stealth. */
	KOBE("Kobe", "Thief", 13, 16, 30, 4, 7, 16, "Shortsword", "short blade",
		"Woodrunner's short blade", new WeaponProfile(5, 5, 1, 4, 2)),
	/** Mage whose staff reaches two ordinary tiles. */
	DANIEL("Daniel", "Mage", 13, 14, 25, 6, 2, 12, "Quarterstaff", "long staff",
		"Ashwood staff", new WeaponProfile(10, 4, 1, 6, 0)),
	/** Fighter with sword and shield. */
	PROFESSOR("ProfessorN", "Fighter", 18, 17, 25, 5, 1, 14, "Longsword", "longsword",
		"Trailwarden's sword", new WeaponProfile(5, 6, 1, 6, 2));

	/** Login name used by the demo host. */
	public final String login;
	/** CoffeeMud class identifier used for the character's identity. */
	public final String classID;
	/** Fixed maximum and initial hit points. */
	public final int hp;
	final int armor;
	final int speed;
	final int perception;
	final int stealth;
	final int dexterity;
	final String itemID;
	final String weaponName;
	final String rewardName;
	final WeaponProfile weapon;

	RatMountainHero(final String login, final String classID, final int hp, final int armor, final int speed,
					final int perception, final int stealth, final int dexterity, final String itemID,
					final String weaponName, final String rewardName, final WeaponProfile weapon)
	{
		this.login = login;
		this.classID = classID;
		this.hp = hp;
		this.armor = armor;
		this.speed = speed;
		this.perception = perception;
		this.stealth = stealth;
		this.dexterity = dexterity;
		this.itemID = itemID;
		this.weaponName = weaponName;
		this.rewardName = rewardName;
		this.weapon = weapon;
	}
}
