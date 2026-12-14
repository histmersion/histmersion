package com.histmersion
package plugin.api

import scala.language.experimental.safe

enum MediaTarget derives CanEqual:
  case Places, Events

object MediaTarget:
  final case class Id(kind: MediaTarget, id: Id.Value) derives CanEqual

  object Id:
    type Value = Value.T
    object Value extends Plugin.Value[String]
