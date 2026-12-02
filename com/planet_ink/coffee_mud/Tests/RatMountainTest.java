package com.planet_ink.coffee_mud.Tests;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import com.planet_ink.coffee_mud.Combat.EncounterHealth;
import com.planet_ink.coffee_mud.Combat.EncounterManager;
import com.planet_ink.coffee_mud.Combat.EncounterParticipant;
import com.planet_ink.coffee_mud.Combat.GeneralEncounter;
import com.planet_ink.coffee_mud.Combat.TacticalEncounterText;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.Tests.PartyInviteCommandTest.TestPlayer;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.Directions;
import com.planet_ink.coffee_mud.core.MiniJSON;
import com.planet_ink.coffee_mud.core.demo.RatMountain;
import com.planet_ink.coffee_mud.core.demo.RatMountainHero;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayoutText;

/** Plays both Rat Mountain checkpoints through actual player commands. */
public class RatMountainTest extends StdTest
{
	/** {@inheritDoc} */
	@Override public String ID() { return "RatMountainTest"; }

	/** {@inheritDoc} */
	@Override public String[] getTestGroups() { return new String[] {"all", "tactical", "encounter", "exec_integration"}; }

	/** {@inheritDoc} */
	@Override
	public String doTest(final MOB mob, final int flags, final String what, final List<String> commands)
	{
		final String property = "coffeemud.tacticalRoomAssignments";
		final String previous = System.setProperty(property, RatMountain.LAYOUT_ASSIGNMENTS);
		CMLib.tacticalRooms().activate();

		final List<Runnable> tasks = new ArrayList<>();
		final int[] openingRolls = {5, 5, 5, 5, 20, 5, 5};
		final AtomicInteger d20Rolls = new AtomicInteger();
		try(RatMountain run = new RatMountain(() -> 0L, (task, delay) -> tasks.add(task), sides -> {
				if(sides != 20)
					return 3;
				final int index = d20Rolls.getAndIncrement();
				return index < openingRolls.length ? openingRolls[index] : 19;
			});
			TestPlayer michael = new TestPlayer("TrailMichael", run.village());
			TestPlayer kobe = new TestPlayer("TrailKobe", run.village());
			TestPlayer daniel = new TestPlayer("TrailDaniel", run.village());
			TestPlayer professor = new TestPlayer("TrailProfessor", run.village()))
		{
			run.register(michael.getMob(), RatMountainHero.MICHAEL);
			run.register(kobe.getMob(), RatMountainHero.KOBE);
			run.register(daniel.getMob(), RatMountainHero.DANIEL);
			run.register(professor.getMob(), RatMountainHero.PROFESSOR);
			joinParty(daniel, michael, kobe, professor);
			explore(run, michael, kobe, daniel, professor);
			verifyWipe(run, tasks, daniel, kobe);
			victory(run, tasks, daniel, michael, kobe, professor);
			verifyHighPass(run, daniel, michael, kobe, professor);
			return null;
		}
		catch(final AssertionError | Exception failure)
		{
			return failure.toString();
		}
		finally
		{
			if(previous == null)
				System.clearProperty(property);
			else
				System.setProperty(property, previous);
			CMLib.tacticalRooms().activate();
		}
	}

	private void explore(final RatMountain run, final TestPlayer michael, final TestPlayer kobe,
						 final TestPlayer daniel, final TestPlayer professor)
	{
		walk(professor, "WEST");
		final String sword = professor.command("SAYTO", "SMITH", "TRAIL");
		check(sword.contains("Trailwarden's sword"), "The smith should give the Fighter a sword: " + sword);
		check(!professor.command("SAYTO", "SMITH", "TRAIL").contains("You receive"), "A guide should grant one reward per run");
		walk(professor, "EAST");

		walk(daniel, "EAST");
		final String staff = daniel.command("SAYTO", "SCHOLAR", "TRAIL");
		check(staff.contains("Ashwood staff"), "The scholar should give the Mage a staff: " + staff);
		daniel.command("REMOVE", "STAFF");
		daniel.command("WIELD", "ASHWOOD");
		check(daniel.getMob().fetchWieldedItem().Name().equals("Ashwood staff"), "The Mage should wield the upgrade");
		walk(daniel, "WEST");

		walk(michael, "NORTH", "NORTH", "NORTH", "WEST", "NORTH");
		final String blade = michael.command("SAYTO", "MUSICIAN", "TRAIL");
		check(blade.contains("Wayfarer's dueling blade"), "The musician should give the Bard a blade: " + blade);
		walk(michael, "EAST", "NORTH");

		walk(kobe, "NORTH", "NORTH", "NORTH", "EAST", "NORTH");
		final String cache = kobe.command("GET", "BLADE", "FROM", "CACHE");
		check(kobe.getMob().findItem("Woodrunner") != null, "Kobe should collect his blade from the trail cache: " + cache);
		walk(kobe, "WEST", "NORTH");
		walkToBridge(daniel, professor);
		check(kobe.getMob().location() == run.footbridge() && michael.getMob().location() == run.footbridge(),
			"Both foothill paths should arrive at the same mandatory encounter room");

		final String survey = daniel.command("SURVEY");
		check(survey.contains("River water") && survey.contains("Bridge planks") && survey.contains("G5")
			&& survey.contains("F2") && survey.contains("F4") && survey.contains("G8"),
			"Survey should show terrain, all three rat posts and arrival tiles: " + survey);
		final Object colors = TacticalLayoutText.board(CMLib.tacticalRooms().layoutFor(run.footbridge()).get().layout(),
			java.util.Collections.emptyMap(), java.util.Collections.emptySet()).get("colors");
		check(colors instanceof Map<?, ?> && "blue".equals(((Map<?, ?>)colors).get("~")),
			"The browser snapshot should designate blue river glyphs");
		check(!run.footbridge().getExitInDir(Directions.NORTH).isOpen(), "The gate should start closed");
		daniel.command("NORTH");
		check(daniel.getMob().location() == run.footbridge(), "North must stay blocked before the fight");
	}

	private void verifyWipe(final RatMountain run, final List<Runnable> tasks, final TestPlayer daniel,
							final TestPlayer kobe) throws MiniJSON.MJSONException
	{
		final EncounterManager manager = run.footbridge().getEncounterManager();
		final String opening = daniel.command("KILL", "RAT");
		final GeneralEncounter encounter = (GeneralEncounter)manager.getEncounter();
		check(encounter != null && encounter.getRound() == 1 && encounter.getParticipants().size() == 7,
			"The opening should enroll four heroes and three posted rats");
		check(encounter.getCurrentParticipant() == encounter.getParticipants().get(4) && tasks.size() == 1
			&& opening.contains("Turn order | Rat (#5), You"),
			"The opening should announce the rolled order before the rat acts: " + opening);

		final String packet = TacticalEncounterText.packetFor(daniel.getMob(), true).get();
		final String legend = new MiniJSON().parseObject(packet).getCheckedString("details");
		final int first = legend.indexOf("Rat [G5] (#5) | 20/20 HP (acting)");
		final int next = legend.indexOf("You [G8] | 13/13 HP (next)");
		check(first >= 0 && next > first, "The browser legend should list the acting rat before the next hero: " + legend);

		tasks.get(0).run();
		final EncounterParticipant mage = encounter.getCurrentParticipant();
		check(mage.getMob() == daniel.getMob() && mage.getProfile().weapon.reachFeet == 10
			&& mage.getProfile().weapon.damageBonus == 1, "Admission should preserve the equipped staff upgrade");
		final String after = daniel.command("TACTICALMAP");
		check(after.contains("(#5) | 20/20 HP (acted)") && after.contains("HP (acting)"),
			"The text legend should mark the rat's completed turn and the current actor: " + after);

		for(final EncounterParticipant member : encounter.getParticipants())
			if(!member.getMob().isMonster())
				member.getMob().curState().setHitPoints(0);
		manager.continueTurns(encounter);

		check(manager.getEncounter() == null && !run.footbridge().getExitInDir(Directions.NORTH).isOpen(),
			"Defeat should clear the encounter and leave the bridge gate closed");
		for(final EncounterParticipant member : encounter.getParticipants())
			if(!member.getMob().isMonster())
				check(member.getMob().location() == run.village()
					&& member.getMob().curState().getHitPoints() == member.getProfile().maxHitPoints,
					"All heroes should return to the village at full HP");
		check(daniel.getMob().findItem("Ashwood") == null && kobe.getMob().findItem("Woodrunner") == null,
			"The run should remove collected rewards when resetting");
	}

	private void victory(final RatMountain run, final List<Runnable> tasks, final TestPlayer daniel, final TestPlayer michael,
						 final TestPlayer kobe, final TestPlayer professor)
	{
		walk(professor, "WEST");
		professor.command("SAYTO", "SMITH", "TRAIL");
		walk(professor, "EAST");
		walkToBridge(daniel, michael, kobe, professor);
		daniel.command("KILL", "RAT");
		final EncounterManager manager = run.footbridge().getEncounterManager();
		final GeneralEncounter encounter = (GeneralEncounter)manager.getEncounter();
		check(encounter != null, "The reset should allow a new encounter");
		final List<EncounterParticipant> rats = encounter.getParticipants().stream()
			.filter(member -> member.getMob().isMonster()).collect(Collectors.toList());
		check(rats.size() == 3 && rats.stream().allMatch(rat -> rat.getProfile().maxHitPoints == 20
			&& rat.getMob().curState().getHitPoints() == 20), "All three rats should return at 20 HP");

		final EncounterParticipant near = rats.get(0);

		check(daniel.command("STRIDE", "G7").contains("Stride to G7"), "The Mage should be able to step onto the near bank");
		check(daniel.command("STRIKE", "#5").contains("You strike") && near.getMob().curState().getHitPoints() == 17,
			"The Mage should be able to Strike the near rat at 10 feet");
		final int scheduled = tasks.size();
		check(daniel.command("STRIDE", "K7").contains("Stride to K7"), "The Mage should be able to split off on the bank");
		professor.command("ENDTURN");
		michael.command("ENDTURN");
		kobe.command("ENDTURN");
		check(tasks.size() == scheduled + 1, "The first active rat should be scheduled");
		tasks.get(scheduled).run();
		check(!encounter.positionOf(near).get().equals(GridCoordinate.parse("G5")),
			"The near rat should use the bridge to approach the party");
		check(daniel.getMob().curState().getHitPoints() < 13 && kobe.getMob().curState().getHitPoints() == 13
			&& michael.getMob().curState().getHitPoints() == 15 && professor.getMob().curState().getHitPoints() == 18,
			"The rat should pursue the isolated Mage even with other heroes closer");

		for(final EncounterParticipant rat : rats.subList(0, 2))
		{
			rat.getMob().curState().setHitPoints(0);
			manager.continueTurns(encounter);
			check(!run.footbridge().getExitInDir(Directions.NORTH).isOpen(), "Any surviving rat should keep the gate closed");
		}
		rats.get(2).getMob().curState().setHitPoints(0);
		manager.continueTurns(encounter);
		check(manager.getEncounter() == null && run.footbridge().getExitInDir(Directions.NORTH).isOpen(),
			"Defeating the full group should unlock the real exit");
		for(final TestPlayer player : new TestPlayer[] {daniel, michael, kobe, professor})
		{
			final int hp = player.getMob().curState().getHitPoints();
			walk(player, "NORTH");
			check(player.getMob().location().displayText().equals("Lower Switchback")
				&& player.getMob().curState().getHitPoints() == hp, "Players should carry their HP through the bridge gate");
		}
	}

	private void verifyHighPass(final RatMountain run, final TestPlayer daniel, final TestPlayer michael,
								final TestPlayer kobe, final TestPlayer professor)
	{
		final int carriedHp = daniel.getMob().curState().getHitPoints();
		walk(daniel, "WEST", "NORTH", "EAST", "NORTH");
		walkToPass(michael, kobe, professor);
		final Room pass = daniel.getMob().location();
		check(pass.displayText().equals("High Pass") && professor.getMob().location() == pass
			&& daniel.getMob().curState().getHitPoints() == carriedHp
			&& professor.getMob().findItem("Trailwarden") != null, "Both climbing paths should reach the pass with HP and gear intact");

		final String survey = daniel.command("SURVEY");
		check(survey.contains("Basalt outcrop") && survey.contains("Loose rubble") && survey.contains("Summit Approach")
			&& survey.contains("F7") && survey.contains("E5") && survey.contains("K5") && survey.contains("J4")
			&& survey.contains("G3") && survey.contains("G10"), "Survey should show the pass terrain, posts and arrivals: " + survey);
		daniel.command("OPEN", "NORTH");
		daniel.command("NORTH");
		check(daniel.getMob().location() == pass && !pass.getExitInDir(Directions.NORTH).isOpen(),
			"The summit gate should block manual opening and movement");

		final EncounterManager manager = pass.getEncounterManager();
		final GeneralEncounter first = startPassFight(daniel, manager);
		first.getParticipants().stream().filter(member -> member.getMob().isMonster()).findFirst().get()
			.getMob().curState().setHitPoints(0);
		for(final EncounterParticipant member : first.getParticipants())
			if(!member.getMob().isMonster())
				member.getMob().curState().setHitPoints(0);
		manager.continueTurns(first);

		check(manager.getEncounter() == null && !pass.getExitInDir(Directions.NORTH).isOpen()
			&& !run.footbridge().getExitInDir(Directions.NORTH).isOpen(), "A pass wipe should reset both gates");
		for(final EncounterParticipant member : first.getParticipants())
			if(!member.getMob().isMonster())
				check(member.getMob().location() == run.village() && member.getMob().curState().getHitPoints() == member.getProfile().maxHitPoints,
					"The party should restart the climb at the village with full HP");
		check(professor.getMob().findItem("Trailwarden") == null, "A pass wipe should remove a village reward");

		walkToBridge(daniel, michael, kobe, professor);
		daniel.command("KILL", "RAT");
		final EncounterManager bridgeManager = run.footbridge().getEncounterManager();
		final GeneralEncounter bridge = (GeneralEncounter)bridgeManager.getEncounter();
		check(bridge != null, "Wiping at the pass should make the bridge encounter available again");
		for(final EncounterParticipant member : bridge.getParticipants())
			if(member.getMob().isMonster())
			{
				check(member.getMob().curState().getHitPoints() == 20 && !EncounterHealth.isKnockedOut(member.getMob()),
					"Cleared bridge rats should start the replay at full HP");
				member.getMob().curState().setHitPoints(0);
			}
		check(bridge.getParticipants().size() == 7, "All three bridge rats should return");
		bridgeManager.continueTurns(bridge);
		for(final TestPlayer player : new TestPlayer[] {daniel, michael, kobe, professor})
			walk(player, "NORTH");
		walkToPass(daniel, michael, kobe, professor);

		final GeneralEncounter retry = startPassFight(daniel, manager);
		final List<EncounterParticipant> rats = retry.getParticipants().stream()
			.filter(member -> member.getMob().isMonster()).collect(Collectors.toList());
		for(final EncounterParticipant rat : rats.subList(0, 4))
			rat.getMob().curState().setHitPoints(0);
		manager.continueTurns(retry);
		check(!pass.getExitInDir(Directions.NORTH).isOpen(), "The summit gate should stay closed with one rat remaining");
		rats.get(4).getMob().curState().setHitPoints(0);
		manager.continueTurns(retry);
		walk(daniel, "NORTH");
		check(daniel.getMob().location().displayText().equals("Summit Approach"), "Clearing the pass should unlock the summit approach");
		walk(daniel, "SOUTH");
		check(daniel.getMob().location() == pass, "The opened summit gate should allow backtracking");
	}

	private GeneralEncounter startPassFight(final TestPlayer daniel, final EncounterManager manager)
	{
		daniel.command("KILL", "RAT");
		final GeneralEncounter encounter = (GeneralEncounter)manager.getEncounter();
		check(encounter != null && encounter.getParticipants().size() == 9, "The pass should enroll four heroes and five rats");
		final List<EncounterParticipant> rats = encounter.getParticipants().stream()
			.filter(member -> member.getMob().isMonster()).collect(Collectors.toList());
		check(rats.size() == 5 && rats.stream().allMatch(rat -> rat.getProfile().maxHitPoints == 20
			&& rat.getMob().curState().getHitPoints() == 20), "The five pass rats should begin at full HP");
		return encounter;
	}

	private void walkToPass(final TestPlayer... players)
	{
		for(final TestPlayer player : players)
			walk(player, "NORTH", "NORTH");
	}

	private void walkToBridge(final TestPlayer... players)
	{
		for(final TestPlayer player : players)
			walk(player, "NORTH", "NORTH", "NORTH", "EAST", "NORTH", "WEST", "NORTH");
	}

	private void joinParty(final TestPlayer leader, final TestPlayer... members)
	{
		leader.command("PARTY", "CREATE");
		for(final TestPlayer member : members)
		{
			final String invite = PartyInviteCommandTest.sentId(leader.command("PARTY", "INVITE", member.getMob().Name()));
			check(member.command("PARTY", "ACCEPT", invite).contains("You joined the party"), "The cast should join the same party");
		}
	}

	private void walk(final TestPlayer player, final String... directions)
	{
		for(final String direction : directions)
		{
			final Room from = player.getMob().location();
			final String output = player.command(direction);
			check(player.getMob().location() != from,
				player.getMob().Name() + " could not walk " + direction + " from " + from.displayText() + ": " + output);
		}
	}

	private void check(final boolean condition, final String description)
	{
		if(!condition)
			throw new AssertionError(description);
	}
}
