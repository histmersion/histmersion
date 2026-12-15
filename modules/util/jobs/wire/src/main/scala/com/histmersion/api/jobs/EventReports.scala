package com.histmersion
package api.jobs

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

object EventReports:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  type Provider = Provider.T
  object Provider extends Newtype[String, Pure]

  type Licence = Licence.T
  object Licence extends Newtype[String, Pure]

  type Citation = Citation.T
  object Citation extends Newtype[String, Pure]

  type DryRun = DryRun.T
  object DryRun extends Newtype[Boolean, Pure]

  type EventId = EventId.T
  object EventId extends Newtype[String, Pure]

  final case class Skipped(key: Text, n: Count) derives KindlingsJsonValueCodec, KindlingsSchema, CanEqual

  final case class ByKind(key: Text, n: Count) derives KindlingsJsonValueCodec, KindlingsSchema, CanEqual

  final case class Precision(key: Text, n: Count) derives KindlingsJsonValueCodec, KindlingsSchema, CanEqual

  final case class Corrections(kept: Count, retired: Count, conflicts: Count)
      derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual
