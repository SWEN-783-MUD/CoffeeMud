package com.planet_ink.coffee_mud.Libraries;

import java.util.Optional;

import com.planet_ink.coffee_mud.Libraries.interfaces.TacticalRoomLibrary;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.core.CMFile;
import com.planet_ink.coffee_mud.core.Log;
import com.planet_ink.coffee_mud.core.Resources;
import com.planet_ink.coffee_mud.core.tactical.TacticalRoomLayout;

/** Associates the first authored guardroom with a configured room ID. */
public class CMTacticalRooms extends StdLibrary implements TacticalRoomLibrary
{
	private static final String GUARDROOM_RESOURCE = "tactical/guardroom.properties";
	private volatile TacticalRoomLayout guardroom;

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
		final CMFile file = new CMFile(Resources.makeFileResourceName(GUARDROOM_RESOURCE), null);
		try
		{
			if(!file.canRead())
				throw new IllegalArgumentException("Resource is missing or unreadable");
			guardroom = TacticalRoomLayout.parse(file.text().toString());
		}
		catch(final IllegalArgumentException error)
		{
			guardroom = null;
			Log.errOut(ID(), GUARDROOM_RESOURCE + ": " + error.getMessage());
		}
		return super.activate();
	}

	/** {@inheritDoc} */
	@Override
	public Optional<TacticalRoomLayout> layoutFor(final Room room)
	{
		final String guardroomId = System.getProperty("coffeemud.tacticalGuardroomId", "").trim();
		if(guardroomId.isEmpty() || !guardroomId.equalsIgnoreCase(room.roomID()))
			return Optional.empty();

		final TacticalRoomLayout layout = guardroom;
		if(layout == null)
			throw new IllegalStateException("Cannot use unloaded layout " + GUARDROOM_RESOURCE);
		return Optional.of(layout);
	}
}
