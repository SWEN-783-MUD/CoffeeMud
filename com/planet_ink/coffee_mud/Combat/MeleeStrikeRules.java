package com.planet_ink.coffee_mud.Combat;

import java.util.function.IntUnaryOperator;

import com.planet_ink.coffee_mud.Combat.CombatProfile.WeaponProfile;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;

/** Shared melee distance and damage rules for player and NPC Strikes. */
public final class MeleeStrikeRules
{
	/** A roll's degree of success, ordered for natural 1 and natural 20 adjustments. */
	public enum Degree
	{
		CRITICAL_MISS, MISS, HIT, CRITICAL_HIT
	}

	/** An attack roll and its resolved damage. */
	public static final class Result
	{
		/** Natural d20, final attack total, and target number. */
		public final int die;
		public final int total;
		public final int armorClass;
		/** Final degree and damage after natural roll adjustments. */
		public final Degree degree;
		public final int damage;

		private Result(final int die, final int total, final int armorClass, final Degree degree, final int damage)
		{
			this.die = die;
			this.total = total;
			this.armorClass = armorClass;
			this.degree = degree;
			this.damage = damage;
		}

		/** @return whether this roll landed a regular or critical hit */
		public boolean hit()
		{
			return degree == Degree.HIT || degree == Degree.CRITICAL_HIT;
		}
	}

	private MeleeStrikeRules()
	{
	}

	/**
	 * Measures direct reach with the grid's alternating diagonal distance.
	 * The caller evaluates obstructions separately.
	 * @param from attacker tile
	 * @param to target tile
	 * @return distance in feet
	 */
	public static int distanceFeet(final GridCoordinate from, final GridCoordinate to)
	{
		final int columns = Math.abs(from.column() - to.column());
		final int rows = Math.abs(from.row() - to.row());
		return 5 * (Math.max(columns, rows) + Math.min(columns, rows) / 2);
	}

	/**
	 * Rolls a legal Strike. Damage dice are rolled only for a hit.
	 * @param weapon acting participant's weapon profile
	 * @param attackCount earlier legal attacks this turn
	 * @param armorClass defender's AC with applicable bonuses
	 * @param dice returns one die roll for the requested number of sides
	 * @return the final degree and damage
	 */
	public static Result roll(final WeaponProfile weapon, final int attackCount, final int armorClass,
							  final IntUnaryOperator dice)
	{
		final int die = dice.applyAsInt(20);
		final int total = die + weapon.attackBonus - 5 * Math.min(attackCount, 2);
		final int margin = total - armorClass;

		final Degree base;
		if(margin >= 10)
			base = Degree.CRITICAL_HIT;
		else
		if(margin >= 0)
			base = Degree.HIT;
		else
		if(margin <= -10)
			base = Degree.CRITICAL_MISS;
		else
			base = Degree.MISS;

		final Degree[] degrees = Degree.values();
		final int adjustment = die == 20 ? 1 : (die == 1 ? -1 : 0);
		final int index = Math.max(0, Math.min(base.ordinal() + adjustment, degrees.length - 1));
		final Degree degree = degrees[index];
		int damage = 0;
		if(degree == Degree.HIT || degree == Degree.CRITICAL_HIT)
		{
			damage = weapon.damageBonus;
			for(int i = 0; i < weapon.damageDice; i++)
				damage += dice.applyAsInt(weapon.damageDieSides);
			damage = Math.max(0, damage);
			if(degree == Degree.CRITICAL_HIT)
				damage *= 2;
		}
		return new Result(die, total, armorClass, degree, damage);
	}
}
