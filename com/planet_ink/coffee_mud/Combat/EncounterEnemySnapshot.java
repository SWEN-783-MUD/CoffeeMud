package com.planet_ink.coffee_mud.Combat;

import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;

/**
 * Initial state of one enrolled enemy, used only when this encounter is defeated.
 * Captured before damage, never from a room-wide reset or an NPC's personal
 * respawn room. Earlier cleared enemies therefore cannot be reset accidentally.
 * Tactical starting coordinates must be added when actual placement exists.
 */
public final class EncounterEnemySnapshot
{
	/** Exact enrolled NPC; native death/destruction is not silently resurrected. */
	private final MOB enemy;
	/** Initial encounter room, independent of later forced displacement. */
	private final Room startingRoom;
	/** Full HP at admission, rather than potentially injured current HP. */
	private final int fullHitPoints;

	/**
	 * Captures reset inputs without changing health or placement.
	 * @param enemy enrolled NPC whose original placement/max HP must be retained
	 */
	public EncounterEnemySnapshot(final MOB enemy)
	{
		this.enemy=enemy;
		this.startingRoom=enemy.location();
		this.fullHitPoints=enemy.maxState().getHitPoints();
	}

	/**
	 * Checks prerequisites before any outcome mutation commits.
	 * Native death/replacement is outside the prototype's knockout reset model.
	 * @return whether the original NPC and its destination still exist with valid HP
	 */
	public boolean canRestore()
	{
		return !enemy.amDestroyed() && !enemy.amDead() && startingRoom!=null
			&& !startingRoom.amDestroyed() && fullHitPoints>0;
	}

	/**
	 * Restores this enemy after all outcome destinations/snapshots were validated.
	 * Only encounter unconsciousness and HP reset; authored equipment, terrain
	 * and other effects are not replaced. Followers and mounts are not transported.
	 * @throws IllegalStateException if the original snapshot can no longer be restored
	 */
	public void restore()
	{
		if(!canRestore())
			throw new IllegalStateException("Encounter enemy reset snapshot is unavailable.");
		EncounterHealth.resetEnemy(enemy,fullHitPoints);
		enemy.setRiding(null);
		startingRoom.bringMobHere(enemy,false);
	}
}
