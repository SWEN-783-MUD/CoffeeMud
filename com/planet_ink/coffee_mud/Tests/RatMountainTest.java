package com.planet_ink.coffee_mud.Tests;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import com.planet_ink.coffee_mud.Combat.EncounterHealth;
import com.planet_ink.coffee_mud.Combat.EncounterManager;
import com.planet_ink.coffee_mud.Combat.EncounterParticipant;
import com.planet_ink.coffee_mud.Combat.GeneralEncounter;
import com.planet_ink.coffee_mud.Combat.TacticalEncounterText;
import com.planet_ink.coffee_mud.Combat.TacticalEncounterView.SightMode;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.Tests.PartyInviteCommandTest.TestPlayer;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.CMStrings;
import com.planet_ink.coffee_mud.core.Directions;
import com.planet_ink.coffee_mud.core.MiniJSON;
import com.planet_ink.coffee_mud.core.demo.RatMountain;
import com.planet_ink.coffee_mud.core.demo.RatMountainHero;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayoutText;

/** Plays Rat Mountain from the village through the throne room. */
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
					return Math.min(3, sides);
				final int index = d20Rolls.getAndIncrement();
				return index < openingRolls.length ? openingRolls[index] : 19;
			});
			TestPlayer michael = new TestPlayer(RatMountainHero.MICHAEL.login, run.village());
			TestPlayer kobe = new TestPlayer(RatMountainHero.KOBE.login, run.village());
			TestPlayer daniel = new TestPlayer(RatMountainHero.DANIEL.login, run.village());
			TestPlayer professor = new TestPlayer(CMStrings.capitalizeAndLower(RatMountainHero.PROFESSOR.login), run.village()))
		{
			run.register(michael.getMob(), RatMountainHero.MICHAEL);
			run.register(kobe.getMob(), RatMountainHero.KOBE);
			run.register(daniel.getMob(), RatMountainHero.DANIEL);
			run.register(professor.getMob(), RatMountainHero.PROFESSOR);
			check(professor.getMob().Name().equalsIgnoreCase("ProfessorN")
				&& daniel.command("LOOK").contains("Professor N."),
				"Other players should see Professor N. while the character keeps the ProfessorN login");
			joinParty(daniel, michael, kobe, professor);
			explore(run, michael, kobe, daniel, professor);
			verifyWipe(run, tasks, daniel, kobe);
			victory(run, tasks, daniel, michael, kobe, professor);
			verifyHighPass(run, daniel, michael, kobe, professor);
			verifySummit(run, tasks, daniel, michael, kobe, professor);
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
		final MiniJSON.JSONObject map = new MiniJSON().parseObject(packet);
		final String legend = map.getCheckedString("details");
		final int first = legend.indexOf("Rat [G5] (#5) | 20/20 HP (acting)");
		final int next = legend.indexOf("You [G8] | 13/13 HP (next)");
		check(first >= 0 && next > first, "The browser legend should list the acting rat before the next hero: " + legend);
		check(legend.contains("M  Michael [") && legend.contains("K  Kobe [")
			&& legend.contains("D  You [G8]") && legend.contains("P  Professor N. ["),
			"The browser legend should use each hero's initial and the Professor's display name: " + legend);
		final Object[] rows = map.getCheckedJSONObject("board").getCheckedArray("rows");
		check(((String)rows[7]).charAt(6) == 'D', "The viewer's own tile should use D in the browser");

		EncounterNpcTurnTest.finishNpcTurn(tasks,0,encounter);
		final EncounterParticipant mage = encounter.getCurrentParticipant();
		check(mage.getMob() == daniel.getMob() && mage.getProfile().weapon.reachFeet == 10
			&& mage.getProfile().weapon.damageBonus == 1, "Admission should preserve the equipped staff upgrade");
		final String after = daniel.command("TACTICALMAP");
		check(after.contains("(#5) | 20/20 HP (acted)") && after.contains("D  You [G8] | 13/13 HP (acting)")
			&& after.contains("P  Professor N. ["),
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

		// Two players want D, while Michael's test name claims A before fallbacks.
		michael.getMob().basePhyStats().setName("Alec");
		michael.getMob().recoverPhyStats();
		kobe.getMob().basePhyStats().setName("Dorian");
		kobe.getMob().recoverPhyStats();
		daniel.command("KILL", "RAT");
		final EncounterManager manager = run.footbridge().getEncounterManager();
		final GeneralEncounter encounter = (GeneralEncounter)manager.getEncounter();
		check(encounter != null, "The reset should allow a new encounter");
		for(final MOB viewer : Arrays.asList(daniel.getMob(), professor.getMob()))
		{
			final Map<String, Character> byName = encounter.tacticalView(viewer, SightMode.FULL_BOARD).get()
				.combatants().stream().filter(actor -> Character.isUpperCase(actor.marker()))
				.collect(Collectors.toMap(actor -> actor.name(), actor -> Character.valueOf(actor.marker())));
			check(byName.size() == 4 && Character.valueOf('A').equals(byName.get("Alec"))
				&& Character.valueOf('P').equals(byName.get("Professor N."))
				&& Character.valueOf('D').equals(byName.get("Daniel"))
				&& Character.valueOf('B').equals(byName.get("Dorian")),
				"Both players should see D for Daniel and an unused B for Dorian: " + byName);
		}
		michael.getMob().basePhyStats().setName(null);
		michael.getMob().recoverPhyStats();
		kobe.getMob().basePhyStats().setName(null);
		kobe.getMob().recoverPhyStats();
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
		EncounterNpcTurnTest.finishNpcTurn(tasks,scheduled,encounter);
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

	private void verifySummit(final RatMountain run, final List<Runnable> tasks, final TestPlayer daniel,
							  final TestPlayer michael, final TestPlayer kobe, final TestPlayer professor)
	{
		final TestPlayer[] party = {daniel, michael, kobe, professor};
		for(final TestPlayer player : party)
			walk(player, "NORTH", "NORTH");
		check(daniel.getMob().location().displayText().equals("Golden Rat Shrine"), "The High Pass should lead to the shrine");

		daniel.getMob().curState().setHitPoints(2);
		michael.getMob().curState().setHitPoints(3);
		kobe.getMob().curState().setHitPoints(4);
		walk(daniel, "WEST");
		walk(michael, "WEST");
		check(daniel.command("DRINK", "POOL").contains("sacred pool restores your HP")
			&& daniel.getMob().curState().getHitPoints() == 13 && michael.getMob().curState().getHitPoints() == 15
			&& kobe.getMob().curState().getHitPoints() == 4, "The pool should heal heroes who gather there");
		walk(kobe, "WEST");
		kobe.command("DRINK", "POOL");
		check(kobe.getMob().curState().getHitPoints() == 13, "An arriving hero should be able to drink at the pool");
		walk(daniel, "EAST");
		walk(michael, "EAST");
		walk(kobe, "EAST");
		for(final TestPlayer player : party)
			walk(player, "NORTH");
		check(daniel.command("SAYTO", "KEEPER", "TRAIL").contains("Congratulations"), "The Rat Keeper should greet the party");
		for(final TestPlayer player : party)
			walk(player, "NORTH");

		final Room throne = daniel.getMob().location();
		final String survey = daniel.command("SURVEY");
		check(survey.contains("Lava") && survey.contains("Golden rat statue") && survey.contains("Rat King [H3]")
			&& survey.contains("Rat Minion [J9]"), "The survey should include the final layout and enemy posts: " + survey);
		final Object colors = TacticalLayoutText.board(CMLib.tacticalRooms().layoutFor(throne).get().layout(),
			java.util.Collections.emptyMap(), java.util.Collections.emptySet()).get("colors");
		check(colors instanceof Map<?, ?> && "orange".equals(((Map<?, ?>)colors).get("~")), "Siplet should receive orange lava");

		final int firstTask = tasks.size();
		final String opening = daniel.command("KILL", "RAT", "KING");
		final EncounterManager manager = throne.getEncounterManager();
		final GeneralEncounter fight = (GeneralEncounter)manager.getEncounter();
		check(fight != null && fight.getParticipants().size() == 10, "Opening should enroll four heroes, five minions and the king");
		final EncounterParticipant marked = fight.getParticipants().get(2);
		check(opening.contains("The Rat King points at " + marked.getMob().name(daniel.getMob())),
			"The king should announce the rolled target before any NPC acts: " + opening);

		verifyCourtPhases(fight, manager, tasks, firstTask, marked, party);
		finishEnemies(manager, fight);
		check(daniel.output().contains("Victory! The Rat King and his minions are defeated.")
			&& manager.getEncounter() == null && !run.footbridge().getExitInDir(Directions.NORTH).isOpen(),
			"The finale should announce victory, release the arena and close the bridge gate");
		for(final TestPlayer player : party)
			check(player.getMob().location() == run.village() && player.getMob().curState().getHitPoints() == player.getMob().maxState().getHitPoints(),
				"Winning the expedition should return the whole party to the village at full HP");

		walkToBridge(party);
		daniel.command("KILL", "RAT");
		final EncounterManager bridge = run.footbridge().getEncounterManager();
		finishEnemies(bridge, (GeneralEncounter)bridge.getEncounter());
		for(final TestPlayer player : party)
			walk(player, "NORTH");
		walkToPass(party);
		final Room pass = daniel.getMob().location();
		check(!pass.getExitInDir(Directions.NORTH).isOpen(), "The summit gate should require a new victory");
		finishEnemies(pass.getEncounterManager(), startPassFight(daniel, pass.getEncounterManager()));
		for(final TestPlayer player : party)
			walk(player, "NORTH", "NORTH", "NORTH", "NORTH");
		daniel.command("KILL", "RAT", "KING");
		final GeneralEncounter replay = (GeneralEncounter)manager.getEncounter();
		check(replay != null && replay.getParticipants().size() == 10 && replay.getParticipants().stream()
			.allMatch(member -> member.getMob().curState().getHitPoints() == member.getProfile().maxHitPoints),
			"The full court and all heroes should start the next finale at full HP");
		for(final EncounterParticipant member : replay.getParticipants())
			if(!member.getMob().isMonster())
				member.getMob().curState().setHitPoints(0);
		manager.continueTurns(replay);
		check(manager.getEncounter() == null && !pass.getExitInDir(Directions.NORTH).isOpen()
			&& daniel.getMob().location() == run.village(), "A defeat at the throne should also reset the expedition");
	}

	private void verifyCourtPhases(final GeneralEncounter fight, final EncounterManager manager, final List<Runnable> tasks,
								   final int firstTask, final EncounterParticipant marked, final TestPlayer[] party)
	{
		final TestPlayer daniel = party[0];
		final EncounterParticipant king = fight.getParticipants().get(4);
		final GridCoordinate throne = GridCoordinate.parse("H3");
		check(king.getMob().Name().equals("Rat King") && king.getProfile().weapon.reachFeet == 10, "The king should have 10-foot reach");
		for(final String tile : new String[] {"I10", "I7", "J3"})
		{
			final String stride = daniel.command("STRIDE", tile);
			check(stride.contains("Stride to " + tile), "The Mage should reach the statue's east lane: " + stride);
		}
		party[3].command("ENDTURN");
		check(fight.getCurrentParticipant() == king && tasks.size() == firstTask + 1, "The next scheduled turn should be the king's");
		final int firstMinion=EncounterNpcTurnTest.finishNpcTurn(tasks,firstTask,fight);
		check(fight.positionOf(king).get().equals(throne) && daniel.getMob().curState().getHitPoints() < 13,
			"The guarded king should attack from two tiles away and hold the throne");

		party[1].command("ENDTURN");
		party[2].command("ENDTURN");
		final int markLog = party[3].output().length();
		final int nextMinion=EncounterNpcTurnTest.finishNpcTurn(tasks,firstMinion,fight);
		check(!party[3].output().substring(markLog).contains("minions turn on"), "The first minion should keep the announced target");
		marked.getMob().curState().setHitPoints(0);
		manager.continueTurns(fight);
		final EncounterParticipant replacement = fight.getParticipants().stream()
			.filter(member -> !member.getMob().isMonster() && EncounterHealth.isStanding(member))
			.reduce((first, second) -> second).get();
		final TestPlayer replacementPlayer = Arrays.stream(party).filter(player -> player.getMob() == replacement.getMob()).findFirst().get();
		final int replacementLog = replacementPlayer.output().length();
		EncounterNpcTurnTest.finishNpcTurn(tasks,nextMinion,fight);
		check(replacementPlayer.output().substring(replacementLog).contains("The minions turn on you"),
			"The minions should announce a new shared target after a knockout");

		for(final EncounterParticipant member : fight.getParticipants())
			if(member.getMob().isMonster() && member != king)
				member.getMob().curState().setHitPoints(0);
		manager.continueTurns(fight);
		final EncounterParticipant weakest = fight.getParticipants().stream()
			.filter(member -> !member.getMob().isMonster() && EncounterHealth.isStanding(member)).findFirst().get();
		weakest.getMob().curState().setHitPoints(1);
		for(int count = 0; count < party.length && fight.getCurrentParticipant() != king; count++)
			for(final TestPlayer player : party)
				if(fight.getCurrentParticipant() != king && fight.getCurrentParticipant().getMob() == player.getMob())
					player.command("ENDTURN");
		check(fight.getCurrentParticipant() == king, "The king should take his next turn after the minions fall");
		EncounterNpcTurnTest.finishNpcTurn(tasks,tasks.size()-1,fight);
		check(!fight.positionOf(king).get().equals(throne) && EncounterHealth.isKnockedOut(weakest.getMob())
			&& Arrays.stream(party).anyMatch(player -> player.output().contains("The Rat King charges")),
			"The unguarded king should leave the throne and take down the weakest standing hero");
	}

	private void finishEnemies(final EncounterManager manager, final GeneralEncounter fight)
	{
		check(fight != null, "An active encounter is needed to resolve victory");
		for(final EncounterParticipant member : fight.getParticipants())
			if(member.getMob().isMonster())
				member.getMob().curState().setHitPoints(0);
		manager.continueTurns(fight);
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
