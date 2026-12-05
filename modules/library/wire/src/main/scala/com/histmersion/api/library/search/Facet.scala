package com.histmersion.api.library.search

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.kernel.boundary.text.Show.shown
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale

final case class Facet(value: Facet.Value, count: Facet.Count, id: Option[Facet.Id], contested: Facet.Contested)
    derives KindlingsJsonValueCodec,
      KindlingsSchema:
  private[search] def line: String =
    s"- ${value.shown}${contested.mark(value.shown)} (${count.shown})${id.fold("")(place => s" · `${place.shown}`")}"

object Facet:
  final case class Asked(field: Field, prefix: Option[Prefix], filter: Search.Asked)

  type Value = Value.T
  object Value extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Contested = Contested.T
  object Contested extends Newtype[Boolean, Pure]:
    def settled: Contested = Contested(false)
    def contested: Contested = Contested(true)

    extension (contested: Contested)
      private[search] def mark(label: String): String =
        if unwrap(contested) && !label.toLowerCase(Locale.ROOT).contains("contested") then " (contested)"
        else ""

  type Field = Field.T
  object Field extends Newtype[String, Pure]

  type Prefix = Prefix.T
  object Prefix extends Newtype[String, Pure]
