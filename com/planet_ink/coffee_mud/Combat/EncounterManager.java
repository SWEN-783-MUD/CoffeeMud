package com.planet_ink.coffee_mud.Combat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.BiConsumer;
import com.planet_ink.coffee_mud.core.Directions;

import com.planet_ink.coffee_mud.Common.interfaces.CMMsg;
import com.planet_ink.coffee_mud.Libraries.interfaces.PartyLibrary;
import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMClass;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.party.PartyTravel.Arrival;
import com.planet_ink.coffee_mud.core.party.PartyTravel.Completed;

/**
 * Manages the current combat encounter for a single room.
 */
public class EncounterManager
{
	/** The room associated with this manager. */
	private final Room room;

	/** The room's current encounter. Writes use this manager's lock. */
	private volatile Encounter encounter;
	private final LongSupplier clock;
	private final BiConsumer<Runnable,Long> scheduler;
	private EncounterSetup setup;
	private EncounterSetup.Finalizer setupFinalizer=current -> new EncounterSetup.Result(
		EncounterSetup.Status.BLOCKED,"Starting placement and initiative providers are not implemented.");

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
		this(room,() -> System.nanoTime()/1000000L,
			(task,delay) -> CMLib.threads().scheduleRunnable(task,delay.longValue()));
	}

	/** Clock and scheduler injection keeps deadline tests deterministic. */
	public EncounterManager(final Room room, final LongSupplier clock,
			final BiConsumer<Runnable,Long> scheduler)
	{
		this.room=Objects.requireNonNull(room,"room");
		this.clock=Objects.requireNonNull(clock,"clock");
		this.scheduler=Objects.requireNonNull(scheduler,"scheduler");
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
		final boolean started=parties.commitEncounterChange(() -> {
			if(!canStartEncounter(player,target))
				return false;

			final List<EncounterParticipant> participants = new ArrayList<EncounterParticipant>();
			participants.add(new EncounterParticipant(player,parties.explorationContext(player)));
			addPresentPartyMembers(participants,player,parties,Collections.<MOB>emptySet());
			participants.add(new EncounterParticipant(target));
			encounter = new GeneralEncounter(participants);
			stopNativeCombat(participants);
			return true;
		});
		if(started)
			beginSetup((GeneralEncounter)encounter);
		return started;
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
			if(batch.destination==room && encounter!=null)
			{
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
						participants.add(new EncounterParticipant(player,arrival.exploration));
					else
						rejectedArrivals.add(player);
				}
				addPresentPartyMembers(participants,opener,parties,rejectedArrivals);
				participants.add(new EncounterParticipant(target));
				encounter = new GeneralEncounter(participants);
				stopNativeCombat(participants);
				return true;
			});
			if(started)
				beginSetup((GeneralEncounter)encounter);
		}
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
		final Encounter current = encounter;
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

	// Area identity is the current instance boundary; adjacent rooms are the
	// initial notification proximity policy. Replace when instance IDs exist.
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

	private void beginSetup(final GeneralEncounter current)
	{
		final List<MOB> invited=new ArrayList<MOB>();
		for(final MOB candidate : outsidePartyMembers(current))
			if(eligibleOutside(candidate))
				invited.add(candidate);
		final long duration=Math.max(0L,Integer.getInteger("coffeemud.encounterJoinSeconds",15).longValue())*1000L;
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

	private void admitArrivals(final Completed batch)
	{
		if(setup==null || setup.encounter!=encounter || !setup.accepts(clock.getAsLong())
		|| batch.source==null || batch.source.getArea()!=room.getArea())
			return; // No late admission, even if the scheduler callback is delayed.
		final EncounterSetup expected=setup;
		CMLib.parties().commitEncounterChange(() -> {
			final List<MOB> teammates=outsidePartyMembers(expected.encounter);
			for(final Arrival arrival : batch.arrivals)
				if(expected.accepts(clock.getAsLong()) && teammates.contains(arrival.player)
				&& CMLib.parties().isCurrentArrival(arrival) && !arrival.player.amDead()
				&& !arrival.player.amDestroyed())
					expected.encounter.addPendingParticipant(new EncounterParticipant(arrival.player,arrival.exploration));
			stopNativeCombat(expected.encounter.getParticipants());
			return true;
		});
	}

	/** Installs a placement/initiative provider. Retry explicitly after a blocked result. */
	public synchronized void setSetupFinalizer(final EncounterSetup.Finalizer finalizer)
	{
		setupFinalizer=Objects.requireNonNull(finalizer,"finalizer");
	}

	public synchronized EncounterSetup.Status getSetupStatus()
	{
		return setup==null?null:setup.getStatus();
	}

	public synchronized String getSetupReason()
	{
		return setup==null?"No managed setup":setup.getReason();
	}

	/** Closes admission once due, then finalizes or explicitly retries blocked setup. */
	public synchronized boolean finishSetup(final GeneralEncounter current)
	{
		if(setup==null || setup.encounter!=current || encounter!=current
		|| current.getState()!=GeneralEncounter.State.PENDING
		|| clock.getAsLong()<setup.deadline || setup.getStatus()==EncounterSetup.Status.FAILED)
			return false;
		setup.close();
		final EncounterSetup.Result result=Objects.requireNonNull(setupFinalizer.finish(current),"setup result");
		setup.record(result);
		if(result.status==EncounterSetup.Status.READY)
			return current.activate();
		for(final EncounterParticipant participant : current.getParticipants())
			if(!participant.getMob().isMonster())
				participant.getMob().tell("Encounter setup "+result.status.toString().toLowerCase()+": "+result.reason);
		return false;
	}

	/** Explicit cleanup for pending setup that cannot be completed. */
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
			return true;
		});
	}

	/**
	 * Activates this room's pending encounter.
	 *
	 * @param current the encounter that has finished setup
	 * @return whether the room activated it
	 */
	public synchronized boolean activateEncounter(final GeneralEncounter current)
	{
		if(setup!=null && setup.encounter==current)
			return finishSetup(current);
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
			setup = null;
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
			setup = null;
			return true;
		});
	}
}
