package com.planet_ink.coffee_mud.core.demo;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.IntUnaryOperator;
import java.util.function.LongSupplier;

import com.planet_ink.coffee_mud.Areas.interfaces.Area;
import com.planet_ink.coffee_mud.Behaviors.StdBehavior;
import com.planet_ink.coffee_mud.Combat.CombatProfile;
import com.planet_ink.coffee_mud.Combat.CombatProfile.WeaponProfile;
import com.planet_ink.coffee_mud.Combat.EncounterAction;
import com.planet_ink.coffee_mud.Combat.EncounterEnemySnapshot;
import com.planet_ink.coffee_mud.Combat.EncounterHealth;
import com.planet_ink.coffee_mud.Combat.EncounterManager;
import com.planet_ink.coffee_mud.Combat.EncounterParticipant;
import com.planet_ink.coffee_mud.Combat.GeneralEncounter;
import com.planet_ink.coffee_mud.Common.interfaces.CMMsg;
import com.planet_ink.coffee_mud.Common.interfaces.PhyStats;
import com.planet_ink.coffee_mud.Exits.StdExit;
import com.planet_ink.coffee_mud.Items.Basic.Spring;
import com.planet_ink.coffee_mud.Items.interfaces.Container;
import com.planet_ink.coffee_mud.Items.interfaces.Item;
import com.planet_ink.coffee_mud.Items.interfaces.Wearable;
import com.planet_ink.coffee_mud.Locales.StdRoom;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMClass;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.Directions;
import com.planet_ink.coffee_mud.core.interfaces.Environmental;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;

/** One shared Rat Mountain Odyssey run, from the village to the Rat King's throne. */
public final class RatMountain implements AutoCloseable
{
	/** Internal CoffeeMud area and room-ID prefix. */
	public static final String AREA_ID = "RatMountainOdyssey";
	/** Properties assigning authored tactical layouts to the demo rooms. */
	public static final String LAYOUT_ASSIGNMENTS = "tactical/rat-mountain-assignments.properties";

	private static final CombatProfile RAT = new CombatProfile(20, 14, 25, 3, 4, 14,
		new WeaponProfile(5, 3, 1, 4, 0), false);
	private static final CombatProfile MINION = new CombatProfile(12, 14, 25, 3, 4, 14, RAT.weapon, false);
	private static final CombatProfile RAT_KING = new CombatProfile(48, 16, 25, 5, 4, 14,
		new WeaponProfile(10, 8, 1, 8, 3), false);

	private final Area area;
	private final List<Room> rooms = new ArrayList<>();
	private final Map<RatMountainHero, MOB> heroes = new EnumMap<>(RatMountainHero.class);
	private final Map<RatMountainHero, Item> starterWeapons = new EnumMap<>(RatMountainHero.class);
	private final Map<RatMountainHero, Item> rewards = new EnumMap<>(RatMountainHero.class);
	private final List<Item> gear = new ArrayList<>();
	private final LongSupplier clock;
	private final BiConsumer<Runnable, Long> scheduler;
	private final IntUnaryOperator dice;
	private final RatPackPolicy pack = new RatPackPolicy();

	private final Room village;
	private final Checkpoint bridge;
	private final Checkpoint highPass;
	private final Checkpoint throne;
	private final Container cache;

	/**
	 * Builds a demo using CoffeeMud's scheduler and dice.
	 * The host loads {@link #LAYOUT_ASSIGNMENTS} before constructing the run.
	 */
	public RatMountain()
	{
		this(() -> System.nanoTime() / 1000000L,
			(task, delay) -> CMLib.threads().scheduleRunnable(task, delay.longValue()),
			sides -> CMLib.dice().roll(1, sides, 0));
	}

	/**
	 * Builds a run with replaceable pacing and dice for deterministic playthroughs.
	 * @param clock monotonic milliseconds
	 * @param scheduler callback receiver with delay in milliseconds
	 * @param dice returns one roll for the supplied number of sides
	 */
	public RatMountain(final LongSupplier clock, final BiConsumer<Runnable, Long> scheduler, final IntUnaryOperator dice)
	{
		this.clock = clock;
		this.scheduler = scheduler;
		this.dice = dice;
		area = CMClass.getAreaType("StdArea");
		area.setName(AREA_ID);
		// The demo route stays readable when CoffeeMud's outdoor clock advances.
		area.basePhyStats().setDisposition(PhyStats.IS_LIGHTSOURCE);
		area.recoverPhyStats();
		CMLib.map().addArea(area);

		village = room(0, "Village Square", "A hand-painted sign welcomes you to Rat Mountain. The smithy is west, the schoolhouse east, and Market Lane leads north.");
		final Room sign = buildVillage();
		final Room nearBank = buildFoothills(sign);
		final Room stream = nearBank.getRoomInDir(Directions.EAST);
		cache = (Container)CMClass.getItem("GenContainer");
		cache.setName("a trail cache");
		cache.setDisplayText("An open trail cache rests by the fallen branch.");
		stream.addItem(cache);
		restoreCache();

		bridge = ratCheckpoint(100, "Footbridge",
			"A two-lane plank bridge crosses a broad stream. Three rats watch the crossing. SURVEY shows their posts.",
			"A rat with muddy paws watches the bridge.", "G5", "F2", "F4");
		connect(nearBank, Directions.NORTH, bridge.room, Directions.SOUTH);

		final Room upper = buildClimb();
		highPass = ratCheckpoint(110, "High Pass",
			"A basalt outcrop splits the ledge into two lanes. Five rats hold the pass below the summit gate. SURVEY shows their posts.",
			"A grey rat watches the trail among the basalt.", "F7", "E5", "K5", "J4", "G3");
		connect(upper, Directions.NORTH, highPass.room, Directions.SOUTH);
		throne = buildSummit();
	}

	/** @return the village entrance and reset destination */
	public Room village()
	{
		return village;
	}

	/** @return the first encounter room */
	public Room footbridge()
	{
		return bridge.room;
	}

	/**
	 * Assigns a real player character to one of the run's four roles and equips them.
	 * @param mob character registered by the host
	 * @param hero fixed role for this run
	 */
	public synchronized void register(final MOB mob, final RatMountainHero hero)
	{
		if(mob.playerStats() == null || heroes.containsKey(hero) || heroes.containsValue(mob))
			throw new IllegalArgumentException("Each Rat Mountain role needs one unique player.");
		if(hero.displayName != null)
		{
			mob.basePhyStats().setName(hero.displayName);
			mob.recoverPhyStats();
		}
		heroes.put(hero, mob);
		resetHero(hero, mob);
	}

	private Room buildVillage()
	{
		final Room smithy = room(1, "Smithy", "A bright forge warms the room. Try SAYTO SMITH TRAIL to ask about the mountain.");
		final Room school = room(2, "Schoolhouse", "Old climbing maps cover the desks. Try SAYTO SCHOLAR TRAIL.");
		final Room market = room(3, "Market Lane", "The stalls taper off toward a trail sign to the north.");
		final Room commons = room(4, "North Commons", "An abandoned cheese cart points toward the inn to the east.");
		final Room inn = room(5, "Inn", "The innkeeper keeps a tally of adventurers and missing cheeses. Try SAYTO INNKEEPER TRAIL.");
		final Room sign = room(6, "Trail Sign", "An arrow points north. 'Rat Mountain. Groups advised. Cheese discouraged.'");
		final Room well = room(7, "Village Well", "A bucket leans against the old stone well.");
		final Room orchard = room(8, "Orchard", "Little teeth marks stipple the fallen apples.");
		final Room mill = room(9, "Mill Lane", "Empty flour sacks rustle against a wooden fence.");
		final Room stalls = room(10, "Market Stalls", "The stalls have sold out of cheese and nearly everything else.");

		connect(village, Directions.WEST, smithy, Directions.EAST);
		connect(village, Directions.EAST, school, Directions.WEST);
		connect(village, Directions.NORTH, market, Directions.SOUTH);
		connect(village, Directions.SOUTH, well, Directions.NORTH);
		connect(market, Directions.EAST, commons, Directions.WEST);
		connect(commons, Directions.SOUTH, school, Directions.NORTH);
		connect(commons, Directions.EAST, inn, Directions.WEST);
		connect(market, Directions.NORTH, sign, Directions.SOUTH);
		connect(market, Directions.WEST, stalls, Directions.EAST);
		connect(well, Directions.WEST, orchard, Directions.EAST);
		connect(well, Directions.EAST, mill, Directions.WEST);

		guide(smithy, "Smith", "The bridge is narrow. Keep someone at your shoulder.", RatMountainHero.PROFESSOR);
		guide(school, "Scholar", "A staff can reach two squares down a bridge lane.", RatMountainHero.DANIEL);
		guide(inn, "Innkeeper", "Follow Market Lane north to the trail sign. The stream has two paths to the same bridge.", null);
		return sign;
	}

	private Room buildFoothills(final Room sign)
	{
		final Room fork = room(20, "Foothill Fork", "Fern Path leads west. Birch Hollow lies east. Both routes reach the stream.");
		final Room fern = room(21, "Fern Path", "Boot prints and tiny paw prints mingle in the soft soil.");
		final Room shelter = room(22, "Ranger Shelter", "A traveling musician is tuning a lute. Try SAYTO MUSICIAN TRAIL.");
		final Room birch = room(23, "Birch Hollow", "The sound of running water grows louder to the north.");
		final Room stream = room(24, "Stream Bank", "An open trail cache sits by a branch. Kobe can try GET BLADE FROM CACHE.");
		final Room bank = room(25, "Near Bank", "Both foothill paths meet here. The Footbridge is north.");
		final Room moss = room(26, "Mossy Bend", "A moss-covered stump hides the remains of a rat-sized picnic.");
		final Room pool = room(27, "Beaver Pool", "A quiet eddy collects little curls of birch bark.");

		connect(sign, Directions.NORTH, fork, Directions.SOUTH);
		connect(fork, Directions.WEST, fern, Directions.EAST);
		connect(fork, Directions.EAST, birch, Directions.WEST);
		connect(fern, Directions.NORTH, shelter, Directions.SOUTH);
		connect(fern, Directions.WEST, moss, Directions.EAST);
		connect(birch, Directions.NORTH, stream, Directions.SOUTH);
		connect(shelter, Directions.EAST, bank, Directions.WEST);
		connect(stream, Directions.WEST, bank, Directions.EAST);
		connect(stream, Directions.EAST, pool, Directions.WEST);

		guide(shelter, "Musician", "Water carries a sound farther than you think. Keep together on the bridge.", RatMountainHero.MICHAEL);
		return bank;
	}

	private Room buildClimb()
	{
		final Room lower = room(101, "Lower Switchback",
			"Stone steps climb north. A narrower trail bends west onto a shelf of loose stone.");
		final Room upper = room(102, "Upper Switchback",
			"A few golden whiskers are painted on a trail marker pointing north to the High Pass.");
		final Room shelf = room(103, "Scree Shelf",
			"Loose shale crunches underfoot. Far below, the Footbridge looks like two pencil lines across the water.");
		final Room windbreak = room(104, "Stone Windbreak",
			"Climbers stacked these stones to get out of the wind. Tiny paw prints continue east toward the upper steps.");

		gate(bridge, lower);
		connect(lower, Directions.NORTH, upper, Directions.SOUTH);
		connect(lower, Directions.WEST, shelf, Directions.EAST);
		connect(shelf, Directions.NORTH, windbreak, Directions.SOUTH);
		connect(windbreak, Directions.EAST, upper, Directions.WEST);
		return upper;
	}

	private Checkpoint buildSummit()
	{
		final Room approach = room(111, "Summit Approach",
			"The wind drops. Above the stone steps to the north, a golden rat glints in the sun.");
		final Room shrine = room(112, "Golden Rat Shrine",
			"A gilded rat watches over bowls of grain. The Sacred Pool is west, the Bell Terrace east, and the temple north.");
		final Room pool = room(113, "Sacred Pool",
			"Clear water wells up through the stone. Gather here and DRINK POOL to restore the group's HP.");
		final Room terrace = room(114, "Bell Terrace",
			"Little brass bells hang over the cliff. An old placard asks visitors to ring the smallest bell for the largest rat.");
		final Room temple = room(115, "Rat Temple",
			"Stone footprints mark the path to the throne room north. Try SAYTO KEEPER TRAIL.");

		gate(highPass, approach);
		connect(approach, Directions.NORTH, shrine, Directions.SOUTH);
		connect(shrine, Directions.WEST, pool, Directions.EAST);
		connect(shrine, Directions.EAST, terrace, Directions.WEST);
		connect(shrine, Directions.NORTH, temple, Directions.SOUTH);
		pool.addItem(new HealingPool());
		guide(temple, "Rat Keeper", "Congratulations on reaching the summit! Regroup at the pool before you challenge the king. His minions all listen to the same command.", null);

		final Checkpoint finale = new Checkpoint(120, "Rat King's Throne",
			"Two orange lava pools frame a golden rat statue. The Rat King watches from his throne, with five minions between him and the entrance. SURVEY shows their posts.");
		final MOB king = finale.postEnemy("Rat King", "The Rat King sits on a carved throne.", RAT_KING, "H3");
		for(final String tile : new String[] {"F7", "K7", "H8", "G9", "J9"})
			finale.postEnemy("Rat Minion", "A rat minion waits for the king's command.", MINION, tile);
		finale.court = new RatCourtPolicy(king, dice);
		finale.prepare();
		connect(temple, Directions.NORTH, finale.room, Directions.SOUTH);
		return finale;
	}

	private Checkpoint ratCheckpoint(final int id, final String name, final String description, final String display,
									 final String... posts)
	{
		final Checkpoint checkpoint = new Checkpoint(id, name, description);
		for(final String tile : posts)
			checkpoint.postEnemy("Rat", display, RAT, tile);
		checkpoint.prepare();
		return checkpoint;
	}

	private Room room(final int id, final String name, final String description)
	{
		return room(id, name, description, null);
	}

	private Room room(final int id, final String name, final String description, final Checkpoint checkpoint)
	{
		final Room room = new DemoRoom(checkpoint);
		room.setArea(area);
		room.setRoomID(AREA_ID + "#" + id);
		room.setDisplayText(name);
		room.setDescription(description);
		room.recoverPhyStats();
		area.addProperRoom(room);
		rooms.add(room);
		return room;
	}

	private void connect(final Room first, final int out, final Room second, final int back)
	{
		first.rawDoors()[out] = second;
		first.setRawExit(out, CMClass.getExit("Open"));
		second.rawDoors()[back] = first;
		second.setRawExit(back, CMClass.getExit("Open"));
	}

	private void gate(final Checkpoint checkpoint, final Room beyond)
	{
		checkpoint.room.rawDoors()[Directions.NORTH] = beyond;
		checkpoint.room.setRawExit(Directions.NORTH, new CheckpointGate(checkpoint));
		beyond.rawDoors()[Directions.SOUTH] = checkpoint.room;
		beyond.setRawExit(Directions.SOUTH, new CheckpointGate(checkpoint));
	}

	private MOB inhabitant(final Room room, final String mobID, final String name, final String display)
	{
		final MOB npc = CMClass.getMOB(mobID);
		npc.setName(name);
		npc.setDisplayText(display);
		npc.setStartRoom(room);
		npc.basePhyStats().setRejuv(PhyStats.NO_REJUV);
		npc.bringToLife(room, true);
		return npc;
	}

	private MOB rat(final Room room, final String name, final String display, final CombatProfile profile)
	{
		final MOB rat = inhabitant(room, "Rat", name, display);
		rat.setWimpHitPoint(0);
		rat.baseState().setHitPoints(profile.maxHitPoints);
		rat.recoverMaxState();
		rat.resetToMaxState();
		return rat;
	}

	private void guide(final Room room, final String name, final String advice, final RatMountainHero hero)
	{
		final MOB npc = inhabitant(room, "StdMOB", name, name + " is here.");
		npc.addBehavior(new StdBehavior()
		{
			@Override
			public void executeMsg(final Environmental host, final CMMsg msg)
			{
				super.executeMsg(host, msg);
				if(msg.amITarget(npc) && !msg.source().isMonster() && msg.sourceMinor() == CMMsg.TYP_SPEAK)
				{
					msg.source().tell(CMLib.lang().L("@x1 says, '@x2'", npc.name(msg.source()), CMLib.lang().L(advice)));
					if(hero != null)
						offerReward(msg.source(), hero);
				}
			}
		});
	}

	private Item makeWeapon(final RatMountainHero hero, final String name)
	{
		final Item weapon = CMClass.getWeapon(hero.itemID);
		weapon.setName(name);
		weapon.setDisplayText(CMLib.lang().L("@x1 lies here.", name));
		gear.add(weapon);
		return weapon;
	}

	private synchronized void offerReward(final MOB player, final RatMountainHero hero)
	{
		if(heroes.get(hero) != player || rewards.containsKey(hero))
			return;

		final Item weapon = makeWeapon(hero, hero.rewardName);
		rewards.put(hero, weapon);
		player.addItem(weapon);
		player.tell(CMLib.lang().L("You receive @x1. WIELD it before the next fight to use it.", weapon.name(player)));
	}

	private void restoreCache()
	{
		final Item blade = makeWeapon(RatMountainHero.KOBE, RatMountainHero.KOBE.rewardName);
		((Room)cache.owner()).addItem(blade);
		blade.setContainer(cache);
		rewards.put(RatMountainHero.KOBE, blade);
	}

	private void resetHero(final RatMountainHero hero, final MOB player)
	{
		EncounterHealth.recoverPlayer(player);
		player.setVictim(null);
		player.setRiding(null);
		player.setStartRoom(village);
		village.bringMobHere(player, false);

		player.baseState().setHitPoints(hero.hp);
		player.recoverMaxState();
		player.resetToMaxState();
		player.curState().setHitPoints(hero.hp);

		final Item starter = makeWeapon(hero, hero.weaponName);
		starterWeapons.put(hero, starter);
		player.addItem(starter);
		starter.wearAt(Wearable.WORN_WIELD);
		if(hero == RatMountainHero.PROFESSOR)
		{
			final Item shield = CMClass.getArmor("StdShield");
			gear.add(shield);
			player.addItem(shield);
			shield.wearAt(Wearable.WORN_HELD);
		}
		player.recoverPhyStats();
	}

	private synchronized CombatProfile playerProfile(final MOB mob)
	{
		for(final Map.Entry<RatMountainHero, MOB> assigned : heroes.entrySet())
		{
			if(assigned.getValue() != mob)
				continue;

			final RatMountainHero hero = assigned.getKey();
			final CombatProfile equipment = CombatProfile.capture(mob);
			final Item wielded = mob.fetchWieldedItem();
			WeaponProfile weapon = equipment.weapon;
			if(wielded != null && wielded == rewards.get(hero))
				weapon = new WeaponProfile(hero.weapon.reachFeet, hero.weapon.attackBonus, hero.weapon.damageDice,
					hero.weapon.damageDieSides, hero.weapon.damageBonus + 1);
			else
			if(wielded != null && wielded == starterWeapons.get(hero))
				weapon = hero.weapon;

			return new CombatProfile(hero.hp, hero.armor, hero.speed, hero.perception, hero.stealth,
				hero.dexterity, weapon, equipment.hasShield);
		}
		return CombatProfile.capture(mob);
	}

	private synchronized boolean isHero(final MOB mob)
	{
		return heroes.containsValue(mob);
	}

	private synchronized boolean blocksCachePickup(final CMMsg msg)
	{
		return msg.targetMinor() == CMMsg.TYP_GET && msg.target() == rewards.get(RatMountainHero.KOBE)
			&& msg.source() != heroes.get(RatMountainHero.KOBE);
	}

	private synchronized void healAtPool(final Room room, final MOB drinker)
	{
		if(!heroes.containsValue(drinker) || drinker.location() != room)
			return;
		for(final MOB player : heroes.values())
		{
			if(player.location() != room || player.amDead() || player.amDestroyed())
				continue;
			player.curState().setHitPoints(player.maxState().getHitPoints());
			player.tell(CMLib.lang().L("The sacred pool restores your HP."));
		}
	}

	private synchronized void resetExpedition(final String message)
	{
		// On a wipe the active manager has already restored its own enemies.
		bridge.resetIfCleared();
		highPass.resetIfCleared();
		throne.resetIfCleared();

		for(final Item item : gear)
			item.destroy();
		gear.clear();
		rewards.clear();
		starterWeapons.clear();
		restoreCache();

		for(final Map.Entry<RatMountainHero, MOB> assigned : heroes.entrySet())
		{
			final MOB player = assigned.getValue();
			if(player.amDestroyed() || player.amDead())
				continue;
			resetHero(assigned.getKey(), player);
			player.tell(CMLib.lang().L(message));
		}
	}

	private final class HealingPool extends Spring
	{
		HealingPool()
		{
			setName("the sacred pool");
			setDisplayText("The sacred pool glimmers here.");
		}

		@Override public boolean containsLiquid() { return true; }

		@Override
		public void executeMsg(final Environmental host, final CMMsg msg)
		{
			super.executeMsg(host, msg);
			if(msg.amITarget(this) && msg.targetMinor() == CMMsg.TYP_DRINK && owner() instanceof Room)
			{
				setLiquidRemaining(liquidHeld());
				healAtPool((Room)owner(), msg.source());
			}
		}
	}

	private final class Checkpoint
	{
		private final Room room;
		private final String name;
		private final Map<MOB, GridCoordinate> hostilePosts = new LinkedHashMap<>();
		private final Map<MOB, CombatProfile> enemyProfiles = new LinkedHashMap<>();
		private final List<EncounterEnemySnapshot> startingEnemies = new ArrayList<>();
		private RatCourtPolicy court;
		private volatile boolean cleared;

		Checkpoint(final int id, final String name, final String description)
		{
			this.name = name;
			room = room(id, name, description, this);
		}

		MOB postEnemy(final String enemyName, final String display, final CombatProfile profile, final String tile)
		{
			final MOB enemy = rat(room, enemyName, display, profile);
			hostilePosts.put(enemy, GridCoordinate.parse(tile));
			enemyProfiles.put(enemy, profile);
			startingEnemies.add(new EncounterEnemySnapshot(enemy));
			return enemy;
		}

		void prepare()
		{
			final EncounterManager manager = room.getEncounterManager();
			manager.setTacticalHostilePosts(hostilePosts);
			manager.setCombatProfiles(mob -> enemyProfiles.containsKey(mob) ? enemyProfiles.get(mob) : playerProfile(mob));
		}

		void resetIfCleared()
		{
			if(!cleared)
				return;
			for(final EncounterEnemySnapshot start : startingEnemies)
				start.restore();
			cleared = false;
		}
	}

	private final class DemoRoom extends StdRoom
	{
		private final EncounterManager manager;

		DemoRoom(final Checkpoint checkpoint)
		{
			manager = new EncounterManager(this, clock, scheduler, dice)
			{
				@Override public boolean isEnabled() { return checkpoint != null; }
				@Override protected boolean usesPlayerInitialMarkers() { return true; }
				@Override protected Room getDefeatEntrance() { return village; }
				@Override public boolean controlsHealthRecovery(final MOB mob) { return isHero(mob) || super.controlsHealthRecovery(mob); }

				@Override
				protected boolean permitsOpening(final MOB player, final MOB target)
				{
					// isHero waits for any run reset, so validate the player's room again afterward.
					return checkpoint != null && isHero(player) && player.location() == checkpoint.room
						&& checkpoint.hostilePosts.containsKey(target) && !checkpoint.cleared;
				}

				@Override
				protected void onEncounterStarted(final GeneralEncounter current)
				{
					if(checkpoint.court != null)
						checkpoint.court.begin(current);
				}

				@Override
				protected EncounterAction chooseNpcAction(final GeneralEncounter encounter, final EncounterParticipant actor)
				{
					return checkpoint.court == null ? pack.chooseAction(encounter, actor)
						: checkpoint.court.chooseAction(encounter, actor);
				}

				@Override
				protected void onVictory(final GeneralEncounter completed)
				{
					checkpoint.cleared = true;
					if(checkpoint.court != null)
					{
						resetExpedition("Victory! The Rat King and his minions are defeated. You return to the Village Square with full HP. The trail and its rewards have reset.");
						return;
					}
					super.onVictory(completed);
					showHappens(CMMsg.MSG_OK_VISUAL, CMLib.lang().L("The trail gate opens to the north."));
				}

				@Override
				protected void onDefeat(final GeneralEncounter completed)
				{
					resetExpedition("Defeat. You return to the Village Square with full HP. The trail and its rewards have reset.");
				}
			};
		}

		@Override public EncounterManager getEncounterManager() { return manager; }

		@Override
		public boolean okMessage(final Environmental source, final CMMsg msg)
		{
			if(manager != null && !manager.isEnabled() && msg.sourceMajor(CMMsg.MASK_MALICIOUS))
			{
				msg.source().tell(CMLib.lang().L("This part of the trail is peaceful."));
				return false;
			}
			if(blocksCachePickup(msg))
			{
				msg.source().tell(CMLib.lang().L("A note marks the blade for Kobe."));
				return false;
			}
			return super.okMessage(source, msg);
		}
	}

	private static final class CheckpointGate extends StdExit
	{
		private final Checkpoint checkpoint;

		CheckpointGate(final Checkpoint checkpoint)
		{
			this.checkpoint = checkpoint;
		}

		@Override public String name() { return CMLib.lang().L("trail gate"); }
		@Override public String doorName() { return name(); }
		@Override public boolean hasADoor() { return true; }
		@Override public boolean isOpen() { return checkpoint.cleared; }

		@Override
		public boolean okMessage(final Environmental source, final CMMsg msg)
		{
			// CoffeeMud validates every nearby exit with the same room message.
			if(!isOpen() && (msg.amITarget(this) || msg.tool() == this)
			&& (msg.targetMinor() == CMMsg.TYP_ENTER || msg.targetMinor() == CMMsg.TYP_OPEN))
			{
				msg.source().tell(CMLib.lang().L("The trail gate stays closed until the rats at @x1 are defeated.", checkpoint.name));
				return false;
			}
			return super.okMessage(source, msg);
		}
	}

	/** Releases the temporary area and its rooms when a disposable run is finished. */
	@Override
	public void close()
	{
		for(final Room room : rooms)
			room.destroy();
		CMLib.map().delArea(area);
		area.destroy();
	}
}
