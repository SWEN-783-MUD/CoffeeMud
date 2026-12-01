package com.planet_ink.coffee_mud.Combat;

import java.util.Objects;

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
		this.target=target;
		this.rules=Objects.requireNonNull(rules,"rules");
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
			EncounterHealth.recordKnockout(target);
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
			return seesTarget ? CMLib.lang().L("You strike @x1.", target.name(viewer))
				: CMLib.lang().L("You strike an unseen target.");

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
