package com.histmersion.api.library.acquisition

import com.histmersion.api.kernel.WireConfig.Strict.given
import com.histmersion.api.kernel.time.Year
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

sealed trait Requested

object Requested:
  final case class References(id: Discovered.Text, apply: Option[Cited.Apply]) extends Requested
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Followups(
      id: Discovered.Text,
      since: Option[Year],
      limit: Option[Discovered.Limit],
      apply: Option[Cited.Apply]
  ) extends Requested derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Assessment(id: Discovered.Text, apply: Option[Cited.Apply], forceStatus: Option[Assessed.Force])
      extends Requested derives KindlingsJsonValueCodec, KindlingsSchema
