package com.histmersion.api.library.citations

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.time.Year
import com.histmersion.api.library.Citekey
import com.histmersion.api.library.sources.Source
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Contradictions(rows: Vector[Contradictions.Row], total: Contradictions.Total)
    derives KindlingsJsonValueCodec,
      KindlingsSchema

object Contradictions:
  def of(rows: Vector[Row]): Contradictions = Contradictions(rows = rows, total = Total.counted(rows))

  type Total = Total.T
  object Total extends Newtype[Int, Pure]:
    def counted(rows: Vector[Row]): Total = carry(rows.size)

  final case class Row(
      citekey: Citekey,
      title: Source.Title,
      year: Option[Year],
      status: Source.Status,
      direction: Option[Edge.Direction],
      kind: Option[Edge.Kind],
      otherCitekey: Option[Citekey],
      otherTitle: Option[Source.Title],
      otherYear: Option[Year],
      otherStatus: Option[Source.Status]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
