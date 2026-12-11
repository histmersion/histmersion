package com.histmersion
package util.data.credits

import com.histmersion.api.data.credits.{Credit as WireCredit, Credits as WireCredits}
import com.histmersion.domain.kernel.grant.Granted

final class CreditControllers(credits: Credits):
  def list()(using granted: Granted.InstanceRead): WireCredits =
    val _ = granted
    WireCredits(credits.values.map(wire))

  private def wire(credit: Credit): WireCredit = WireCredit(
    name = WireCredit.Name.lift.carried(credit.name),
    usedFor = WireCredit.UsedFor.lift.carried(credit.usedFor),
    licence = WireCredit.Licence.lift.carried(credit.licence),
    licenceUrl = credit.licenceUrl.map(WireCredit.Url.lift.carried(_)),
    credit = WireCredit.Text.lift.carried(credit.credit),
    url = WireCredit.Url.lift.carried(credit.url),
    onMap = WireCredit.OnMap.lift.carried(credit.onMap)
  )
