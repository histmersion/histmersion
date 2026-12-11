package com.histmersion
package plugin.api

import scala.language.experimental.safe

final case class GazetteerName(
    name: GazetteerName.Name,
    lang: GazetteerName.Lang = GazetteerName.Lang(""),
    period: Option[Period] = None,
    open: Option[GazetteerOpenSide] = None
) derives CanEqual

object GazetteerName:
  type Name = Name.T
  object Name extends Plugin.Value[String]
  type Lang = Lang.T
  object Lang extends Plugin.Value[String]
