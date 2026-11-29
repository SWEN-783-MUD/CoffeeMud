package com.planet_ink.coffee_mud.Combat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import com.planet_ink.coffee_mud.Combat.TacticalEncounterView.Combatant;
import com.planet_ink.coffee_mud.Combat.TacticalEncounterView.ParticipantStatus;
import com.planet_ink.coffee_mud.Combat.TacticalEncounterView.SightMode;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.tactical.EncounterOccupancy;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.GridTerrain;
import com.planet_ink.coffee_mud.core.tactical.StridePathfinder;
import com.planet_ink.coffee_mud.core.tactical.StridePreview;
import com.planet_ink.coffee_mud.core.tactical.TacticalLayout;
import com.planet_ink.coffee_mud.core.tactical.TacticalMelee;
import com.planet_ink.coffee_mud.core.tactical.TacticalRoomLayout;
import com.planet_ink.coffee_mud.core.tactical.TacticalSight;
import com.planet_ink.coffee_mud.core.tactical.TerrainMovement;
import com.planet_ink.coffee_mud.core.tactical.TerrainMovement.StepResult;

/**
 * An unstructured combat encounter initialized with its starting participants.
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

	private final List<EncounterParticipant> participants;
	private final TacticalRoomLayout roomLayout;
	private final EncounterOccupancy<EncounterParticipant> occupancy;
	private final TacticalSight sight;
	private final TacticalMelee melee;
	private final SightMode initialSightMode;
	private final Set<EncounterParticipant> unconscious = new HashSet<>();
	private final Map<EncounterParticipant, GridCoordinate> defeated = new HashMap<>();
	private final Map<EncounterParticipant, SightMode> sightModes = new HashMap<>();
	/** Phase reads must be safe while the party library holds its character lock. */
	private volatile State state=State.PENDING;
	private int round=0;
	private int currentParticipantIndex=-1;

	/** The result of resolving one Stride action. */
	public static final class StrideResult
	{
		/** Why the move did or did not take place. */
		public enum Status
		{
			/** The participant moved and spent one action. */
			MOVED,
			/** The character is outside a tactical encounter. */
			NO_ENCOUNTER,
			/** The participant has no active turn in this encounter. */
			NOT_YOUR_TURN,
			/** The character cannot move. */
			CANNOT_MOVE,
			/** The requested tile is already the participant's position. */
			ALREADY_THERE,
			/** The destination is missing or blocks movement. */
			INVALID_DESTINATION,
			/** Another participant occupies the requested tile. */
			OCCUPIED_DESTINATION,
			/** The destination cannot be reached within the movement allowance. */
			UNREACHABLE
		}

		private final Status status;
		private final int feet;
		private final StepResult terrainFailure;

		StrideResult(final Status status, final int feet)
		{
			this(status, feet, null);
		}

		private StrideResult(final Status status, final int feet, final StepResult terrainFailure)
		{
			this.status = status;
			this.feet = feet;
			this.terrainFailure = terrainFailure;
		}

		/** @return the terrain blocking a direct step when no route was found, if known */
		public Optional<StepResult> terrainFailure()
		{
			return Optional.ofNullable(terrainFailure);
		}

		/** @return the outcome of the action */
		public Status status()
		{
			return status;
		}

		/** @return the distance covered in feet, or zero on rejection */
		public int distanceFeet()
		{
			return feet;
		}
	}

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
		this.roomLayout=roomLayout;
		this.occupancy=occupancy;
		initialSightMode = Boolean.getBoolean("coffeemud.tacticalLimitedSightByDefault") ? SightMode.LIMITED : SightMode.FULL_BOARD;
		sight = occupancy == null ? null : new TacticalSight(occupancy.layout());
		melee = occupancy == null ? null : new TacticalMelee(occupancy.layout());
	}

	/** @return the fixed room layout including entrance areas, or null for a non-tactical encounter */
	TacticalRoomLayout roomLayout()
	{
		return roomLayout;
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

		return knockedOut ? unconscious.add(participant) : unconscious.remove(participant);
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
		return (from == null) || (to == null) ? Optional.empty() : Optional.of(melee.evaluate(from, to));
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

		if(selectedMode != null)
			sightModes.put(observer, selectedMode);
		final SightMode mode = sightModes.getOrDefault(observer, initialSightMode);

		final EncounterParticipant turn = getCurrentParticipant();
		final List<Combatant> visible = new ArrayList<>();
		Combatant visibleTurn = null;

		// Count the original roster slots so a marker stays stable as visibility changes.
		int index = 0;
		for(final EncounterParticipant participant : participants)
		{
			index++;
			final GridCoordinate defeatedTile = defeated.get(participant);
			final GridCoordinate tile = defeatedTile == null ? occupancy.positionOf(participant).orElse(null) : defeatedTile;
			if(tile == null)
				continue;

			final MOB character = participant.getMob();
			final boolean self = participant == observer;
			if(!self && (!CMLib.flags().canBeSeenBy(character, viewer)
			|| ((mode == SightMode.LIMITED) && !sight.canSee(origin, tile))))
				continue;

			final ParticipantStatus status = defeatedTile != null ? ParticipantStatus.DEFEATED
				: (unconscious.contains(participant) ? ParticipantStatus.UNCONSCIOUS : ParticipantStatus.PRESENT);
			final Combatant entry = new Combatant(index, self, character.name(viewer), tile, status);
			visible.add(entry);
			if((participant == turn) && (defeatedTile == null))
				visibleTurn = entry;
		}

		return Optional.of(new TacticalEncounterView(occupancy.layout(), mode, visible, round, turn != null, visibleTurn,
			turn == observer ? observer.getActionsRemaining() : -1));
	}

	synchronized StrideResult stride(final EncounterParticipant mover, final GridCoordinate destination,
									final int speedFeet, final Set<EncounterParticipant> allies)
	{
		if((mover != getCurrentParticipant()) || (mover.getActionsRemaining() == 0))
			return new StrideResult(StrideResult.Status.NOT_YOUR_TURN, 0);

		final GridCoordinate from = occupancy.positionOf(mover).orElse(null);
		if((from == null) || unconscious.contains(mover))
			return new StrideResult(StrideResult.Status.CANNOT_MOVE, 0);
		if(from.equals(destination))
			return new StrideResult(StrideResult.Status.ALREADY_THERE, 0);

		final GridTerrain terrain = occupancy.layout().terrainAt(destination).orElse(null);
		if((terrain == null) || terrain.blocksMovement())
			return new StrideResult(StrideResult.Status.INVALID_DESTINATION, 0);
		if(occupancy.occupantAt(destination).isPresent())
			return new StrideResult(StrideResult.Status.OCCUPIED_DESTINATION, 0);

		// Check knockout and occupancy under the same lock as the move.
		final Set<EncounterParticipant> passableOccupants = new HashSet<>();
		for(final EncounterParticipant ally : allies)
		{
			final MOB character = ally.getMob();
			if(unconscious.contains(ally) || (CMLib.flags().isStanding(character) && CMLib.flags().isAliveAwakeMobileUnbound(character, true)))
				passableOccupants.add(ally);
		}

		final int diagonals = mover.getDiagonalCount();
		final List<GridCoordinate> steps = StridePathfinder.find(occupancy, mover, destination, diagonals, speedFeet,
			passableOccupants);
		if(steps.isEmpty())
		{
			// An adjacent blocked step can explain a failed search without guessing why a longer route failed.
			final StepResult direct = TerrainMovement.checkStep(occupancy.layout(), from, destination);
			return new StrideResult(StrideResult.Status.UNREACHABLE, 0, direct.blockingTile().isPresent() || direct.blockingEdge().isPresent() ? direct : null);
		}

		final StridePreview.Result preview = StridePreview.checkRoute(occupancy, mover, steps, diagonals, passableOccupants);
		if(!preview.isAllowed() || (preview.distanceFeet().getAsInt() > speedFeet)
		|| !occupancy.relocate(mover, from, destination))
			return new StrideResult(StrideResult.Status.UNREACHABLE, 0);

		// The same encounter lock guards the turn, its resources, and relocation.
		spendActions(mover, 1, false, preview.diagonalsAfterRoute().getAsInt() - diagonals);
		return new StrideResult(StrideResult.Status.MOVED, preview.distanceFeet().getAsInt());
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
		if((state!=State.ACTIVE)||(participant==null)||(participant!=getCurrentParticipant())
		||(cost<=0)||(diagonalSteps<0)||(cost>participant.getActionsRemaining()))
			return false;

		participant.spendActions(cost,attack,diagonalSteps);
		if(participant.getActionsRemaining()==0)
			endTurn(participant);
		return true;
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

	@Override
	public List<EncounterParticipant> getParticipants()
	{
		return participants;
	}
}
