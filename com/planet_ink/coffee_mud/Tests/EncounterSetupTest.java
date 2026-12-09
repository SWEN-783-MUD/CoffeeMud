package com.planet_ink.coffee_mud.Tests;

import java.util.ArrayList;
import java.util.List;
import com.planet_ink.coffee_mud.Areas.interfaces.Area;
import com.planet_ink.coffee_mud.Combat.*;
import com.planet_ink.coffee_mud.Common.interfaces.CharStats;
import com.planet_ink.coffee_mud.Locales.StdRoom;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.Tests.PartyInviteCommandTest.TestPlayer;
import com.planet_ink.coffee_mud.core.CMClass;
import com.planet_ink.coffee_mud.core.Directions;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;

/** Deterministic production-manager deadline, admission and setup-provider fixtures. */
public class EncounterSetupTest extends StdTest
{
	@Override public String ID() { return "EncounterSetupTest"; }
	@Override public String[] getTestGroups() { return new String[] {"all","encounter","exec_integration"}; }
	@Override public String doTest(final MOB mob, final int flags, final String what, final List<String> commands)
	{
		try
		{
			run(false,false,false);
			run(true,false,false);
			run(false,true,false);
			run(false,false,true);
			run(true,false,true);
			runFourPlayers();
			return null;
		}
		catch(final Exception | AssertionError error) { return error.toString(); }
	}
	private static void check(final boolean value, final String reason)
	{
		if(!value) throw new AssertionError(reason);
	}
	private static final class SetupRoom extends StdRoom
	{
		long now;
		final List<Runnable> tasks=new ArrayList<Runnable>();
		final EncounterManager manager=new EncounterManager(this,() -> now,(task,delay) -> tasks.add(task), sides -> Math.min(10, sides))
		{
			@Override public boolean isEnabled() { return true; }
		};
		@Override public EncounterManager getEncounterManager() { return manager; }
	}
	private static void runFourPlayers() throws Exception
	{
		final Area area = CMClass.getAreaType("StdArea");
		final SetupRoom room = new SetupRoom();
		final Room west = CMClass.getLocale("StdRoom");
		final Room south = CMClass.getLocale("StdRoom");
		room.setArea(area);
		west.setArea(area);
		south.setArea(area);
		west.rawDoors()[Directions.EAST] = room;
		west.setRawExit(Directions.EAST, CMClass.getExit("Open"));
		room.rawDoors()[Directions.WEST] = west;
		room.setRawExit(Directions.WEST, CMClass.getExit("Open"));
		south.rawDoors()[Directions.NORTH] = room;
		south.setRawExit(Directions.NORTH, CMClass.getExit("Open"));
		room.rawDoors()[Directions.SOUTH] = south;
		room.setRawExit(Directions.SOUTH, CMClass.getExit("Open"));

		final MOB guard = CMClass.getMOB("StdMOB");
		room.bringMobHere(guard, false);
		room.setRoomID("FourPlayerSetupFixture#1");
		final String property = "coffeemud.tacticalGuardroomId";
		final String previous = System.setProperty(property, room.roomID());
		try(TestPlayer alice = new TestPlayer("SetupFourAlice", room);
			TestPlayer bob = new TestPlayer("SetupFourBob", west);
			TestPlayer carol = new TestPlayer("SetupFourCarol", south);
			TestPlayer dan = new TestPlayer("SetupFourDan", west))
		{
			alice.command("PARTY", "CREATE");
			for(final TestPlayer member : new TestPlayer[] {bob, carol, dan})
			{
				final String invite = PartyInviteCommandTest.sentId(alice.command("PARTY", "INVITE", member.getMob().Name()));
				member.command("PARTY", "ACCEPT", invite);
			}

			final CombatProfile.WeaponProfile weapon = new CombatProfile.WeaponProfile(5, 3, 1, 4, 0);
			room.manager.setCombatProfiles(mob ->
			{
				final int perception = mob == guard ? 0 : 4;
				final int dexterity = mob == carol.getMob() ? 18 : 12;
				return new CombatProfile(20, 14, 25, perception, 7, dexterity, weapon, false);
			});
			bob.command("EXPLORE", "AVOID NOTICE");
			check(room.manager.startEncounter(alice.getMob(), guard), "Four-player opening should start a join window");
			final GeneralEncounter encounter = (GeneralEncounter)room.manager.getEncounter();
			room.now = 1000;
			bob.command("EAST");
			carol.command("NORTH");
			dan.command("EAST");
			check(encounter.getParticipants().size() == 5 && encounter.getRound() == 0,
				"All four players must enroll before initiative runs");

			room.now = 15000;
			room.tasks.get(0).run();
			final List<EncounterParticipant> roster = encounter.getParticipants();
			check(roster.get(0).getMob() == alice.getMob() && roster.get(1).getMob() == guard
				&& roster.get(2).getMob() == bob.getMob() && roster.get(3).getMob() == carol.getMob(),
				"Initiative must preserve roster and target identities");
			check(encounter.positionOf(roster.get(2)).get().equals(GridCoordinate.parse("A2"))
				&& encounter.positionOf(roster.get(3)).get().equals(GridCoordinate.parse("C4"))
				&& encounter.positionOf(roster.get(4)).get().equals(GridCoordinate.parse("A3")),
				"Each arrival uses the starting tiles for their own entrance");

			for(final int index : new int[] {2, 3, 0, 4, 1})
			{
				check(encounter.getCurrentParticipant() == roster.get(index),
					"Initiative must use the roll, then Dexterity, then roster order");
				check(encounter.endTurn(roster.get(index)), "Each participant should advance the fixture");
			}
			check(encounter.getRound() == 2 && encounter.getCurrentParticipant() == roster.get(2),
				"The original initiative rolls should remain in effect in round two");
			room.manager.completeEncounter(encounter);
		}
		finally
		{
			if(previous == null)
				System.clearProperty(property);
			else
				System.setProperty(property, previous);
			guard.destroy();
			room.destroy();
			west.destroy();
			south.destroy();
			area.destroy();
		}
	}

	private static void run(final boolean late, final boolean blocked, final boolean tactical) throws Exception
	{
		final Area area=CMClass.getAreaType("StdArea");
		final SetupRoom room=new SetupRoom();
		final Room hall=CMClass.getLocale("StdRoom");
		room.setArea(area); hall.setArea(area);
		hall.rawDoors()[Directions.EAST]=room;
		hall.setRawExit(Directions.EAST,CMClass.getExit("Open"));
		room.rawDoors()[Directions.WEST]=hall;
		room.setRawExit(Directions.WEST,CMClass.getExit("Open"));
		final MOB guard=CMClass.getMOB("StdMOB");
		room.bringMobHere(guard,false);
		room.setRoomID("EncounterSetupFixture#1");
		final String property = "coffeemud.tacticalGuardroomId";
		final String previousLayout = tactical ? System.setProperty(property, room.roomID()) : null;
		try(TestPlayer alice=new TestPlayer("SetupAlice"+late,room);
			TestPlayer bob=new TestPlayer("SetupBob"+late,hall))
		{
			alice.command("PARTY","CREATE");
			final String invite=PartyInviteCommandTest.sentId(alice.command("PARTY","INVITE",bob.getMob().Name()));
			bob.command("PARTY","ACCEPT",invite);
			final boolean testStealth = !late && !blocked && !tactical;
			if(testStealth)
			{
				bob.getMob().baseCharStats().setStat(CharStats.STAT_DEXTERITY, 24);
				bob.getMob().recoverCharStats();
				bob.command("EXPLORE", "AVOID NOTICE");
			}
			if(blocked)
				room.manager.setSetupFinalizer(current -> new EncounterSetup.Result(EncounterSetup.Status.BLOCKED,"Fixture missing provider"));
			check(room.manager.startEncounter(alice.getMob(),guard),"Opening should register setup");
			final GeneralEncounter encounter=(GeneralEncounter)room.manager.getEncounter();
			check(room.manager.getSetupStatus()==EncounterSetup.Status.JOINING,"Adjacent teammate should get a window");
			check(room.tasks.size()==1,"Opening should schedule exactly one deadline");
			check(!room.manager.startEncounter(alice.getMob(),guard) && room.tasks.size()==1,"Repeated opening must not extend window");
			check(!room.manager.finishSetup(encounter),"Cannot finish before deadline");
			alice.command("WEST");
			check(alice.getMob().location()==room,"Pending participants cannot leave");
			final List<EncounterParticipant> initialSnapshot=encounter.getParticipants();
			room.now=late?15000L:14999L;
			bob.command("EAST");
			check(encounter.getParticipants().size()==(late?2:3),"Admission must use strict deadline even before callback");
			check(initialSnapshot.size()==2,"Published initial snapshot must remain immutable after enrollment");
			final List<EncounterParticipant> snapshot=encounter.getParticipants();
			check(!encounter.tacticalLayout().isPresent(), "Setup should leave placement uncommitted while admission is open");
			room.now=15000L;
			room.tasks.get(0).run();
			if(blocked)
			{
				check(room.manager.getSetupStatus()==EncounterSetup.Status.BLOCKED && encounter.getRound()==0,"An explicit missing provider must still block activation");
				room.manager.setSetupFinalizer(current -> new EncounterSetup.Result(EncounterSetup.Status.READY, "Fixture ready"));
				check(room.manager.finishSetup(encounter),"Ready provider should unblock setup");
			}
			check(room.manager.getSetupStatus()==EncounterSetup.Status.READY && encounter.getState()==GeneralEncounter.State.ACTIVE
				&& encounter.getRound()==1,"A ready setup should activate round one at the deadline");
			final EncounterParticipant expectedFirst = snapshot.get(testStealth ? 2 : 0);
			check(encounter.getCurrentParticipant()==expectedFirst
				&& encounter.getCurrentParticipant().getActionsRemaining()==3,"Initiative should start the highest roll, with exact ties retaining enrollment order");
			check(alice.output().contains("Initiative (Perception)"),"The opener should see their initiative breakdown");
			if(testStealth)
				check(bob.output().contains("Initiative (Stealth): 10 + (7) = 17"),"An arriving teammate should roll Stealth");
			check(!room.manager.finishSetup(encounter),"Repeated finalization must not grant another turn");
			check(snapshot.size()==encounter.getParticipants().size(),"Finalization must preserve enrollment");
			check(!encounter.addPendingParticipant(new EncounterParticipant(bob.getMob())),"Active encounters reject late admission");
			check(encounter.tacticalLayout().isPresent() == tactical, "The default finalizer should use a board only for configured rooms");
			if(tactical)
			{
				check(encounter.positionOf(snapshot.get(0)).get().equals(GridCoordinate.parse("B2")),
					"The opener with an unknown entrance should use the fallback tile");
				check(encounter.positionOf(snapshot.get(1)).get().equals(GridCoordinate.parse("E2")),
					"The guard should use the first NPC tile");
				if(!late)
					check(encounter.positionOf(snapshot.get(2)).get().equals(GridCoordinate.parse("A2")),
						"The admitted teammate should get the first west entrance tile");
			}
			room.tasks.get(0).run();
			check(encounter.spendActions(encounter.getCurrentParticipant(),1),"Active combat should accept resource usage");
			room.tasks.get(0).run();
			check(encounter.getRound()==1 && encounter.getCurrentParticipant().getActionsRemaining()==2,
				"Duplicate callback must not restart combat or refill actions");
			room.manager.completeEncounter(encounter);
			room.manager.setSetupFinalizer(current -> new EncounterSetup.Result(EncounterSetup.Status.BLOCKED,"Fixture blocker"));
			check(room.manager.startEncounter(alice.getMob(),guard),"Room can host another setup");
			final GeneralEncounter next=(GeneralEncounter)room.manager.getEncounter();
			// With everyone present, the window is skipped; an explicit blocker permits cancellation.
			check(room.manager.getSetupStatus()==EncounterSetup.Status.BLOCKED,"All present skips the joining countdown");
			check(room.manager.cancelSetup(next),"Pending setup can be cancelled");
			room.tasks.get(0).run();
			check(room.manager.getEncounter()==null,"Stale callback cannot reclaim cancelled encounter");
			room.manager.setSetupFinalizer(current -> new EncounterSetup.Result(EncounterSetup.Status.READY, "Fixture ready"));
			check(room.manager.startEncounter(alice.getMob(),guard),"Default setup should reopen after cancellation");
			final GeneralEncounter immediate=(GeneralEncounter)room.manager.getEncounter();
			check(immediate.getState()==GeneralEncounter.State.ACTIVE && immediate.getRound()==1,
				"All-present encounters should activate immediately");
			check(room.manager.completeEncounter(immediate),"Immediate encounter should clean up normally");
		}
		finally
		{
			if(tactical)
			{
				if(previousLayout == null)
					System.clearProperty(property);
				else
					System.setProperty(property, previousLayout);
			}
			guard.destroy();
			room.destroy();
			hall.destroy();
			area.destroy();
		}
	}
}
