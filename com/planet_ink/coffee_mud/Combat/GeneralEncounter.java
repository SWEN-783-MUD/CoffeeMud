package com.planet_ink.coffee_mud.Combat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.IntUnaryOperator;

import com.planet_ink.coffee_mud.Combat.TacticalEncounterView.Combatant;
import com.planet_ink.coffee_mud.Combat.TacticalEncounterView.ParticipantStatus;
import com.planet_ink.coffee_mud.Combat.TacticalEncounterView.SightMode;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.party.ExplorationContext;
import com.planet_ink.coffee_mud.core.tactical.EncounterOccupancy;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayout;
import com.planet_ink.coffee_mud.core.tactical.TacticalMelee;
import com.planet_ink.coffee_mud.core.tactical.TacticalRoomLayout;
import com.planet_ink.coffee_mud.core.tactical.TacticalSight;

/**
 * Owns enrollment snapshots, combat phase, round order and per-turn resources.
 * Setup supplies participant order and the initial board. The encounter can
 * append participants during pending setup or place an accepted rescue batch
 * on the board under the manager's admission policy. Ordinary late joining
 * remains disabled.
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

	/** The letter T is reserved for low obstacles on the board. */
	private static final String PLAYER_MARKERS = "ABCDEFGHIJKLMNOPQRSUVWXYZ";

	/** Copy-on-write membership keeps lock-free restriction reads safe. */
	private volatile List<EncounterParticipant> participants;
	/** Scheduled order is independent of stable roster indices and target selectors. */
	private List<EncounterParticipant> turnOrder = Collections.emptyList();
	private final Map<EncounterParticipant, InitiativeRoll> initiative = new HashMap<>();
	private IntUnaryOperator dice = sides -> CMLib.dice().roll(1, sides, 0);
	private TacticalRoomLayout roomLayout;
	private TacticalSight sight;
	private TacticalMelee melee;
	// Initial markers are assigned on admission and retained even when a player is out of sight.
	private Map<EncounterParticipant, Character> initialMarkers;
	/** Publishes the complete board to lock-free room and position queries. */
	private volatile EncounterOccupancy<EncounterParticipant> occupancy;
	private final SightMode initialSightMode;
	// Preserve each downed player's last visible grid under the encounter monitor.
	private final Map<EncounterParticipant, List<Combatant>> unconscious = new HashMap<>();
	private final Map<EncounterParticipant, GridCoordinate> defeated = new HashMap<>();
	private final Map<EncounterParticipant, SightMode> sightModes = new HashMap<>();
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
		this(initialParticipants, null, null);
	}

	GeneralEncounter(final List<EncounterParticipant> initialParticipants, final TacticalRoomLayout roomLayout,
					 final EncounterOccupancy<EncounterParticipant> occupancy)
	{
		final List<EncounterParticipant> copy=new ArrayList<EncounterParticipant>(initialParticipants);
		for(final EncounterParticipant participant : copy)
			Objects.requireNonNull(participant, "participant");
		participants=Collections.unmodifiableList(copy);
		initialSightMode = Boolean.getBoolean("coffeemud.tacticalLimitedSightByDefault") ? SightMode.LIMITED : SightMode.FULL_BOARD;
		if(occupancy != null)
			installTacticalBoard(roomLayout, occupancy, false);
	}

	// Used by managed setup after all starting positions have been validated.
	synchronized void installTacticalBoard(final TacticalRoomLayout layout, final EncounterOccupancy<EncounterParticipant> placement,
										   final boolean usePlayerInitials)
	{
		if((state != State.PENDING) || (occupancy != null))
			throw new IllegalStateException("A tactical board can only be installed once during setup.");

		roomLayout = Objects.requireNonNull(layout, "layout");
		sight = new TacticalSight(placement.layout());
		melee = new TacticalMelee(placement.layout());
		if(usePlayerInitials)
		{
			initialMarkers = new HashMap<>();
			assignInitialMarkers(participants);
		}
		occupancy = placement;
	}

	private void assignInitialMarkers(final List<EncounterParticipant> arrivals)
	{
		final StringBuilder available = new StringBuilder(PLAYER_MARKERS);
		for(final Character assigned : initialMarkers.values())
		{
			final int index = available.indexOf(assigned.toString());
			if(index >= 0)
				available.deleteCharAt(index);
		}

		// Give everyone in this batch a chance at their initial before assigning fallbacks.
		final List<EncounterParticipant> needsFallback = new ArrayList<>();
		for(final EncounterParticipant participant : arrivals)
		{
			final MOB player = participant.getMob();
			if(!player.isPlayer())
				continue;
			final String name = player.name().trim();
			final int index = name.isEmpty() ? -1 : available.indexOf(String.valueOf(Character.toUpperCase(name.charAt(0))));
			if(index < 0)
				needsFallback.add(participant);
			else
			{
				initialMarkers.put(participant, Character.valueOf(available.charAt(index)));
				available.deleteCharAt(index);
			}
		}

		for(final EncounterParticipant participant : needsFallback)
		{
			final char marker = (available.length() == 0) ? '+' : available.charAt(0);
			initialMarkers.put(participant, Character.valueOf(marker));
			if(available.length() != 0)
				available.deleteCharAt(0);
		}
	}

	static boolean placeAtStart(final EncounterOccupancy<EncounterParticipant> board,
								final TacticalRoomLayout layout, final EncounterParticipant participant)
	{
		final ExplorationContext approach = participant.getApproach();
		final MOB character = participant.getMob();
		final int entry = (approach != null) && (approach.room == character.location())
			? approach.entrySide : ExplorationContext.UNKNOWN_ENTRY;

		for(final GridCoordinate tile : layout.startsFor(entry, character.isMonster()))
			if(board.place(participant, tile) == EncounterOccupancy.Placement.PLACED)
				return true;
		return false;
	}

	/** @return the fixed room layout including entrance areas, or null for a non-tactical encounter */
	TacticalRoomLayout roomLayout()
	{
		return occupancy == null ? null : roomLayout;
	}

	/** @return the tactical layout, if configured for this encounter */
	public Optional<TacticalLayout> tacticalLayout()
	{
		return occupancy == null ? Optional.empty() : Optional.of(occupancy.layout());
	}

	/**
	 * Looks up a participant's placement in this encounter.
	 * @param participant the encounter participant to query
	 * @return the position, if the participant was placed on a tactical layout
	 */
	public Optional<GridCoordinate> positionOf(final EncounterParticipant participant)
	{
		Objects.requireNonNull(participant, "participant");
		return occupancy == null ? Optional.empty() : occupancy.positionOf(participant);
	}

	/**
	 * Updates tactical presentation and passage after the combat rules change a player's knockout state.
	 * The player retains their position. The caller owns HP, turn resolution, and recovery rules.
	 * @param participant the enrolled player whose state changed
	 * @param knockedOut whether the player is unconscious
	 * @return whether their tactical state changed
	 */
	public synchronized boolean setUnconscious(final EncounterParticipant participant, final boolean knockedOut)
	{
		if((occupancy == null) || (state == State.COMPLETED) || participant.getMob().isMonster()
		|| !occupancy.positionOf(participant).isPresent())
			return false;

		if(!knockedOut)
			return unconscious.remove(participant) != null;
		if(unconscious.containsKey(participant))
			return false;

		final GridCoordinate origin = occupancy.positionOf(participant).get();
		final SightMode mode = sightModes.getOrDefault(participant, initialSightMode);
		final List<Combatant> lastSeen = visibleCombatants(participant, mode, origin);
		lastSeen.replaceAll(combatant -> combatant.isViewer() ? combatant.unconscious() : combatant);
		unconscious.put(participant, lastSeen);
		return true;
	}

	// Capture the tactical view while the viewer can still see, before applying the sleep effect.
	synchronized void recordKnockout(final EncounterParticipant participant)
	{
		final MOB mob = participant.getMob();
		if((mob.curState().getHitPoints() <= 0 || EncounterHealth.isKnockedOut(mob))
		&& !mob.amDead() && !mob.amDestroyed())
			setUnconscious(participant, true);
		EncounterHealth.recordKnockout(mob);
	}

	/**
	 * Releases an enemy's square after the combat rules confirm its defeat.
	 * Its roster identity and last location are kept for permitted map feedback.
	 * The caller owns turn advancement and encounter completion.
	 * @param participant the defeated enemy enrolled in this tactical encounter
	 * @return whether the enemy's square was released
	 */
	public synchronized boolean releaseDefeatedEnemy(final EncounterParticipant participant)
	{
		if((occupancy == null) || (state == State.COMPLETED) || !participant.getMob().isMonster())
			return false;

		final GridCoordinate tile = occupancy.release(participant).orElse(null);
		if(tile == null)
			return false;
		defeated.put(participant, tile);
		return true;
	}

	/**
	 * Evaluates melee terrain from the participants' current positions.
	 * @param attacker the attacking participant
	 * @param defender the defending participant
	 * @return the terrain result, or empty if either participant lacks a tactical position
	 */
	public synchronized Optional<TacticalMelee.Result> meleeTerrain(final EncounterParticipant attacker,
																	 final EncounterParticipant defender)
	{
		final GridCoordinate from = positionOf(attacker).orElse(null);
		final GridCoordinate to = positionOf(defender).orElse(null);
		return (from == null) || (to == null) ? Optional.empty() : Optional.of(meleeTerrain(from, to));
	}

	// Route planning evaluates the same geometry at candidate attack positions.
	TacticalMelee.Result meleeTerrain(final GridCoordinate from, final GridCoordinate to)
	{
		return melee.evaluate(from, to);
	}

	/**
	 * Prepares a consistent view for an enrolled participant. The viewer's
	 * selected sight mode is retained for this encounter. Both modes apply
	 * CoffeeMud's existing participant visibility checks.
	 * @param viewer the character requesting the view
	 * @param selectedMode a new mode, or null to use the viewer's current mode
	 * @return the permitted view, or empty if the viewer has no tactical position
	 */
	public synchronized Optional<TacticalEncounterView> tacticalView(final MOB viewer, final SightMode selectedMode)
	{
		if((occupancy == null) || (state == State.COMPLETED))
			return Optional.empty();

		final EncounterParticipant observer = participants.stream().filter(p -> p.getMob() == viewer)
			.findFirst().orElse(null);
		if(observer == null)
			return Optional.empty();
		final GridCoordinate origin = occupancy.positionOf(observer).orElse(null);
		if(origin == null)
			return Optional.empty();

		final List<Combatant> lastSeen = unconscious.get(observer);
		if(lastSeen != null)
			return Optional.of(new TacticalEncounterView(occupancy.layout(), sightModes.getOrDefault(observer, initialSightMode),
				lastSeen, round, -1, null, null, -1, observer.getProfile().speedFeet, true, state == State.AWAITING_RESCUE));

		if(selectedMode != null)
			sightModes.put(observer, selectedMode);
		final SightMode mode = sightModes.getOrDefault(observer, initialSightMode);
		final List<Combatant> visible = visibleCombatants(observer, mode, origin);
		final EncounterParticipant turn = getCurrentParticipant();
		final Combatant visibleTurn = visibleParticipant(visible, turn);
		final Combatant next = turn == null ? null : visibleParticipant(visible, nextStandingParticipant());
		return Optional.of(new TacticalEncounterView(occupancy.layout(), mode, visible, round,
			turn == null ? -1 : currentParticipantIndex, visibleTurn, next, turn == observer ? observer.getActionsRemaining() : -1,
			observer.getProfile().speedFeet, false, state == State.AWAITING_RESCUE));
	}

	private Combatant visibleParticipant(final List<Combatant> visible, final EncounterParticipant member)
	{
		if(member == null)
			return null;
		for(final Combatant entry : visible)
			if(entry.occupiesTile() && participants.get(entry.rosterIndex()) == member)
				return entry;
		return null;
	}

	private EncounterParticipant nextStandingParticipant()
	{
		for(int offset = 1; offset < turnOrder.size(); offset++)
		{
			final EncounterParticipant candidate = turnOrder.get((currentParticipantIndex + offset) % turnOrder.size());
			if(EncounterHealth.isStanding(candidate))
				return candidate;
		}
		return null;
	}

	private List<Combatant> visibleCombatants(final EncounterParticipant observer, final SightMode mode,
											 final GridCoordinate origin)
	{
		final MOB viewer = observer.getMob();
		final List<Combatant> visible = new ArrayList<>();
		// Count everyone, including concealed combatants, to keep markers stable.
		int slot = 0;
		int playerSlot = 0;
		for(final EncounterParticipant participant : participants)
		{
			slot++;
			final MOB character = participant.getMob();
			final Character assigned = initialMarkers == null ? null : initialMarkers.get(participant);
			final char marker;
			if(assigned != null)
				marker = assigned.charValue();
			else
			if(character.isMonster())
				marker = slot < 36 ? Character.forDigit(slot, 36) : '*';
			else
			{
				marker = playerSlot < PLAYER_MARKERS.length() ? PLAYER_MARKERS.charAt(playerSlot) : '+';
				playerSlot++;
			}

			final GridCoordinate tile = viewTile(participant);
			if((tile == null) || !permitsSight(viewer, character, mode, origin, tile))
				continue;

			final ParticipantStatus status = defeated.containsKey(participant) ? ParticipantStatus.DEFEATED
				: (unconscious.containsKey(participant) ? ParticipantStatus.UNCONSCIOUS : ParticipantStatus.PRESENT);
			final boolean self = participant == observer;
			final char displayMarker = (self && assigned == null) ? '@' : marker;
			final int hp = status == ParticipantStatus.PRESENT ? Math.max(0, character.curState().getHitPoints()) : 0;
			visible.add(new Combatant(slot, turnOrder.indexOf(participant), self, displayMarker, character.name(viewer), tile, status,
				hp, participant.getProfile().maxHitPoints));
		}
		return visible;
	}

	// Action feedback uses the same permission check as the tactical view.
	synchronized boolean canObserve(final EncounterParticipant observer, final EncounterParticipant subject)
	{
		final MOB viewer = observer.getMob();
		if(unconscious.containsKey(observer))
			return observer == subject;
		if((occupancy == null) || viewer.isMonster())
			return permitsSight(viewer, subject.getMob(), SightMode.FULL_BOARD, null, null);

		final GridCoordinate origin = occupancy.positionOf(observer).orElse(null);
		final GridCoordinate tile = viewTile(subject);
		final SightMode mode = sightModes.getOrDefault(observer, initialSightMode);
		return (origin != null) && (tile != null) && permitsSight(viewer, subject.getMob(), mode, origin, tile);
	}

	private GridCoordinate viewTile(final EncounterParticipant subject)
	{
		final GridCoordinate defeatedTile = defeated.get(subject);
		return defeatedTile == null ? occupancy.positionOf(subject).orElse(null) : defeatedTile;
	}

	private boolean permitsSight(final MOB viewer, final MOB subject, final SightMode mode,
								final GridCoordinate origin, final GridCoordinate tile)
	{
		return (viewer == subject) || (CMLib.flags().canBeSeenBy(subject, viewer)
			&& ((mode == SightMode.FULL_BOARD) || sight.canSee(origin, tile)));
	}

	// Called by tactical actions while the resolver holds this encounter's monitor.
	EncounterOccupancy<EncounterParticipant> tacticalOccupancy()
	{
		return occupancy;
	}

	boolean canPassAlly(final EncounterParticipant ally)
	{
		final MOB character = ally.getMob();
		return unconscious.containsKey(ally)
			|| (CMLib.flags().isStanding(character) && CMLib.flags().isAliveAwakeMobileUnbound(character, true));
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
		if(initialMarkers != null)
			assignInitialMarkers(Collections.singletonList(participant));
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
		return ((state==State.ACTIVE)&&(currentParticipantIndex>=0))?turnOrder.get(currentParticipantIndex):null;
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
		if(currentParticipantIndex==turnOrder.size())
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

	// Managed setup rolls only after admission closes and all placements have succeeded.
	synchronized boolean activateWithInitiative(final IntUnaryOperator roller)
	{
		if(state != State.PENDING)
			return false;

		dice = Objects.requireNonNull(roller, "roller");
		recordInitiative(participants);
		return activate();
	}

	synchronized InitiativeRoll initiativeOf(final EncounterParticipant participant)
	{
		return initiative.get(participant);
	}

	int rollDie(final int sides)
	{
		return dice.applyAsInt(sides);
	}

	private void recordInitiative(final List<EncounterParticipant> arrivals)
	{
		for(final EncounterParticipant participant : arrivals)
			initiative.put(participant, new InitiativeRoll(participant, dice));
	}

	private void updateTurnOrder()
	{
		final List<EncounterParticipant> order = new ArrayList<>(participants);
		if(!initiative.isEmpty())
			order.sort((first, second) -> InitiativeRoll.ORDER.compare(initiative.get(first), initiative.get(second)));
		turnOrder = order;
	}

	// Low-level owners supply their own turn order but use the same action dice.
	synchronized boolean activateWithDice(final IntUnaryOperator roller)
	{
		if(state != State.PENDING)
			return false;
		dice = Objects.requireNonNull(roller, "roller");
		return activate();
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
		updateTurnOrder();
		currentParticipantIndex=turnOrder.isEmpty()?-1:0;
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
	 * Existing initiative order, positions and knockout states are preserved. A
	 * tactical rescue requires legal starting tiles for the entire batch. New
	 * initiative rolls are inserted without rerolling enrolled participants.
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
		if((occupancy != null) && !placeRescuers(rescuers))
			return false;

		for(final EncounterParticipant existing : participants)
			existing.endTurn(); // Frozen actions do not carry across a rescue boundary.
		if(!initiative.isEmpty())
			recordInitiative(rescuers);
		if(initialMarkers != null)
			assignInitialMarkers(rescuers);
		participants=Collections.unmodifiableList(copy);
		updateTurnOrder();
		round++;
		currentParticipantIndex=0;
		state=State.ACTIVE;
		getCurrentParticipant().beginTurn();
		return true;
	}

	private boolean placeRescuers(final List<EncounterParticipant> rescuers)
	{
		for(int i = 0; i < rescuers.size(); i++)
		{
			if(placeAtStart(occupancy, roomLayout, rescuers.get(i)))
				continue;

			// Membership is still unpublished. Undo tentative placements if the batch cannot fit.
			for(final EncounterParticipant placed : rescuers.subList(0, i))
				occupancy.release(placed);
			return false;
		}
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
