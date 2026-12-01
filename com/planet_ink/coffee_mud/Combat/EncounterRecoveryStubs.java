package com.planet_ink.coffee_mud.Combat;

import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.CMProps;

/**
 * Temporary world-authoring dependencies for future encounter defeat recovery.
 * Resolving a destination has no effects: it does not heal, move characters,
 * reset enemies or finish an encounter.
 */
public final class EncounterRecoveryStubs
{
	/** Utility class; recovery owners call the static destination lookup. */
	private EncounterRecoveryStubs() { }

	/**
	 * Uses the configured world spawn as the prototype dungeon entrance.
	 * The global START room is intentional: a character's personal start/recall
	 * room may differ and must not send party members to separate destinations.
	 * TODO MUD-3.10/world integration: resolve the authored entrance belonging to
	 * the encounter's dungeon instance. Defeat handling should resolve and validate
	 * one destination before committing recovery or relocation. If unavailable,
	 * report the configuration problem rather than selecting a random room.
	 * @param encounterRoom room whose instance will eventually supply the entrance;
	 * currently unused because every prototype dungeon uses the world spawn
	 * @return configured START room, or null if its configuration cannot be resolved
	 */
	public static Room getDungeonEntrance(final Room encounterRoom)
	{
		return CMLib.map().getRoom(CMProps.instance().getStr("START").trim());
	}
}
