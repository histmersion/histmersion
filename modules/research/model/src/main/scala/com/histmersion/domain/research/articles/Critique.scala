package com.histmersion
package domain.research.articles

import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.citations.{Cited, Edge}
import domain.library.sources.Source
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Critique(
    src: Critique.Side,
    kinds: Vector[Edge.Kind],
    dst: Critique.Side,
    state: Critique.State,
    reason: Option[Critique.Reason]
)

object Critique:
  final case class Side(
      citekey: Citekey,
      title: Option[Source.Title],
      year: Option[Year],
      citing: Citing,
      mentions: Mentions
  )

  enum Citing derives CanEqual:
    case Cited, Uncited

  type Mentions = Mentions.T
  object Mentions extends Newtype[Int, Pure]:
    private[articles] def of(count: Int): Mentions = carry(count)

  enum State derives CanEqual:
    case Addressed, Reasoned, Open

  type Setter = Setter.T
  object Setter extends Newtype[String, Pure]

  final case class Reason(slug: Slug, src: Citekey, dst: Citekey, text: Article.Rationale, by: Setter):
    private[articles] def pairs(one: Citekey, other: Citekey): Boolean =
      (src == one && dst == other) || (src == other && dst == one)

  def kinds: Vector[Edge.Kind] =
    Vector(Edge.Kind.Challenges, Edge.Kind.Refutes, Edge.Kind.Updates, Edge.Kind.SupersededBy)

  def checklist(
      units: Vector[Set[Citekey]],
      edges: Vector[Cited.Graph.Link],
      reasons: Vector[Reason],
      sources: Map[Citekey, Source]
  ): Vector[Critique] =
    val cited = units.flatten.toSet
    val mentions = units.flatMap(_.toVector).groupBy(identity).view.mapValues(_.size).toMap
    def side(citekey: Citekey): Side =
      val known = sources.get(citekey)
      Side(
        citekey = citekey,
        title = known.map(_.title),
        year = known.flatMap(_.year),
        citing = if cited.contains(citekey) then Citing.Cited else Citing.Uncited,
        mentions = Mentions.of(mentions.getOrElse(citekey, 0))
      )
    val relevant =
      edges.filter(edge => kinds.contains(edge.kind) && edge.from != edge.to && (cited(edge.from) || cited(edge.to)))
    relevant
      .map(edge => (edge.from, edge.to))
      .distinct
      .sorted
      .map { (src, dst) =>
        val grouped = relevant.filter(edge => edge.from == src && edge.to == dst)
        val stored = reasons.find(reason => reason.pairs(src, dst) && Article.Rationale.stated(reason.text))
        val state =
          if units.exists(unit => unit(src) && unit(dst)) then State.Addressed
          else if stored.isDefined then State.Reasoned
          else State.Open
        Critique(
          src = side(src),
          kinds = kinds.filter(kind => grouped.exists(_.kind == kind)),
          dst = side(dst),
          state = state,
          reason = stored
        )
      }
