package com.planet_ink.coffee_mud.Tests;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import com.planet_ink.coffee_mud.Areas.interfaces.Area;
import com.planet_ink.coffee_mud.Combat.*;
import com.planet_ink.coffee_mud.Common.interfaces.CMMsg;
import com.planet_ink.coffee_mud.Locales.StdRoom;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.Tests.PartyInviteCommandTest.TestPlayer;
import com.planet_ink.coffee_mud.core.CMClass;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.Directions;
import com.planet_ink.coffee_mud.core.party.ExplorationContext.Activity;

/** End-to-end NPC knockout, player victory recovery and safe return to exploration. */
public class EncounterVictoryTest extends StdTest
{
	/** @return fixture identifier */
	@Override public String ID() { return "EncounterVictoryTest"; }
	/** @return feature and execution classifications */
	@Override public String[] getTestGroups() { return new String[] {"all","encounter","exec_integration"}; }

	/**
	 * Exercises a rat knocking out one party member before another wins the fight.
	 * @param mob host runner actor
	 * @param flags engine flags
	 * @param what test selector
	 * @param commands harness arguments
	 * @return null on success, otherwise a failure description
	 */
	@Override public String doTest(final MOB mob, final int flags, final String what, final List<String> commands)
	{
		final Area area=CMClass.getAreaType("StdArea");
		final VictoryRoom room=new VictoryRoom();
		final Room hall=CMClass.getLocale("StdRoom");
		final MOB rat=CMClass.getMOB("Rat");
		final MOB nextRat=CMClass.getMOB("Rat");
		final String suffix=UUID.randomUUID().toString().substring(0,8);
		area.setName("Victory"+suffix); room.setArea(area); hall.setArea(area);
		room.setDescription("Authored rocky mountain trail.");
		room.setRoomID(area.Name()+"#0"); hall.setRoomID(area.Name()+"#1");
		room.rawDoors()[Directions.NORTH]=hall;
		room.setRawExit(Directions.NORTH,CMClass.getExit("Open"));
		hall.rawDoors()[Directions.SOUTH]=room;
		hall.setRawExit(Directions.SOUTH,CMClass.getExit("Open"));
		rat.setName("victory rat"); room.bringMobHere(rat,false);
		rat.baseState().setHitPoints(20); rat.recoverMaxState(); rat.curState().setHitPoints(1);
		try(TestPlayer alice=new TestPlayer("Downed"+suffix,room);
			TestPlayer bob=new TestPlayer("Winner"+suffix,room))
		{
			alice.getMob().baseState().setHitPoints(20); alice.getMob().recoverMaxState();
			bob.getMob().baseState().setHitPoints(20); bob.getMob().recoverMaxState();
			alice.getMob().curState().setHitPoints(1); bob.getMob().curState().setHitPoints(8);
			alice.command("PARTY","CREATE");
			final String invite=PartyInviteCommandTest.sentId(alice.command("PARTY","INVITE",bob.getMob().Name()));
			bob.command("PARTY","ACCEPT",invite);
			final long partyId=CMLib.parties().findParty(alice.getMob()).getId();
			alice.command("EXPLORE","AVOID","NOTICE");
			final EncounterParticipant downed=new EncounterParticipant(alice.getMob(),CMLib.parties().explorationContext(alice.getMob()));
			final EncounterParticipant winner=new EncounterParticipant(bob.getMob());
			final EncounterParticipant enemy=new EncounterParticipant(rat);
			final GeneralEncounter encounter=new GeneralEncounter(Arrays.asList(enemy,downed,winner));
			final EncounterManager owner=room.getEncounterManager();
			check(owner.trySetEncounter(encounter) && owner.activateEncounter(encounter),"Fixture must activate NPC first");
			final Runnable oldNpc=room.tasks.get(0);
			EncounterNpcTurnTest.finishNpcTurn(room.tasks,0,encounter);
			check(EncounterHealth.isKnockedOut(alice.getMob()) && alice.getMob().curState().getHitPoints()==0
				&& CMLib.flags().isSleeping(alice.getMob()) && !alice.getMob().amDead(),"Zero HP must create unconsciousness without native death");
			check(encounter.getCurrentParticipant()==winner && bob.getMob().curState().getHitPoints()==7,
				"NPC should retarget after knockout and downed player's turn must be skipped");
			alice.command("NORTH"); alice.command("WAKE"); alice.command("STAND");
			alice.command("STRIKE","victory rat");
			check(alice.getMob().location()==room && EncounterHealth.isKnockedOut(alice.getMob())
				&& downed.getActionsRemaining()==0 && rat.curState().getHitPoints()==1,"KO must block movement, waking and actions");
			check(!alice.command("HELP").isEmpty(),"KO must preserve access to informational commands");
			CMLib.combat().recoverTick(alice.getMob(),alice.getMob().curState());
			CMLib.combat().recoverTick(bob.getMob(),bob.getMob().curState());
			CMLib.combat().recoverTick(rat,rat.curState());
			check(alice.getMob().curState().getHitPoints()==0 && bob.getMob().curState().getHitPoints()==7
				&& rat.curState().getHitPoints()==1,"Native resting must not heal encounter participants");
			final CMMsg death=CMClass.getMsg(alice.getMob(),null,null,CMMsg.MSG_DEATH,null);
			check(!alice.getMob().fetchEffect(EncounterHealth.KNOCKOUT_EFFECT).okMessage(alice.getMob(),death),
				"Native death must not replace encounter knockout");
			final String victory=bob.command("STRIKE","victory rat");
			check(victory.contains("Victory!") && encounter.getState()==GeneralEncounter.State.COMPLETED
				&& owner.getEncounter()==null && encounter.getCurrentParticipant()==null,"Last hostile must trigger one automatic victory");
			check(alice.getMob().curState().getHitPoints()==1 && !EncounterHealth.isKnockedOut(alice.getMob())
				&& !CMLib.flags().isSleeping(alice.getMob()),"Victory must wake KO players at exactly one HP");
			check(bob.getMob().curState().getHitPoints()==7,"Victory must not heal a conscious player");
			check(rat.curState().getHitPoints()==0 && EncounterHealth.isKnockedOut(rat) && !rat.amDead()
				&& room.isInhabitant(rat),"Victory must leave defeated NPCs down without native death or respawn");
			CMLib.combat().recoverTick(rat,rat.curState());
			check(rat.curState().getHitPoints()==0,"Defeated NPC must not regenerate after slot cleanup");
			check(room.description().equals("Authored rocky mountain trail.") && room.getRoomInDir(Directions.NORTH)==hall,
				"Victory must preserve authored terrain and exits");
			check(CMLib.parties().findParty(alice.getMob()).getId()==partyId
				&& CMLib.parties().findParty(bob.getMob()).getId()==partyId,"Knockout/recovery must preserve party membership");
			check(CMLib.parties().explorationContext(alice.getMob()).activity==Activity.NORMAL
				&& downed.getApproach().activity==Activity.AVOID_NOTICE,"Victory resets activity without rewriting saved approach");
			alice.getMob().curState().setHitPoints(3);
			owner.continueTurns(encounter); oldNpc.run();
			check(alice.getMob().curState().getHitPoints()==3 && bob.getMob().curState().getHitPoints()==7,
				"Duplicate outcome checks and stale NPC callbacks cannot repeat recovery or damage");
			check(!owner.startEncounter(bob.getMob(),rat),"A defeated NPC must not reopen an encounter");
			nextRat.setName("next rat"); nextRat.curState().setHitPoints(3); room.bringMobHere(nextRat,false);
			check(owner.startEncounter(bob.getMob(),nextRat) && owner.getEncounter()!=encounter,
				"Victory must free the room for the next encounter");
			oldNpc.run();
			check(nextRat.curState().getHitPoints()==3 && bob.getMob().curState().getHitPoints()==7,
				"Old NPC work must not damage participants of a replacement fight");
			owner.completeEncounter((GeneralEncounter)owner.getEncounter());
			alice.command("NORTH");
			check(alice.getMob().location()==hall,"Recovered players must be able to resume exploration");
			return null;
		}
		catch(final Exception | AssertionError error) { return error.toString(); }
		finally { rat.destroy(); nextRat.destroy(); room.destroy(); hall.destroy(); area.destroy(); }
	}

	/** Captures scheduled NPC work rather than allowing timing to affect the fixture. */
	private static final class VictoryRoom extends StdRoom
	{
		final List<Runnable> tasks=new ArrayList<Runnable>();
		final EncounterManager owner=new EncounterManager(this,() -> 0L,(task,delay) -> tasks.add(task), sides -> sides == 20 ? 19 : 1)
		{
			/** @return true for this isolated prototype room */
			@Override public boolean isEnabled() { return true; }
		};
		/** @return isolated room owner with captured scheduling */
		@Override public EncounterManager getEncounterManager() { return owner; }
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
