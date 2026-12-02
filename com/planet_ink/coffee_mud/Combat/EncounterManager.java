package com.planet_ink.coffee_mud.Combat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.IntUnaryOperator;
import java.util.function.BiConsumer;
import com.planet_ink.coffee_mud.core.Directions;

import com.planet_ink.coffee_mud.Common.interfaces.CMMsg;
import com.planet_ink.coffee_mud.Libraries.interfaces.PartyLibrary;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMClass;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.Log;
import com.planet_ink.coffee_mud.core.party.ExplorationContext;
import com.planet_ink.coffee_mud.core.party.PartyTravel.Arrival;
import com.planet_ink.coffee_mud.core.party.PartyTravel.Completed;
import com.planet_ink.coffee_mud.core.tactical.EncounterOccupancy;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.TacticalRoomLayout;

/**
 * Owns one room's encounter slot, admission window and setup coordination.
 * GeneralEncounter owns combat state and turn resources; this manager connects
 * it to live party rosters, completed travel, scheduling and room ownership.
 *
 * <p>Mutations acquire this monitor before the party character lock or encounter
 * monitor. Party restriction reads intentionally avoid acquiring this monitor
 * to prevent the reverse lock order. Notifications run outside party commits.
 * Scheduled work captures setup identity rather than looking up a new owner.</p>
 */
public class EncounterManager
{
	/** The room associated with this manager. */
	private final Room room;

	/** The room's current encounter. Writes use this manager's lock. */
	private volatile Encounter encounter;
	/** Monotonic milliseconds, shared by admission and deadline callbacks. */
	private final LongSupplier clock;
	/** Engine scheduling boundary; tests capture callbacks instead of sleeping. */
	private final BiConsumer<Runnable,Long> scheduler;
	/** Shared die roller for initiative and encounter actions. */
	private final IntUnaryOperator dice;
	/** Supplies the room's profile at admission. Existing participants retain their snapshot. */
	private Function<MOB, CombatProfile> combatProfiles = CombatProfile::capture;
	/** Managed setup for the current slot, accessed under this manager's monitor. */
	private EncounterSetup setup;
	/** One fixed rescue opportunity; separate from initial joining and ordinary late admission. */
	private EncounterRescueWindow rescue;
	/** One queued/running NPC turn; identity invalidation makes old callbacks inert. */
	private NpcTurnController npcTurn;
	/** Reset scope is exactly this encounter's admitted enemies, never the whole area. */
	private List<EncounterEnemySnapshot> enemyStarts=Collections.emptyList();
	/** Last failed defeat precondition, to avoid repeating the same diagnostic. */
	private String defeatBlockReason;
	/** NPC choices are separate from scheduling and resource accounting. */
	private final NpcCombatPolicy npcPolicy=new NpcCombatPolicy();
	/** NPC and player actions use the same common prerequisite/effect pipeline. */
	private final ActionResolver npcResolver=new ActionResolver();
	/** Validates setup before activation. The default provider installs the tactical board. */
	private EncounterSetup.Finalizer setupFinalizer=this::finalizePlacement;

	/** An optional encounter-owned rule that selects a hostile NPC after travel. */
	private Function<Completed, MOB> entryTrigger;

	/** Authored posts for hostile NPCs that join the fight together. */
	private Map<MOB, GridCoordinate> hostilePosts = Collections.emptyMap();

	/** Batches already offered to the entry rule. Old reports can be collected. */
	private final Set<Completed> checkedEntries = Collections.newSetFromMap(new WeakHashMap<Completed, Boolean>());

	/**
	 * Creates a room owner using the engine scheduler and a monotonic millisecond clock.
	 * Elapsed-time deadlines intentionally do not use wall-clock time, which can jump.
	 * @param room room whose encounter slot this manager owns
	 * @throws NullPointerException if room is null
	 */
	public EncounterManager(final Room room)
	{
		this(room,() -> System.nanoTime()/1000000L,
			(task,delay) -> CMLib.threads().scheduleRunnable(task,delay.longValue()));
	}

	/**
	 * Creates a manager with replaceable time and scheduling dependencies.
	 * The clock must be monotonic and report milliseconds. The scheduler receives a
	 * delay in milliseconds; tests can capture callbacks and advance time explicitly.
	 * @param room room whose encounter slot this manager owns
	 * @param clock monotonic millisecond time source
	 * @param scheduler callback scheduler accepting a task and relative delay
	 * @throws NullPointerException if any dependency is null
	 */
	public EncounterManager(final Room room, final LongSupplier clock,
			final BiConsumer<Runnable,Long> scheduler)
	{
		this(room, clock, scheduler, sides -> CMLib.dice().roll(1, sides, 0));
	}

	/**
	 * Creates a manager with explicit scheduling and dice sources.
	 * @param room room whose encounter slot this manager owns
	 * @param clock monotonic millisecond time source
	 * @param scheduler scheduler accepting a task and relative milliseconds
	 * @param dice function returning one roll from 1 through the specified number of sides
	 */
	public EncounterManager(final Room room, final LongSupplier clock,
			final BiConsumer<Runnable,Long> scheduler, final IntUnaryOperator dice)
	{
		this.room=Objects.requireNonNull(room,"room");
		this.clock=Objects.requireNonNull(clock,"clock");
		this.scheduler=Objects.requireNonNull(scheduler,"scheduler");
		this.dice=Objects.requireNonNull(dice,"dice");
	}

	/**
	 * Defines how this room captures character or authored preset stats at admission.
	 * @param profiles non-null provider returning a complete profile for each character
	 */
	public synchronized void setCombatProfiles(final Function<MOB, CombatProfile> profiles)
	{
		combatProfiles = Objects.requireNonNull(profiles, "profiles");
	}

	private EncounterParticipant participantFor(final MOB mob, final ExplorationContext approach)
	{
		return new EncounterParticipant(mob, approach, combatProfiles.apply(mob));
	}

	/**
	 * Returns the room whose enrollment and lifecycle this manager coordinates.
	 * @return associated room, never null
	 */
	public Room getRoom()
	{
		return room;
	}

	/**
	 * Indicates whether the room controls a character's hit-point recovery.
	 * @param mob character in this room
	 * @return whether native resting recovery should defer to this room
	 */
	public boolean controlsHealthRecovery(final MOB mob)
	{
		return restricts(mob);
	}

	/**
	 * Checks the opt-in area-name system property for this room.
	 * An unset property leaves legacy combat in place. Area-name matching is a
	 * bootstrap configuration mechanism, not a dungeon instance identifier.
	 * @return whether coffeemud.encounterArea matches the room's area name
	 */
	public boolean isEnabled()
	{
		final String areaName=System.getProperty("coffeemud.encounterArea", "");
		return (!areaName.isEmpty())&&(room.getArea()!=null)
			&&areaName.equalsIgnoreCase(room.getArea().Name());
	}

	/**
	 * Checks opening prerequisites without registering or reserving an encounter.
	 * Coordinated party movement must finish first so admission sees the completed
	 * travel report. Opening rechecks these conditions before making any change.
	 * @param player player attempting to initiate combat
	 * @param target hostile NPC being targeted
	 * @return whether opening is currently permitted
	 */
	public synchronized boolean canStartEncounter(final MOB player, final MOB target)
	{
		return canOpen(player,target) && !CMLib.tracking().isPartyTravelInProgress(player);
	}

	// Call with the encounter manager lock held.
	/**
	 * Checks room ownership, opt-in mode, placement, native combat and attack eligibility.
	 * Callers hold the manager monitor. This excludes the in-progress travel check
	 * because completed-travel initiation runs at the movement handoff boundary.
	 * @param player prospective player opener
	 * @param target prospective hostile NPC
	 * @return whether the room can accept this opening at the current instant
	 */
	private boolean canOpen(final MOB player, final MOB target)
	{
		return (encounter==null)
			&&isEnabled()
			&&(player!=null)
			&&(!player.isMonster())
			&&(target!=null)
			&&target.isMonster()
			&&(player.location()==room)
			&&(target.location()==room)
			&&room.isInhabitant(player)
			&&room.isInhabitant(target)
			&&(!player.isInCombat())
			&&(!target.isInCombat())
			&&(!target.amDead())
			&&(target.curState().getHitPoints()>0)
			&&(!EncounterHealth.isKnockedOut(target))
			&&CMLib.flags().isAliveAwakeMobileUnbound(player,true)
			&&player.mayPhysicallyAttack(target)
			&&permitsOpening(player, target);
	}

	/**
	 * Applies room-specific opening eligibility after shared encounter checks.
	 * @param player eligible opener
	 * @param target eligible hostile
	 * @return whether this pair can start the room's encounter
	 */
	protected boolean permitsOpening(final MOB player, final MOB target)
	{
		return true;
	}

	/**
	 * Registers a manual opening and starts managed setup after party admission commits.
	 * The party character lock makes roster and approach snapshots consistent with
	 * party commands. Notifications and scheduling run after releasing that lock.
	 * The opening is a setup trigger; this method applies no attack damage.
	 * @param player player opening the encounter
	 * @param target hostile NPC admitted with the player
	 * @return whether a new pending encounter was registered
	 */
	public synchronized boolean startEncounter(final MOB player, final MOB target)
	{
		final PartyLibrary parties = CMLib.parties();
		final boolean started=parties.commitEncounterChange(() -> {
			if(!canStartEncounter(player,target))
				return false;

			final List<EncounterParticipant> participants = new ArrayList<EncounterParticipant>();
			participants.add(participantFor(player,parties.explorationContext(player)));
			addPresentPartyMembers(participants,player,parties,Collections.<MOB>emptySet());
			addOpeningHostiles(participants, target);
			return registerPending(participants);
		});
		if(started)
			beginSetup((GeneralEncounter)encounter);
		return started;
	}

	// Called under the manager and party character locks. Preserve roster order and
	// the snapshots of any arrivals already enrolled. A rejected arrival must not
	// be admitted through the present-member lookup instead.
	/**
	 * Appends eligible teammates already in the room, preserving roster order.
	 * Existing wrappers retain their original approach snapshots. Rejected arrivals
	 * are excluded so a stale travel report cannot be admitted by the room lookup.
	 * Callers hold both manager and party character locks.
	 * @param participants mutable initial enrollment list
	 * @param opener player whose live party roster supplies candidates
	 * @param parties party service owning roster and exploration state
	 * @param rejectedArrivals players whose arrival snapshots failed validation
	 */
	private void addPresentPartyMembers(final List<EncounterParticipant> participants,
			final MOB opener, final PartyLibrary parties, final Set<MOB> rejectedArrivals)
	{
		final Set<MOB> enrolled = new LinkedHashSet<MOB>();
		for(final EncounterParticipant participant : participants)
			enrolled.add(participant.getMob());
		for(final MOB member : parties.onlinePartyMembers(opener))
		{
			if((member.location() == room) && room.isInhabitant(member) && !member.amDead()
			&& !member.amDestroyed() && !rejectedArrivals.contains(member) && enrolled.add(member))
				participants.add(participantFor(member,parties.explorationContext(member)));
		}
	}

	// Do not recursively stop followers who are outside this encounter.
	/**
	 * Clears native victim links for enrolled actors and their reciprocal opponents.
	 * This deliberately avoids recursive follower cleanup, which could stop actors
	 * outside the new encounter. It does not resolve tactical damage or turn order.
	 * @param participants actors whose native combat links must be cleared
	 */
	private void stopNativeCombat(final List<EncounterParticipant> participants)
	{
		for(final EncounterParticipant participant : participants)
		{
			final MOB player = participant.getMob();
			final MOB opponent = player.getVictim();
			player.setVictim(null);
			if((opponent != null) && (opponent.getVictim() == player))
				opponent.setVictim(null);
		}
	}

	/**
	 * Installs the optional room rule selecting a hostile NPC after completed travel.
	 * No production detection policy is supplied by this manager. Passing null
	 * retains manual initiation only; joining an existing setup needs no entry rule.
	 * @param trigger completed-movement rule returning a hostile NPC, or null
	 */
	public synchronized void setEntryTrigger(final Function<Completed, MOB> trigger)
	{
		entryTrigger = trigger;
	}

	/**
	 * Processes a finished movement batch for admission or new encounter initiation.
	 * Existing setup admits current party arrivals only before its fixed deadline.
	 * Otherwise the optional trigger gets one chance per batch. Room permission
	 * checks run outside the manager lock; placement and session state are rechecked
	 * under manager and party locks before enrollment commits.
	 * @param batch completed traversal with accepted arrivals and failed branches
	 */
	public void onPartyTravelCompleted(final Completed batch)
	{
		final Function<Completed, MOB> trigger;
		synchronized(this)
		{
			if(batch.destination==room && encounter!=null)
			{
				if(rescue!=null && rescue.encounter==encounter)
					admitRescuers(batch);
				else
					admitArrivals(batch);
				return;
			}
			if((batch.destination != room) || !isEnabled() || (entryTrigger == null)
			|| batch.arrivals.isEmpty() || !checkedEntries.add(batch) || (encounter != null))
				return;
			trigger = entryTrigger;
		}

		final MOB target = trigger.apply(batch);
		final Arrival openingArrival = batch.arrivals.get(0);
		final MOB opener = openingArrival.player;
		if((target == null) || !room.okMessage(opener,
				CMClass.getMsg(opener,target,opener.fetchWieldedItem(),CMMsg.MSG_WEAPONATTACK,null)))
			return;

		synchronized(this)
		{
			final PartyLibrary parties = CMLib.parties();
			final boolean started=parties.commitEncounterChange(() -> {
				if(!canOpen(opener,target) || !parties.isCurrentArrival(openingArrival))
					return false;

				// Keep accepted arrival snapshots, then include teammates already here.
				final List<EncounterParticipant> participants = new ArrayList<EncounterParticipant>();
				final Set<MOB> rejectedArrivals = new LinkedHashSet<MOB>();
				for(final Arrival arrival : batch.arrivals)
				{
					final MOB player = arrival.player;
					if(parties.isCurrentArrival(arrival) && !player.amDead())
						participants.add(participantFor(player,arrival.exploration));
					else
						rejectedArrivals.add(player);
				}
				addPresentPartyMembers(participants,opener,parties,rejectedArrivals);
				addOpeningHostiles(participants, target);
				return registerPending(participants);
			});
			if(started)
				beginSetup((GeneralEncounter)encounter);
		}
	}

	/**
	 * Configures the room's hostile group and its starting posts before a fight.
	 * @param posts NPCs in the room with unique coordinates in the authored NPC starting area
	 * @throws IllegalArgumentException for an invalid NPC, post or duplicate coordinate
	 * @throws IllegalStateException if an encounter is already registered
	 */
	public synchronized void setTacticalHostilePosts(final Map<MOB, GridCoordinate> posts)
	{
		if(encounter != null)
			throw new IllegalStateException("Cannot change posts during an encounter.");
		final TacticalRoomLayout authored = CMLib.tacticalRooms().layoutFor(room).orElse(null);
		final Map<MOB, GridCoordinate> copy = new LinkedHashMap<>();
		for(final Map.Entry<MOB, GridCoordinate> entry : posts.entrySet())
		{
			final MOB npc = entry.getKey();
			final GridCoordinate tile = entry.getValue();
			if((npc == null) || !npc.isMonster() || (npc.location() != room) || !room.isInhabitant(npc)
			|| (authored == null) || !authored.startsFor(ExplorationContext.UNKNOWN_ENTRY, true).contains(tile)
			|| copy.containsValue(tile))
				throw new IllegalArgumentException("Each hostile needs a unique NPC starting tile.");
			copy.put(npc, tile);
		}
		hostilePosts = Collections.unmodifiableMap(copy);
	}

	/**
	 * Reports posted occupants visible to a player exploring this room.
	 * @param viewer character surveying the room
	 * @return the visible, occupied posts in their authored order
	 */
	public synchronized Map<MOB, GridCoordinate> visibleHostilePosts(final MOB viewer)
	{
		if((encounter != null) || (viewer.location() != room) || !room.isInhabitant(viewer))
			return Collections.emptyMap();

		final Map<MOB, GridCoordinate> visible = new LinkedHashMap<>();
		for(final Map.Entry<MOB, GridCoordinate> entry : hostilePosts.entrySet())
			if(isAtHostilePost(entry.getKey()) && CMLib.flags().canBeSeenBy(entry.getKey(), viewer))
				visible.put(entry.getKey(), entry.getValue());
		return Collections.unmodifiableMap(visible);
	}

	private boolean isAtHostilePost(final MOB npc)
	{
		return (npc.location() == room) && room.isInhabitant(npc) && !npc.amDestroyed() && !npc.amDead()
			&& (npc.curState().getHitPoints() > 0) && !EncounterHealth.isKnockedOut(npc);
	}

	private void addOpeningHostiles(final List<EncounterParticipant> participants, final MOB target)
	{
		if(!hostilePosts.containsKey(target))
		{
			participants.add(participantFor(target, null));
			return;
		}
		for(final MOB npc : hostilePosts.keySet())
			if(isAtHostilePost(npc))
				participants.add(participantFor(npc, null));
	}

	// Both opening paths capture enemy recovery state before admitting outside teammates.
	private boolean registerPending(final List<EncounterParticipant> participants)
	{
		encounter = new GeneralEncounter(participants);
		captureEnemyStarts(encounter);
		stopNativeCombat(participants);
		return true;
	}

	/** @return whether this room prefers player initials to the default tactical markers */
	protected boolean usesPlayerInitialMarkers()
	{
		return false;
	}

	private EncounterSetup.Result finalizePlacement(final GeneralEncounter current)
	{
		try
		{
			final TacticalRoomLayout authored = CMLib.tacticalRooms().layoutFor(room).orElse(null);
			if(authored == null)
				return new EncounterSetup.Result(EncounterSetup.Status.READY, "");

			// Publish the board only once the entire admitted roster has legal tiles.
			final EncounterOccupancy<EncounterParticipant> placement = placeParticipants(current.getParticipants(), authored);
			current.installTacticalBoard(authored, placement, usesPlayerInitialMarkers());
			return new EncounterSetup.Result(EncounterSetup.Status.READY, "");
		}
		catch(final IllegalStateException error)
		{
			Log.errOut("EncounterManager", room.roomID() + ": " + error.getMessage());
			return new EncounterSetup.Result(EncounterSetup.Status.FAILED, error.getMessage());
		}
	}

	private EncounterOccupancy<EncounterParticipant> placeParticipants(final List<EncounterParticipant> participants,
																	   final TacticalRoomLayout authored)
	{
		final EncounterOccupancy<EncounterParticipant> occupancy = new EncounterOccupancy<>(authored.layout());
		// Reserve fixed posts before placing arrivals that might share a candidate tile.
		for(final EncounterParticipant participant : participants)
		{
			final GridCoordinate post = hostilePosts.get(participant.getMob());
			if((post != null) && (occupancy.place(participant, post) != EncounterOccupancy.Placement.PLACED))
				throw new IllegalStateException("Cannot assign the authored post for " + participant.getMob().Name());
		}
		for(final EncounterParticipant participant : participants)
			if(!hostilePosts.containsKey(participant.getMob()) && !GeneralEncounter.placeAtStart(occupancy, authored, participant))
				throw new IllegalStateException("No free tactical starting tile for " + participant.getMob().Name());

		return occupancy;
	}

	/**
	 * Checks enrollment without acquiring the manager monitor.
	 * Party code calls this while holding its character lock; taking the manager
	 * lock here would invert the manager-to-party lock order used by admission.
	 * Volatile encounter/state and immutable membership snapshots support the read.
	 * @param player character whose encounter restriction is being checked
	 * @return whether the character belongs to a noncompleted room encounter
	 */
	public boolean restricts(final MOB player)
	{
		return restricts(encounter, player);
	}

	/**
	 * Checks whether the active tactical encounter keeps the player in this room.
	 * The tracker and party travel use this lock-free read before ordinary exit movement.
	 * @param player the character trying to leave through an exit
	 * @return whether the character still belongs to this room's tactical encounter
	 */
	public boolean restrictsTacticalTravel(final MOB player)
	{
		final Encounter current = encounter;
		return (current instanceof GeneralEncounter) && ((GeneralEncounter)current).tacticalLayout().isPresent()
			&& restricts(current, player);
	}

	private static boolean restricts(final Encounter current, final MOB player)
	{
		if(!(current instanceof GeneralEncounter) || (((GeneralEncounter)current).getState() == GeneralEncounter.State.COMPLETED))
			return false;

		for(final EncounterParticipant participant : current.getParticipants())
		{
			if(participant.getMob() == player)
				return true;
		}
		return false;
	}

	/**
	 * Collects online teammates not enrolled in this room's current encounter.
	 * This is a candidate snapshot from live rosters, not an admission grant or a
	 * proximity/instance check. Setup applies its own nearby eligibility policy.
	 * @param current encounter requesting candidates; stale owners receive none
	 * @return unmodifiable candidate snapshot, possibly empty
	 */
	public List<MOB> outsidePartyMembers(final Encounter current)
	{
		if((current == null) || (encounter != current))
			return Collections.emptyList();

		final PartyLibrary parties = CMLib.parties();
		final Set<MOB> enrolled = new LinkedHashSet<MOB>();
		for(final EncounterParticipant participant : current.getParticipants())
			enrolled.add(participant.getMob());

		final Set<MOB> candidates = new LinkedHashSet<MOB>();
		for(final MOB participant : enrolled)
			candidates.addAll(parties.onlinePartyMembers(participant));
		candidates.removeAll(enrolled);
		return Collections.unmodifiableList(new ArrayList<MOB>(candidates));
	}

	// Area identity is the current instance boundary; adjacent rooms are the
	// initial notification proximity policy. Replace when instance IDs exist.
	/**
	 * Applies the initial nearby-teammate notification policy.
	 * A living player must occupy an adjacent room in the same Area object. Area
	 * identity temporarily stands in for instance identity; authoring an actual
	 * dungeon instance boundary remains a separate integration task.
	 * @param player online outside teammate to consider
	 * @return whether this teammate warrants a joining window
	 */
	private boolean eligibleOutside(final MOB player)
	{
		final Room location=player.location();
		if(player.isMonster() || player.amDead() || player.amDestroyed()
		|| location==null || location.getArea()!=room.getArea())
			return false;
		for(int direction=0;direction<Directions.NUM_DIRECTIONS();direction++)
			if(location.getRoomInDir(direction)==room)
				return true;
		return false;
	}

	/**
	 * Creates the one fixed admission deadline and announces the joining window.
	 * Callers hold the manager lock after committing initial membership. With no
	 * nearby outsiders, or a zero duration, admission closes immediately. Otherwise
	 * one engine callback closes it when due; arrivals never restart the countdown.
	 * @param current newly registered encounter whose setup this manager now owns
	 */
	private void beginSetup(final GeneralEncounter current)
	{
		final List<MOB> invited=new ArrayList<MOB>();
		for(final MOB candidate : outsidePartyMembers(current))
			if(eligibleOutside(candidate))
				invited.add(candidate);
		final long duration=Math.max(0L,Integer.getInteger("coffeemud.encounterJoinSeconds",15).longValue())*1000L;
		// No outsiders means no countdown, but finalization must still pass its checks.
		setup=new EncounterSetup(current,clock.getAsLong()+(invited.isEmpty()?0L:duration));
		for(final MOB candidate : invited)
			candidate.tell("Your party has started an encounter nearby. Join within "+(duration/1000L)+" seconds; late joining is disabled.");
		for(final EncounterParticipant participant : current.getParticipants())
			if(!participant.getMob().isMonster())
				participant.getMob().tell(invited.isEmpty()?"Encounter joining is closed; finishing setup.":
					"Encounter setup: waiting "+(duration/1000L)+" seconds for nearby teammates.");
		final EncounterSetup expected=setup;
		if(invited.isEmpty() || duration==0L)
			finishSetup(current);
		else
			scheduler.accept(() -> expireSetup(expected),Long.valueOf(duration));
	}

	/**
	 * Handles a scheduled close only while the original setup still owns the slot.
	 * Cancellation or replacement makes old callbacks harmless. An early callback
	 * reschedules only the remaining duration, preserving the original deadline.
	 * @param expected setup identity captured when scheduling the callback
	 */
	private synchronized void expireSetup(final EncounterSetup expected)
	{
		if(setup!=expected || encounter!=expected.encounter || expected.isClosed())
			return;
		final long remaining=expected.deadline-clock.getAsLong();
		if(remaining>0L)
			scheduler.accept(() -> expireSetup(expected),Long.valueOf(remaining));
		else
			finishSetup(expected.encounter);
	}

	/**
	 * Admits current teammates from completed movement before the fixed deadline.
	 * The manager monitor is already held; the party character lock protects session,
	 * position-revision and roster checks. Deadline checks occur again inside that
	 * commit, so waiting for the party lock cannot extend admission. There is no
	 * ordinary late-join queue; rescue uses its separate paused admission path.
	 * @param batch finished traversal into this manager's room
	 */
	private void admitArrivals(final Completed batch)
	{
		if(setup==null || setup.encounter!=encounter || !setup.accepts(clock.getAsLong())
		|| batch.source==null || batch.source.getArea()!=room.getArea())
			return; // No late admission, even if the scheduler callback is delayed.
		// Ordinary late arrivals stay outside this admission path. A future admission
		// rule would run at a round boundary after the opening window has closed.
		final EncounterSetup expected=setup;
		CMLib.parties().commitEncounterChange(() -> {
			final List<MOB> teammates=outsidePartyMembers(expected.encounter);
			for(final Arrival arrival : batch.arrivals)
				if(expected.accepts(clock.getAsLong()) && teammates.contains(arrival.player)
				&& CMLib.parties().isCurrentArrival(arrival) && !arrival.player.amDead()
				&& !arrival.player.amDestroyed())
					expected.encounter.addPendingParticipant(participantFor(arrival.player,arrival.exploration));
			stopNativeCombat(expected.encounter.getParticipants());
			return true;
		});
	}

	/**
	 * Installs the provider responsible for placement and initiative prerequisites.
	 * Installation does not retry or reopen setup. After a BLOCKED result, the owner
	 * must call finishSetup explicitly once the provider is available. The default
	 * provider supplies authored tactical placement when available. The manager
	 * rolls initiative when a provider reports READY.
	 * @param finalizer non-null setup prerequisite provider
	 */
	public synchronized void setSetupFinalizer(final EncounterSetup.Finalizer finalizer)
	{
		setupFinalizer=Objects.requireNonNull(finalizer,"finalizer");
	}

	/**
	 * Reports managed setup independently of the encounter's combat lifecycle.
	 * READY describes completed setup; it does not mean the encounter has completed.
	 * @return current setup status, or null for an unmanaged/empty room slot
	 */
	public synchronized EncounterSetup.Status getSetupStatus()
	{
		return setup==null?null:setup.getStatus();
	}

	/**
	 * Returns the latest finalizer explanation, or the pre-finalization placeholder.
	 * Use getSetupStatus to distinguish an open joining window from a blocked result.
	 * @return setup explanation, or a message indicating no managed setup
	 */
	public synchronized String getSetupReason()
	{
		return setup==null?"No managed setup":setup.getReason();
	}

	/**
	 * Closes due admission, finalizes prerequisites, and activates only a READY result.
	 * A BLOCKED setup may be explicitly retried, but admission remains closed.
	 * FAILED setup reports its reason and releases the room. Calling early, using a
	 * stale owner, or repeating after activation has no lifecycle effect. The provider
	 * runs under the manager monitor and must not activate or alter membership.
	 * @param current encounter whose managed setup should finish
	 * @return whether this call activated round one
	 */
	public synchronized boolean finishSetup(final GeneralEncounter current)
	{
		if(setup==null || setup.encounter!=current || encounter!=current
		|| current.getState()!=GeneralEncounter.State.PENDING
		|| clock.getAsLong()<setup.deadline || setup.getStatus()==EncounterSetup.Status.FAILED)
			return false;
		// Closure precedes the provider: a blocked retry can never reopen admission.
		setup.close();
		final EncounterSetup.Result result=Objects.requireNonNull(setupFinalizer.finish(current),"setup result");
		setup.record(result);
		if(result.status==EncounterSetup.Status.READY)
		{
			if(!current.activateWithInitiative(dice))
				return false;
			announceOpening(current);
			onEncounterStarted(current);
			continueTurns(current);
			return true;
		}
		final boolean failed = result.status == EncounterSetup.Status.FAILED;
		final String message = failed ? CMLib.lang().L("Encounter setup failed: @x1", result.reason)
			: CMLib.lang().L("Encounter setup blocked: @x1", result.reason);
		for(final EncounterParticipant participant : current.getParticipants())
			if(!participant.getMob().isMonster())
				participant.getMob().tell(message);
		if(failed)
			cancelSetup(current);
		return false;
	}

	/**
	 * Receives an activated encounter before the first NPC turn is scheduled.
	 * @param current newly active encounter with its full opening roster
	 */
	protected void onEncounterStarted(final GeneralEncounter current)
	{
	}

	private void announceInitiative(final GeneralEncounter current, final EncounterParticipant member)
	{
		final InitiativeRoll roll = current.initiativeOf(member);
		if(roll != null)
			member.getMob().tell(CMLib.lang().L("Initiative (@x1): @x2 + (@x3) = @x4.",
				roll.usedStealth ? CMLib.lang().L("Stealth") : CMLib.lang().L("Perception"),
				Integer.toString(roll.die), Integer.toString(roll.modifier), Integer.toString(roll.total())));
	}

	private void announceOpening(final GeneralEncounter current)
	{
		final EncounterParticipant first = current.getCurrentParticipant();
		final String opening = CMLib.lang().L("Encounter combat begins. Round 1.");
		for(final EncounterParticipant participant : current.getParticipants())
		{
			final MOB viewer = participant.getMob();
			if(viewer.isMonster() || (viewer.location() != room) || !room.isInhabitant(viewer))
				continue;

			announceInitiative(current, participant);

			if(first == participant)
				viewer.tell(opening + " " + CMLib.lang().L("It is your turn."));
			else
			if(first != null)
			{
				final String turn = current.canObserve(participant, first) ? first.getMob().name(viewer)
					: CMLib.lang().L("Unseen participant");
				viewer.tell(opening + " " + CMLib.lang().L("Turn: @x1.", turn));
			}
			else
				viewer.tell(opening);

			// Give players the opening order before a scheduled NPC can act.
			if(first != null && first.getMob().isMonster())
				current.tacticalView(viewer, null).filter(TacticalEncounterView::hasActiveTurn)
					.map(TacticalEncounterText::openingTurnOrder).ifPresent(viewer::tell);
		}
	}

	/**
	 * Releases a pending managed encounter that cannot finish setup.
	 * Exploration activities reset under the party character lock before restrictions
	 * are removed. Captured deadline callbacks become stale and cannot reclaim it.
	 * This is an owner API; it does not implement a player cancellation command.
	 * @param current pending encounter owned by this manager
	 * @return whether the pending room slot was released
	 */
	public synchronized boolean cancelSetup(final GeneralEncounter current)
	{
		if(encounter!=current || setup==null || setup.encounter!=current
		|| current.getState()!=GeneralEncounter.State.PENDING)
			return false;
		return CMLib.parties().commitEncounterChange(() -> {
			for(final EncounterParticipant participant : current.getParticipants())
				CMLib.parties().resetExplorationActivity(participant.getMob());
			encounter=null;
			setup=null;
			npcTurn=null;
			enemyStarts=Collections.emptyList();
			rescue=null;
			defeatBlockReason=null;
			return true;
		});
	}

	/**
	 * Activates through managed setup when present, preserving its deadline and provider checks.
	 * Low-level registrations made with trySetEncounter have no managed setup and
	 * retain direct activation for owners/fixtures supplying their own prerequisites.
	 * @param current encounter whose setup is ready for activation
	 * @return whether the encounter entered ACTIVE at round one
	 */
	public synchronized boolean activateEncounter(final GeneralEncounter current)
	{
		if(setup!=null && setup.encounter==current)
			return finishSetup(current);
		if((current==null) || (encounter!=current) || !current.activateWithDice(dice))
			return false;
		continueTurns(current);
		return true;
	}

	/**
	 * Pauses the owned active encounter without admitting or scheduling a rescuer.
	 * Automatic party-down processing opens its own managed rescue deadline;
	 * this low-level transition alone neither creates a timer nor admits anyone.
	 * @param current active encounter being paused
	 * @return whether this room transitioned it to AWAITING_RESCUE
	 */
	public synchronized boolean awaitRescue(final GeneralEncounter current)
	{
		if((current==null) || (encounter!=current) || !current.awaitRescue())
			return false;
		npcTurn=null;
		return true;
	}

	/**
	 * Resumes the owned encounter after an external rescue decision.
	 * This administrative transition preserves round, participant and resources.
	 * Managed rescue windows reject it: accepted travel must use the dedicated
	 * atomic next-round admission path instead.
	 * @param current paused encounter being resumed
	 * @return whether the encounter transitioned back to ACTIVE
	 */
	public synchronized boolean resumeEncounter(final GeneralEncounter current)
	{
		if((current==null) || (encounter!=current) || (rescue!=null && rescue.encounter==current) || !current.resume())
			return false;
		continueTurns(current);
		return true;
	}

	/**
	 * Completes the owned active or paused encounter and releases its room slot.
	 * Activities reset before enrollment restrictions disappear, under the party
	 * character lock. Completion discards remaining turn actions; outcome-specific
	 * healing, relocation and NPC reset are separate policies.
	 * @param current encounter whose combat lifecycle has finished
	 * @return whether completion and slot cleanup committed
	 */
	public synchronized boolean completeEncounter(final GeneralEncounter current)
	{
		if((current == null) || (encounter != current)
		|| ((current.getState() != GeneralEncounter.State.ACTIVE)
			&& (current.getState() != GeneralEncounter.State.AWAITING_RESCUE)))
			return false;

		final PartyLibrary parties = CMLib.parties();
		return parties.commitEncounterChange(() -> {
			// Keep enrollment restrictions visible until all participant resets have finished.
			for(final EncounterParticipant participant : current.getParticipants())
				parties.resetExplorationActivity(participant.getMob());
			current.complete();
			encounter = null;
			setup = null;
			npcTurn = null;
			enemyStarts=Collections.emptyList();
			rescue=null;
			defeatBlockReason=null;
			return true;
		});
	}

	/**
	 * Continues automatic turn work after activation, resume or action resolution.
	 * This is called after the resolver releases its reentrancy guard. Downed
	 * participants are skipped without retaining an actionable turn. If every
	 * player is down, resolve defeat unless an outside teammate could rescue them.
	 * Victory takes priority over defeat when no enemies remain standing.
	 * Eligible outsiders get one fixed rescue deadline; expiry resolves defeat.
	 * @param current encounter that may still own this room's slot
	 */
	public synchronized void continueTurns(final GeneralEncounter current)
	{
		if(current==null || encounter!=current
		|| (current.getState()!=GeneralEncounter.State.ACTIVE && current.getState()!=GeneralEncounter.State.AWAITING_RESCUE))
			return;
		synchronized(current)
		{
			boolean hasHostiles=false;
			boolean standingHostile=false;
			boolean hasPlayers=false;
			boolean standingPlayer=false;
			for(final EncounterParticipant member : current.getParticipants())
			{
				final MOB mob=member.getMob();
				current.recordKnockout(member);
				final boolean standing=EncounterHealth.isStanding(member);
				if(mob.isMonster())
				{
					hasHostiles=true;
					standingHostile|=standing;
					if(!standing)
						current.releaseDefeatedEnemy(member);
				}
				else
				{
					hasPlayers=true;
					standingPlayer|=standing;
					current.setUnconscious(member,!standing);
				}
			}

			if(hasPlayers && hasHostiles && !standingHostile)
			{
				finishVictory(current);
				return;
			}
			if(hasPlayers && !standingPlayer)
			{
				if(rescueExpired(current) || !hasEligibleRescuer(current))
				{
					if(!finishDefeat(current) && encounter==current && !rescueExpired(current)
					&& hasEligibleRescuer(current))
						startRescueWindow(current); // Eligibility may have changed during validation.
				}
				else
				if(!startRescueWindow(current))
					finishDefeat(current);
				return;
			}
			if(current.getState()!=GeneralEncounter.State.ACTIVE)
				return; // A rescue pause cannot resume merely because health was inspected.
			// Bound the scan even for malformed fixtures with nobody eligible.
			for(int count=0;count<current.getParticipants().size();count++)
			{
				final EncounterParticipant actor=current.getCurrentParticipant();
				if(actor==null || EncounterHealth.isStanding(actor))
					break;
				current.endTurn(actor);
			}
			final EncounterParticipant actor=current.getCurrentParticipant();
			if(!hasPlayers || actor==null || !actor.getMob().isMonster() || !EncounterHealth.isStanding(actor))
			{
				npcTurn=null;
				return;
			}
			if(npcTurn!=null && npcTurn.encounter==current && npcTurn.actor==actor && npcTurn.round==current.getRound())
				return; // One ticket per turn, even when submissions repeat.
			npcTurn=new NpcTurnController(this,current,actor);
			// Engine callbacks run after this command unwinds, never by recursive turn execution.
			scheduler.accept(npcTurn,Long.valueOf(1L));
		}
	}

	/**
	 * Captures reset scope before the first action can damage or displace enemies.
	 * Called under manager/party admission locks for both production and fixture
	 * registration. Late admission currently adds only players, not new enemies.
	 * @param current newly registered encounter whose initial enemies are captured
	 */
	private void captureEnemyStarts(final Encounter current)
	{
		final List<EncounterEnemySnapshot> starts=new ArrayList<EncounterEnemySnapshot>();
		for(final EncounterParticipant member : current.getParticipants())
			if(member.getMob().isMonster())
				starts.add(new EncounterEnemySnapshot(member.getMob()));
		enemyStarts=Collections.unmodifiableList(starts);
		defeatBlockReason=null;
		rescue=null;
	}

	/**
	 * Checks living online outside teammates using Area identity as the temporary
	 * dungeon-instance boundary. Rescue proximity is not limited to adjacent rooms.
	 * Rescue uses its own fixed deadline and next-round admission; ordinary late
	 * joining remains disabled. Real dungeon instance IDs remain a future dependency.
	 * @param current owned encounter whose live party rosters supply candidates
	 * @return whether anyone currently qualifies for rescue before expiry
	 */
	private boolean hasEligibleRescuer(final GeneralEncounter current)
	{
		return !eligibleRescuers(current).isEmpty();
	}

	/**
	 * Snapshots conscious online outside teammates within the current Area boundary.
	 * @param current owned encounter whose live party roster is consulted
	 * @return eligible candidates without granting admission
	 */
	private List<MOB> eligibleRescuers(final GeneralEncounter current)
	{
		final List<MOB> eligible=new ArrayList<MOB>();
		for(final MOB candidate : outsidePartyMembers(current))
			if(!candidate.isMonster() && !candidate.amDestroyed() && !candidate.amDead()
			&& candidate.curState().getHitPoints()>0 && !EncounterHealth.isKnockedOut(candidate)
			&& !CMLib.flags().isSleeping(candidate) && candidate.location()!=null
			&& candidate.location().getArea()==room.getArea())
				eligible.add(candidate);
		return eligible;
	}

	/**
	 * Checks the permanent rescue cutoff, including before a delayed callback runs.
	 * @param current owned encounter being checked for recovery/admission
	 * @return whether its current rescue opportunity has expired
	 */
	private boolean rescueExpired(final GeneralEncounter current)
	{
		if(rescue==null || rescue.encounter!=current)
			return false;
		if(rescue.accepts(clock.getAsLong()))
			return false;
		rescue.expire();
		return true;
	}

	/**
	 * Opens one fixed rescue deadline and notifies the eligible outside roster.
	 * Repeated checks retain the same window and never repeat notifications or
	 * extend its deadline. Scheduling/notifications happen after the party commit.
	 * @param current downed-party encounter still owned by this manager
	 * @return whether an unexpired rescue opportunity remains open
	 */
	private boolean startRescueWindow(final GeneralEncounter current)
	{
		if(rescue!=null && rescue.encounter==current)
			return !rescueExpired(current);
		final List<MOB> notified=new ArrayList<MOB>();
		final boolean opened=CMLib.parties().commitEncounterChange(() -> {
			notified.addAll(eligibleRescuers(current));
			if(notified.isEmpty())
				return false;
			if(current.getState()==GeneralEncounter.State.ACTIVE)
				awaitRescue(current);
			if(current.getState()!=GeneralEncounter.State.AWAITING_RESCUE)
				return false;
			final long duration=Math.max(0L,Integer.getInteger("coffeemud.encounterRescueSeconds",15).longValue())*1000L;
			rescue=new EncounterRescueWindow(current,clock.getAsLong()+duration);
			return true;
		});
		if(!opened)
			return false;
		final EncounterRescueWindow expected=rescue;
		for(final MOB candidate : notified)
			candidate.tell("Your party is down in "+room.displayText(candidate)+". Reach the room before the rescue deadline in "
				+Math.max(0L,(expected.deadline-clock.getAsLong()+999L)/1000L)+" seconds to rescue them.");
		for(final EncounterParticipant member : current.getParticipants())
			if(!member.getMob().isMonster())
				member.getMob().tell("Combat is paused. Your outside teammates have a rescue window; you remain unconscious.");
		scheduler.accept(() -> expireRescue(expected),Long.valueOf(Math.max(0L,expected.deadline-clock.getAsLong())));
		return true;
	}

	/**
	 * Handles a one-window scheduler callback without extending an early deadline.
	 * Expired windows use the regular prevalidated defeat path even if eligible
	 * outsiders remain. Old callbacks cannot affect a rescued/replaced encounter.
	 * @param expected exact rescue window captured when scheduling
	 */
	private synchronized void expireRescue(final EncounterRescueWindow expected)
	{
		if(rescue!=expected || encounter!=expected.encounter)
			return;
		final long remaining=expected.deadline-clock.getAsLong();
		if(expected.accepts(clock.getAsLong()) && remaining>0L)
		{
			scheduler.accept(() -> expireRescue(expected),Long.valueOf(remaining));
			return;
		}
		expected.expire();
		continueTurns(expected.encounter);
	}

	/**
	 * Accepts conscious party arrivals strictly before the rescue deadline using
	 * normal completed movement/session revision checks. Valid arrivals in one
	 * batch join together if their authored arrival tiles fit. Existing positions,
	 * knockout states and initiative order are preserved.
	 * @param batch completed directional travel into this encounter room
	 */
	private void admitRescuers(final Completed batch)
	{
		final EncounterRescueWindow expected=rescue;
		if(expected==null || encounter!=expected.encounter
		|| expected.encounter.getState()!=GeneralEncounter.State.AWAITING_RESCUE)
			return;
		if(rescueExpired(expected.encounter))
		{
			continueTurns(expected.encounter);
			return; // Expiry wins even when the timer callback has not run yet.
		}
		if(batch.source==null || batch.source.getArea()!=room.getArea()
		|| batch.direction<0 || batch.direction>=Directions.NUM_DIRECTIONS()
		|| batch.source.getRoomInDir(batch.direction)!=room || batch.source.getExitInDir(batch.direction)==null)
			return;
		final List<EncounterParticipant> admitted=new ArrayList<EncounterParticipant>();
		final boolean resumed=CMLib.parties().commitEncounterChange(() -> {
			if(rescue!=expected || !expected.accepts(clock.getAsLong()))
				return false;
			final List<MOB> eligible=eligibleRescuers(expected.encounter);
			final Set<MOB> unique=new LinkedHashSet<MOB>();
			for(final Arrival arrival : batch.arrivals)
				if(eligible.contains(arrival.player) && unique.add(arrival.player)
				&& arrival.exploration.room==room && arrival.player.location()==room
				&& room.isInhabitant(arrival.player) && CMLib.parties().isCurrentArrival(arrival))
					admitted.add(participantFor(arrival.player,arrival.exploration));
			if(admitted.isEmpty() || !expected.accepts(clock.getAsLong())
			|| !expected.encounter.resumeWithRescuers(admitted))
				return false;
			rescue=null; // Closing this window invalidates its captured timer identity.
			stopNativeCombat(expected.encounter.getParticipants());
			return true;
		});
		if(resumed)
		{
			for(final EncounterParticipant rescuer : admitted)
				announceInitiative(expected.encounter, rescuer);
			for(final EncounterParticipant member : expected.encounter.getParticipants())
				if(!member.getMob().isMonster())
					member.getMob().tell("Rescue succeeded. Combat resumes at round "+expected.encounter.getRound()+"; downed teammates remain unconscious.");
			continueTurns(expected.encounter);
		}
		else
		if(rescueExpired(expected.encounter))
			continueTurns(expected.encounter);
		else
			for(final EncounterParticipant rescuer : admitted)
				rescuer.getMob().tell(CMLib.lang().L(
					"There are not enough starting tiles at this entrance. Try another entrance before the rescue deadline."));
	}

	/**
	 * Resolves the temporary world-spawn entrance without moving anyone.
	 * Kept overridable so fixtures and later world-instance providers can supply
	 * a deterministic entrance without rewriting global server configuration.
	 * @return defeat destination, or null when the stub cannot resolve START
	 */
	protected Room getDefeatEntrance()
	{
		return EncounterRecoveryStubs.getDungeonEntrance(room);
	}

	/**
	 * Pauses and reports an invalid destination/snapshot before partial recovery.
	 * The owner can retry continueTurns after fixing the configuration. Repeated
	 * checks do not repeat the same diagnostic or grant HP/reset enemies.
	 * @param current owned downed-party encounter
	 * @param reason specific precondition preventing a safe defeat commit
	 */
	private void blockDefeat(final GeneralEncounter current, final String reason)
	{
		awaitRescue(current);
		if(reason.equals(defeatBlockReason))
			return;
		defeatBlockReason=reason;
		for(final EncounterParticipant member : current.getParticipants())
			if(!member.getMob().isMonster())
				member.getMob().tell("Defeat recovery is blocked: "+reason);
	}

	/**
	 * Performs one owner-checked defeat commit when all players are down and no
	 * eligible outside rescuer remains, or the fixed rescue deadline has expired. All destinations and enemy snapshots are
	 * checked before any HP/location mutation. Only enrolled players move, without
	 * followers or mounts; only captured enemies reset, including those already KO.
	 * Earlier cleared rooms, outside teammates, inventories and XP are untouched.
	 * @param current active or paused encounter whose defeat should be resolved
	 * @return whether recovery, enemy reset and room-slot cleanup committed
	 */
	public synchronized boolean finishDefeat(final GeneralEncounter current)
	{
		if(current==null || encounter!=current
		|| (current.getState()!=GeneralEncounter.State.ACTIVE && current.getState()!=GeneralEncounter.State.AWAITING_RESCUE))
			return false;
		synchronized(current)
		{
			boolean hasPlayers=false;
			boolean enemyStanding=false;
			for(final EncounterParticipant member : current.getParticipants())
			{
				if(member.getMob().isMonster())
					enemyStanding|=EncounterHealth.isStanding(member);
				else
				{
					hasPlayers=true;
					if(EncounterHealth.isStanding(member))
						return false;
				}
			}
			if(!hasPlayers || !enemyStanding || (!rescueExpired(current) && hasEligibleRescuer(current)))
				return false;
			final Room entrance=getDefeatEntrance();
			if(entrance==null || entrance.amDestroyed())
			{
				blockDefeat(current,"the dungeon entrance/world spawn is unavailable.");
				return false;
			}
			for(final EncounterEnemySnapshot start : enemyStarts)
				if(!start.canRestore())
				{
					blockDefeat(current,"an enrolled enemy's original reset state is unavailable.");
					return false;
				}
			for(final EncounterParticipant member : current.getParticipants())
				if(!member.getMob().isMonster() && (member.getMob().amDestroyed() || member.getMob().amDead()))
				{
					blockDefeat(current,"an enrolled player is no longer available for knockout recovery.");
					return false;
				}
			final boolean completed=CMLib.parties().commitEncounterChange(() -> {
				// Roster/session state may change while destination validation runs.
				// Recheck under the same character lock as the recovery commit.
				if(!rescueExpired(current) && hasEligibleRescuer(current))
				{
					awaitRescue(current);
					return false;
				}
				for(final EncounterEnemySnapshot start : enemyStarts)
					start.restore();
				for(final EncounterParticipant member : current.getParticipants())
					if(!member.getMob().isMonster())
					{
						final MOB player=member.getMob();
						EncounterHealth.recoverPlayer(player);
						player.setVictim(null);
						player.setRiding(null);
						entrance.bringMobHere(player,false);
					}
				// The party character monitor is reentrant; reuse the standard activity,
				// action and scheduled-ticket cleanup while keeping this outcome atomic.
				return completeEncounter(current);
			});
			if(completed)
				onDefeat(current);
			return completed;
		}
	}

	/**
	 * Resolves victory once, preserving room terrain, NPC defeat and player HP.
	 * Called under manager and encounter locks after all enrolled NPCs are down.
	 * Only downed players recover to one HP; generic completion intentionally does
	 * not perform recovery because cancellation/defeat need distinct outcome rules.
	 * The room slot/tickets clear through normal completion, making stale work inert.
	 * @param current active or paused owned encounter with no standing hostiles
	 */
	private void finishVictory(final GeneralEncounter current)
	{
		for(final EncounterParticipant member : current.getParticipants())
			if(EncounterHealth.recoverPlayer(member.getMob()))
				member.getMob().tell("You regain consciousness with 1 HP.");
		if(completeEncounter(current))
			onVictory(current);
	}

	/**
	 * Receives one committed victory after the encounter slot has cleared.
	 * @param completed former encounter, including its final roster
	 */
	protected void onVictory(final GeneralEncounter completed)
	{
		for(final EncounterParticipant member : completed.getParticipants())
			if(!member.getMob().isMonster())
				member.getMob().tell("Victory! All enemies are defeated. You can resume exploration.");
	}

	/**
	 * Receives one committed defeat after local recovery and slot cleanup.
	 * @param completed former encounter, including its final roster
	 */
	protected void onDefeat(final GeneralEncounter completed)
	{
		for(final EncounterParticipant member : completed.getParticipants())
			if(!member.getMob().isMonster())
				member.getMob().tell("Defeat. You return to the entrance with 1 HP; this encounter's enemies have reset.");
	}

	/**
	 * Selects one action for the scheduled NPC through the default or room-specific policy.
	 * @param current active encounter
	 * @param actor NPC whose turn is active
	 * @return one action to submit to the shared resolver
	 */
	protected EncounterAction chooseNpcAction(final GeneralEncounter current, final EncounterParticipant actor)
	{
		return npcPolicy.chooseAction(current, actor);
	}

	/**
	 * Executes at most the captured NPC's remaining actions under owner locks.
	 * Policy decisions go through the same resolver as players. Rejection or no
	 * progress ends the turn rather than spinning. Incapacitated/displaced NPCs
	 * are forcibly skipped because voluntary EndTurn validation cannot permit them.
	 * @param task exact one-use controller ticket captured by the scheduler
	 */
	public synchronized void runNpcTurn(final NpcTurnController task)
	{
		if(npcTurn!=task || encounter!=task.encounter)
			return;
		final GeneralEncounter current=task.encounter;
		synchronized(current)
		{
			try
			{
				if(current.getState()!=GeneralEncounter.State.ACTIVE
				|| current.getCurrentParticipant()!=task.actor || current.getRound()!=task.round)
					return;
				// Fixed bound also protects against a future policy returning free/no-op actions.
				for(int remaining=task.actor.getActionsRemaining();remaining>0;remaining--)
				{
					if(current.getState()!=GeneralEncounter.State.ACTIVE
					|| current.getCurrentParticipant()!=task.actor || current.getRound()!=task.round)
						break;
					if(!EncounterHealth.isStanding(task.actor) || task.actor.getMob().location()!=room || !room.isInhabitant(task.actor.getMob()))
						break;
					final int before=task.actor.getActionsRemaining();
					final ActionOutcome outcome=npcResolver.resolve(new ActionRequest(current,task.actor,chooseNpcAction(current,task.actor)));
					if(!outcome.isSuccessful() || task.actor.getActionsRemaining()>=before)
						break;
					boolean targetRemains=false;
					for(final EncounterParticipant member : current.getParticipants())
						if(!member.getMob().isMonster() && EncounterHealth.isStanding(member))
							targetRemains=true;
					if(!targetRemains)
						break;
				}
				if(current.getState()==GeneralEncounter.State.ACTIVE
				&& current.getCurrentParticipant()==task.actor && current.getRound()==task.round)
				{
					final ActionOutcome ended=npcResolver.resolve(new ActionRequest(current,task.actor,new EndTurnAction()));
					if(!ended.isSuccessful())
						current.endTurn(task.actor); // Owner-driven skip, not a voluntary illegal action.
				}
			}
			finally
			{
				// An unexpected callback error may have committed effects. Never retry
				// that same NPC turn indefinitely; release ownership and let the error
				// reach the engine scheduler's logger.
				if(encounter==current && current.getState()==GeneralEncounter.State.ACTIVE
				&& current.getCurrentParticipant()==task.actor && current.getRound()==task.round)
					current.endTurn(task.actor);
				if(npcTurn==task)
					npcTurn=null;
				continueTurns(current);
				if(encounter==current && current.getState()==GeneralEncounter.State.ACTIVE)
				{
					final EncounterParticipant next=current.getCurrentParticipant();
					if(next!=null && !next.getMob().isMonster())
						next.getMob().tell(CMLib.lang().L("It is your turn. Round @x1.", Integer.toString(current.getRound())));
				}
			}
		}
	}

	/**
	 * Reads the current room slot without taking the manager monitor.
	 * This is an observation, not an ownership reservation; mutations must recheck
	 * identity under the manager lock.
	 * @return currently registered encounter, or null
	 */
	public Encounter getEncounter()
	{
		return encounter;
	}

	/**
	 * Registers an encounter in an empty slot without starting managed setup.
	 * This low-level hook is for owners/fixtures that coordinate setup themselves.
	 * Production opening paths use startEncounter or completed-travel initiation.
	 * @param newEncounter encounter to register
	 * @return whether the empty slot accepted this encounter
	 * @throws NullPointerException if newEncounter is null
	 */
	public synchronized boolean trySetEncounter(final Encounter newEncounter)
	{
		Objects.requireNonNull(newEncounter, "newEncounter");
		if(encounter!=null)
			return false;
		return CMLib.parties().commitEncounterChange(() -> {
			encounter = newEncounter;
			captureEnemyStarts(newEncounter);
			return true;
		});
	}

	/**
	 * Clears a slot by identity without performing combat completion or activity reset.
	 * Use completeEncounter for normal combat cleanup or cancelSetup for pending
	 * managed setup. Stale callers cannot clear a replacement encounter.
	 * @param finishedEncounter exact registered encounter to remove
	 * @return whether the slot matched and was cleared
	 * @throws NullPointerException if finishedEncounter is null
	 */
	public synchronized boolean clearEncounter(final Encounter finishedEncounter)
	{
		Objects.requireNonNull(finishedEncounter, "finishedEncounter");
		if(encounter!=finishedEncounter)
			return false;
		return CMLib.parties().commitEncounterChange(() -> {
			encounter = null;
			setup = null;
			npcTurn = null;
			enemyStarts=Collections.emptyList();
			rescue=null;
			defeatBlockReason=null;
			return true;
		});
	}
}
