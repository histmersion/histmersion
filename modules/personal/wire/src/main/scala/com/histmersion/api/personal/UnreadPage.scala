package com.histmersion.api.personal

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.time.Year
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class UnreadPage(rows: Vector[UnreadPage.Row], total: UnreadPage.Total, offset: UnreadPage.Offset)
    derives KindlingsJsonValueCodec,
      KindlingsSchema

object UnreadPage:
  type Total = Total.T
  object Total extends Newtype[Int, Pure]

  type Offset = Offset.T
  object Offset extends Newtype[Int, Pure]

  type Author = Author.T
  object Author extends Newtype[String, Pure]

  type Status = Status.T
  object Status extends Newtype[String, Pure]

  final case class Row(
      kind: Target.Kind,
      id: Target.Key,
      title: Target.Title,
      authors: Vector[Author],
      year: Option[Year],
      status: Option[Status],
      periodStart: Option[Year],
      periodEnd: Option[Year]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
