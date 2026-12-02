package com.planet_ink.coffee_mud.Combat;

import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;

import com.planet_ink.coffee_mud.Combat.MeleeStrikeRules.Degree;
import com.planet_ink.coffee_mud.Combat.MeleeStrikeRules.Result;
import com.planet_ink.coffee_mud.Combat.TacticalEncounterView.Combatant;

import com.planet_ink.coffee_mud.Locales.interfaces.Room;
import com.planet_ink.coffee_mud.MOBS.interfaces.MOB;
import com.planet_ink.coffee_mud.core.CMLib;
import com.planet_ink.coffee_mud.core.tactical.GridCoordinate;
import com.planet_ink.coffee_mud.core.tactical.TacticalMelee;

/** One-action melee Strike against an enrolled opponent, resolved independently of native combat. */
public final class StrikeAction implements EncounterAction
{
	/** Exact target identity, captured before submission rather than looked up again. */
	private final MOB target;
	private final String targetSelector;
	/** Committed roll used to report effects in postUse. */
	private Result result;

	/**
	 * Captures a target for an NPC or another encounter action caller.
	 * @param target intended opponent; null is rejected during validation
	 */
	public StrikeAction(final MOB target)
	{
		this(target, "");
	}

	private StrikeAction(final MOB target, final String targetSelector)
	{
		this.target = target;
		this.targetSelector = targetSelector;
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
					target.selector());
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
				if(!strike.validateTarget(encounter, actor).isValid())
					continue;

				count++;
				chosen = strike;
				choices.add(CMLib.lang().L("@x1 [@x2] at @x3", target.name(), target.selector(), target.tile().label()));
			}

			if(count == 1)
				return chosen.validate(encounter, actor);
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
	 * Validates target eligibility, weapon reach and terrain before resources are spent.
	 * Prototype sides are players versus NPCs: teammates and other NPCs cannot be
	 * struck by their own side. Replace this rule when explicit encounter factions
	 * are available. Knocked-out targets cannot be struck again before outcome recovery.
	 * @param encounter active encounter validated by the resolver
	 * @param participant validated current attacker
	 * @return target-specific verdict without effects or resource spending
	 */
	@Override public ValidationResult validate(final GeneralEncounter encounter, final EncounterParticipant participant)
	{
		final ValidationResult targetResult = validateTarget(encounter, participant);
		if(!targetResult.isValid() || !encounter.tacticalLayout().isPresent())
			return targetResult;

		final EncounterParticipant defender = targetParticipant(encounter);
		final GridCoordinate from = encounter.positionOf(participant).orElse(null);
		final GridCoordinate to = encounter.positionOf(defender).orElse(null);
		if(from == null || to == null || MeleeStrikeRules.distanceFeet(from, to) > participant.getProfile().weapon.reachFeet)
			return reject("Your target is out of Strike reach.");

		return encounter.meleeTerrain(participant, defender).filter(TacticalMelee.Result::hasOpenPath).isPresent()
			? ValidationResult.valid() : reject("Terrain blocks your Strike.");
	}

	ValidationResult validateTarget(final GeneralEncounter encounter, final EncounterParticipant participant)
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
		return ValidationResult.valid();
	}

	/**
	 * Rolls and applies damage once under the resolver's encounter lock.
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
		final EncounterParticipant defender = targetParticipant(encounter);
		final int cover = encounter.meleeTerrain(participant, defender).map(TacticalMelee.Result::armorClassBonus).orElse(0);
		final int armor = defender.getProfile().armorClass + Math.max(cover, defender.shieldArmorBonus());
		result = MeleeStrikeRules.roll(participant.getProfile().weapon, participant.getAttackCount(), armor, encounter::rollDie);
		if(result.hit())
			target.curState().setHitPoints(Math.max(0, target.curState().getHitPoints() - result.damage));
		return ActionOutcome.completed(true,0);
	}

	/**
	 * Announces the result after resource usage has committed.
	 * A lethal hit is reported before its knockout, while the victim can still see.
	 * @param encounter encounter whose enrolled players receive feedback
	 * @param participant attacker whose action just executed
	 * @param outcome successful usage already charged by the shared resolver
	 */
	@Override public void postUse(final GeneralEncounter encounter, final EncounterParticipant participant, final ActionOutcome outcome)
	{
		try
		{
			announceResult(encounter, participant);
		}
		finally
		{
			encounter.recordKnockout(targetParticipant(encounter));
		}
	}

	private void announceResult(final GeneralEncounter encounter, final EncounterParticipant participant)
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
			final String feedback = resultFeedback(viewer, attacker, seesAttacker, seesTarget);
			if(!feedback.isEmpty())
				viewer.tell(feedback);
		}
	}

	private String resultFeedback(final MOB viewer, final MOB attacker, final boolean seesAttacker, final boolean seesTarget)
	{
		if(!seesAttacker && !seesTarget)
			return "";

		final String attackerName = seesAttacker ? attacker.name(viewer) : CMLib.lang().L("An unseen attacker");
		final String targetName = seesTarget ? target.name(viewer) : CMLib.lang().L("an unseen target");
		final boolean hit = result.hit();
		final String message;
		if(viewer == attacker)
		{
			final String name = seesTarget && !targetSelector.isEmpty() ? targetName + " [" + targetSelector + "]" : targetName;
			message = hit ? CMLib.lang().L("You strike @x1.", name) : CMLib.lang().L("You miss @x1.", name);
			if(!seesTarget)
				return message;

			return message + " " + CMLib.lang().L("d20 @x1, total @x2 vs AC @x3. @x4",
				Integer.toString(result.die), Integer.toString(result.total), Integer.toString(result.armorClass), resultSummary()).trim();
		}

		if(viewer == target)
		{
			message = hit ? CMLib.lang().L("@x1 strikes you. Your HP: @x2.", attackerName,
				Integer.toString(target.curState().getHitPoints())) : CMLib.lang().L("@x1 misses you.", attackerName);
			return (message + " " + resultSummary()).trim();
		}

		return hit ? CMLib.lang().L("@x1 strikes @x2.", attackerName, targetName)
			: CMLib.lang().L("@x1 misses @x2.", attackerName, targetName);
	}

	private String resultSummary()
	{
		if(result.degree == Degree.CRITICAL_HIT)
			return CMLib.lang().L("Critical hit for @x1 damage.", Integer.toString(result.damage));
		if(result.degree == Degree.CRITICAL_MISS)
			return CMLib.lang().L("Critical miss.");
		return result.hit() ? CMLib.lang().L("@x1 damage.", Integer.toString(result.damage)) : "";
	}

	/**
	 * @param reason target-specific feedback
	 * @return failed action prerequisite
	 */
	private ValidationResult reject(final String reason)
	{
		return ValidationResult.rejected(ValidationResult.Code.REJECTED,CMLib.lang().L(reason));
	}

}
