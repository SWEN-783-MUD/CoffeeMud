package com.planet_ink.coffee_mud.Libraries;

import java.io.IOException;
import java.io.StringReader;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

import com.planet_ink.coffee_mud.Combat.EncounterManager;
import com.planet_ink.coffee_mud.Libraries.interfaces.TacticalRoomLibrary;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.core.CMFile;
import com.planet_ink.coffee_mud.core.Log;
import com.planet_ink.coffee_mud.core.Resources;
import com.planet_ink.coffee_mud.core.tactical.TacticalRoomLayout;

/** Resolves authored room assignments and the enabled tactical area's default layout. */
public class CMTacticalRooms extends StdLibrary implements TacticalRoomLibrary
{
	private static final String GUARDROOM_RESOURCE = "tactical/guardroom.properties";
	private static final String DEFAULT_RESOURCE = "tactical/default-room.properties";

	private volatile Map<String, Optional<TacticalRoomLayout>> assignments = Collections.emptyMap();
	private volatile String failedAssignments;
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
		activateAssignments();
		return super.activate();
	}

	private void activateAssignments()
	{
		final String resource = System.getProperty("coffeemud.tacticalRoomAssignments", "").trim();
		failedAssignments = null;
		assignments = Collections.emptyMap();
		if(resource.isEmpty())
			return;

		final Properties configured = new Properties();
		try
		{
			configured.load(new StringReader(resourceText(resource)));
		}
		catch(final IllegalArgumentException | IOException error)
		{
			failedAssignments = resource;
			Log.errOut(ID(), resource + ": " + error.getMessage());
			return;
		}

		final Map<String, Optional<TacticalRoomLayout>> loaded = new HashMap<>();
		for(final String roomID : configured.stringPropertyNames())
		{
			final String layoutResource = configured.getProperty(roomID).trim();
			final TacticalRoomLayout layout = layoutResource.isEmpty() ? null : loadLayout(layoutResource);
			final String key = roomID.trim().toLowerCase(Locale.ROOT);
			if(loaded.putIfAbsent(key, Optional.ofNullable(layout)) != null)
			{
				loaded.put(key, Optional.empty());
				Log.errOut(ID(), "Multiple tactical layout assignments for " + roomID);
			}
			else
			if(layoutResource.isEmpty())
				Log.errOut(ID(), "Missing tactical layout resource for " + roomID);
		}
		assignments = Collections.unmodifiableMap(loaded);
	}

	private TacticalRoomLayout loadLayout(final String resource)
	{
		try
		{
			return TacticalRoomLayout.parse(resourceText(resource));
		}
		catch(final IllegalArgumentException error)
		{
			Log.errOut(ID(), resource + ": " + error.getMessage());
			return null;
		}
	}

	private static String resourceText(final String resource)
	{
		final CMFile file = new CMFile(Resources.makeFileResourceName(resource), null);
		if(!file.canRead())
			throw new IllegalArgumentException("Resource is missing or unreadable");
		return file.text().toString();
	}

	/** {@inheritDoc} */
	@Override
	public Optional<TacticalRoomLayout> layoutFor(final Room room)
	{
		final String guardroomId = System.getProperty("coffeemud.tacticalGuardroomId", "").trim();
		if(!guardroomId.isEmpty() && guardroomId.equalsIgnoreCase(room.roomID()))
			return requireLoaded(guardroom, GUARDROOM_RESOURCE);

		final EncounterManager manager = room.getEncounterManager();
		if((manager == null) || !manager.isEnabled())
			return Optional.empty();

		if(failedAssignments != null)
			throw new IllegalStateException("Cannot load room assignments " + failedAssignments);
		final Optional<TacticalRoomLayout> assigned = assignments.get(room.roomID().toLowerCase(Locale.ROOT));
		if(assigned != null)
			return requireLoaded(assigned.orElse(null), room.roomID());

		// A broken explicit assignment must not silently turn into a default board.
		return Boolean.getBoolean("coffeemud.tacticalDefaultLayouts")
			? requireLoaded(defaultLayout, DEFAULT_RESOURCE) : Optional.empty();
	}

	private static Optional<TacticalRoomLayout> requireLoaded(final TacticalRoomLayout layout, final String resource)
	{
		if(layout == null)
			throw new IllegalStateException("Cannot use unloaded layout " + resource);
		return Optional.of(layout);
	}
}
