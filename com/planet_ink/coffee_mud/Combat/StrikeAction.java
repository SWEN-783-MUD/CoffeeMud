package com.planet_ink.coffee_mud.Combat;

import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;

import com.planet_ink.coffee_mud.Combat.TacticalEncounterView.Combatant;

import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMLib;

/**
 * One-action prototype melee Strike against an enrolled opposing participant.
 * The shared resolver owns actor/turn checks, action debit, attack counting and
 * exhaustion advancement, just as it does for EndTurnAction. This action owns
 * target checks and HP effects, with explicit temporary position/damage rules.
 * Prototype sides are players versus NPCs, allowing this same action to serve
 * the NPC policy. Native attacks, death, XP, loot and victory are not triggered here.
 */
public final class StrikeAction implements EncounterAction
{
	/** Exact target identity, captured before submission rather than looked up again. */
	private final MOB target;
	/** Replaceable tactical/math boundary, currently fixed prototype rules. */
	private final StrikeRulesStubs rules;
	private final String targetSelector;

	/**
	 * Captures a target using the default prototype position and damage rules.
	 * @param target intended opponent; null is rejected during validation
	 */
	public StrikeAction(final MOB target)
	{
		this(target,new StrikeRulesStubs());
	}

	/**
	 * Captures dependencies for isolated provider-contract tests.
	 * @param target intended opponent identity
	 * @param rules non-null tactical/math boundary
	 */
	public StrikeAction(final MOB target, final StrikeRulesStubs rules)
	{
		this(target, rules, "");
	}

	private StrikeAction(final MOB target, final StrikeRulesStubs rules, final String targetSelector)
	{
		this.target=target;
		this.targetSelector=targetSelector;
		this.rules=Objects.requireNonNull(rules,"rules");
	}

	/**
	 * Creates a single Strike attempt with a name or tactical selector. The target is
	 * resolved after the shared turn checks and under the encounter lock.
	 * @param selection name or selector entered by the player
	 * @return a new player Strike attempt
	 */
	public static EncounterAction targeting(final String selection)
	{
		return new SelectedStrike(selection);
	}

	private static final class SelectedStrike implements EncounterAction
	{
		private final String selection;
		// A new action is created for every command. Cache the validated target for execute and post-use.
		private StrikeAction chosen;

		private SelectedStrike(final String selection)
		{
			this.selection = Objects.requireNonNull(selection, "selection");
		}

		@Override
		public int getActionCost()
		{
			return 1;
		}

		@Override
		public ValidationResult validate(final GeneralEncounter encounter, final EncounterParticipant actor)
		{
			chosen = null;
			final MOB attacker = actor.getMob();
			final Room room = attacker.location();
			final boolean selector = selection.startsWith("#");
			final TacticalEncounterView view = encounter.tacticalView(attacker, null).orElse(null);
			if(view == null)
			{
				final MOB target = selector || room == null ? null : room.fetchInhabitant(selection);
				chosen = new StrikeAction(target);
				return chosen.validate(encounter, actor);
			}

			if(selector)
			{
				final Combatant target = view.visibleTarget(selection).orElse(null);
				if(target == null)
					return unavailable();
				chosen = new StrikeAction(encounter.getParticipants().get(target.rosterIndex()).getMob(),
					new StrikeRulesStubs(), target.selector());
				return chosen.validate(encounter, actor);
			}

			if(room == null)
				return unavailable();
			final List<MOB> named = room.fetchInhabitants(selection);
			final StringJoiner choices = new StringJoiner(", ");
			int count = 0;
			for(final Combatant target : view.combatants())
			{
				if(target.isViewer() || !target.occupiesTile())
					continue;

				final MOB candidate = encounter.getParticipants().get(target.rosterIndex()).getMob();
				if(!target.name().equalsIgnoreCase(selection) && !named.contains(candidate))
					continue;

				final StrikeAction strike = new StrikeAction(candidate);
				if(!strike.validate(encounter, actor).isValid())
					continue;

				count++;
				chosen = strike;
				choices.add(CMLib.lang().L("@x1 [@x2] at @x3", target.name(), target.selector(), target.tile().label()));
			}

			if(count == 1)
				return ValidationResult.valid();
			if(count > 1)
				return ValidationResult.rejected(ValidationResult.Code.REJECTED,
					CMLib.lang().L("Multiple targets match. Use STRIKE with a target ID. @x1", choices.toString()));
			return unavailable();
		}

		private ValidationResult unavailable()
		{
			return ValidationResult.rejected(ValidationResult.Code.REJECTED,
				CMLib.lang().L("Choose a visible opposing participant in this encounter."));
		}

		@Override
		public ActionOutcome execute(final GeneralEncounter encounter, final EncounterParticipant actor)
		{
			return chosen.execute(encounter, actor);
		}

		@Override
		public void postUse(final GeneralEncounter encounter, final EncounterParticipant actor, final ActionOutcome outcome)
		{
			chosen.postUse(encounter, actor, outcome);
		}
	}

	/** @return one encounter action; native action credits are not used */
	@Override public int getActionCost() { return 1; }

	/**
	 * Finds the existing enrolled target wrapper without creating new membership.
	 * @param encounter encounter whose membership is searched
	 * @return original target wrapper, or null
	 */
	private EncounterParticipant targetParticipant(final GeneralEncounter encounter)
	{
		for(final EncounterParticipant member : encounter.getParticipants())
			if(member.getMob()==target)
				return member;
		return null;
	}

	/**
	 * Validates target identity, enrollment, room presence, sight and prototype reach.
	 * Prototype sides are players versus NPCs: teammates and other NPCs cannot be
	 * struck by their own side. Replace this rule when explicit encounter factions
	 * are available. Knocked-out targets cannot be struck again before outcome recovery.
	 * @param encounter active encounter validated by the resolver
	 * @param participant validated current attacker
	 * @return target-specific verdict without effects or resource spending
	 */
	@Override public ValidationResult validate(final GeneralEncounter encounter, final EncounterParticipant participant)
	{
		final MOB attacker = participant.getMob();
		final Room room = attacker.location();
		final EncounterParticipant defender = targetParticipant(encounter);
		if((defender == null) || (target == attacker) || (target.isMonster() == attacker.isMonster())
		|| (room == null) || (target.location() != room) || !room.isInhabitant(target)
		|| !encounter.canObserve(participant, defender))
			return reject("Choose a visible opposing participant in this encounter.");

		if(target.amDestroyed() || target.amDead() || target.curState().getHitPoints() <= 0 || EncounterHealth.isKnockedOut(target))
			return reject("That target is already down or unavailable.");
		if(!attacker.mayPhysicallyAttack(target))
			return reject("You cannot attack that target.");
		if(!rules.isWithinReach(participant,defender))
			return reject("Your target is out of Strike reach.");
		return ValidationResult.valid();
	}

	/**
	 * Applies prototype damage once under the resolver's encounter lock.
	 * HP is clamped at zero. Post-use reports the hit and records any knockout
	 * before the manager skips downed turns and checks victory.
	 * Native postDamage/postDeath are intentionally not used: their automatic
	 * death/XP behavior does not represent the planned encounter KO lifecycle.
	 * @param encounter validated active encounter
	 * @param participant current attacker
	 * @return success classified as one attack, or rejection before effects
	 */
	@Override public ActionOutcome execute(final GeneralEncounter encounter, final EncounterParticipant participant)
	{
		final int damage=rules.getDamage(participant,targetParticipant(encounter));
		if(damage<0)
			return rejectOutcome("Strike damage cannot be negative.");
		target.curState().setHitPoints(Math.max(0,target.curState().getHitPoints()-damage));
		return ActionOutcome.completed(true,0);
	}

	/**
	 * Announces the accepted prototype hit after resource usage has committed.
	 * A lethal hit is reported before its knockout, while the victim can still see.
	 * @param encounter encounter whose enrolled players receive feedback
	 * @param participant attacker whose action just executed
	 * @param outcome successful usage already charged by the shared resolver
	 */
	@Override public void postUse(final GeneralEncounter encounter, final EncounterParticipant participant, final ActionOutcome outcome)
	{
		try
		{
			announceHit(encounter, participant);
		}
		finally
		{
			encounter.recordKnockout(targetParticipant(encounter));
		}
	}

	private void announceHit(final GeneralEncounter encounter, final EncounterParticipant participant)
	{
		final MOB attacker = participant.getMob();
		final Room room = attacker.location();
		if(room == null)
			return;

		final EncounterParticipant defender = targetParticipant(encounter);
		for(final EncounterParticipant member : encounter.getParticipants())
		{
			final MOB viewer = member.getMob();
			if(viewer.isMonster() || (viewer.location() != room) || !room.isInhabitant(viewer))
				continue;

			final boolean seesAttacker = encounter.canObserve(member, participant);
			final boolean seesTarget = encounter.canObserve(member, defender);
			final String feedback = hitFeedback(viewer, attacker, seesAttacker, seesTarget);
			if(!feedback.isEmpty())
				viewer.tell(feedback);
		}
	}

	private String hitFeedback(final MOB viewer, final MOB attacker, final boolean seesAttacker, final boolean seesTarget)
	{
		if(viewer == attacker)
		{
			if(!seesTarget)
				return CMLib.lang().L("You strike an unseen target.");
			if(!targetSelector.isEmpty())
				return CMLib.lang().L("You strike @x1 [@x2].", target.name(viewer), targetSelector);
			return CMLib.lang().L("You strike @x1.", target.name(viewer));
		}

		if(viewer == target)
		{
			final String hp = Integer.toString(target.curState().getHitPoints());
			return seesAttacker ? CMLib.lang().L("@x1 strikes you. Your HP: @x2.", attacker.name(viewer), hp)
				: CMLib.lang().L("An unseen attacker strikes you. Your HP: @x1.", hp);
		}

		if(seesAttacker && seesTarget)
			return CMLib.lang().L("@x1 strikes @x2.", attacker.name(viewer), target.name(viewer));
		if(seesAttacker)
			return CMLib.lang().L("@x1 strikes an unseen target.", attacker.name(viewer));
		if(seesTarget)
			return CMLib.lang().L("An unseen attacker strikes @x1.", target.name(viewer));
		return "";
	}

	/**
	 * @param reason target-specific feedback
	 * @return failed action prerequisite
	 */
	private ValidationResult reject(final String reason)
	{
		return ValidationResult.rejected(ValidationResult.Code.REJECTED,CMLib.lang().L(reason));
	}

	/**
	 * @param reason invalid math feedback
	 * @return failed outcome without HP effects
	 */
	private ActionOutcome rejectOutcome(final String reason)
	{
		return ActionOutcome.rejected(reject(reason));
	}
}
