package com.histmersion
package plugin.api

import scala.language.experimental.safe

type Licence = Licence.T
object Licence extends Plugin.Value[String]:
  final case class Read(id: Option[Licence], family: Read.Family, attribution: Read.Attribution) derives CanEqual

  object Read:
    type Family = Family.T
    object Family extends Plugin.Value[String]

    enum Attribution derives CanEqual:
      case Required, NotRequired
