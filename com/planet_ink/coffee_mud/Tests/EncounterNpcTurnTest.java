package com.planet_ink.coffee_mud.Tests;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import com.planet_ink.coffee_mud.Areas.interfaces.Area;
import com.planet_ink.coffee_mud.Combat.*;
import com.planet_ink.coffee_mud.Common.interfaces.PhyStats;
import com.planet_ink.coffee_mud.Locales.StdRoom;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.Tests.PartyInviteCommandTest.TestPlayer;
import com.planet_ink.coffee_mud.core.CMClass;

/** Deterministic scheduled NPC turns through real player commands and shared actions. */
public class EncounterNpcTurnTest extends StdTest
{
	/** @return fixture identifier */
	@Override public String ID() { return "EncounterNpcTurnTest"; }
	/** @return feature and execution classifications */
	@Override public String[] getTestGroups() { return new String[] {"all","encounter","exec_integration"}; }

	/**
	 * Runs scheduling, fallback, stale callback and downed-participant scenarios.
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
			fullRounds();
			fallbacks();
			staleCallbacks();
			downedParticipants();
			return null;
		}
		catch(final Exception | AssertionError error) { return error.toString(); }
	}

	/** Verifies three actions per NPC, sequential NPC turns and one-use scheduled work. */
	private static void fullRounds()
	{
		try(Fixture f=new Fixture(false))
		{
			f.alice.command("ENDTURN");
			check(f.room.tasks.size()==1,"Player End Turn should schedule one NPC turn");
			f.manager.continueTurns(f.encounter);
			check(f.room.tasks.size()==1,"Repeated scheduling must not duplicate a turn");
			check(f.room.delays.get(0)==750L,"Opening NPC action should wait for the turn delay");
			final Runnable first=f.room.tasks.get(0);
			first.run();
			check(f.alice.getMob().curState().getHitPoints()==19 && f.one.getAttackCount()==1
				&& f.one.getActionsRemaining()==2 && f.encounter.getCurrentParticipant()==f.one,
				"One callback should spend exactly one action and keep the NPC's turn open");
			check(f.room.tasks.size()==2 && f.room.delays.get(1)==500L,"Next action should wait for the action delay");
			first.run();
			check(f.alice.getMob().curState().getHitPoints()==19,"Duplicate callback must not repeat damage");
			final int second=finishNpcTurn(f.room.tasks,1,f.encounter);
			check(f.alice.getMob().curState().getHitPoints()==17 && f.one.getAttackCount()==3
				&& f.one.getActionsRemaining()==0 && f.encounter.getCurrentParticipant()==f.two
				&& f.room.tasks.size()==second+1 && f.room.delays.get(second)==750L,
				"The next NPC should get its own turn delay after the first spends all three actions");
			final int nextRound=finishNpcTurn(f.room.tasks,second,f.encounter);
			check(f.alice.getMob().curState().getHitPoints()==14 && f.encounter.getRound()==2
				&& f.encounter.getCurrentParticipant()==f.player && f.player.getActionsRemaining()==3
				&& f.room.tasks.size()==nextRound,
				"Consecutive NPC turns should return control immediately to the player next round");
			check(!f.npcOne.isInCombat() && !f.alice.getMob().isInCombat(),"AI must not enter native combat");
			check(!new StrikeAction(f.npcTwo).validate(f.encounter,f.one).isValid(),"NPCs must not attack their own side");
			f.alice.command("ENDTURN");
			first.run();
			check(f.alice.getMob().curState().getHitPoints()==14,"Previous-round callback must not act in a later turn");
			f.room.tasks.get(nextRound).run();
			check(f.alice.getMob().curState().getHitPoints()==13,"New-round NPC callback should act normally");
			f.manager.completeEncounter(f.encounter);
			f.room.tasks.get(nextRound+1).run();
			check(f.alice.getMob().curState().getHitPoints()==13,"Completed encounters reject queued NPC actions");
		}
	}

	/** Verifies no-target and unable-to-act fallbacks cannot strand the NPC turn. */
	private static void fallbacks()
	{
		try(Fixture f=new Fixture(true))
		{
			f.alice.getMob().basePhyStats().setDisposition(PhyStats.IS_INVISIBLE);
			f.alice.getMob().recoverPhyStats();
			f.room.tasks.get(0).run();
			check(f.one.getAttackCount()==0 && f.encounter.getCurrentParticipant()==f.player,
				"NPC with no visible legal target must end its turn without damage");
			f.alice.getMob().basePhyStats().setDisposition(0);
			f.alice.getMob().recoverPhyStats();
			f.npcOne.basePhyStats().setDisposition(PhyStats.IS_SLEEPING);
			f.npcOne.recoverPhyStats();
			f.alice.command("ENDTURN");
			final int sleeping=finishNpcTurn(f.room.tasks,1,f.encounter);
			f.room.tasks.get(sleeping).run();
			check(f.encounter.getCurrentParticipant()==f.player && f.one.getAttackCount()==0,
				"Unable NPC must be skipped when voluntary End Turn is unavailable");
		}
	}

	/** Verifies pause/resume and slot replacement invalidate captured callback identity. */
	private static void staleCallbacks()
	{
		try(Fixture f=new Fixture(true))
		{
			f.room.tasks.get(0).run();
			final Runnable old=f.room.tasks.get(1);
			check(f.manager.awaitRescue(f.encounter),"Fixture should pause");
			old.run();
			check(f.alice.getMob().curState().getHitPoints()==19,"Paused callback must be inert");
			check(f.manager.resumeEncounter(f.encounter) && f.room.tasks.size()==3,"Resume should issue a new ticket");
			old.run();
			check(f.alice.getMob().curState().getHitPoints()==19,"Pre-pause ticket must stay stale after resume");
			final int nextTurn=finishNpcTurn(f.room.tasks,2,f.encounter);
			check(f.alice.getMob().curState().getHitPoints()==17,"Resume should spend only the two remaining actions");
			f.alice.command("ENDTURN"); // Second NPC now queued.
			final Runnable displaced=f.room.tasks.get(nextTurn);
			check(f.manager.clearEncounter(f.encounter),"Old slot should clear");
			final GeneralEncounter replacement=new GeneralEncounter(Arrays.asList(f.player,f.two));
			check(f.manager.trySetEncounter(replacement) && f.manager.activateEncounter(replacement),"Replacement should activate");
			displaced.run();
			check(f.alice.getMob().curState().getHitPoints()==17 && replacement.getCurrentParticipant()==f.player,
				"Old owner callback cannot control a replacement encounter");
		}
	}

	/** Verifies defeated NPC skipping and bounded handling of an entirely downed party. */
	private static void downedParticipants()
	{
		try(Fixture f=new Fixture(false))
		{
			f.npcOne.curState().setHitPoints(0);
			f.alice.command("ENDTURN");
			check(f.encounter.getCurrentParticipant()==f.two && f.one.getActionsRemaining()==0
				&& f.room.tasks.size()==1,"Zero-HP NPC must be skipped rather than scheduled");
			finishNpcTurn(f.room.tasks,0,f.encounter);
			check(f.alice.getMob().curState().getHitPoints()==17,"Only the standing NPC should deal damage");
		}
		try(Fixture f=new Fixture(true))
		{
			f.npcOne.curState().setHitPoints(0);
			f.room.tasks.get(0).run();
			check(f.one.getAttackCount()==0 && f.encounter.getCurrentParticipant()==f.player
				&& f.alice.getMob().curState().getHitPoints()==20,
				"NPC downed after scheduling must not execute a Strike");
		}
		try(Fixture f=new Fixture(true))
		{
			f.alice.getMob().curState().setHitPoints(1);
			f.room.tasks.get(0).run();
			check(f.alice.getMob().curState().getHitPoints()==1
				&& f.encounter.getState()==GeneralEncounter.State.COMPLETED && f.manager.getEncounter()==null && f.room.tasks.size()==1,
				"All players down without a rescuer must resolve defeat without NPC-only round loops");
		}
	}

	/** Runs the captured callbacks for one NPC turn and returns the next unread index. */
	static int finishNpcTurn(final List<Runnable> tasks, int next, final GeneralEncounter encounter)
	{
		final EncounterParticipant actor=encounter.getCurrentParticipant();
		final int round=encounter.getRound();
		check(actor!=null && actor.getMob().isMonster(),"Expected a scheduled NPC turn");
		for(int remaining=actor.getActionsRemaining();remaining>0;remaining--)
		{
			tasks.get(next++).run();
			if(encounter.getCurrentParticipant()!=actor || encounter.getRound()!=round)
				return next;
		}
		throw new AssertionError("NPC turn did not finish within its action budget");
	}

	/** Room fixture captures engine callbacks for deterministic execution without sleeps. */
	private static final class ScheduledRoom extends StdRoom
	{
		final List<Runnable> tasks=new ArrayList<Runnable>();
		final List<Long> delays=new ArrayList<Long>();
		private int attackRoll;
		private final int[] attackRolls = {11, 16, 20};
		final EncounterManager owner=new EncounterManager(this,() -> 0L,(task,delay) -> { tasks.add(task); delays.add(delay); },
			sides -> sides == 20 ? attackRolls[attackRoll++ % attackRolls.length] : 1);
		/** @return isolated owner using the captured scheduler */
		@Override public EncounterManager getEncounterManager() { return owner; }
	}

	/** Isolated real player and two rat participants with deterministic HP and ordering. */
	private static final class Fixture implements AutoCloseable
	{
		final Area area=CMClass.getAreaType("StdArea");
		final ScheduledRoom room=new ScheduledRoom();
		final MOB npcOne=CMClass.getMOB("Rat");
		final MOB npcTwo=CMClass.getMOB("Rat");
		final TestPlayer alice;
		final EncounterParticipant player;
		final EncounterParticipant one=new EncounterParticipant(npcOne);
		final EncounterParticipant two=new EncounterParticipant(npcTwo);
		final GeneralEncounter encounter;
		final EncounterManager manager=room.getEncounterManager();

		/** @param npcFirst whether the first NPC starts ahead of the player */
		Fixture(final boolean npcFirst)
		{
			room.setArea(area);
			room.basePhyStats().setDisposition(PhyStats.IS_LIGHTSOURCE);
			room.recoverPhyStats();
			room.bringMobHere(npcOne,false); room.bringMobHere(npcTwo,false);
			alice=new TestPlayer("NpcTarget"+UUID.randomUUID().toString().substring(0,8),room);
			alice.getMob().curState().setHitPoints(20);
			npcOne.curState().setHitPoints(20); npcTwo.curState().setHitPoints(20);
			player=new EncounterParticipant(alice.getMob());
			encounter=new GeneralEncounter(npcFirst?Arrays.asList(one,player,two):Arrays.asList(player,one,two));
			check(manager.trySetEncounter(encounter) && manager.activateEncounter(encounter),"Fixture must activate");
		}

		/** Disposes the slot before destroying actors so captured tasks cannot act later. */
		@Override public void close()
		{
			if(manager.getEncounter()!=null)
				manager.clearEncounter(manager.getEncounter());
			alice.close(); npcOne.destroy(); npcTwo.destroy(); room.destroy(); area.destroy();
		}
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
