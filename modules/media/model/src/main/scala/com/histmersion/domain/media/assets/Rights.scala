package com.histmersion
package domain.media.assets

import domain.kernel.rights.{Attribution, Licence}

final case class Rights(
    statement: Option[Licence.Statement],
    url: Option[Licence.Url],
    author: Option[Attribution.Author],
    credit: Option[Attribution.Credit]
)

object Rights:
  def empty: Rights = Rights(None, None, None, None)
  def of(attribution: Attribution, statement: Licence.Statement): Rights =
    Rights(Some(statement), attribution.licenceUrl, attribution.author, Some(attribution.credit))
