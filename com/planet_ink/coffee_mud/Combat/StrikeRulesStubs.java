package com.planet_ink.coffee_mud.Combat;

/**
 * Temporary Strike dependencies, separated from action validation and effects.
 * These constants enable prototype combat without claiming real tactical or
 * PF2e calculations. Replace them with the position and combat-math providers.
 */
public class StrikeRulesStubs
{
	/**
	 * Accepts any position for prototype melee attacks without moving either actor.
	 * TODO MUD-3.3/3.4: query committed tactical coordinates, weapon reach,
	 * occupancy and terrain/line-of-effect rules. Reject an illegal position
	 * before spending actions or changing HP. Same-room checks remain real in
	 * StrikeAction; this stub bypasses only tactical reach/position checks.
	 * @param attacker enrolled actor whose position will be queried
	 * @param target enrolled opponent whose position will be queried
	 * @return true until the tactical position provider is integrated
	 */
	public boolean isWithinReach(final EncounterParticipant attacker, final EncounterParticipant target)
	{
		return true;
	}

	/**
	 * Returns fixed prototype damage; every valid Strike currently hits.
	 * TODO combat-math integration: resolve the attack roll against preset AC,
	 * apply the attacker's current attack-count penalty, determine the four
	 * degrees of success (including natural 1/20 adjustments), and roll weapon
	 * damage/critical damage. A miss still consumes an action and attack usage.
	 * Do not call native postAttack, which would perform a second combat resolution.
	 * @param attacker actor whose preset, weapon and attack count will supply math
	 * @param target opponent whose defenses will supply math
	 * @return one HP of damage for every accepted prototype Strike
	 */
	public int getDamage(final EncounterParticipant attacker, final EncounterParticipant target)
	{
		return 1;
	}
}
