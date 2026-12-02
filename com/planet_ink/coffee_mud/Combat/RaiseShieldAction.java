package com.planet_ink.coffee_mud.Combat;

import com.planet_ink.coffee_mud.core.CMLib;

/** Raises an equipped shield until the participant's next turn. */
public final class RaiseShieldAction implements EncounterAction
{
	/** @return one encounter action */
	@Override
	public int getActionCost()
	{
		return 1;
	}

	/** {@inheritDoc} */
	@Override
	public ValidationResult validate(final GeneralEncounter encounter, final EncounterParticipant participant)
	{
		if(!participant.getProfile().hasShield)
			return ValidationResult.rejected(ValidationResult.Code.REJECTED, CMLib.lang().L("You need an equipped shield."));
		if(participant.shieldArmorBonus() > 0)
			return ValidationResult.rejected(ValidationResult.Code.REJECTED, CMLib.lang().L("Your shield is already raised."));
		return ValidationResult.valid();
	}

	/** {@inheritDoc} */
	@Override
	public ActionOutcome execute(final GeneralEncounter encounter, final EncounterParticipant participant)
	{
		participant.raiseShield();
		return ActionOutcome.completed(false, 0,
			CMLib.lang().L("You raise your shield (+2 AC until your next turn)."));
	}
}
