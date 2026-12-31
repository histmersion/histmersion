package com.histmersion
package api.jobs

import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class JobPage(jobs: Vector[JobInfo], next: Option[JobPage.Cursor], kinds: Vector[JobPage.KindCount])
    derives KindlingsJsonValueCodec,
      KindlingsSchema,
      CanEqual

object JobPage:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  final case class KindCount(kind: JobInfo.Kind, count: Count)
      derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual

  type Cursor = Cursor.T
  object Cursor extends Newtype[String, Pure]

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]

  type Bound = Bound.T
  object Bound extends Newtype[String, Pure]

  type Subject = Subject.T
  object Subject extends Newtype[String, Pure]

  final case class Asked(
      kind: Option[JobInfo.Kind],
      status: Option[JobInfo.Status],
      limit: Option[Limit],
      before: Option[Cursor],
      since: Option[Bound],
      until: Option[Bound],
      subject: Option[Subject]
  ) derives CanEqual
