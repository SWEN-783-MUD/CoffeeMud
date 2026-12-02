package com.planet_ink.coffee_mud.Tests;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import com.planet_ink.coffee_mud.Areas.interfaces.Area;
import com.planet_ink.coffee_mud.Combat.*;
import com.planet_ink.coffee_mud.Commands.Strike;
import com.planet_ink.coffee_mud.Common.interfaces.PhyStats;
import com.planet_ink.coffee_mud.Items.interfaces.Item;
import com.planet_ink.coffee_mud.Items.interfaces.Wearable;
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
			private final EncounterManager owner=new EncounterManager(this,() -> 0L,(task,delay) -> { }, sides -> sides == 20 ? 19 : 1);
			@Override public EncounterManager getEncounterManager() { return owner; }
		};
		final Room hall=CMClass.getLocale("StdRoom");
		final MOB rat=CMClass.getMOB("Rat");
		final MOB outsider=CMClass.getMOB("Rat");
		room.setArea(area); hall.setArea(area);
		room.basePhyStats().setDisposition(PhyStats.IS_LIGHTSOURCE);
		room.recoverPhyStats();
		rat.setName("test rat"); outsider.setName("other rat");
		room.bringMobHere(rat,false); room.bringMobHere(outsider,false);
		rat.curState().setHitPoints(4);
		try(TestPlayer alice=new TestPlayer("StrikeAlice"+suffix,room);
			TestPlayer bob=new TestPlayer("StrikeBob"+suffix,room))
		{
			check(alice.command("STRIKE").contains("Usage: STRIKE"),"Missing target should explain syntax");
			check(alice.command("STRIKE","test rat").contains("not in an encounter"),"Strike must not start native or encounter combat");
			final EncounterParticipant first=new EncounterParticipant(alice.getMob());
			final Item shield = CMClass.getArmor("StdShield");
			bob.getMob().addItem(shield);
			shield.wearAt(Wearable.WORN_HELD);
			final CombatProfile defaults = CombatProfile.capture(bob.getMob());
			check(defaults.hasShield, "The profile should detect an equipped CoffeeMud shield");
			final EncounterParticipant second=new EncounterParticipant(bob.getMob(), null, new CombatProfile(
				defaults.maxHitPoints, 17, defaults.speedFeet, defaults.perception, defaults.stealth,
				defaults.dexterity, defaults.weapon, defaults.hasShield));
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
			check(manager.awaitRescue(encounter),"Fixture should pause");
			check(alice.command("STRIKE","test rat").contains("paused") && rat.curState().getHitPoints()==4,"Pause must reject strikes");
			check(manager.resumeEncounter(encounter),"Fixture should resume");
			check(alice.command("RAISESHIELD").contains("need an equipped shield") && first.getActionsRemaining() == 3,
				"Raising a shield requires equipped gear and rejection should preserve the budget");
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
			check(alice.command("STRIKE","test rat").contains("You strike test rat."),"Registered command should announce the hit");
			check(alice.command("STRIKE","test rat").contains("You miss test rat."),"The third attack should miss after its penalty");
			check(rat.curState().getHitPoints()==2 && first.getAttackCount()==3 && first.getActionsRemaining()==0
				&& encounter.getCurrentParticipant()==second,"Third strike should exhaust the turn and advance once");
			check(alice.getMob().actions()==nativeCredits && !rat.isInCombat() && !alice.getMob().isInCombat(),"Strike must not debit native credits or start native combat");
			check(bob.command("RAISESHIELD").contains("You raise your shield") && second.getActionsRemaining() == 2,
				"Raising an equipped shield should spend one action");
			check(bob.command("RAISESHIELD").contains("already raised") && second.getActionsRemaining() == 2,
				"Trying to raise an active shield must preserve the budget");
			bob.command("ENDTURN");
			check(second.shieldArmorBonus() == 2, "Shield defense should last after voluntarily ending the turn");
			// Scheduling is captured by this fixture; advance the NPC turn explicitly.
			check(encounter.endTurn(defender) && encounter.getRound()==2,"Fixture should return to Alice next round");
			alice.command("ENDTURN");
			check(encounter.getCurrentParticipant() == second && second.shieldArmorBonus() == 0,
				"The raised shield should expire when its owner's next turn begins");
			bob.command("ENDTURN");
			check(encounter.endTurn(defender), "The next NPC turn should advance to the player");
			rat.curState().setHitPoints(1);
			alice.command("STRIKE","test rat");
			check(rat.curState().getHitPoints()==0 && first.getAttackCount()==1,"Damage should clamp at zero HP");
			check(encounter.getState()==GeneralEncounter.State.COMPLETED && manager.getEncounter()==null
				&& first.getActionsRemaining()==0,"Final hostile knockout should complete victory and discard unused actions");
			check(alice.command("STRIKE","test rat").contains("not in an encounter"),"Completed room must reject strike submissions");
			checkDegreesAndDamage();
			final Strike command=new Strike();
			check(command.actionsCost(alice.getMob(),Arrays.asList("STRIKE","rat"))==0.0
				&& command.combatActionsCost(alice.getMob(),Arrays.asList("STRIKE","rat"))==0.0 && !command.canBeOrdered(),"Command must avoid native costs and orders");
			return null;
		}
		catch(final Exception | AssertionError error) { return error.toString(); }
		finally { rat.destroy(); outsider.destroy(); room.destroy(); hall.destroy(); area.destroy(); }
	}

	private static void checkDegreesAndDamage()
	{
		final CombatProfile.WeaponProfile blade = new CombatProfile.WeaponProfile(5, 5, 1, 6, 2);
		check(MeleeStrikeRules.roll(blade, 0, 14, sides -> sides == 20 ? 9 : 4).damage == 6,
			"Meeting AC should hit and include the flat weapon bonus");
		check(MeleeStrikeRules.roll(blade, 0, 14, sides -> sides == 20 ? 19 : 4).damage == 12,
			"Beating AC by ten should double the complete damage roll");
		check(MeleeStrikeRules.roll(blade, 1, 14, sides -> sides == 20 ? 20 : 4).degree == MeleeStrikeRules.Degree.CRITICAL_HIT,
			"A natural twenty should turn a regular hit into a critical hit");
		check(MeleeStrikeRules.roll(blade, 0, 6, sides -> 1).degree == MeleeStrikeRules.Degree.MISS,
			"A natural one should turn a regular hit into a miss");
		check(MeleeStrikeRules.roll(blade, 2, 14, sides -> 9).degree == MeleeStrikeRules.Degree.CRITICAL_MISS,
			"Missing AC by ten should be a critical miss");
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
