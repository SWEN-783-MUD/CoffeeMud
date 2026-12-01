package com.planet_ink.coffee_mud.Combat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Owns enrollment snapshots, combat phase, round order and per-turn resources.
 * Participant order is supplied by setup; this class does not roll initiative,
 * perform placement, admit late joiners or choose NPC actions. New participants
 * can be appended during pending setup or validated paused rescue, under the
 * manager's admission policy. Ordinary late joining remains disabled.
 *
 * <p>Combat mutations synchronize on this encounter. Phase and membership are
 * volatile so party restriction checks can read them without reversing lock
 * order. A registered action acquires the manager before this monitor.</p>
 * Lifecycle methods are public to support CoffeeMud's separate class loaders.
 * For registered encounters, callers should use {@link EncounterManager}'s
 * lifecycle methods so room ownership checks and completion cleanup run together.
 */
public class GeneralEncounter implements Encounter
{
	/** Phases owned by the room encounter. */
	public enum State
	{
		/** The participants have been selected and setup is in progress. */
		PENDING,
		/** The encounter has finished setup. */
		ACTIVE,
		/** Combat is paused while the encounter owner resolves rescue. */
		AWAITING_RESCUE,
		/** The encounter has ended. */
		COMPLETED
	}

	/** Copy-on-write membership keeps lock-free restriction reads safe. */
	private volatile List<EncounterParticipant> participants;
	/** Phase reads must be safe while the party library holds its character lock. */
	private volatile State state=State.PENDING;
	/** Zero during setup; activation starts at one, and wrapping increments it. */
	private int round=0;
	/** Index into supplied turn order; -1 means no participant has an active turn. */
	private int currentParticipantIndex=-1;
	/** Separate from the reentrant monitor: rejects nested action submissions. */
	private boolean resolvingAction;

	/**
	 * Creates a pending encounter with a snapshot of the initial participants.
	 *
	 * @param initialParticipants the participants present at initiation
	 * @throws NullPointerException if the list or any participant is null
	 */
	public GeneralEncounter(final List<EncounterParticipant> initialParticipants)
	{
		final List<EncounterParticipant> copy=new ArrayList<EncounterParticipant>(initialParticipants);
		for(final EncounterParticipant participant : copy)
			Objects.requireNonNull(participant, "participant");
		participants=Collections.unmodifiableList(copy);
	}

	/**
	 * Publishes a new immutable enrollment snapshot during pending setup.
	 * Duplicate MOB identities are rejected, preserving the original approach wrapper.
	 * The room manager must additionally enforce joining eligibility and the deadline;
	 * this low-level method only checks phase and duplicate membership.
	 * @param participant new wrapper containing the accepted arrival snapshot
	 * @return whether the participant was appended
	 * @throws NullPointerException if participant is null
	 */
	public synchronized boolean addPendingParticipant(final EncounterParticipant participant)
	{
		Objects.requireNonNull(participant,"participant");
		if(state!=State.PENDING)
			return false;
		for(final EncounterParticipant existing : participants)
			if(existing.getMob()==participant.getMob())
				return false;
		final List<EncounterParticipant> copy=new ArrayList<EncounterParticipant>(participants);
		copy.add(participant);
		participants=Collections.unmodifiableList(copy);
		return true;
	}

	/**
	 * @return the encounter's current lifecycle state
	 */
	public State getState()
	{
		return state;
	}

	/**
	 * @return the current round, or zero before the encounter first activates
	 */
	public synchronized int getRound()
	{
		return round;
	}

	/**
	 * @return the participant taking the active turn, or null when no turn is active
	 */
	public synchronized EncounterParticipant getCurrentParticipant()
	{
		return ((state==State.ACTIVE)&&(currentParticipantIndex>=0))?participants.get(currentParticipantIndex):null;
	}

	/**
	 * Ends the active participant's turn and advances in the supplied order.
	 * Finishing the last participant's turn starts the next round.
	 *
	 * @param participant the participant requesting to end their current turn
	 * @return true if the active turn ended, false if the request is not permitted
	 */
	public synchronized boolean endTurn(final EncounterParticipant participant)
	{
		if((state!=State.ACTIVE)||(participant==null)||(participant!=getCurrentParticipant()))
			return false;
		participant.endTurn();
		currentParticipantIndex++;
		if(currentParticipantIndex==participants.size())
		{
			currentParticipantIndex=0;
			round++;
		}
		getCurrentParticipant().beginTurn();
		return true;
	}

	/**
	 * Spends actions for an already-validated activity without attack or movement
	 * usage. Spending the final action ends the turn.
	 *
	 * @param participant the active participant spending actions
	 * @param cost a positive action cost
	 * @return whether the resources were spent
	 */
	public synchronized boolean spendActions(final EncounterParticipant participant, final int cost)
	{
		return spendActions(participant,cost,false,0);
	}

	/**
	 * Records resources for an already-validated activity atomically, before any
	 * turn advancement. Action implementations remain responsible for validating
	 * the activity itself; a legal attack that misses still records an attack.
	 *
	 * @param participant the active participant spending actions
	 * @param cost a positive action cost
	 * @param attack whether this activity counts as one attack
	 * @param diagonalSteps the nonnegative number of actual diagonal steps
	 * @return false without changing resources if the request is invalid
	 */
	public synchronized boolean spendActions(final EncounterParticipant participant, final int cost,
			final boolean attack, final int diagonalSteps)
	{
		if((cost<=0)||!consumeActions(participant,cost,attack,diagonalSteps))
			return false;
		if(participant.getActionsRemaining()==0)
			endTurn(participant);
		return true;
	}

	/**
	 * Debits validated usage without advancing the turn, including zero-cost actions.
	 * The resolver uses this between execution and post-use so callbacks can inspect
	 * committed usage before another participant receives a turn. Native MOB action
	 * credits are unrelated to this encounter-owned budget. Public visibility serves
	 * CoffeeMUD's separate class loaders, not permission to bypass action validation.
	 * @param participant current participant identity
	 * @param cost nonnegative number of actions to debit
	 * @param attack whether this execution counts as one attack
	 * @param diagonalSteps nonnegative actual diagonal movement usage
	 * @return false without mutation when identity, phase or usage is invalid
	 */
	public synchronized boolean consumeActions(final EncounterParticipant participant, final int cost,
			final boolean attack, final int diagonalSteps)
	{
		if((state!=State.ACTIVE)||(participant==null)||(participant!=getCurrentParticipant())
		||(cost<0)||(diagonalSteps<0)||(cost>participant.getActionsRemaining()))
			return false;
		participant.spendActions(cost,attack,diagonalSteps);
		return true;
	}

	/**
	 * Claims the encounter-wide guard against reentrant action callbacks.
	 * Java monitors are reentrant, so synchronization alone cannot stop an action's
	 * room-message callback from recursively submitting another action on this thread.
	 * The resolver releases a successful claim in a finally block.
	 * @return true if this call acquired the previously clear guard
	 */
	public synchronized boolean beginActionResolution()
	{
		if(resolvingAction)
			return false;
		resolvingAction=true;
		return true;
	}

	/**
	 * Releases the resolver guard after either success, rejection or an exception.
	 * Only the resolver that successfully began resolution should call this method;
	 * it neither refunds resources nor rolls back already applied effects.
	 */
	public synchronized void finishActionResolution()
	{
		resolvingAction=false;
	}

	/**
	 * Activates the encounter at round one once setup is complete.
	 *
	 * @return true if the encounter moved from pending to active
	 */
	public synchronized boolean activate()
	{
		if(state!=State.PENDING)
			return false;
		round=1;
		// Setup supplies the participant order; initiative rolling is separate.
		currentParticipantIndex=participants.isEmpty()?-1:0;
		state=State.ACTIVE;
		if(getCurrentParticipant()!=null)
			getCurrentParticipant().beginTurn();
		return true;
	}

	/**
	 * Pauses an active encounter while another party member may rescue it.
	 * The caller decides eligibility and owns any rescue deadline.
	 *
	 * @return true if the encounter moved from active to awaiting rescue
	 */
	public synchronized boolean awaitRescue()
	{
		if(state!=State.ACTIVE)
			return false;
		state=State.AWAITING_RESCUE;
		return true;
	}

	/**
	 * Resumes an encounter after its caller accepts a rescuer.
	 *
	 * @return true if the encounter moved from awaiting rescue to active
	 */
	public synchronized boolean resume()
	{
		if(state!=State.AWAITING_RESCUE)
			return false;
		state=State.ACTIVE;
		return true;
	}

	/**
	 * Admits a validated rescue batch and resumes at a new round boundary.
	 * Existing initiative order and knockout states remain unchanged. Equal stub
	 * initiative places rescuers after existing participants in arrival order;
	 * TODO MUD-3.3: insert new rolls using the real initiative/tie provider.
	 * Only the manager may grant rescue admission/deadline eligibility. This does
	 * not enable ordinary late joining or create another opening countdown.
	 * @param rescuers nonempty unique player wrappers accepted by the room owner
	 * @return whether the paused roster was atomically extended and resumed
	 */
	public synchronized boolean resumeWithRescuers(final List<EncounterParticipant> rescuers)
	{
		if(state!=State.AWAITING_RESCUE || rescuers==null || rescuers.isEmpty())
			return false;
		final List<EncounterParticipant> copy=new ArrayList<EncounterParticipant>(participants);
		for(final EncounterParticipant rescuer : rescuers)
		{
			if(rescuer==null || rescuer.getMob().isMonster())
				return false;
			for(final EncounterParticipant existing : copy)
				if(existing.getMob()==rescuer.getMob())
					return false;
			copy.add(rescuer);
		}
		for(final EncounterParticipant existing : participants)
			existing.endTurn(); // Frozen actions do not carry across a rescue boundary.
		participants=Collections.unmodifiableList(copy);
		round++;
		currentParticipantIndex=0;
		state=State.ACTIVE;
		getCurrentParticipant().beginTurn();
		return true;
	}

	/**
	 * Completes an active encounter or one whose rescue opportunity has ended.
	 * Completion is terminal; pending encounters must first finish setup.
	 * Registered encounters should be completed through
	 * {@link EncounterManager#completeEncounter(GeneralEncounter)} to reset
	 * exploration activities and release the room's encounter slot.
	 *
	 * @return true if the encounter moved to completed
	 */
	public synchronized boolean complete()
	{
		if((state!=State.ACTIVE)&&(state!=State.AWAITING_RESCUE))
			return false;
		if(currentParticipantIndex>=0)
			participants.get(currentParticipantIndex).endTurn();
		currentParticipantIndex=-1;
		state=State.COMPLETED;
		return true;
	}

	/**
	 * Returns the current published enrollment snapshot without taking a monitor.
	 * Previously returned lists retain their membership when pending arrivals append.
	 * The wrappers inside the list still expose mutable per-turn resource counters.
	 * Lock-free reads are required by party restrictions under the character lock.
	 * @return immutable membership snapshot, never null
	 */
	@Override
	public List<EncounterParticipant> getParticipants()
	{
		return participants;
	}
}
