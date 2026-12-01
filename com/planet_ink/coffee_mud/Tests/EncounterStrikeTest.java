package com.planet_ink.coffee_mud.Tests;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import com.planet_ink.coffee_mud.Areas.interfaces.Area;
import com.planet_ink.coffee_mud.Combat.*;
import com.planet_ink.coffee_mud.Commands.Strike;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.Tests.PartyInviteCommandTest.TestPlayer;
import com.planet_ink.coffee_mud.core.CMClass;
import com.planet_ink.coffee_mud.core.CMLib;

/** Host coverage of registered STRIKE commands, rejection atomicity and real HP effects. */
public class EncounterStrikeTest extends StdTest
{
	/** @return fixture registry identifier */
	@Override public String ID() { return "EncounterStrikeTest"; }
	/** @return feature and execution groups containing this fixture */
	@Override public String[] getTestGroups() { return new String[] {"all","encounter","exec_integration"}; }

	/**
	 * Exercises the production command/library/resolver path in an isolated room.
	 * @param mob host runner actor
	 * @param flags engine invocation flags
	 * @param what requested test selector
	 * @param commands harness arguments
	 * @return null on success, otherwise a failure description
	 */
	@Override public String doTest(final MOB mob, final int flags, final String what, final List<String> commands)
	{
		final String suffix=UUID.randomUUID().toString().substring(0,8);
		final Area area=CMClass.getAreaType("StdArea");
		final Room room=new com.planet_ink.coffee_mud.Locales.StdRoom()
		{
			private final EncounterManager owner=new EncounterManager(this,() -> 0L,(task,delay) -> { });
			@Override public EncounterManager getEncounterManager() { return owner; }
		};
		final Room hall=CMClass.getLocale("StdRoom");
		final MOB rat=CMClass.getMOB("Rat");
		final MOB outsider=CMClass.getMOB("Rat");
		room.setArea(area); hall.setArea(area);
		rat.setName("test rat"); outsider.setName("other rat");
		room.bringMobHere(rat,false); room.bringMobHere(outsider,false);
		rat.curState().setHitPoints(4);
		try(TestPlayer alice=new TestPlayer("StrikeAlice"+suffix,room);
			TestPlayer bob=new TestPlayer("StrikeBob"+suffix,room))
		{
			check(alice.command("STRIKE").contains("Usage: STRIKE"),"Missing target should explain syntax");
			check(alice.command("STRIKE","test rat").contains("not in an encounter"),"Strike must not start native or encounter combat");
			final EncounterParticipant first=new EncounterParticipant(alice.getMob());
			final EncounterParticipant second=new EncounterParticipant(bob.getMob());
			final EncounterParticipant defender=new EncounterParticipant(rat);
			final GeneralEncounter encounter=new GeneralEncounter(Arrays.asList(first,second,defender));
			final EncounterManager manager=room.getEncounterManager();
			check(manager.trySetEncounter(encounter),"Fixture should own encounter slot");
			check(alice.command("STRIKE","test rat").contains("setup finishes") && rat.curState().getHitPoints()==4,"Pending strikes must have no effects");
			check(manager.activateEncounter(encounter),"Fixture should activate");
			check(bob.command("STRIKE","test rat").contains("Wait for your turn"),"Wrong-turn strike must be rejected");
			alice.command("STRIKE","missing");
			alice.command("STRIKE",alice.getMob().Name());
			alice.command("STRIKE",bob.getMob().Name());
			alice.command("STRIKE","other rat");
			check(first.getActionsRemaining()==3 && first.getAttackCount()==0 && rat.curState().getHitPoints()==4,"Invalid targets must not consume resources or HP");
			hall.bringMobHere(rat,false);
			check(!CMLib.encounters().submit(alice.getMob(),new StrikeAction(rat)).isSuccessful(),"Displaced target must be rejected");
			room.bringMobHere(rat,false);
			final StrikeRulesStubs unreachable=new StrikeRulesStubs()
			{
				@Override public boolean isWithinReach(final EncounterParticipant actor, final EncounterParticipant target) { return false; }
			};
			check(!CMLib.encounters().submit(alice.getMob(),new StrikeAction(rat,unreachable)).isSuccessful(),"Future position provider rejection must prevent effects");
			check(first.getActionsRemaining()==3 && first.getAttackCount()==0 && rat.curState().getHitPoints()==4,"Rejected position must preserve HP and budget");
			check(manager.awaitRescue(encounter),"Fixture should pause");
			check(alice.command("STRIKE","test rat").contains("paused") && rat.curState().getHitPoints()==4,"Pause must reject strikes");
			check(manager.resumeEncounter(encounter),"Fixture should resume");
			final double nativeCredits=alice.getMob().actions();
			final ActionRequest request=new ActionRequest(encounter,first,new StrikeAction(rat));
			// Hold the same manager lock used by the production library for direct replay coverage.
			synchronized(manager)
			{
				final ActionResolver resolver=new ActionResolver();
				check(resolver.resolve(request).isSuccessful(),"First request should execute");
				check(!resolver.resolve(request).isSuccessful(),"Same request must not apply damage twice");
			}
			check(rat.curState().getHitPoints()==3 && first.getActionsRemaining()==2 && first.getAttackCount()==1,"One strike must deal one damage and record one attack/action");
			check(alice.command("STRIKE","test rat").contains("strikes"),"Registered command should announce the hit");
			alice.command("STRIKE","test rat");
			check(rat.curState().getHitPoints()==1 && first.getAttackCount()==3 && first.getActionsRemaining()==0
				&& encounter.getCurrentParticipant()==second,"Third strike should exhaust the turn and advance once");
			check(alice.getMob().actions()==nativeCredits && !rat.isInCombat() && !alice.getMob().isInCombat(),"Strike must not debit native credits or start native combat");
			bob.command("ENDTURN");
			// NPC automation is absent; the fixture advances its turn through the encounter owner.
			check(encounter.endTurn(defender) && encounter.getRound()==2,"Fixture should return to Alice next round");
			alice.command("STRIKE","test rat");
			check(rat.curState().getHitPoints()==0 && first.getAttackCount()==1,"Damage should clamp at zero HP");
			check(alice.command("STRIKE","test rat").contains("already down") && first.getActionsRemaining()==2
				&& first.getAttackCount()==1,"A downed target cannot consume another action or attack count");
			check(manager.completeEncounter(encounter),"Fixture should complete");
			check(alice.command("STRIKE","test rat").contains("not in an encounter"),"Completed room must reject strike submissions");
			final Strike command=new Strike();
			check(command.actionsCost(alice.getMob(),Arrays.asList("STRIKE","rat"))==0.0
				&& command.combatActionsCost(alice.getMob(),Arrays.asList("STRIKE","rat"))==0.0 && !command.canBeOrdered(),"Command must avoid native costs and orders");
			return null;
		}
		catch(final Exception | AssertionError error) { return error.toString(); }
		finally { rat.destroy(); outsider.destroy(); room.destroy(); hall.destroy(); area.destroy(); }
	}

	/**
	 * Reports a failed behavioral assertion through the host fixture protocol.
	 * @param condition expected invariant
	 * @param message failure description
	 */
	private static void check(final boolean condition, final String message)
	{
		if(!condition) throw new AssertionError(message);
	}
}
