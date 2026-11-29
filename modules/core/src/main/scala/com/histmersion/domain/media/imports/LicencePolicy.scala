package com.histmersion
package domain.media.imports

import com.histmersion.domain.Licence

final case class LicencePolicy(allowed: Set[Licence.Family]):

  def allows(l: Licence): Boolean = Licence.allowed(l, allowed)

object LicencePolicy:

  def of(csv: Licence.AllowList): LicencePolicy = LicencePolicy(Licence.allowList(csv))
