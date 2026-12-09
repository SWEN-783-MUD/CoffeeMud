package com.planet_ink.coffee_mud.Tests;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import com.planet_ink.coffee_mud.Areas.interfaces.Area;
import com.planet_ink.coffee_mud.Combat.*;
import com.planet_ink.coffee_mud.Locales.StdRoom;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.Tests.PartyInviteCommandTest.TestPlayer;
import com.planet_ink.coffee_mud.core.CMClass;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.Directions;
import com.planet_ink.coffee_mud.core.party.PartyTravel.Completed;
import com.planet_ink.coffee_mud.core.party.ExplorationContext.Activity;

/** Deterministic rescue deadlines and real party travel, without sleeping or native death. */
public class EncounterRescueTest extends StdTest
{
	/** @return fixture identifier */
	@Override public String ID() { return "EncounterRescueTest"; }
	/** @return feature and execution groups */
	@Override public String[] getTestGroups() { return new String[] {"all","encounter","exec_integration"}; }

	/**
	 * Runs successful/repeated rescue, expiry and strict admission boundary cases.
	 * @param mob host runner actor
	 * @param flags engine flags
	 * @param what test selector
	 * @param commands harness arguments
	 * @return null on success, otherwise a behavioral failure description
	 */
	@Override public String doTest(final MOB mob, final int flags, final String what, final List<String> commands)
	{
		try
		{
			successAndSecondRescue();
			expiration();
			deadlineArrival();
			blockedExpiry();
			staleArrival();
			return null;
		}
		catch(final Exception | AssertionError error) { return error.toString(); }
	}

	/** Verifies normal travel rescue, preserved KO/order, and independent later windows. */
	private static void successAndSecondRescue()
	{
		try(Fixture f=new Fixture())
		{
			f.openWindow();
			final Runnable oldTimer=f.room.tasks.get(1);
			final List<EncounterParticipant> oldRoster=f.encounter.getParticipants();
			final int pausedRound=f.encounter.getRound();
			check(!f.owner.resumeEncounter(f.encounter),"Managed rescue cannot be bypassed by plain resume");
			f.room.now=14999L;
			f.carol.command("EXPLORE","AVOID","NOTICE");
			check(f.carol.command("EAST").contains("Rescue succeeded"),"A current pre-deadline arrival should rescue through normal travel");
			final Completed accepted=f.room.lastBatch;
			check(f.encounter.getState()==GeneralEncounter.State.ACTIVE && f.encounter.getRound()==pausedRound+1
				&& f.encounter.getParticipants().size()==3 && oldRoster.size()==2,"Rescue must publish membership and start one new round");
			check(f.encounter.getParticipants().get(0)==f.enemy && f.encounter.getParticipants().get(1)==f.player,
				"Existing initiative order/wrappers must be preserved");
			check(f.encounter.getParticipants().get(2).getApproach().activity==Activity.AVOID_NOTICE,
				"Rescue must capture the accepted arrival's approach");
			check(f.alice.getMob().curState().getHitPoints()==0 && EncounterHealth.isKnockedOut(f.alice.getMob()),
				"Rescue must not revive already downed players");
			f.owner.onPartyTravelCompleted(accepted);
			check(f.encounter.getParticipants().size()==3 && f.encounter.getRound()==pausedRound+1,
				"Duplicate arrival must not enroll twice or advance again");
			final int secondWipe=EncounterNpcTurnTest.finishNpcTurn(f.room.tasks,2,f.encounter);
			final EncounterParticipant rescuer=f.encounter.getParticipants().get(2);
			check(f.encounter.getCurrentParticipant()==rescuer && rescuer.getActionsRemaining()==3
				&& f.carol.getMob().curState().getHitPoints()==8,"Rescuer must get a normal turn in preserved order");
			f.room.now=15000L;
			oldTimer.run();
			check(f.encounter.getState()==GeneralEncounter.State.ACTIVE && f.carol.getMob().curState().getHitPoints()==8,
				"Old deadline cannot defeat a successfully rescued encounter");
			f.dave.command("EAST");
			check(f.encounter.getParticipants().size()==3,"Ordinary late joining must remain disabled after rescue");
			f.dave.command("WEST");
			f.carol.command("ENDTURN");
			f.carol.getMob().curState().setHitPoints(1);
			f.room.tasks.get(secondWipe).run(); // Party goes down again, with Dave still outside.
			check(f.encounter.getState()==GeneralEncounter.State.AWAITING_RESCUE && f.room.tasks.size()==secondWipe+2,
				"A later wipe should open one new rescue window for remaining outsiders");
			oldTimer.run();
			check(f.encounter.getState()==GeneralEncounter.State.AWAITING_RESCUE,"Old window must not expire a later one");
			final int secondRound=f.encounter.getRound();
			f.room.now=29999L;
			f.dave.command("EAST");
			check(f.encounter.getState()==GeneralEncounter.State.ACTIVE && f.encounter.getRound()==secondRound+1
				&& f.encounter.getParticipants().size()==4 && f.carol.getMob().curState().getHitPoints()==0,
				"Second rescue should admit a new participant without reviving old ones");
		}
	}

	/** Verifies fixed deadlines, early scheduling and exactly-once defeat despite eligible outsiders. */
	private static void expiration()
	{
		try(Fixture f=new Fixture())
		{
			f.openWindow();
			f.room.now=5000L;
			f.room.tasks.get(1).run();
			check(f.room.delays.get(2).longValue()==10000L,"Early callback must retain the original deadline");
			f.room.now=15000L;
			f.room.tasks.get(2).run();
			check(f.encounter.getState()==GeneralEncounter.State.COMPLETED && f.owner.getEncounter()==null
				&& f.alice.getMob().location()==f.entrance && f.alice.getMob().curState().getHitPoints()==1,
				"Deadline must resolve defeat even while outside teammates remain eligible");
			check(f.carol.getMob().location()==f.hall && f.carol.getMob().curState().getHitPoints()==10,
				"Expired rescue must not move/heal outsiders");
			f.rat.curState().setHitPoints(5);
			f.room.tasks.get(1).run(); f.room.tasks.get(2).run();
			check(f.rat.curState().getHitPoints()==5,"Duplicate deadlines must not repeat enemy reset");
		}
	}

	/** Verifies an arrival exactly at cutoff cannot win a race against a delayed timer. */
	private static void deadlineArrival()
	{
		try(Fixture f=new Fixture())
		{
			f.openWindow();
			f.room.now=15000L;
			f.carol.command("EAST");
			check(f.encounter.getState()==GeneralEncounter.State.COMPLETED && f.encounter.getParticipants().size()==2
				&& f.carol.getMob().location()==f.room && f.carol.getMob().curState().getHitPoints()==10,
				"At-deadline outsider must not enroll or be included in defeat recovery");
			f.room.tasks.get(1).run();
			check(f.alice.getMob().curState().getHitPoints()==1,"Late timer must not repeat the committed defeat");
		}
	}

	/** Verifies failed defeat recovery never reopens an expired admission window. */
	private static void blockedExpiry()
	{
		try(Fixture f=new Fixture())
		{
			f.openWindow();
			f.room.destination=null;
			f.room.now=15000L; f.room.tasks.get(1).run();
			check(f.encounter.getState()==GeneralEncounter.State.AWAITING_RESCUE
				&& f.alice.getMob().curState().getHitPoints()==0,"Invalid entrance must leave expiry paused without healing");
			f.room.now=15001L; f.carol.command("EAST");
			check(f.encounter.getParticipants().size()==2,"Late rescuer must not undo an expired blocked defeat");
			f.room.destination=f.entrance; f.owner.continueTurns(f.encounter);
			check(f.encounter.getState()==GeneralEncounter.State.COMPLETED && f.carol.getMob().location()==f.room,
				"Fixing the entrance must retry defeat rather than admit late arrivals");
		}
	}

	/** Verifies an arrival report cannot enroll a player who has since left the room. */
	private static void staleArrival()
	{
		try(Fixture f=new Fixture())
		{
			f.openWindow();
			f.room.holdReports=true;
			f.carol.command("EAST");
			final Completed stale=f.room.lastBatch;
			f.carol.command("WEST");
			f.room.holdReports=false;
			f.owner.onPartyTravelCompleted(stale);
			check(f.encounter.getState()==GeneralEncounter.State.AWAITING_RESCUE
				&& f.encounter.getParticipants().size()==2,"Stale placement must not rescue or enroll a departed player");
			f.carol.command("EAST");
			check(f.encounter.getState()==GeneralEncounter.State.ACTIVE && f.encounter.getParticipants().size()==3,
				"A fresh valid arrival should remain eligible after a stale report was rejected");
		}
	}

	/** Injects monotonic time and captures scheduler calls/travel reports for boundary tests. */
	private static final class RescueRoom extends StdRoom
	{
		long now;
		Room destination;
		Completed lastBatch;
		boolean holdReports;
		final List<Runnable> tasks=new ArrayList<Runnable>();
		final List<Long> delays=new ArrayList<Long>();
		final EncounterManager owner=new EncounterManager(this,() -> now,(task,delay) -> { tasks.add(task); delays.add(delay); }, sides -> sides == 20 ? 19 : 1)
		{
			/** @return deterministic world-entrance stand-in */
			@Override protected Room getDefeatEntrance() { return destination; }
			/** @param batch completed real movement, saved for duplicate delivery tests */
			@Override public void onPartyTravelCompleted(final Completed batch)
			{
				lastBatch=batch;
				if(!holdReports)
					super.onPartyTravelCompleted(batch);
			}
		};
		/** @return isolated owner */
		@Override public EncounterManager getEncounterManager() { return owner; }
	}

	/** Three real party members and a rat, with two prospective rescuers outside. */
	private static final class Fixture implements AutoCloseable
	{
		final Area area=CMClass.getAreaType("StdArea");
		final RescueRoom room=new RescueRoom();
		final Room hall=CMClass.getLocale("StdRoom");
		final Room entrance=CMClass.getLocale("StdRoom");
		final MOB rat=CMClass.getMOB("Rat");
		final TestPlayer alice;
		final TestPlayer carol;
		final TestPlayer dave;
		final EncounterParticipant enemy=new EncounterParticipant(rat);
		final EncounterParticipant player;
		final EncounterManager owner=room.getEncounterManager();
		final GeneralEncounter encounter;

		/** Creates an NPC-first encounter whose first hit opens the rescue opportunity. */
		Fixture()
		{
			final String suffix=UUID.randomUUID().toString().substring(0,8);
			area.setName("Rescue"+suffix); room.setArea(area); hall.setArea(area); entrance.setArea(area);
			room.setRoomID(area.Name()+"#1"); hall.setRoomID(area.Name()+"#0"); entrance.setRoomID(area.Name()+"#2");
			hall.rawDoors()[Directions.EAST]=room; hall.setRawExit(Directions.EAST,CMClass.getExit("Open"));
			room.rawDoors()[Directions.WEST]=hall; room.setRawExit(Directions.WEST,CMClass.getExit("Open"));
			room.destination=entrance;
			room.bringMobHere(rat,false); rat.baseState().setHitPoints(20); rat.recoverMaxState(); rat.curState().setHitPoints(20);
			alice=new TestPlayer("RescueAlice"+suffix,room);
			carol=new TestPlayer("RescueCarol"+suffix,hall);
			dave=new TestPlayer("RescueDave"+suffix,hall);
			alice.command("PARTY","CREATE"); join(alice,carol); join(alice,dave);
			alice.getMob().curState().setHitPoints(1);
			carol.getMob().curState().setHitPoints(10); dave.getMob().curState().setHitPoints(10);
			player=new EncounterParticipant(alice.getMob());
			encounter=new GeneralEncounter(Arrays.asList(enemy,player));
			check(owner.trySetEncounter(encounter) && owner.activateEncounter(encounter),"Fixture must schedule NPC first");
		}

		/** Opens and rechecks the same window, verifying no duplicated deadline or notification. */
		void openWindow()
		{
			room.tasks.get(0).run();
			check(encounter.getState()==GeneralEncounter.State.AWAITING_RESCUE && room.tasks.size()==2,
				"NPC knockout should pause and schedule one rescue deadline");
			check(carol.output().contains("rescue deadline in 15 seconds") && dave.output().contains("rescue deadline"),
				"Eligible outside teammates should receive a timed location notification");
			final String before=carol.output();
			owner.continueTurns(encounter); owner.continueTurns(encounter); room.tasks.get(0).run();
			check(room.tasks.size()==2 && before.equals(carol.output()),"Repeated checks/stale NPC work must not extend or renotify");
			check(alice.command("ENDTURN").contains("paused") && alice.getMob().curState().getHitPoints()==0,
				"Ordinary actions must stay paused and KO must not recover during rescue");
		}

		/** Invalidates ownership before actor/room disposal. */
		@Override public void close()
		{
			if(owner.getEncounter()!=null) owner.clearEncounter(owner.getEncounter());
			alice.close(); carol.close(); dave.close(); rat.destroy();
			room.destroy(); hall.destroy(); entrance.destroy(); area.destroy();
		}
	}

	/**
	 * Joins through the real party command path.
	 * @param leader party creator
	 * @param member prospective rescuer
	 */
	private static void join(final TestPlayer leader, final TestPlayer member)
	{
		final String invite=PartyInviteCommandTest.sentId(leader.command("PARTY","INVITE",member.getMob().Name()));
		check(member.command("PARTY","ACCEPT",invite).contains("You joined"),"Rescuer should join the party");
	}

	/**
	 * @param condition expected invariant
	 * @param message failure description
	 */
	private static void check(final boolean condition, final String message)
	{
		if(!condition) throw new AssertionError(message);
	}
}
