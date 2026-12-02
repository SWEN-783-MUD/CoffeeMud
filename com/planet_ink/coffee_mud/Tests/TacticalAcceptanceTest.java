package com.planet_ink.coffee_mud.Tests;

import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import com.planet_ink.coffee_mud.Areas.interfaces.Area;
import com.planet_ink.coffee_mud.Combat.EncounterHealth;
import com.planet_ink.coffee_mud.Combat.CombatProfile;
import com.planet_ink.coffee_mud.Combat.EncounterManager;
import com.planet_ink.coffee_mud.Combat.EncounterParticipant;
import com.planet_ink.coffee_mud.Combat.GeneralEncounter;
import com.planet_ink.coffee_mud.Combat.TacticalTextUpdates;
import com.planet_ink.coffee_mud.Common.interfaces.PhyStats;
import com.planet_ink.coffee_mud.Libraries.CMTacticalRooms;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.Tests.PartyInviteCommandTest.TestPlayer;
import com.planet_ink.coffee_mud.core.CMClass;
import com.planet_ink.coffee_mud.core.tactical.EncounterOccupancy;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.TacticalRoomLayout;

/** Tests tactical presentation and occupancy with a controlled larger roster. */
public class TacticalAcceptanceTest extends StdTest
{
	private static final String LIMITED_PROPERTY = "coffeemud.tacticalLimitedSightByDefault";

	/** {@inheritDoc} */
	@Override
	public String ID()
	{
		return "TacticalAcceptanceTest";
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
		area.setName("Acceptance" + suffix);
		final Room room = new com.planet_ink.coffee_mud.Locales.StdRoom()
		{
			private final int[] attackRolls = {11, 16, 20};
			private int attackRoll;
			private final EncounterManager owner = new EncounterManager(this, () -> 0L, (task, delay) -> { },
				sides -> sides == 20 ? attackRolls[attackRoll++ % attackRolls.length] : 1);

			@Override public EncounterManager getEncounterManager() { return owner; }
		};
		room.setArea(area);
		room.basePhyStats().setDisposition(PhyStats.IS_LIGHTSOURCE);
		room.recoverPhyStats();
		room.setRoomID(area.Name() + "#1");

		final MOB firstGuard = CMClass.getMOB("StdMOB");
		final MOB secondGuard = CMClass.getMOB("StdMOB");
		firstGuard.setName("Guard");
		secondGuard.setName("Guard");
		room.bringMobHere(firstGuard, false);
		room.bringMobHere(secondGuard, false);

		try(TestPlayer alice = new TestPlayer("Alice" + suffix, room);
			TestPlayer bob = new TestPlayer("Bob" + suffix, room);
			TestPlayer carol = new TestPlayer("Carol" + suffix, room))
		{
			checkRoomAssignments(area, room);
			check(alice.command("PARTY", "CREATE").contains("You created a party"), "Alice should create a party");
			join(alice, bob);
			join(alice, carol);

			final TacticalRoomLayout authored = TacticalRoomLayout.parse(
				"terrain=_#..../....../.#....\narrivals=A2 B2 F2\nnpcs=D2 E1");
			final EncounterOccupancy<EncounterParticipant> occupancy = new EncounterOccupancy<>(authored.layout());
			final EncounterParticipant opener = new EncounterParticipant(alice.getMob());
			final EncounterParticipant ally = new EncounterParticipant(bob.getMob());
			final EncounterParticipant scout = new EncounterParticipant(carol.getMob());
			final EncounterParticipant guard = new EncounterParticipant(firstGuard);
			final EncounterParticipant lookout = new EncounterParticipant(secondGuard);
			final List<EncounterParticipant> roster = Arrays.asList(opener, ally, scout, guard, lookout);

			place(occupancy, opener, "A2");
			place(occupancy, ally, "B2");
			place(occupancy, scout, "F2");
			place(occupancy, guard, "D2");
			place(occupancy, lookout, "E1");

			final GeneralEncounter encounter = fixtureEncounter(roster, authored, occupancy);
			final EncounterManager manager = room.getEncounterManager();
			check(manager.trySetEncounter(encounter) && manager.activateEncounter(encounter), "Fixture should be active");
			try
			{
				checkVisibility(alice, bob, carol, secondGuard, lookout, occupancy);
				checkKnockout(alice, bob, manager, encounter, opener, ally, occupancy);
				checkDefeat(alice, carol, manager, encounter, opener, guard);
			}
			finally
			{
				manager.completeEncounter(encounter);
			}
			checkStrikeTargets(manager, alice, bob, firstGuard, secondGuard);
			checkStaffReach(manager, alice, bob, firstGuard);
			checkRescuePlacementRollback(alice.getMob(), secondGuard, bob.getMob(), carol.getMob());
			return null;
		}
		catch(final AssertionError | Exception error)
		{
			return error.toString();
		}
		finally
		{
			firstGuard.destroy();
			secondGuard.destroy();
			room.destroy();
			area.destroy();
		}
	}

	private static void checkRoomAssignments(final Area area, final Room firstRoom) throws Exception
	{
		final Room secondRoom = CMClass.getLocale("StdRoom");
		secondRoom.setArea(area);
		secondRoom.setRoomID(area.Name() + "#2");
		final Path manifest = Files.createTempFile(Paths.get("resources/tactical"), "acceptance-", ".properties");

		final String oldArea = System.setProperty("coffeemud.encounterArea", area.Name());
		final String oldManifest = System.setProperty("coffeemud.tacticalRoomAssignments", "tactical/" + manifest.getFileName());
		final String oldDefault = System.setProperty("coffeemud.tacticalDefaultLayouts", "true");
		try
		{
			final String data = firstRoom.roomID().toUpperCase(java.util.Locale.ROOT) + " = tactical/guardroom.properties\n"
				+ secondRoom.roomID() + " = tactical/default-room.properties\n";
			Files.write(manifest, data.getBytes(StandardCharsets.US_ASCII));

			final CMTacticalRooms layouts = new CMTacticalRooms();
			layouts.activate();
			check(layouts.layoutFor(firstRoom).get().layout().width() == 5, "An authored assignment should take precedence");
			check(layouts.layoutFor(secondRoom).get().layout().width() == 7, "A second room can use another layout");

			final String broken = firstRoom.roomID() + " = tactical/invalid-" + manifest.getFileName() + "\n";
			Files.write(manifest, broken.getBytes(StandardCharsets.US_ASCII));
			layouts.activate();
			try
			{
				layouts.layoutFor(firstRoom);
				throw new AssertionError("An invalid assignment must remain distinct from an unassigned room");
			}
			catch(final IllegalStateException expected)
			{
				check(layouts.layoutFor(secondRoom).isPresent(), "An unrelated room can still use the default");
			}
		}
		finally
		{
			restoreProperty("coffeemud.encounterArea", oldArea);
			restoreProperty("coffeemud.tacticalRoomAssignments", oldManifest);
			restoreProperty("coffeemud.tacticalDefaultLayouts", oldDefault);
			Files.deleteIfExists(manifest);
			secondRoom.destroy();
		}
	}

	private static void restoreProperty(final String key, final String previous)
	{
		if(previous == null)
			System.clearProperty(key);
		else
			System.setProperty(key, previous);
	}

	private static GeneralEncounter fixtureEncounter(final List<EncounterParticipant> roster,
													 final TacticalRoomLayout authored,
													 final EncounterOccupancy<EncounterParticipant> occupancy)
		throws ReflectiveOperationException
	{
		// Supply exact positions and two NPCs without changing production encounter initialization.
		final Constructor<GeneralEncounter> constructor = GeneralEncounter.class
			.getDeclaredConstructor(List.class, TacticalRoomLayout.class, EncounterOccupancy.class);
		constructor.setAccessible(true);

		final String previous = System.setProperty(LIMITED_PROPERTY, "true");
		try
		{
			return constructor.newInstance(roster, authored, occupancy);
		}
		finally
		{
			restoreProperty(LIMITED_PROPERTY, previous);
		}
	}

	private static void checkVisibility(final TestPlayer alice, final TestPlayer bob, final TestPlayer carol,
										final MOB secondGuard, final EncounterParticipant lookout,
										final EncounterOccupancy<EncounterParticipant> occupancy)
	{
		final String map = alice.command("TACTICALMAP");
		check(map.contains("Sight: Limited") && map.contains("Guard [D2] (#4)") && map.contains("Guard [E1] (#5)"),
			"Limited by default should still show two distinct visible guards: " + map);
		check(map.contains("C  " + carol.getMob().name(alice.getMob()) + " [F2]")
			&& carol.command("TACTICALMAP").contains("A  " + alice.getMob().name(carol.getMob()) + " [A2]"),
			"Allies should have consistent letters and occupants should not block sight along the corridor");
		check(alice.command("TACTICALMAP", "#4").contains("Guard [#4] is at D2")
			&& alice.command("TACTICALMAP", "#5").contains("Guard [#5] is at E1"),
			"Each selector should resolve the corresponding same-name guard");
		check(bob.command("TACTICALMAP", "FULL").contains("Sight: Full Board")
			&& alice.command("TACTICALMAP").contains("Sight: Limited"),
			"A player can override the default without changing another player's view");

		check(occupancy.relocate(lookout, GridCoordinate.parse("E1"), GridCoordinate.parse("E2")),
			"The lookout should move into the line of sight");
		check(alice.command("TACTICALMAP", "#5").contains("Guard [#5] is at E2")
			&& alice.command("TACTICALMAP").contains(carol.getMob().name(alice.getMob()) + " [F2]"),
			"The selector should stay stable and the moved guard should leave Carol visible");

		secondGuard.basePhyStats().setDisposition(PhyStats.IS_INVISIBLE);
		secondGuard.recoverPhyStats();
		final String hidden = alice.command("TACTICALMAP", "#5");
		final String unknown = alice.command("TACTICALMAP", "#z");
		check(hidden.equals(unknown) && hidden.contains("can't see a combatant"),
			"A concealed selector should have the same response as an unknown one");
	}

	private static void checkKnockout(final TestPlayer alice, final TestPlayer bob, final EncounterManager manager,
										   final GeneralEncounter encounter,
									   final EncounterParticipant opener, final EncounterParticipant ally,
									   final EncounterOccupancy<EncounterParticipant> occupancy)
	{
		check(alice.command("STRIDE", "A1").contains("can't stand on A1"),
			"A command should reject an omitted square inside the board");
		final int originalDisposition = bob.getMob().basePhyStats().disposition();
		bob.getMob().basePhyStats().setDisposition(originalDisposition | PhyStats.IS_SLEEPING);
		bob.getMob().recoverPhyStats();
		check(alice.command("STRIDE", "C2").contains("can't reach C2 in one Stride"),
			"Sleep alone should leave the doorway blocked");
		check(encounter.positionOf(opener).get().label().equals("A2") && opener.getActionsRemaining() == 3
			&& opener.getDiagonalCount() == 0, "Both rejections must preserve movement resources");

		bob.getMob().basePhyStats().setDisposition(originalDisposition);
		bob.getMob().recoverPhyStats();
		final TacticalTextUpdates updates = new TacticalTextUpdates();
		updates.poll(alice.getMob());
		final int allyHp = alice.getMob().curState().getHitPoints();
		final String allyHealth = allyHp + "/" + alice.getMob().maxState().getHitPoints() + " HP";
		final String downedHealth = "0/" + bob.getMob().maxState().getHitPoints() + " HP (unconscious)";
		bob.getMob().curState().setHitPoints(0);
		manager.continueTurns(encounter);
		check(EncounterHealth.isKnockedOut(bob.getMob()), "The manager should record the player's knockout");
		check(updates.poll(alice.getMob()).contains("fell unconscious"), "Visible knockout should reach scrolling text");
		final String unconsciousMap = alice.command("TACTICALMAP");
		check(unconsciousMap.contains("[B2] (#2) | " + downedHealth) && unconsciousMap.contains("Guard [D2] (#4)"),
			"A knocked-out ally keeps their marker and does not block sight");
		check(alice.command("STRIDE", "B2").contains("already on B2"),
			"An unconscious ally should still block a Stride's destination");
		check(alice.command("STRIDE", "C2").contains("Stride to C2 (10 ft)"),
			"An allied knockout should allow passage through the one-tile doorway");
		check(encounter.positionOf(ally).get().label().equals("B2"), "Passing through must preserve the ally's tile");
		check(occupancy.relocate(ally, GridCoordinate.parse("B2"), GridCoordinate.parse("C3")),
			"The fixture should put the ally alongside an enemy at the next diagonal");
		check(alice.command("STRIDE", "D3").contains("Stride to D3 (5 ft)"),
			"The unconscious ally should provide diagonal clearance beside the guard");
		alice.getMob().curState().setHitPoints(allyHp + 1);
		final String frozen = bob.command("TACTICALMAP", "LIMITED");
		alice.getMob().curState().setHitPoints(allyHp);
		check(frozen.contains("Unconscious | Last visible map") && frozen.contains("Sight: Full Board")
			&& frozen.contains(alice.getMob().name(bob.getMob()) + " [A2] (#1) | " + allyHealth)
			&& frozen.contains("You [B2] | " + downedHealth)
			&& !frozen.contains("Actions:"),
			"The read-only map should keep the knockout snapshot and ignore later positions and sight-mode changes");
		check(EncounterHealth.recoverPlayer(bob.getMob()), "The fixture should recover the confirmed knockout");
		manager.continueTurns(encounter);
		check(!alice.command("TACTICALMAP").contains("(unconscious)") && encounter.positionOf(ally).get().label().equals("C3"),
			"Confirmed recovery should clear the label without moving the ally");
	}

	private static void checkDefeat(final TestPlayer alice, final TestPlayer carol, final EncounterManager manager,
										 final GeneralEncounter encounter,
									 final EncounterParticipant opener, final EncounterParticipant guard)
	{
		final TacticalTextUpdates updates = new TacticalTextUpdates();
		updates.poll(carol.getMob());
		check(alice.command("STRIDE", "D2").contains("already on D2"), "The active enemy should occupy D2");
		guard.getMob().curState().setHitPoints(0);
		manager.continueTurns(encounter);
		manager.continueTurns(encounter);
		check(EncounterHealth.isKnockedOut(guard.getMob()), "The manager should record the NPC's defeat");
		check(encounter.getParticipants().contains(guard) && !encounter.positionOf(guard).isPresent(),
			"The defeated enemy should retain roster identity without occupancy");
		check(updates.poll(carol.getMob()).contains("Guard [#4] was defeated"), "A permitted defeat should reach scrolling text");

		final String map = alice.command("TACTICALMAP");
		check(map.contains("Guard [D2] (#4) | 0/" + guard.getMob().maxState().getHitPoints() + " HP (defeated)")
			&& map.contains("2  . . . . . C"),
			"The defeated enemy should appear in the legend without a blocking marker");
		check(alice.command("TACTICALMAP", "#4").contains("can't see a combatant"),
			"A defeated enemy should be unavailable as a tactical target");
		check(alice.command("STRIDE", "D2").contains("Stride to D2 (5 ft)")
			&& encounter.positionOf(opener).get().label().equals("D2"), "The former enemy tile should accept movement");
	}

	private static void checkStrikeTargets(final EncounterManager manager, final TestPlayer alice, final TestPlayer bob,
										   final MOB firstGuard, final MOB secondGuard) throws Exception
	{
		EncounterHealth.resetEnemy(firstGuard, 2);
		EncounterHealth.resetEnemy(secondGuard, 1);
		secondGuard.basePhyStats().setDisposition(0);
		secondGuard.recoverPhyStats();
		final TacticalRoomLayout authored = TacticalRoomLayout.parse(
			"terrain=...../.....\nwalls=C1:D1\narrivals=A1 B1\nnpcs=D1 E1");
		final EncounterOccupancy<EncounterParticipant> occupancy = new EncounterOccupancy<>(authored.layout());
		final EncounterParticipant attacker = new EncounterParticipant(alice.getMob());
		final EncounterParticipant ally = new EncounterParticipant(bob.getMob());
		final EncounterParticipant first = new EncounterParticipant(firstGuard);
		final EncounterParticipant second = new EncounterParticipant(secondGuard);
		place(occupancy, attacker, "A1");
		place(occupancy, ally, "B1");
		place(occupancy, first, "D1");
		place(occupancy, second, "E1");

		final GeneralEncounter encounter = fixtureEncounter(Arrays.asList(attacker, ally, first, second), authored, occupancy);
		check(manager.trySetEncounter(encounter) && manager.activateEncounter(encounter), "The two-guard fight should open");
		try
		{
			check(alice.command("TACTICALMAP", "FULL").contains("Sight: Full Board"),
				"The player should be able to identify guards behind the wall in full-board mode");
			final String choices = alice.command("STRIKE", "Guard");
			check(choices.contains("Multiple targets match") && choices.contains("Guard [#3] at D1")
				&& choices.contains("Guard [#4] at E1") && attacker.getActionsRemaining() == 3
				&& firstGuard.curState().getHitPoints() == 2 && secondGuard.curState().getHitPoints() == 1,
				"An ambiguous Strike should offer both stable IDs without spending an action or damaging either guard: " + choices);

			check(alice.command("STRIKE", "#4").contains("out of Strike reach") && attacker.getActionsRemaining() == 3,
				"A visible but distant target should report reach and preserve the action");
			check(occupancy.relocate(attacker, GridCoordinate.parse("A1"), GridCoordinate.parse("C1")),
				"The fixture should place the attacker beside the wall");
			check(alice.command("STRIKE", "#3").contains("Terrain blocks your Strike") && attacker.getAttackCount() == 0,
				"A wall should block a Strike at melee distance");
			check(occupancy.relocate(attacker, GridCoordinate.parse("C1"), GridCoordinate.parse("D2")),
				"The fixture should place the attacker in reach of both guards");

			secondGuard.basePhyStats().setDisposition(PhyStats.IS_INVISIBLE);
			secondGuard.recoverPhyStats();
			check(alice.command("STRIKE", "#4").equals(alice.command("STRIKE", "#z"))
				&& attacker.getActionsRemaining() == 3, "A hidden target ID must be indistinguishable from an unknown ID");
			secondGuard.basePhyStats().setDisposition(0);
			secondGuard.recoverPhyStats();

			check(alice.command("STRIKE", "#4").contains("You strike Guard [#4]")
				&& secondGuard.curState().getHitPoints() == 0 && firstGuard.curState().getHitPoints() == 2,
				"The selected ID should hit exactly the second guard");
			check(alice.command("STRIKE", "#4").equals(alice.command("STRIKE", "#z"))
				&& attacker.getActionsRemaining() == 2, "A defeated ID should be unavailable without charging actions");
			check(alice.command("STRIKE", "Guard").contains("You strike Guard.")
				&& firstGuard.curState().getHitPoints() == 1, "The name should work when only one eligible guard remains");
			check(alice.command("STRIKE", "#3").contains("Victory!") && manager.getEncounter() == null,
				"Victory should follow the final Strike on the remaining guard");
		}
		finally
		{
			manager.completeEncounter(encounter);
		}
	}

	private static void checkStaffReach(final EncounterManager manager, final TestPlayer alice, final TestPlayer bob,
										final MOB guard) throws Exception
	{
		EncounterHealth.resetEnemy(guard, 5);
		final TacticalRoomLayout authored = TacticalRoomLayout.parse("terrain=...\narrivals=A1 B1\nnpcs=C1");
		final EncounterOccupancy<EncounterParticipant> board = new EncounterOccupancy<>(authored.layout());
		final CombatProfile defaults = CombatProfile.capture(alice.getMob());
		final CombatProfile staff = new CombatProfile(defaults.maxHitPoints, defaults.armorClass, defaults.speedFeet,
			defaults.perception, defaults.stealth, defaults.dexterity, new CombatProfile.WeaponProfile(10, 5, 1, 6, 0), false);
		final EncounterParticipant leader = new EncounterParticipant(alice.getMob(), null, staff);
		final EncounterParticipant ally = new EncounterParticipant(bob.getMob());
		final EncounterParticipant enemy = new EncounterParticipant(guard);
		place(board, leader, "A1");
		place(board, ally, "B1");
		place(board, enemy, "C1");

		final GeneralEncounter encounter = fixtureEncounter(Arrays.asList(leader, ally, enemy), authored, board);
		check(manager.trySetEncounter(encounter) && manager.activateEncounter(encounter), "The reach fixture should activate");
		try
		{
			check(alice.command("STRIKE", "#3").contains("You strike Guard")
				&& guard.curState().getHitPoints() == 4 && leader.getActionsRemaining() == 2,
				"A 10-foot staff should reach an enemy across a friendly combatant");
		}
		finally
		{
			manager.completeEncounter(encounter);
		}
	}

	private static void checkRescuePlacementRollback(final MOB player, final MOB guard, final MOB first, final MOB second)
		throws Exception
	{
		final TacticalRoomLayout layout = TacticalRoomLayout.parse("terrain=...\narrivals=B1\nnpcs=C1");
		final EncounterOccupancy<EncounterParticipant> occupancy = new EncounterOccupancy<>(layout.layout());
		final EncounterParticipant opener = new EncounterParticipant(player);
		final EncounterParticipant enemy = new EncounterParticipant(guard);
		place(occupancy, opener, "A1");
		place(occupancy, enemy, "C1");

		final GeneralEncounter paused = fixtureEncounter(Arrays.asList(opener, enemy), layout, occupancy);
		check(paused.activate() && paused.awaitRescue(), "The fixture should pause on a board with one available tile");
		final EncounterParticipant firstArrival = new EncounterParticipant(first);
		final EncounterParticipant secondArrival = new EncounterParticipant(second);
		check(!paused.resumeWithRescuers(Arrays.asList(firstArrival, secondArrival))
			&& paused.getState() == GeneralEncounter.State.AWAITING_RESCUE && paused.getRound() == 1
			&& paused.getParticipants().size() == 2 && !paused.positionOf(firstArrival).isPresent(),
			"A batch that cannot fit should keep the old round, roster and board intact");

		check(paused.resumeWithRescuers(Arrays.asList(secondArrival))
			&& paused.positionOf(secondArrival).get().equals(GridCoordinate.parse("B1")),
			"The next valid arrival should be able to use the rolled-back tile");
	}

	private static void join(final TestPlayer leader, final TestPlayer member)
	{
		final String id = PartyInviteCommandTest.sentId(leader.command("PARTY", "INVITE", member.getMob().Name()));
		check(member.command("PARTY", "ACCEPT", id).contains("You joined the party"), "The player must join the party");
	}

	private static void place(final EncounterOccupancy<EncounterParticipant> occupancy,
							  final EncounterParticipant participant, final String tile)
	{
		check(occupancy.place(participant, GridCoordinate.parse(tile)) == EncounterOccupancy.Placement.PLACED,
			"The fixture should place a combatant at " + tile);
	}

	private static void check(final boolean condition, final String message)
	{
		if(!condition)
			throw new AssertionError(message);
	}
}
