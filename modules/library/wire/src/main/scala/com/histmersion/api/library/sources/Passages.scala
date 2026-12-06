package com.histmersion.api.library.sources

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.library.Citekey
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import scala.annotation.tailrec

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
  object Count extends Newtype[Int, Pure]:
    def beyond(total: Count, shown: Vector[Hit]): Option[Count] =
      Option.when(unwrap(total) > shown.size)(carry(unwrap(total) - shown.size))

  type Units = Units.T
  object Units extends Newtype[Int, Pure]:
    private[library] def marked(text: String, spans: Vector[Span]): String =
      @tailrec def loop(rest: List[Span], at: Int, done: Vector[String]): String = rest match
        case span :: tail =>
          val from = unwrap(span.start).max(at).min(text.length)
          val to = unwrap(span.end).max(from).min(text.length)
          val bold = if to > from then s"**${text.substring(from, to)}**" else ""
          loop(tail, to, done :+ text.substring(at, from) :+ bold)
        case Nil => (done :+ text.substring(at)).mkString
      loop(spans.sortBy(span => unwrap(span.start)).toList, 0, Vector.empty)

  type Heading = Heading.T
  object Heading extends Newtype[String, Pure]

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  final case class Hit(offset: Units, heading: Option[Heading], text: Text, matches: Vector[Span])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Span(start: Units, end: Units) derives KindlingsJsonValueCodec, KindlingsSchema
