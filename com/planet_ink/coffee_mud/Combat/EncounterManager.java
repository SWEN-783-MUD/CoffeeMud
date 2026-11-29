package com.planet_ink.coffee_mud.Combat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import com.planet_ink.coffee_mud.Combat.GeneralEncounter.StrideResult;
import com.planet_ink.coffee_mud.Common.interfaces.CMMsg;
import com.planet_ink.coffee_mud.Libraries.interfaces.PartyLibrary;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMClass;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.Log;
import com.planet_ink.coffee_mud.core.party.ExplorationContext;
import com.planet_ink.coffee_mud.core.party.PartyStore.PartySnapshot;
import com.planet_ink.coffee_mud.core.party.PartyTravel.Arrival;
import com.planet_ink.coffee_mud.core.party.PartyTravel.Completed;
import com.planet_ink.coffee_mud.core.tactical.EncounterOccupancy;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.TacticalRoomLayout;

/**
 * Manages the current combat encounter for a single room.
 */
public class EncounterManager
{
	/** Preset Speed in feet for the tactical guardroom. */
	static final int TACTICAL_SPEED_FEET = 25;

	/** The room associated with this manager. */
	private final Room room;

	/** The room's current encounter. Writes use this manager's lock. */
	private volatile Encounter encounter;

	/** An optional encounter-owned rule that selects a hostile NPC after travel. */
	private Function<Completed, MOB> entryTrigger;

	/** Batches already offered to the entry rule. Old reports can be collected. */
	private final Set<Completed> checkedEntries = Collections.newSetFromMap(new WeakHashMap<Completed, Boolean>());

	/**
	 * Creates an encounter manager for the given room.
	 *
	 * @param room the room associated with this manager
	 * @throws NullPointerException if room is null
	 */
	public EncounterManager(final Room room)
	{
		this.room=Objects.requireNonNull(room, "room");
	}

	/**
	 * Returns the room associated with this manager.
	 *
	 * @return the associated room
	 */
	public Room getRoom()
	{
		return room;
	}

	/**
	 * @return whether the room is in the area selected by coffeemud.encounterArea
	 */
	public boolean isEnabled()
	{
		final String areaName=System.getProperty("coffeemud.encounterArea", "");
		return (!areaName.isEmpty())&&(room.getArea()!=null)
			&&areaName.equalsIgnoreCase(room.getArea().Name());
	}

	/**
	 * Checks whether the player can open an encounter against the NPC.
	 */
	public synchronized boolean canStartEncounter(final MOB player, final MOB target)
	{
		return canOpen(player,target) && !CMLib.tracking().isPartyTravelInProgress(player);
	}

	// Call with the encounter manager lock held.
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
			&&CMLib.flags().isAliveAwakeMobileUnbound(player,true)
			&&player.mayPhysicallyAttack(target);
	}

	/**
	 * Registers a pending encounter after rechecking the opening request.
	 *
	 * @return whether a new encounter was registered
	 */
	public synchronized boolean startEncounter(final MOB player, final MOB target)
	{
		final PartyLibrary parties = CMLib.parties();
		return parties.commitEncounterChange(() -> {
			if(!canStartEncounter(player,target))
				return false;

			final List<EncounterParticipant> participants = new ArrayList<EncounterParticipant>();
			participants.add(new EncounterParticipant(player,parties.explorationContext(player)));
			addPresentPartyMembers(participants,player,parties,Collections.<MOB>emptySet());
			participants.add(new EncounterParticipant(target));
			return registerPending(participants);
		});
	}

	// Called under the manager and party character locks. Preserve roster order and
	// the snapshots of any arrivals already enrolled. A rejected arrival must not
	// be admitted through the present-member lookup instead.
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
				participants.add(new EncounterParticipant(member,parties.explorationContext(member)));
		}
	}

	// Do not recursively stop followers who are outside this encounter.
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
	 * Installs the room owner's entry rule. The rule receives a finished movement
	 * report and returns the NPC that would start an encounter, or null.
	 *
	 * @param trigger the encounter rule, or null to use only manual initiation
	 */
	public synchronized void setEntryTrigger(final Function<Completed, MOB> trigger)
	{
		entryTrigger = trigger;
	}

	/**
	 * Gives the entry rule one chance to react to a completed move.
	 * Runs room checks outside the manager lock and rechecks placement before opening.
	 *
	 * @param batch the successful arrivals and failed branches
	 */
	public void onPartyTravelCompleted(final Completed batch)
	{
		final Function<Completed, MOB> trigger;
		synchronized(this)
		{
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
			parties.commitEncounterChange(() -> {
				if(!canOpen(opener,target) || !parties.isCurrentArrival(openingArrival))
					return false;

				// Keep accepted arrival snapshots, then include teammates already here.
				final List<EncounterParticipant> participants = new ArrayList<EncounterParticipant>();
				final Set<MOB> rejectedArrivals = new LinkedHashSet<MOB>();
				for(final Arrival arrival : batch.arrivals)
				{
					final MOB player = arrival.player;
					if(parties.isCurrentArrival(arrival) && !player.amDead())
						participants.add(new EncounterParticipant(player,arrival.exploration));
					else
						rejectedArrivals.add(player);
				}
				addPresentPartyMembers(participants,opener,parties,rejectedArrivals);
				participants.add(new EncounterParticipant(target));
				return registerPending(participants);
			});
		}
	}

	// Both opening paths use the merged roster. Failed placement leaves the room and native combat alone.
	private boolean registerPending(final List<EncounterParticipant> participants)
	{
		final TacticalRoomLayout authored;
		final EncounterOccupancy<EncounterParticipant> occupancy;
		try
		{
			authored = CMLib.tacticalRooms().layoutFor(room).orElse(null);
			occupancy = authored == null ? null : placeParticipants(participants, authored);
		}
		catch(final IllegalStateException error)
		{
			Log.errOut("EncounterManager", room.roomID() + ": " + error.getMessage());
			return false;
		}

		final GeneralEncounter opened = new GeneralEncounter(participants, authored, occupancy);
		// Tactical setup finishes synchronously after placing the entire roster.
		if(occupancy != null)
			opened.activate();

		encounter = opened;
		stopNativeCombat(participants);
		return true;
	}

	private EncounterOccupancy<EncounterParticipant> placeParticipants(final List<EncounterParticipant> participants,
																	   final TacticalRoomLayout authored)
	{
		final EncounterOccupancy<EncounterParticipant> occupancy = new EncounterOccupancy<>(authored.layout());
		for(final EncounterParticipant participant : participants)
		{
			final ExplorationContext approach = participant.getApproach();
			final int entry = (approach != null) && (approach.room == room)
				? approach.entrySide : ExplorationContext.UNKNOWN_ENTRY;

			boolean placed = false;
			for(final GridCoordinate tile : authored.startsFor(entry, participant.getMob().isMonster()))
			{
				if(occupancy.place(participant, tile) == EncounterOccupancy.Placement.PLACED)
				{
					placed = true;
					break;
				}
			}

			if(!placed)
				throw new IllegalStateException("No free tactical starting tile for " + participant.getMob().Name());
		}

		return occupancy;
	}

	/**
	 * Resolves a Stride in this room using the current turn and live party roster.
	 * @param actor the player requesting the move
	 * @param destination the requested tile
	 * @return the move outcome
	 */
	public synchronized StrideResult stride(final MOB actor, final GridCoordinate destination)
	{
		final PartyLibrary parties = CMLib.parties();
		final AtomicReference<StrideResult> result = new AtomicReference<>();

		parties.commitEncounterChange(() -> {
			final StrideResult resolved = resolveStride(actor, destination, parties);
			result.set(resolved);
			return resolved.status() == StrideResult.Status.MOVED;
		});
		return result.get();
	}

	private StrideResult resolveStride(final MOB actor, final GridCoordinate destination, final PartyLibrary parties)
	{
		final Encounter current = encounter;
		if(!(current instanceof GeneralEncounter) || (actor.location() != room) || !room.isInhabitant(actor))
			return new StrideResult(StrideResult.Status.NO_ENCOUNTER, 0);

		final GeneralEncounter tactical = (GeneralEncounter)current;
		if(!tactical.tacticalLayout().isPresent() || !restricts(actor))
			return new StrideResult(StrideResult.Status.NO_ENCOUNTER, 0);

		final EncounterParticipant mover = tactical.getCurrentParticipant();
		if((mover == null) || (mover.getMob() != actor))
			return new StrideResult(StrideResult.Status.NOT_YOUR_TURN, 0);
		if(!CMLib.flags().isAliveAwakeMobileUnbound(actor, true) || !CMLib.flags().isStanding(actor))
			return new StrideResult(StrideResult.Status.CANNOT_MOVE, 0);

		final PartySnapshot party = parties.findParty(actor);
		final Set<EncounterParticipant> passable = new LinkedHashSet<>();
		if(party != null)
		{
			for(final EncounterParticipant participant : tactical.getParticipants())
			{
				final MOB ally = participant.getMob();
				if((participant == mover) || (ally.location() != room) || !CMLib.flags().isStanding(ally)
				|| !CMLib.flags().isAliveAwakeMobileUnbound(ally, true))
					continue;

				final PartySnapshot allyParty = parties.findParty(ally);
				if((allyParty != null) && (allyParty.getId() == party.getId()))
					passable.add(participant);
			}
		}

		return tactical.stride(mover, destination, TACTICAL_SPEED_FEET, passable);
	}

	/**
	 * Checks whether the room's encounter currently restricts this participant.
	 * Party commands use this without taking the manager lock.
	 *
	 * @param player the character entering the command
	 * @return whether the character is enrolled in a pending or ongoing encounter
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
	 * Finds online teammates outside the current encounter using the live rosters.
	 * The encounter owner can use this when deciding whom to notify.
	 *
	 * @param current the encounter requesting candidates
	 * @return a snapshot of candidates, without granting encounter admission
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

	/**
	 * Activates this room's pending encounter.
	 *
	 * @param current the encounter that has finished setup
	 * @return whether the room activated it
	 */
	public synchronized boolean activateEncounter(final GeneralEncounter current)
	{
		return (current != null) && (encounter == current) && current.activate();
	}

	/**
	 * Pauses this room's active encounter. Rescue eligibility and deadlines are
	 * supplied by the encounter policy; this transition does not admit a rescuer.
	 * @param current the encounter awaiting rescue
	 * @return whether the room paused it
	 */
	public synchronized boolean awaitRescue(final GeneralEncounter current)
	{
		return (current != null) && (encounter == current) && current.awaitRescue();
	}

	/**
	 * Resumes this room's encounter after its owner has accepted a rescue.
	 * @param current the encounter to resume
	 * @return whether the room resumed it
	 */
	public synchronized boolean resumeEncounter(final GeneralEncounter current)
	{
		return (current != null) && (encounter == current) && current.resume();
	}

	/**
	 * Closes this room's active or awaiting-rescue encounter and resets its
	 * participants' activities.
	 *
	 * @param current the encounter that has finished
	 * @return whether the room completed it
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
			return true;
		});
	}

	/**
	 * @return the current encounter, or null if the room has none
	 */
	public Encounter getEncounter()
	{
		return encounter;
	}

	/**
	 * Registers an encounter if the room's slot is empty.
	 *
	 * @param newEncounter the encounter to register
	 * @return true if the encounter was registered
	 * @throws NullPointerException if newEncounter is null
	 */
	public synchronized boolean trySetEncounter(final Encounter newEncounter)
	{
		Objects.requireNonNull(newEncounter, "newEncounter");
		if(encounter!=null)
			return false;
		return CMLib.parties().commitEncounterChange(() -> {
			encounter = newEncounter;
			return true;
		});
	}

	/**
	 * Clears the slot only if it still holds the given encounter.
	 *
	 * @param finishedEncounter the encounter to clear
	 * @return true if the encounter was cleared
	 * @throws NullPointerException if finishedEncounter is null
	 */
	public synchronized boolean clearEncounter(final Encounter finishedEncounter)
	{
		Objects.requireNonNull(finishedEncounter, "finishedEncounter");
		if(encounter!=finishedEncounter)
			return false;
		return CMLib.parties().commitEncounterChange(() -> {
			encounter = null;
			return true;
		});
	}
}
