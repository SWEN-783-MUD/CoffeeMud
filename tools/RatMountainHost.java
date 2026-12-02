import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

import com.planet_ink.coffee_mud.Common.interfaces.PlayerStats;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.application.MUD;
import com.planet_ink.coffee_mud.core.CMClass;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.CMStrings;
import com.planet_ink.coffee_mud.core.Log;
import com.planet_ink.coffee_mud.core.demo.RatMountain;
import com.planet_ink.coffee_mud.core.demo.RatMountainHero;

/** Starts a dedicated CoffeeMud demo and seeds its in-memory Rat Mountain run. */
public final class RatMountainHost
{
	/** @param args one path to the local account properties file */
	public static void main(final String[] args) throws Exception
	{
		if(args.length != 1)
			throw new IllegalArgumentException("Usage: RatMountainHost <accounts.properties>");
		final Properties credentials = new Properties();
		try(InputStream stream = Files.newInputStream(Paths.get(args[0])))
		{
			credentials.load(stream);
		}
		for(final RatMountainHero hero : RatMountainHero.values())
			if(credentials.getProperty(hero.login, "").trim().isEmpty())
				throw new IllegalArgumentException("Missing demo password for " + hero.login);

		System.setProperty("coffeemud.tacticalRoomAssignments", RatMountain.LAYOUT_ASSIGNMENTS);
		new Thread(new ThreadGroup("0-RatMountain"), () -> seedAndWait(credentials), "Rat Mountain demo").start();
		MUD.main(new String[] {"RatMountain", "BOOT=coffeemud.ini"});
	}

	private static void seedAndWait(final Properties credentials)
	{
		try
		{
			while(CMLib.hosts().isEmpty() || !CMLib.hosts().get(0).isAcceptingConnections())
				Thread.sleep(100);

			final RatMountain run = new RatMountain();
			for(final RatMountainHero hero : RatMountainHero.values())
			{
				final MOB player = CMClass.getMOB("StdMOB");
				player.setName(CMStrings.capitalizeAndLower(hero.login));
				player.setPlayerStats((PlayerStats)CMClass.getCommon("DefaultPlayerStats"));
				player.playerStats().setPassword(credentials.getProperty(hero.login));
				player.baseCharStats().setMyRace(CMClass.getRace("Human"));
				player.baseCharStats().setCurrentClass(CMClass.getCharClass(hero.classID));
				player.baseCharStats().setCurrentClassLevel(1);
				player.basePhyStats().setLevel(1);
				player.recoverCharStats();
				player.recoverPhyStats();

				run.register(player, hero);
				CMLib.players().addPlayer(player);
				CMLib.database().DBCreateCharacter(player);
				if(CMLib.players().getPlayer(hero.login) != player || CMLib.database().DBUserSearch(hero.login) == null)
					throw new IllegalStateException("The demo login could not be registered for " + hero.login);
			}

			final Path shutdown = Paths.get("shutdown.flag");
			Files.createFile(Paths.get("ready.flag"));
			System.out.println("RAT_MOUNTAIN_READY");
			while(!Files.exists(shutdown))
				Thread.sleep(200);
			MUD.globalShutdown(null, true, null);
		}
		catch(final Exception error)
		{
			Log.errOut("RatMountainHost", error);
			System.exit(1);
		}
	}
}
