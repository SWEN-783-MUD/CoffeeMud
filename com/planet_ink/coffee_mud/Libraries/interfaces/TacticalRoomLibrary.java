package com.planet_ink.coffee_mud.Libraries.interfaces;

import java.util.Optional;

import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.core.tactical.TacticalRoomLayout;

/** Resolves tactical layouts for live CoffeeMud rooms. */
public interface TacticalRoomLibrary extends CMLibrary
{
	/**
	 * Finds the authored or enabled default tactical layout for a live room.
	 * @param room the encounter room
	 * @return the layout, or empty when the room has no enabled layout
	 * @throws IllegalStateException if the room has an assignment whose layout failed to load
	 */
	public Optional<TacticalRoomLayout> layoutFor(Room room);
}
