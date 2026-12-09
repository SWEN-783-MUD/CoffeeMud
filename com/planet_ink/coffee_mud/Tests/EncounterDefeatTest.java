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
import com.planet_ink.coffee_mud.core.party.ExplorationContext.Activity;

/** Exercises real NPC-caused defeat, scoped reset, destination validation and rescue deferral. */
public class EncounterDefeatTest extends StdTest
{
	/** @return fixture identifier */
	@Override public String ID() { return "EncounterDefeatTest"; }
	/** @return feature and execution groups */
	@Override public String[] getTestGroups() { return new String[] {"all","encounter","exec_integration"}; }

	/**
	 * Runs isolated defeat commits and retry/pause boundary cases.
	 * @param mob host runner actor
	 * @param flags engine flags
	 * @param what test selector
	 * @param commands harness arguments
	 * @return null on success, otherwise a failure description
	 */
	@Override public String doTest(final MOB mob, final int flags, final String what, final List<String> commands)
	{
		try
		{
			automaticDefeat();
			missingEntrance();
			outsideRescuer();
			rescuerDuringValidation();
			return null;
		}
		catch(final Exception | AssertionError error) { return error.toString(); }
	}

	/** Verifies full-HP restoration of exactly the encounter roster and one-time recovery. */
	private static void automaticDefeat()
	{
		try(Fixture f=new Fixture(false))
		{
			check(!f.owner.finishDefeat(f.encounter),"Standing players cannot trigger defeat");
			final Runnable old=f.room.tasks.get(0);
			EncounterNpcTurnTest.finishNpcTurn(f.room.tasks,0,f.encounter);
			f.checkDefeat();
			f.alice.getMob().curState().setHitPoints(4);
			f.enemyOne.curState().setHitPoints(3);
			check(!f.owner.finishDefeat(f.encounter),"Duplicate defeat must be rejected");
			f.owner.continueTurns(f.encounter); old.run();
			check(f.alice.getMob().curState().getHitPoints()==4 && f.enemyOne.curState().getHitPoints()==3,
				"Old outcome/callback must not repeat recovery or reset");
			f.room.bringMobHere(f.alice.getMob(),false);
			final GeneralEncounter next=new GeneralEncounter(Arrays.asList(new EncounterParticipant(f.alice.getMob()),new EncounterParticipant(f.enemyOne)));
			check(f.owner.trySetEncounter(next) && f.owner.activateEncounter(next),"Defeat must free the slot for a retry");
			old.run();
			check(f.alice.getMob().curState().getHitPoints()==4 && next.getRound()==1,
				"Defeated encounter callback cannot act in a replacement fight");
		}
	}

	/** Verifies no partial healing/reset/relocation before a missing destination is fixed. */
	private static void missingEntrance()
	{
		try(Fixture f=new Fixture(false))
		{
			f.room.destination=null;
			EncounterNpcTurnTest.finishNpcTurn(f.room.tasks,0,f.encounter);
			check(f.encounter.getState()==GeneralEncounter.State.AWAITING_RESCUE && f.owner.getEncounter()==f.encounter,
				"Missing entrance must retain a paused owned encounter");
			check(f.alice.getMob().curState().getHitPoints()==0 && f.alice.getMob().location()==f.room
				&& f.enemyOne.curState().getHitPoints()==2 && f.enemyTwo.curState().getHitPoints()==0
				&& f.enemyTwo.location()==f.hall,"Invalid destination must not partially recover players or reset enemies");
			f.room.destination=f.entrance;
			f.owner.continueTurns(f.encounter);
			f.checkDefeat();
		}
	}

	/** Verifies conscious outside teammates defer defeat, without pretending rescue is implemented. */
	private static void outsideRescuer()
	{
		try(Fixture f=new Fixture(true))
		{
			EncounterNpcTurnTest.finishNpcTurn(f.room.tasks,0,f.encounter);
			check(f.encounter.getState()==GeneralEncounter.State.AWAITING_RESCUE
				&& f.alice.getMob().curState().getHitPoints()==0 && f.carol.getMob().location()==f.hall,
				"Eligible outside teammate must retain the rescue pause without healing/moving anyone");
			check(!f.owner.finishDefeat(f.encounter),"Defeat cannot bypass an eligible rescuer");
			f.farRoom.bringMobHere(f.carol.getMob(),false);
			f.expectedTasks=3; // The rescue deadline remains queued but becomes stale on defeat.
			f.owner.continueTurns(f.encounter);
			f.checkDefeat();
		}
	}

	/** Simulates a teammate becoming eligible between the precheck and locked commit. */
	private static void rescuerDuringValidation()
	{
		try(Fixture f=new Fixture(false))
		{
			f.room.onResolveEntrance=() -> f.hall.bringMobHere(f.carol.getMob(),false);
			EncounterNpcTurnTest.finishNpcTurn(f.room.tasks,0,f.encounter);
			check(f.encounter.getState()==GeneralEncounter.State.AWAITING_RESCUE
				&& f.alice.getMob().curState().getHitPoints()==0 && f.carol.getMob().location()==f.hall
				&& f.enemyOne.curState().getHitPoints()==2 && f.enemyTwo.curState().getHitPoints()==0,
				"A rescuer becoming eligible during validation must prevent the recovery commit");
			f.farRoom.bringMobHere(f.carol.getMob(),false);
			f.expectedTasks=3; // The rescue deadline remains queued but becomes stale on defeat.
			f.owner.continueTurns(f.encounter);
			f.checkDefeat();
		}
	}

	/** Captures the engine scheduler and exposes a deterministic entrance-provider boundary. */
	private static final class DefeatRoom extends StdRoom
	{
		Room destination;
		Runnable onResolveEntrance=() -> { };
		final List<Runnable> tasks=new ArrayList<Runnable>();
		final EncounterManager owner=new EncounterManager(this,() -> 0L,(task,delay) -> tasks.add(task), sides -> sides == 20 ? 19 : 1)
		{
			/** @return test entrance, including null for a configuration failure */
			@Override protected Room getDefeatEntrance()
			{
				final Runnable hook=onResolveEntrance;
				onResolveEntrance=() -> { };
				hook.run();
				return destination;
			}
		};
		/** @return isolated owner */
		@Override public EncounterManager getEncounterManager() { return owner; }
	}

	/** Party, two enrolled enemies and a previously cleared enemy outside the reset scope. */
	private static final class Fixture implements AutoCloseable
	{
		final Area area=CMClass.getAreaType("StdArea");
		final Area elsewhere=CMClass.getAreaType("StdArea");
		final DefeatRoom room=new DefeatRoom();
		final Room entrance=CMClass.getLocale("StdRoom");
		final Room hall=CMClass.getLocale("StdRoom");
		final Room farRoom=CMClass.getLocale("StdRoom");
		final MOB enemyOne=CMClass.getMOB("Rat");
		final MOB enemyTwo=CMClass.getMOB("Rat");
		final MOB clearedEnemy=CMClass.getMOB("Rat");
		final TestPlayer alice;
		final TestPlayer bob;
		final TestPlayer carol;
		final EncounterManager owner=room.getEncounterManager();
		final GeneralEncounter encounter;
		final long partyId;
		int expectedTasks=2;

		/** @param rescuer whether Carol starts eligible in the same area */
		Fixture(final boolean rescuer)
		{
			final String suffix=UUID.randomUUID().toString().substring(0,8);
			area.setName("Defeat"+suffix); elsewhere.setName("Elsewhere"+suffix);
			room.setArea(area); entrance.setArea(area); hall.setArea(area); farRoom.setArea(elsewhere);
			room.setRoomID(area.Name()+"#1"); entrance.setRoomID(area.Name()+"#0"); hall.setRoomID(area.Name()+"#2");
			room.destination=entrance;
			room.setDescription("Authored rat mountain obstacles.");
			room.rawDoors()[Directions.NORTH]=hall;
			room.setRawExit(Directions.NORTH,CMClass.getExit("Open"));
			room.bringMobHere(enemyOne,false); room.bringMobHere(enemyTwo,false); hall.bringMobHere(clearedEnemy,false);
			enemyOne.baseState().setHitPoints(5); enemyOne.recoverMaxState(); enemyOne.curState().setHitPoints(2);
			enemyTwo.baseState().setHitPoints(7); enemyTwo.recoverMaxState(); enemyTwo.curState().setHitPoints(1);
			clearedEnemy.curState().setHitPoints(0); EncounterHealth.recordKnockout(clearedEnemy);
			alice=new TestPlayer("DefeatAlice"+suffix,room);
			bob=new TestPlayer("DefeatBob"+suffix,room);
			carol=new TestPlayer("Outside"+suffix,rescuer?hall:farRoom);
			alice.command("PARTY","CREATE");
			join(alice,bob); join(alice,carol);
			partyId=CMLib.parties().findParty(alice.getMob()).getId();
			alice.command("EXPLORE","AVOID","NOTICE");
			alice.getMob().curState().setHitPoints(1); bob.getMob().curState().setHitPoints(1); carol.getMob().curState().setHitPoints(2);
			encounter=new GeneralEncounter(Arrays.asList(new EncounterParticipant(enemyOne),
				new EncounterParticipant(alice.getMob()),new EncounterParticipant(bob.getMob()),new EncounterParticipant(enemyTwo)));
			check(owner.trySetEncounter(encounter),"Fixture should capture original enemy state");
			// Simulate an enemy defeated/displaced during this attempt, before the party goes down.
			hall.bringMobHere(enemyTwo,false); enemyTwo.curState().setHitPoints(0); EncounterHealth.recordKnockout(enemyTwo);
			check(owner.activateEncounter(encounter),"Fixture should schedule the first NPC");
		}

		/** Asserts one committed defeat leaves only the current encounter reset. */
		void checkDefeat()
		{
			check(encounter.getState()==GeneralEncounter.State.COMPLETED && owner.getEncounter()==null,"Defeat must complete and clear the room slot");
			check(alice.getMob().location()==entrance && bob.getMob().location()==entrance
				&& alice.getMob().curState().getHitPoints()==1 && bob.getMob().curState().getHitPoints()==1,
				"Only enrolled players must return to the shared entrance at one HP");
			check(!EncounterHealth.isKnockedOut(alice.getMob()) && !EncounterHealth.isKnockedOut(bob.getMob())
				&& !CMLib.flags().isSleeping(alice.getMob()),"Defeat must clear encounter unconsciousness");
			check(enemyOne.location()==room && enemyTwo.location()==room
				&& enemyOne.curState().getHitPoints()==5 && enemyTwo.curState().getHitPoints()==7
				&& !EncounterHealth.isKnockedOut(enemyTwo),"Both enrolled enemies must reset to original room and full captured HP");
			check(clearedEnemy.location()==hall && clearedEnemy.curState().getHitPoints()==0 && EncounterHealth.isKnockedOut(clearedEnemy),
				"Previously cleared enemies must remain defeated");
			check(carol.getMob().location()==farRoom && carol.getMob().curState().getHitPoints()==2,
				"Outside teammates must not be relocated or healed");
			check(CMLib.parties().findParty(alice.getMob()).getId()==partyId
				&& CMLib.parties().findParty(bob.getMob()).getId()==partyId,"Recovery must preserve the party");
			check(CMLib.parties().explorationContext(alice.getMob()).activity==Activity.NORMAL,
				"Defeat must reset enrolled exploration activities");
			check(room.description().equals("Authored rat mountain obstacles.") && room.getRoomInDir(Directions.NORTH)==hall,
				"Defeat must preserve authored terrain/exits");
			check(room.tasks.size()==expectedTasks,"Defeat must not schedule another NPC turn");
		}

		/** Clears ownership before disposing runtime actors and rooms. */
		@Override public void close()
		{
			if(owner.getEncounter()!=null) owner.clearEncounter(owner.getEncounter());
			alice.close(); bob.close(); carol.close();
			enemyOne.destroy(); enemyTwo.destroy(); clearedEnemy.destroy();
			room.destroy(); entrance.destroy(); hall.destroy(); farRoom.destroy(); area.destroy(); elsewhere.destroy();
		}
	}

	/**
	 * Adds a real online party member through the player command path.
	 * @param leader party leader
	 * @param member invited teammate
	 */
	private static void join(final TestPlayer leader, final TestPlayer member)
	{
		final String invite=PartyInviteCommandTest.sentId(leader.command("PARTY","INVITE",member.getMob().Name()));
		check(member.command("PARTY","ACCEPT",invite).contains("You joined"),"Fixture invite should be accepted");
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
