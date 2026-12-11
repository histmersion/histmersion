package com.histmersion
package plugin.api

import scala.language.experimental.safe

final case class GazetteerRights(
    licence: Licence,
    credit: GazetteerRights.Credit,
    licenceUrl: Option[GazetteerRights.LicenceUrl] = None
) derives CanEqual

object GazetteerRights:
  type Credit = Credit.T
  object Credit extends Plugin.Value[String]
  type LicenceUrl = LicenceUrl.T
  object LicenceUrl extends Plugin.Value[String]
