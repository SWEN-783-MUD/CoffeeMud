package com.planet_ink.coffee_mud.Libraries;

import java.util.Optional;

import com.planet_ink.coffee_mud.Combat.EncounterManager;
import com.planet_ink.coffee_mud.Libraries.interfaces.TacticalRoomLibrary;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.core.CMFile;
import com.planet_ink.coffee_mud.core.Log;
import com.planet_ink.coffee_mud.core.Resources;
import com.planet_ink.coffee_mud.core.tactical.TacticalRoomLayout;

/** Resolves the authored guardroom or the enabled tactical area's default layout. */
public class CMTacticalRooms extends StdLibrary implements TacticalRoomLibrary
{
	private static final String GUARDROOM_RESOURCE = "tactical/guardroom.properties";
	private static final String DEFAULT_RESOURCE = "tactical/default-room.properties";
	private volatile TacticalRoomLayout guardroom;
	private volatile TacticalRoomLayout defaultLayout;

	/** {@inheritDoc} */
	@Override
	public String ID()
	{
		return "CMTacticalRooms";
	}

	/** {@inheritDoc} */
	@Override
	public boolean activate()
	{
		guardroom = loadLayout(GUARDROOM_RESOURCE);
		defaultLayout = loadLayout(DEFAULT_RESOURCE);
		return super.activate();
	}

	private TacticalRoomLayout loadLayout(final String resource)
	{
		final CMFile file = new CMFile(Resources.makeFileResourceName(resource), null);
		try
		{
			if(!file.canRead())
				throw new IllegalArgumentException("Resource is missing or unreadable");
			return TacticalRoomLayout.parse(file.text().toString());
		}
		catch(final IllegalArgumentException error)
		{
			Log.errOut(ID(), resource + ": " + error.getMessage());
			return null;
		}
	}

	/** {@inheritDoc} */
	@Override
	public Optional<TacticalRoomLayout> layoutFor(final Room room)
	{
		final String guardroomId = System.getProperty("coffeemud.tacticalGuardroomId", "").trim();
		if(!guardroomId.isEmpty() && guardroomId.equalsIgnoreCase(room.roomID()))
			return requireLoaded(guardroom, GUARDROOM_RESOURCE);

		// The fallback is an opt-in for rooms in the encounter area.
		if(Boolean.getBoolean("coffeemud.tacticalDefaultLayouts"))
		{
			final EncounterManager manager = room.getEncounterManager();
			if((manager != null) && manager.isEnabled())
				return requireLoaded(defaultLayout, DEFAULT_RESOURCE);
		}
		return Optional.empty();
	}

	private static Optional<TacticalRoomLayout> requireLoaded(final TacticalRoomLayout layout, final String resource)
	{
		if(layout == null)
			throw new IllegalStateException("Cannot use unloaded layout " + resource);
		return Optional.of(layout);
	}
}
