package com.histmersion
package api.research.articles

import api.library.Citekey
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Pairing(hits: Vector[Pairing.Hit]) derives KindlingsJsonValueCodec, KindlingsSchema

object Pairing:
  type Where = Where.T
  object Where extends Newtype[String, Pure]

  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Line = Line.T
  object Line extends Newtype[String, Pure]:
    private[articles] def written(text: String): Line = carry(text)

  final case class Hit(
      where: Where,
      cited: Citekey,
      missing: Citekey,
      edges: Vector[Coverage.Edge],
      named: Name,
      fix: Hit.Fix
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema:
    def line: Line =
      val disagreements = edges
        .map(edge =>
          s"[[${edge.from.shown}]] ${writeToString(edge.kind).stripPrefix("\"").stripSuffix("\"")} [[${edge.to.shown}]]"
        )
        .mkString("; ")
      val missed = s"[[${missing.shown}]]"
      val advice = fix match
        case Hit.Fix.Mechanical => s"cite $missed there (fixable)"
        case Hit.Fix.Judged     =>
          s"cite $missed there if the name means that work (code does not: the name is shared, or the article " +
            "cites it nowhere else)"
      Line.written(
        s"paragraph \"${where.shown}\" names ${named.shown} and cites [[${cited.shown}]] ($disagreements) but not " +
          s"$missed — $advice"
      )

  object Hit:
    enum Fix derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("mechanical") case Mechanical
      @named("judged") case Judged
