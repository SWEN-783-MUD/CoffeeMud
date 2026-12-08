package com.planet_ink.coffee_mud.Tests;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.planet_ink.coffee_mud.Areas.interfaces.Area;
import com.planet_ink.coffee_mud.Combat.EncounterHealth;
import com.planet_ink.coffee_mud.Combat.EncounterManager;
import com.planet_ink.coffee_mud.Combat.EncounterParticipant;
import com.planet_ink.coffee_mud.Combat.GeneralEncounter;
import com.planet_ink.coffee_mud.Combat.MeleeStrikeRules;
import com.planet_ink.coffee_mud.Combat.TacticalTextUpdates;
import com.planet_ink.coffee_mud.Common.interfaces.CharStats;
import com.planet_ink.coffee_mud.Common.interfaces.PhyStats;
import com.planet_ink.coffee_mud.Common.interfaces.Session;
import com.planet_ink.coffee_mud.Exits.interfaces.Exit;
import com.planet_ink.coffee_mud.Locales.StdRoom;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.Tests.PartyInviteCommandTest.TestPlayer;
import com.planet_ink.coffee_mud.core.CMClass;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.CMStrings;
import com.planet_ink.coffee_mud.core.Directions;
import com.planet_ink.coffee_mud.core.MiniJSON;
import com.planet_ink.coffee_mud.core.party.ExplorationContext;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.GridEdge;
import com.planet_ink.coffee_mud.core.tactical.GridTerrain;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayout;
import com.planet_ink.coffee_mud.core.tactical.TacticalMelee;
import com.planet_ink.coffee_mud.core.tactical.TacticalRoomLayout;

/** Opens encounters on an authored guardroom through CoffeeMud travel and KILL. */
public class GuardroomEncounterTest extends StdTest
{
	private static final String AREA_PROPERTY = "coffeemud.encounterArea";
	private static final String GUARDROOM_PROPERTY = "coffeemud.tacticalGuardroomId";
	private static final String DEFAULT_PROPERTY = "coffeemud.tacticalDefaultLayouts";
	private static final String JOIN_PROPERTY = "coffeemud.encounterJoinSeconds";

	/** {@inheritDoc} */
	@Override
	public String ID()
	{
		return "GuardroomEncounterTest";
	}

	/** {@inheritDoc} */
	@Override
	public String[] getTestGroups()
	{
		return new String[] {"all", "tactical"};
	}

	/** {@inheritDoc} */
	@Override
	public String doTest(final MOB mob, final int metaFlags, final String what, final List<String> commands)
	{
		final String suffix = UUID.randomUUID().toString().substring(0, 8);
		final Area area = CMClass.getAreaType("StdArea");
		area.setName("Tactics" + suffix);
		final Room westHall = room(area, "West Hall");
		final Room southHall = room(area, "South Hall");
		final ScheduledRoom guardroom = new ScheduledRoom();
		nameRoom(guardroom, area, "Guardroom");
		final MOB guard = CMClass.getMOB("StdMOB");
		final String oldArea = System.setProperty(AREA_PROPERTY, area.Name());
		final String oldGuardroom = System.setProperty(GUARDROOM_PROPERTY, guardroom.roomID());
		final String oldDefault = System.setProperty(DEFAULT_PROPERTY, "false");
		// This fixture checks immediate openings. EncounterSetupTest drives the real deadline.
		final String oldJoin = System.setProperty(JOIN_PROPERTY, "0");
		try
		{
			checkInvalidLayouts();
			connect(westHall, Directions.EAST, guardroom, Directions.WEST);
			connect(southHall, Directions.NORTH, guardroom, Directions.SOUTH);
			guard.setName("Guard");
			guard.setDisplayText("A guard stands here.");
			check(!CMLib.tacticalRooms().layoutFor(westHall).isPresent(), "Only the configured room gets a layout");

			final EncounterManager manager = guardroom.getEncounterManager();
			try(TestPlayer alice = new TestPlayer("Alice" + suffix, westHall);
				TestPlayer bob = new TestPlayer("Bob" + suffix, westHall))
			{
				checkSurvey(manager, bob, guard, westHall);
				final TacticalLayout layout = checkPartyArrival(manager, alice, bob, guard, guardroom.tasks);
				checkManualOpening(manager, alice, bob, guard, southHall, layout);
				checkRescue(guardroom, alice, bob, westHall);
				checkVictory(manager, alice, bob, guard, southHall);
				checkFullEntrance(manager, alice, bob, westHall, guard, suffix);
				checkDefaultRoom(westHall, guardroom, guard, layout, suffix);
			}
			return null;
		}
		catch(final AssertionError | Exception error)
		{
			return error.toString();
		}
		finally
		{
			restoreProperty(AREA_PROPERTY, oldArea);
			restoreProperty(GUARDROOM_PROPERTY, oldGuardroom);
			restoreProperty(DEFAULT_PROPERTY, oldDefault);
			restoreProperty(JOIN_PROPERTY, oldJoin);
			guard.destroy();
			guardroom.destroy();
			westHall.destroy();
			southHall.destroy();
			area.destroy();
		}
	}

	private static void checkSurvey(final EncounterManager manager, final TestPlayer bob, final MOB guard,
									  final Room westHall)
	{
		check(bob.command("SURVEY").contains("no tactical layout"), "An unassigned room should offer LOOK instead");
		check(bob.command("NORTH").contains("can't go that way") && bob.getMob().location() == westHall,
			"An invalid direction should leave Bob in the hall");
		final Room room = manager.getRoom();
		final String arrival = bob.command("EAST");
		check(arrival.contains("Guardroom") && bob.getMob().location() == room,
			"Ordinary movement should show the destination room and update Bob's room: " + arrival);

		final ExplorationContext approach = CMLib.parties().explorationContext(bob.getMob());
		final double actions = bob.getMob().actions();
		check(bob.command("TACTICALMAP").contains("Use SURVEY"),
			"The combat map should tell exploring players how to view the room layout");
		final String survey = plainText(bob.command("SURVEY"));
		check(survey.contains("Tactical survey") && survey.contains("A B C D E")
			&& survey.contains("1  . .|. . .") && survey.contains("2 =. . # . .") && survey.contains("3  . T . . .")
			&& survey.contains("West to West Hall (beside A2)") && survey.contains("South to South Hall (beside C4)")
			&& survey.contains("Possible starts from the west doorway: A2, A3, A1, A4") && !survey.contains("C4, D4"),
			"The empty room survey should show its terrain, wall and both entrances: " + survey);
		final ExplorationContext after = CMLib.parties().explorationContext(bob.getMob());
		check(manager.getEncounter() == null && !bob.getMob().isInCombat() && bob.getMob().location() == room
			&& bob.getMob().actions() == actions && after.entrySide == approach.entrySide && after.activity == approach.activity,
			"Survey should leave encounter state, actions, room and approach alone");

		final Exit south = room.getExitInDir(Directions.SOUTH);
		final int originalExitDisposition = south.basePhyStats().disposition();
		south.basePhyStats().setDisposition(originalExitDisposition | PhyStats.IS_HIDDEN);
		south.recoverPhyStats();
		try
		{
			final String hiddenExit = bob.command("SURVEY");
			check(hiddenExit.contains("West to West Hall (beside A2)") && !hiddenExit.contains("South to "),
				"Survey must hide the coordinates of a concealed exit");
		}
		finally
		{
			south.basePhyStats().setDisposition(originalExitDisposition);
			south.recoverPhyStats();
		}

		final int originalGuardDisposition = guard.basePhyStats().disposition();
		guard.basePhyStats().setDisposition(originalGuardDisposition | PhyStats.IS_INVISIBLE);
		guard.recoverPhyStats();
		room.bringMobHere(guard, false);
		manager.setTacticalHostilePosts(Collections.singletonMap(guard, GridCoordinate.parse("E2")));
		try
		{
			check(!CMLib.flags().canBeSeenBy(guard, bob.getMob()) && survey.equals(plainText(bob.command("SURVEY"))),
				"Adding an undetected creature should have no effect on the survey");
		}
		finally
		{
			guard.basePhyStats().setDisposition(originalGuardDisposition);
			guard.recoverPhyStats();
		}
		check(bob.command("LOOK").contains("A guard stands here"), "LOOK should still describe visible creatures");
		check(bob.command("SURVEY").contains("Guard [E2]"), "Survey should show the guard at its visible post");

		bob.command("WEST");
		check(bob.getMob().location() == westHall && manager.getEncounter() == null,
			"Bob should be free to leave after surveying");
	}

	private static String plainText(final String output)
	{
		return CMStrings.removeColors(output).replace("\r", "").trim();
	}

	private static TacticalLayout checkPartyArrival(final EncounterManager manager, final TestPlayer alice,
													final TestPlayer bob, final MOB guard, final List<Runnable> tasks)
	{
		check(alice.command("PARTY", "CREATE").contains("You created a party"), "Alice should create a party");
		follow(alice, bob);
		manager.setEntryTrigger(batch -> guard);
		alice.command("EAST");

		final GeneralEncounter encounter = (GeneralEncounter)manager.getEncounter();
		check(encounter != null && encounter.getParticipants().size() == 3, "The west arrival should open with two players and the guard");
		checkPlacement(encounter, 0, alice.getMob(), Directions.WEST, "A2");
		checkPlacement(encounter, 1, bob.getMob(), Directions.WEST, "A3");
		checkPlacement(encounter, 2, guard, ExplorationContext.UNKNOWN_ENTRY, "E2");

		final String escape = alice.command("WEST");
		check(escape.contains("can't leave through a room exit") && alice.getMob().location() == manager.getRoom(),
			"Normal movement through a valid room exit must be blocked during tactical combat");
		checkResources(encounter, encounter.getParticipants().get(0), "A2", 3, 0);

		final TacticalLayout layout = encounter.tacticalLayout().orElseThrow(AssertionError::new);
		check(layout.terrainAt(GridCoordinate.parse("C2")).orElse(null) == GridTerrain.SOLID_OBSTACLE
			&& layout.hasWall(GridEdge.between(GridCoordinate.parse("B1"), GridCoordinate.parse("C1"))),
			"The live encounter should use the authored guardroom terrain and wall");

		checkMovementTurn(encounter, alice, bob);
		checkGuardHandoff(encounter, alice, bob, tasks);
		finish(manager, encounter);
		check(Boolean.FALSE.equals(browserSnapshot(alice).get("active")), "The closed encounter should clear the browser view");
		manager.setEntryTrigger(null);

		check(alice.command("WEST").contains("West Hall") && alice.getMob().location() != manager.getRoom(),
			"Completing the encounter must make ordinary exit movement available again");
		return layout;
	}

	private static void checkMovementTurn(final GeneralEncounter encounter, final TestPlayer alice, final TestPlayer bob)
	{
		final EncounterParticipant leader = encounter.getParticipants().get(0);
		final EncounterParticipant ally = encounter.getParticipants().get(1);
		check(encounter.getState() == GeneralEncounter.State.ACTIVE && encounter.getCurrentParticipant() == leader,
			"The configured guardroom should start the opener's movement turn");
		final TacticalTextUpdates aliceText = new TacticalTextUpdates();
		final TacticalTextUpdates bobText = new TacticalTextUpdates();
		check(aliceText.poll(alice.getMob()).contains("Your turn") && aliceText.poll(alice.getMob()).isEmpty(),
			"The opener should receive a turn map once and stay quiet until something changes");
		check(bobText.poll(bob.getMob()).contains("Turn: " + alice.getMob().name(bob.getMob()))
			&& bobText.poll(bob.getMob()).isEmpty(), "An observer should receive one compact turn update");

		check(alice.command("SURVEY").contains("Wait until the encounter ends"),
			"An active participant should use the combat map");
		final String map = alice.command("TACTICALMAP");
		check(map.contains("Tactical map") && map.contains("A B C D E") && map.contains("You [A2]")
			&& map.contains("Sight: Full Board") && map.contains("Guard [E2]") && map.contains("Your turn")
			&& map.contains("Actions: 3") && map.contains("West to West Hall (beside A2)") && map.contains("South to South Hall (beside C4)"),
			"The starting map should show the opener, guard, and action pool: " + map);

		final Session session = alice.getMob().session();
		session.setClientTelnetMode(Session.TELNET_GMCP, true);
		check(CMLib.protocol().processGmcp(session, "tactical.snapshot", Collections.emptyMap(), Collections.emptyMap()) == null,
			"A tactical snapshot should require the package subscription");
		checkBrowserMap(alice, map);
		checkCombatEntrances(alice);
		checkSightModes(encounter, alice);

		final String otherView = bob.command("TACTICALMAP");
		check(otherView.contains("You [A3]") && otherView.contains("Sight: Full Board") && otherView.contains("Guard [E2]")
			&& otherView.contains("Turn: " + alice.getMob().name(bob.getMob())),
			"The ally should see their own position and who is taking the turn: " + otherView);
		checkBrowserMap(bob, otherView);

		check(bob.command("STRIDE", "A4").contains("Wait for your turn")
			&& ally.getActionsRemaining() == 0 && encounter.positionOf(ally).get().equals(GridCoordinate.parse("A3")),
			"An off-turn request should preserve the ally's state");
		check(alice.command("STRIDE", "E1").contains("in one Stride"),
			"A destination beyond Speed should be rejected without a partial move");
		checkResources(encounter, leader, "A2", 3, 0);

		final String first = alice.command("STRIDE", "B1");
		check(first.contains("Stride to B1 (5 ft)") && first.contains("1  . @|. . .")
			&& first.contains("You [B1]") && first.contains("Actions: 2"),
			"First Stride should spend one action and redraw the moved marker: " + first);
		checkResources(encounter, leader, "B1", 2, 1);
		final String moveUpdate = bobText.poll(bob.getMob());
		check(moveUpdate.contains(alice.getMob().name(bob.getMob())) && moveUpdate.contains("moved to B1")
			&& !moveUpdate.contains("Tactical map") && bobText.poll(bob.getMob()).isEmpty(),
			"An off-turn viewer should receive one compact movement update");

		final String wall = alice.command("STRIDE", "C1");
		check(wall.contains("wall between B1 and C1") && wall.contains("can't reach C1 in one Stride"),
			"A failed adjacent Stride should identify the wall at the direct step: " + wall);
		checkResources(encounter, leader, "B1", 2, 1);

		check(alice.command("STRIDE", "C2").contains("can't stand on C2"), "The pillar must block a destination");
		check(alice.command("STRIDE", "A3").contains("already on A3"), "The ally's tile must block a destination");
		checkResources(encounter, leader, "B1", 2, 1);

		check(alice.command("STRIDE", "A2").contains("Stride to A2 (10 ft)"),
			"The next diagonal must cost ten feet after one earlier diagonal");
		checkResources(encounter, leader, "A2", 1, 2);

		final String throughAlly = alice.command("STRIDE", "A4");
		check(throughAlly.contains("Stride to A4 (10 ft)") && throughAlly.contains("You [A4]")
			&& throughAlly.contains("Sight: Limited") && throughAlly.contains("2 =. . # . 3") && throughAlly.contains("Guard [E2]")
			&& throughAlly.contains("Turn: " + bob.getMob().name(alice.getMob())),
			"The third Stride should reveal the guard, cross the ally, and hand off the turn: " + throughAlly);
		checkResources(encounter, leader, "A4", 0, 2);
		checkResources(encounter, ally, "A3", 3, 0);
		final String turnUpdate = bobText.poll(bob.getMob());
		check(turnUpdate.contains("Tactical map") && turnUpdate.contains("Your turn") && turnUpdate.contains("Actions: 3"),
			"The next player's automatic turn map should show their current actions");
		check(aliceText.poll(alice.getMob()).contains("Turn: " + bob.getMob().name(alice.getMob())),
			"The previous player should see whose turn it is");

		checkBrowserMap(alice, alice.command("TACTICALMAP"));
		checkBrowserMap(bob, bob.command("TACTICALMAP"));
		check(encounter.meleeTerrain(leader, encounter.getParticipants().get(2)).orElse(null) == TacticalMelee.Result.CLEAR,
			"Terrain results should use the new position even when the target is outside ordinary melee reach");
	}

	private static void checkGuardHandoff(final GeneralEncounter encounter, final TestPlayer alice,
										   final TestPlayer bob, final List<Runnable> tasks)
	{
		final EncounterParticipant leader = encounter.getParticipants().get(0);
		final EncounterParticipant ally = encounter.getParticipants().get(1);
		final EncounterParticipant guard = encounter.getParticipants().get(2);
		alice.getMob().curState().setHitPoints(20);
		bob.getMob().curState().setHitPoints(20);

		check(bob.command("STRIDE", "A1").contains("Stride to A1")
			&& bob.command("STRIDE", "A3").contains("Stride to A3"), "Bob should spend his first two actions moving");
		check(tasks.isEmpty(), "The guard should wait while Bob has an action left");
		check(bob.command("STRIDE", "A2").contains("Stride to A2") && tasks.size() == 1
			&& encounter.getCurrentParticipant() == guard, "The last Stride should schedule exactly one guard turn");
		checkResources(encounter, ally, "A2", 0, 0);
		final String limited = bob.command("TACTICALMAP", "LIMITED");
		check(!limited.contains("Guard") && limited.contains(alice.getMob().name(bob.getMob())),
			"Bob should see Alice but not the guard from A2");
		final int aliceBefore = alice.output().length();
		final int bobBefore = bob.output().length();

		final GridCoordinate post = encounter.positionOf(guard).get();
		final Runnable guardTurn = tasks.get(0);
		guardTurn.run();
		guardTurn.run();
		final int nextTask = EncounterNpcTurnTest.finishNpcTurn(tasks,1,encounter);
		final GridCoordinate attackTile = encounter.positionOf(guard).get();
		final EncounterParticipant injured = alice.getMob().curState().getHitPoints() < 20 ? leader : ally;
		check(encounter.getRound() == 2 && encounter.getCurrentParticipant() == leader && tasks.size() == nextTask,
			"The scheduled guard should return control for round two after its last action");
		check(!post.equals(attackTile) && injured.getMob().curState().getHitPoints() == 19 && guard.getAttackCount() < 3
			&& MeleeStrikeRules.distanceFeet(attackTile, encounter.positionOf(injured).get()) <= 5
			&& encounter.meleeTerrain(guard, injured).get().hasOpenPath(),
			"The guard should spend actions approaching before a legal melee hit: " + attackTile);
		checkResources(encounter, leader, "A4", 3, 0);

		final String injuredFeed = injured == leader ? alice.output().substring(aliceBefore) : bob.output().substring(bobBefore);
		check(injuredFeed.contains("strikes you. Your HP: 19."), "The target should see their own HP");
		final String observerFeed = injured == leader ? bob.output().substring(bobBefore) : alice.output().substring(aliceBefore);
		check(!observerFeed.contains("HP:"), "Observers should only see strike feedback rather than a target's private HP");

		check(alice.command("ENDTURN").contains("You ended your turn") && encounter.getCurrentParticipant() == ally
			&& leader.getActionsRemaining() == 0, "ENDTURN should hand off even with all three actions remaining");

		bob.command("TACTICALMAP", "FULL");
		final int fullBefore = bob.output().length();
		bob.command("ENDTURN");
		EncounterNpcTurnTest.finishNpcTurn(tasks,nextTask,encounter);
		final String fullFeed = bob.output().substring(fullBefore);
		check(fullFeed.contains("Guard strikes ") || fullFeed.contains("Guard misses "),
			"Full Board should name the guard when it attacks: " + fullFeed);
	}

	private static void checkCombatEntrances(final TestPlayer viewer)
	{
		final Exit south = viewer.getMob().location().getExitInDir(Directions.SOUTH);
		final int originalDisposition = south.basePhyStats().disposition();
		south.basePhyStats().setDisposition(originalDisposition | PhyStats.IS_HIDDEN);
		south.recoverPhyStats();
		try
		{
			final String map = viewer.command("TACTICALMAP");
			check(map.contains("West to West Hall (beside A2)") && !map.contains("South to "),
				"A concealed entrance should be excluded from the combat map");
			checkBrowserMap(viewer, map);
		}
		finally
		{
			south.basePhyStats().setDisposition(originalDisposition);
			south.recoverPhyStats();
		}
	}

	private static void checkSightModes(final GeneralEncounter encounter, final TestPlayer alice)
	{
		final EncounterParticipant mover = encounter.getParticipants().get(0);
		final EncounterParticipant guard = encounter.getParticipants().get(2);
		final MOB guardMob = guard.getMob();
		final String limited = alice.command("TACTICALMAP", "LIMITED");
		check(limited.contains("Sight: Limited") && limited.contains("2 =@ . # . .") && !limited.contains("Guard")
			&& limited.contains("You [A2]") && limited.contains("Actions: 3"),
			"Limited sight should hide the screened guard from the grid and legend: " + limited);
		checkBrowserMap(alice, limited);
		check(encounter.meleeTerrain(mover, guard).orElse(null) == TacticalMelee.Result.BLOCKED,
			"The guard's melee path should be blocked in Limited");
		final int guardHP = guardMob.curState().getHitPoints();
		final String concealedStrike = alice.command("STRIKE", "Guard");
		check(concealedStrike.contains("Choose a visible opposing participant")
			&& concealedStrike.equals(alice.command("STRIKE", "Missing combatant"))
			&& guardMob.curState().getHitPoints() == guardHP && mover.getAttackCount() == 0,
			"A guessed hidden target and a missing target should produce the same rejection without damage or attack usage");
		checkResources(encounter, mover, "A2", 3, 0);

		final String full = alice.command("TACTICALMAP", "FULL");
		check(full.contains("Sight: Full Board") && full.contains("2 =@ . # . 3") && full.contains("Guard [E2]"),
			"Full Board should restore the same guard marker and legend entry: " + full);
		checkBrowserMap(alice, full);
		check(encounter.meleeTerrain(mover, guard).orElse(null) == TacticalMelee.Result.BLOCKED,
			"Showing the guard on Full Board should leave the melee path blocked");

		final int disposition = guardMob.basePhyStats().disposition();
		guardMob.basePhyStats().setDisposition(disposition | PhyStats.IS_INVISIBLE);
		guardMob.recoverPhyStats();
		try
		{
			check(!alice.command("TACTICALMAP").contains("Guard"), "Full Board must honor existing visibility permissions");
			check(alice.command("STRIKE", "Guard").equals(concealedStrike) && guardMob.curState().getHitPoints() == guardHP,
				"Full Board should conceal an invisible target in both the map and Strike feedback");
			check(!alice.command("TACTICALMAP", "LIMITED").contains("Guard"), "Limited must honor existing visibility permissions");
		}
		finally
		{
			guardMob.basePhyStats().setDisposition(disposition);
			guardMob.recoverPhyStats();
		}
		checkResources(encounter, mover, "A2", 3, 0);
		checkResources(encounter, guard, "E2", 0, 0);
	}

	private static void checkBrowserMap(final TestPlayer viewer, final String expectedMap)
	{
		final MiniJSON.JSONObject browser = browserSnapshot(viewer);
		final String plain = CMStrings.removeColors(expectedMap).replace("\n\r", "\n").replace("\r\n", "\n").trim();
		check(Boolean.TRUE.equals(browser.get("active")) && plain.equals(browser.get("text")),
			"The browser snapshot must match the viewer's text map: " + browser);
		final MiniJSON.JSONObject board = (MiniJSON.JSONObject)browser.get("board");
		check(board != null && ((Object[])board.get("columns")).length == 5
			&& ((Object[])board.get("rows")).length == 4
			&& (((Object[])board.get("doors")).length > 0) == plain.contains("\nDoorways\n"),
			"The browser should get the same guardroom bounds and visible doorway edges");
	}

	private static MiniJSON.JSONObject browserSnapshot(final TestPlayer viewer)
	{
		final Session session = viewer.getMob().session();
		session.setClientTelnetMode(Session.TELNET_GMCP, true);
		final Map<String, Double> packages = new HashMap<>();
		packages.put("tactical", Double.valueOf(1));
		packages.put("tacticalboard", Double.valueOf(1));
		final byte[] response = CMLib.protocol().processGmcp(session, "tactical.snapshot", packages, Collections.emptyMap());
		check(response != null && response.length > 5 && response[0] == (byte)Session.TELNET_IAC
			&& response[1] == (byte)Session.TELNET_SB && response[2] == (byte)Session.TELNET_GMCP
			&& response[response.length - 1] == (byte)Session.TELNET_SE,
			"A subscribed viewer should receive a framed GMCP response");
		final String packet = new String(response, 3, response.length - 5, StandardCharsets.US_ASCII);
		final String prefix = "tactical.snapshot ";
		check(packet.startsWith(prefix), "Expected a tactical snapshot package");
		try
		{
			return new MiniJSON().parseObject(packet.substring(prefix.length()));
		}
		catch(final MiniJSON.MJSONException error)
		{
			throw new AssertionError("Invalid tactical snapshot JSON", error);
		}
	}

	private static void checkResources(final GeneralEncounter encounter, final EncounterParticipant participant,
									   final String tile, final int actions, final int diagonals)
	{
		check(GridCoordinate.parse(tile).equals(encounter.positionOf(participant).orElse(null))
			&& participant.getActionsRemaining() == actions && participant.getDiagonalCount() == diagonals,
			"Expected " + tile + ", " + actions + " actions, and " + diagonals + " diagonals");
	}

	private static void checkManualOpening(final EncounterManager manager, final TestPlayer alice,
										   final TestPlayer bob, final MOB guard, final Room southHall,
										   final TacticalLayout layout)
	{
		southHall.bringMobHere(bob.getMob(), false);
		southHall.bringMobHere(alice.getMob(), false);
		alice.command("NORTH");

		// A teammate who is already here keeps their place in the merged opening roster.
		manager.getRoom().bringMobHere(bob.getMob(), false);
		final int openerDisposition = alice.getMob().basePhyStats().disposition();
		alice.getMob().basePhyStats().setDisposition(openerDisposition | PhyStats.IS_INVISIBLE);
		alice.getMob().recoverPhyStats();
		final int originalDisposition = bob.getMob().basePhyStats().disposition();
		bob.getMob().basePhyStats().setDisposition(originalDisposition | PhyStats.IS_SLEEPING);
		bob.getMob().recoverPhyStats();
		try
		{
			final int guardHP = guard.curState().getHitPoints();
			final int bobBefore = bob.output().length();
			check(alice.command("KILL", "Guard").contains("Tactical map"), "The manual opening should display the tactical map");
			final String opening = bob.output().substring(bobBefore);
			check(opening.contains("Turn: Unseen participant") && !opening.contains(alice.getMob().Name()),
				"Even the opening announcement should conceal a hidden participant: " + opening);

			final GeneralEncounter south = (GeneralEncounter)manager.getEncounter();
			checkPlacement(south, 0, alice.getMob(), Directions.SOUTH, "C4");
			check(south.getParticipants().size() == 3 && south.getParticipants().get(1).getMob() == bob.getMob()
				&& south.positionOf(south.getParticipants().get(1)).isPresent(),
				"The sleeping party member should be enrolled and placed");
			checkPlacement(south, 2, guard, ExplorationContext.UNKNOWN_ENTRY, "E2");
			check(south.getCurrentParticipant() == south.getParticipants().get(0)
				&& south.getCurrentParticipant().getActionsRemaining() == 3 && guard.curState().getHitPoints() == guardHP
				&& !guard.isInCombat() && !alice.getMob().isInCombat(),
				"The tactical opening should grant the opener's turn without resolving a native attack");
			check(south.tacticalLayout().orElse(null) == layout, "New encounters may reuse the immutable layout");
			finish(manager, south);
		}
		finally
		{
			alice.getMob().basePhyStats().setDisposition(openerDisposition);
			alice.getMob().recoverPhyStats();
			bob.getMob().basePhyStats().setDisposition(originalDisposition);
			bob.getMob().recoverPhyStats();
			southHall.bringMobHere(bob.getMob(), false);
		}

		southHall.bringMobHere(alice.getMob(), false);
		manager.getRoom().bringMobHere(alice.getMob(), false);
		check(alice.command("KILL", "Guard").contains("Tactical map"), "Manual opening should also allow an unknown entry");

		final GeneralEncounter unknown = (GeneralEncounter)manager.getEncounter();
		checkPlacement(unknown, 0, alice.getMob(), ExplorationContext.UNKNOWN_ENTRY, "B2");
		check(unknown.endTurn(unknown.getCurrentParticipant()), "The opener should end the test turn");
		final String hiddenTurn = alice.command("TACTICALMAP", "LIMITED");
		check(hiddenTurn.contains("Turn: Unseen participant") && !hiddenTurn.contains("Guard"),
			"The turn line must not name a guard screened from the viewer: " + hiddenTurn);
		final String hiddenTurnUpdate = new TacticalTextUpdates().poll(alice.getMob());
		check(hiddenTurnUpdate.contains("Turn: Unseen participant") && !hiddenTurnUpdate.contains("Guard"),
			"Automatic text updates must honor the same turn visibility");
		finish(manager, unknown);
	}

	private static void checkRescue(final ScheduledRoom room, final TestPlayer alice, final TestPlayer bob, final Room westHall)
	{
		westHall.bringMobHere(bob.getMob(), false);
		alice.getMob().curState().setHitPoints(1);
		int nextTask = room.tasks.size();

		alice.command("KILL", "Guard");
		final GeneralEncounter encounter = (GeneralEncounter)room.getEncounterManager().getEncounter();
		final EncounterParticipant opener = encounter.getParticipants().get(0);
		final GridCoordinate originalTile = encounter.positionOf(opener).get();
		check(!alice.command("TACTICALMAP", "LIMITED").contains("Guard"), "The guard should be screened from Alice");
		check(alice.command("ENDTURN").contains("You ended your turn"), "The opener should hand off to the guard");
		final int beforeKnockout = alice.output().length();
		nextTask = EncounterNpcTurnTest.finishNpcTurn(room.tasks,nextTask,encounter);
		final String knockoutFeed = alice.output().substring(beforeKnockout);
		final int hit = knockoutFeed.indexOf("strikes you. Your HP: 0.");
		check(hit >= 0 && knockoutFeed.indexOf("You fall unconscious", hit) > hit,
			"A victim should see their HP before the knockout: " + knockoutFeed);
		check(encounter.getState() == GeneralEncounter.State.AWAITING_RESCUE
			&& room.tasks.size() == nextTask + 1, "The guard should knock out Alice and schedule one rescue deadline");
		check(originalTile.equals(encounter.positionOf(opener).orElse(null)) && encounter.getCurrentParticipant() == null,
			"The paused encounter should keep Alice on her tile without an active turn");

		final String downed = alice.command("TACTICALMAP", "FULL");
		check(downed.contains("Unconscious | Last visible map") && downed.contains("Waiting for rescue")
			&& downed.contains("Sight: Limited"),
			"The knocked-out viewer should retain their selected view");
		checkBrowserMap(alice, downed);

		final int pausedRound = encounter.getRound();
		final Runnable deadline = room.tasks.get(nextTask++);
		check(bob.command("EAST").contains("Rescue succeeded"), "A teammate should be able to rescue by walking in");
		deadline.run();
		check(encounter.getState() == GeneralEncounter.State.ACTIVE && encounter.getRound() == pausedRound + 1
			&& room.tasks.size() == nextTask + 1, "Rescue should open a new round and invalidate the old deadline");
		checkPlacement(encounter, 2, bob.getMob(), Directions.WEST, "A2");
		EncounterNpcTurnTest.finishNpcTurn(room.tasks,nextTask,encounter);
		final String rescuedMove = bob.command("STRIDE", "A1");
		final String rescueMap = bob.command("TACTICALMAP");
		check(rescuedMove.contains("Stride to A1")
			&& rescueMap.contains(originalTile.label() + "] (#1) | 0/"
				+ alice.getMob().maxState().getHitPoints() + " HP (unconscious)"),
			"The rescuer should be able to act while the fallen player keeps their tile: " + rescuedMove + rescueMap);

		final String afterRescue = alice.command("TACTICALMAP");
		check(afterRescue.contains("Waiting for the fight to end") && !afterRescue.contains(bob.getMob().Name()),
			"The banner should track rescue without adding the new combatant to the frozen board");
		checkBrowserMap(alice, afterRescue);

		finish(room.getEncounterManager(), encounter);
		check(EncounterHealth.recoverPlayer(alice.getMob()),
			"Recover the fixture player before testing another opening");
	}

	private static void checkVictory(final EncounterManager manager, final TestPlayer alice, final TestPlayer bob,
									 final MOB guard, final Room southHall)
	{
		southHall.bringMobHere(bob.getMob(), false);
		southHall.bringMobHere(alice.getMob(), false);
		alice.command("NORTH");
		final int guardHP = guard.curState().getHitPoints();
		guard.curState().setHitPoints(1);
		try
		{
			check(alice.command("KILL", "Guard").contains("Tactical map"), "The Guardroom should open for a rematch");
			check(alice.command("STRIKE", "Guard").contains("out of Strike reach"), "The Guardroom should reject a distant opening Strike");
			check(alice.command("STRIDE", "D3").contains("Stride to D3"), "The player should be able to close in from the south entry");
			check(alice.command("STRIKE", "Guard").contains("Victory!") && manager.getEncounter() == null
				&& EncounterHealth.isKnockedOut(guard),
				"A legal hit should finish a Guardroom fight and release the room");
		}
		finally
		{
			EncounterHealth.resetEnemy(guard, guardHP);
		}
	}

	private static void checkFullEntrance(final EncounterManager manager, final TestPlayer alice, final TestPlayer bob,
										  final Room westHall, final MOB guard, final String suffix)
	{
		westHall.bringMobHere(alice.getMob(), false);
		westHall.bringMobHere(bob.getMob(), false);
		alice.getMob().baseCharStats().setStat(CharStats.STAT_CHARISMA, 24);
		alice.getMob().recoverCharStats();
		bob.command("FOLLOW", alice.getMob().Name());
		check(bob.getMob().amFollowing() == alice.getMob(), "Bob should rejoin the westbound group");
		try(TestPlayer carol = new TestPlayer("Carol" + suffix, westHall);
			TestPlayer dan = new TestPlayer("Dan" + suffix, westHall);
			TestPlayer eve = new TestPlayer("Eve" + suffix, westHall))
		{
			follow(alice, carol);
			follow(alice, dan);
			follow(alice, eve);
			manager.setEntryTrigger(batch -> guard);
			final String feedback = alice.command("EAST");
			check(feedback.contains("Encounter setup failed") && feedback.contains("No free tactical starting tile"),
				"An overfull board should explain why combat cannot start: " + feedback);
			for(final TestPlayer player : new TestPlayer[] {alice, bob, carol, dan, eve})
				check(player.getMob().location() == manager.getRoom(), "An overfull entrance should preserve the completed travel");
			check(manager.getEncounter() == null && !manager.restricts(alice.getMob()),
				"An overfull entrance should publish no partial encounter");
		}
		finally
		{
			manager.setEntryTrigger(null);
		}
	}

	private static void checkDefaultRoom(final Room westHall, final Room guardroom, final MOB guard,
										 final TacticalLayout authored, final String suffix)
	{
		System.setProperty(DEFAULT_PROPERTY, "true");
		check(CMLib.tacticalRooms().layoutFor(guardroom).get().layout() == authored,
			"The explicit guardroom layout must take precedence over the area's fallback");

		final String enabledArea = System.setProperty(AREA_PROPERTY, "Outside" + suffix);
		try
		{
			check(!CMLib.tacticalRooms().layoutFor(westHall).isPresent(),
				"The default must be limited to the enabled encounter area");
		}
		finally
		{
			restoreProperty(AREA_PROPERTY, enabledArea);
		}

		final TacticalRoomLayout fallback = CMLib.tacticalRooms().layoutFor(westHall).orElseThrow(AssertionError::new);
		check(fallback.layout().width() == 7 && fallback.layout().height() == 7
			&& fallback.entranceStarts(Directions.EAST).size() == 6,
			"The default should provide open terrain and starting spaces for the standard party");

		westHall.bringMobHere(guard, false);
		try(TestPlayer explorer = new TestPlayer("Default" + suffix, westHall))
		{
			final String survey = explorer.command("SURVEY");
			check(survey.contains("East to Guardroom (beside G4)") && !survey.contains("West to ") && !survey.contains("South to "),
				"The default survey should label only visible exits");

			final String opening = explorer.command("KILL", "Guard");
			check(opening.contains("Tactical map") && opening.contains("East to Guardroom (beside G4)"),
				"A default layout should show its visible entrance when combat opens");
			final EncounterManager manager = westHall.getEncounterManager();
			final GeneralEncounter encounter = (GeneralEncounter)manager.getEncounter();
			check(encounter.tacticalLayout().orElse(null) == fallback.layout(), "Survey and combat must share the default grid");
			checkPlacement(encounter, 0, explorer.getMob(), ExplorationContext.UNKNOWN_ENTRY, "C4");
			checkPlacement(encounter, 1, guard, ExplorationContext.UNKNOWN_ENTRY, "E4");
			finish(manager, encounter);
		}
	}

	private static void checkPlacement(final GeneralEncounter encounter, final int index, final MOB mob, final int entry,
									   final String coordinate)
	{
		final EncounterParticipant participant = encounter.getParticipants().get(index);
		final ExplorationContext approach = participant.getApproach();
		check(participant.getMob() == mob && (approach == null ? ExplorationContext.UNKNOWN_ENTRY : approach.entrySide) == entry,
			"The encounter should keep the participant's recorded approach");
		check(GridCoordinate.parse(coordinate).equals(encounter.positionOf(participant).orElse(null)),
			mob.Name() + " should start at " + coordinate);
	}

	private static void checkInvalidLayouts()
	{
		rejectLayout("terrain=../.\narrivals=A1\nnpcs=B1", "rows");
		rejectLayout("terrain=.#\narrivals=A1\nnpcs=A1\nentry.west=B1", "B1");
		rejectLayout("terrain=..\narrivals=A1\nnpcs=A1\nwalls=A1:C1", "edge");
		rejectLayout("terrain=..\narrivals=A1\nnpcs=B1\ndoor.west=B1", "door.west");
	}

	private static void rejectLayout(final String source, final String errorText)
	{
		try
		{
			TacticalRoomLayout.parse(source);
		}
		catch(final IllegalArgumentException error)
		{
			check(error.getMessage().contains(errorText), "Unexpected layout error " + error.getMessage());
			return;
		}
		throw new AssertionError("Invalid authored layout was accepted");
	}

	private static void follow(final TestPlayer leader, final TestPlayer member)
	{
		final String id = PartyInviteCommandTest.sentId(leader.command("PARTY", "INVITE", member.getMob().Name()));
		check(member.command("PARTY", "ACCEPT", id).contains("You joined the party"), "The follower should join the party");
		final String response = member.command("FOLLOW", leader.getMob().Name());
		check(member.getMob().amFollowing() == leader.getMob(), member.getMob().Name() + " should follow the leader. " + response);
	}

	/** Captures live encounter callbacks so the test can run guard turns without sleeping. */
	private static final class ScheduledRoom extends StdRoom
	{
		private final List<Runnable> tasks = new ArrayList<>();
		private final EncounterManager owner = new EncounterManager(this, () -> 0L, (task, delay) -> tasks.add(task), sides -> sides == 20 ? 14 : 1);

		/** {@inheritDoc} */
		@Override
		public EncounterManager getEncounterManager()
		{
			return owner;
		}
	}

	private static Room room(final Area area, final String name)
	{
		final Room room = CMClass.getLocale("StdRoom");
		nameRoom(room, area, name);
		return room;
	}

	private static void nameRoom(final Room room, final Area area, final String name)
	{
		room.setArea(area);
		room.basePhyStats().setDisposition(PhyStats.IS_LIGHTSOURCE);
		room.recoverPhyStats();
		room.setRoomID(area.Name() + "#" + name);
		room.setDisplayText(name);
	}

	private static void connect(final Room hall, final int outward, final Room room, final int entry)
	{
		hall.setRawExit(outward, CMClass.getExit("Open"));
		hall.rawDoors()[outward] = room;
		room.setRawExit(entry, CMClass.getExit("Open"));
		room.rawDoors()[entry] = hall;
	}

	private static void finish(final EncounterManager manager, final GeneralEncounter encounter)
	{
		check(manager.completeEncounter(encounter), "The active encounter should complete");
	}

	private static void restoreProperty(final String key, final String previous)
	{
		if(previous == null)
			System.clearProperty(key);
		else
			System.setProperty(key, previous);
	}

	private static void check(final boolean condition, final String message)
	{
		if(!condition)
			throw new AssertionError(message);
	}
}
