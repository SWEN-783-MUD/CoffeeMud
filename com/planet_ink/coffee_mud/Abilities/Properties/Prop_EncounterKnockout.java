package com.planet_ink.coffee_mud.Abilities.Properties;

import com.planet_ink.coffee_mud.Common.interfaces.CMMsg;
import com.planet_ink.coffee_mud.Common.interfaces.PhyStats;
import com.planet_ink.coffee_mud.core.interfaces.Environmental;
import com.planet_ink.coffee_mud.core.interfaces.Physical;

/**
 * Temporary encounter unconsciousness, separate from native death and ordinary sleep.
 * EncounterHealth installs/removes this effect without changing base dispositions,
 * party membership or location. Defeated NPCs retain it after victory; players
 * lose it only during outcome recovery. Help/status commands remain available.
 * The effect is runtime-only, matching the current nonpersistent encounter model.
 */
public class Prop_EncounterKnockout extends Property
{
	/** @return engine registry identifier used by encounter health checks */
	@Override public String ID() { return "Prop_EncounterKnockout"; }
	/** @return descriptive name for effect inspection */
	@Override public String name() { return "Encounter Knockout"; }
	/** @return visible status identifying encounter unconsciousness */
	@Override public String displayText() { return "(Unconscious)"; }
	/** @return MOB-only effect applicability */
	@Override protected int canAffectCode() { return CAN_MOBS; }

	/**
	 * Adds derived unconsciousness without overwriting preexisting base flags.
	 * @param affected character receiving the derived physical stats
	 * @param stats recalculated physical stats to mark asleep and immobile
	 */
	@Override public void affectPhyStats(final Physical affected, final PhyStats stats)
	{
		stats.setDisposition(stats.disposition()|PhyStats.IS_SLEEPING);
		stats.setSensesMask(stats.sensesMask()|PhyStats.CAN_NOT_MOVE);
	}

	/**
	 * Rejects preparation, movement and manual waking while unconscious.
	 * Native healing/damage/death messages cannot replace encounter-owned KO rules.
	 * Informational messages are allowed; owner recovery removes this exact effect.
	 * @param host engine message host
	 * @param msg proposed synchronous world message
	 * @return whether the message may proceed through the normal permission chain
	 */
	@Override public boolean okMessage(final Environmental host, final CMMsg msg)
	{
		if(affected==null)
			return true;
		if(msg.amITarget(affected) && (msg.targetMinor()==CMMsg.TYP_HEALING || msg.targetMinor()==CMMsg.TYP_DAMAGE))
			return false;
		if(msg.source()==affected && (msg.sourceMinor()==CMMsg.TYP_DEATH
		|| msg.sourceMajorAny(CMMsg.MASK_HANDS|CMMsg.MASK_MOVE|CMMsg.MASK_MAGIC|CMMsg.MASK_MALICIOUS)))
		{
			msg.source().tell("You are unconscious until this encounter's outcome is resolved.");
			return false;
		}
		return true;
	}
}
