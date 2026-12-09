package com.planet_ink.coffee_mud.Combat;

import com.planet_ink.coffee_mud.Abilities.interfaces.Ability;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMClass;

/**
 * Shared minimal KO, player recovery and enemy-reset operations for encounter-owned HP.
 * These operations do not dispatch native death, create corpses, grant XP,
 * relocate characters or change party membership. Calls run under owner locks;
 * native engine permission checks can inspect the attached effect without them.
 */
public final class EncounterHealth
{
	/**
	 * Checks encounter health independently of native restraints.
	 * @param participant enrolled character to check
	 * @return whether the character is alive, above zero HP, and conscious
	 */
	public static boolean isStanding(final EncounterParticipant participant)
	{
		final MOB mob = participant.getMob();
		return !mob.amDestroyed() && !mob.amDead() && !isKnockedOut(mob) && mob.curState().getHitPoints() > 0;
	}

	/** Registry identifier shared with the native HP-regeneration bridge. */
	public static final String KNOCKOUT_EFFECT="Prop_EncounterKnockout";

	/** Utility class; encounter owners invoke the static health operations. */
	private EncounterHealth() { }

	/**
	 * Tests explicit knockout independently of later HP changes from external code.
	 * @param mob character to inspect, or null
	 * @return whether the encounter-owned unconsciousness effect remains attached
	 */
	public static boolean isKnockedOut(final MOB mob)
	{
		return mob!=null && mob.fetchEffect(KNOCKOUT_EFFECT)!=null;
	}

	/**
	 * Records unconsciousness at zero HP without setting native death state.
	 * Idempotent calls preserve the original effect and never rerun native death.
	 * Nonzero HP and native-dead/destroyed characters are left unchanged.
	 * @param mob enrolled character whose HP may have reached zero
	 */
	public static void recordKnockout(final MOB mob)
	{
		if(mob.amDestroyed() || mob.amDead() || mob.curState().getHitPoints()>0)
			return;
		mob.curState().setHitPoints(0);
		if(isKnockedOut(mob))
			return;
		final Ability knockout=CMClass.getAbility(KNOCKOUT_EFFECT);
		if(knockout==null)
			throw new IllegalStateException("Encounter knockout effect is not registered.");
		knockout.setSavable(false);
		mob.addNonUninvokableEffect(knockout);
		mob.setVictim(null);
		mob.recoverPhyStats();
		if(!mob.isMonster())
			mob.tell("You fall unconscious. You can still request help and combat information.");
	}

	/**
	 * Resets a surviving enemy object for an encounter retry without native respawn.
	 * The owner validates every snapshot first and relocates the NPC separately.
	 * @param mob enrolled NPC whose encounter knockout should be cleared
	 * @param fullHitPoints positive maximum HP captured before the encounter
	 * @throws IllegalArgumentException if this is not a restorable NPC/HP value
	 */
	public static void resetEnemy(final MOB mob, final int fullHitPoints)
	{
		if(!mob.isMonster() || mob.amDestroyed() || mob.amDead() || fullHitPoints<=0)
			throw new IllegalArgumentException("Enemy reset requires a living NPC object and positive full HP.");
		final Ability knockout=mob.fetchEffect(KNOCKOUT_EFFECT);
		if(knockout!=null)
			mob.delEffect(knockout);
		mob.setVictim(null);
		mob.curState().setHitPoints(fullHitPoints);
		mob.recoverPhyStats();
	}

	/**
	 * Wakes an enrolled downed player at exactly one HP after a resolved outcome.
	 * Conscious players retain their current HP and unrelated effects. NPCs are
	 * deliberately excluded: victory must not revive defeated enemies. Defeat
	 * handling uses this same operation before entrance relocation.
	 * @param mob enrolled character whose player recovery should be considered
	 * @return whether this call performed one-time player recovery
	 */
	public static boolean recoverPlayer(final MOB mob)
	{
		if(mob.isMonster() || mob.amDestroyed() || mob.amDead()
		|| (!isKnockedOut(mob) && mob.curState().getHitPoints()>0))
			return false;
		final Ability knockout=mob.fetchEffect(KNOCKOUT_EFFECT);
		if(knockout!=null)
			mob.delEffect(knockout);
		mob.curState().setHitPoints(1);
		mob.recoverPhyStats();
		// Outcome owners announce after releasing the party character lock.
		return true;
	}
}
