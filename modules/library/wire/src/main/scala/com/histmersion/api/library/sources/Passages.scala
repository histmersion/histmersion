package com.histmersion.api.library.sources

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.library.Citekey
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Passages(
    citekey: Citekey,
    query: Passages.Query,
    regex: Passages.Regex,
    matches: Passages.Count,
    capped: Passages.Capped,
    total: Passages.Count,
    passages: Vector[Passages.Hit],
    bodyChars: Passages.Units
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Passages:
  type Query = Query.T
  object Query extends Newtype[String, Pure]

  type Regex = Regex.T
  object Regex extends Newtype[Boolean, Pure]

  type Capped = Capped.T
  object Capped extends Newtype[Boolean, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]

  type Units = Units.T
  object Units extends Newtype[Int, Pure]

  type Heading = Heading.T
  object Heading extends Newtype[String, Pure]

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  final case class Hit(offset: Units, heading: Option[Heading], text: Text, matches: Vector[Span])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Span(start: Units, end: Units) derives KindlingsJsonValueCodec, KindlingsSchema
