package com.histmersion
package domain.media.imports

import domain.kernel.rights.Licence

final case class LicencePolicy(allowed: Set[Licence.Family]):
  private[media] def allows(licence: Licence): Boolean = Licence.allowed(licence, allowed)

  def admit(licence: Licence): Option[Licence] = Option.when(allows(licence))(licence)

object LicencePolicy:
  def of(csv: Licence.AllowList): LicencePolicy = LicencePolicy(Licence.AllowList.families(csv))
