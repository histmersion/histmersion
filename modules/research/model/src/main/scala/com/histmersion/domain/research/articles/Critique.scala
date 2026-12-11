package com.histmersion
package domain.research.articles

import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.citations.{Cited, Edge}
import domain.library.sources.Source
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

final case class Critique(
    src: Critique.Side,
    kinds: Vector[Edge.Kind],
    dst: Critique.Side,
    state: Critique.State,
    reason: Option[Critique.Reason]
):
  def criticised: Critique.Side = if olderFirst then src else dst

  def critic: Critique.Side = if olderFirst then dst else src

  private def olderFirst: Boolean = kinds.nonEmpty && kinds.forall(_ == Edge.Kind.SupersededBy)

  private[articles] def joins(one: Citekey, other: Citekey): Boolean =
    (src.citekey == one && dst.citekey == other) || (src.citekey == other && dst.citekey == one)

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
    private[articles] def count(mentions: Mentions): Int = unwrap(mentions)

  enum State derives CanEqual:
    case Addressed, Reasoned, Open

  type Setter = Setter.T
  object Setter extends Newtype[String, Pure]

  final case class Reason(slug: Slug, src: Citekey, dst: Citekey, text: Article.Rationale, by: Setter):
    private[articles] def pairs(one: Citekey, other: Citekey): Boolean =
      (src == one && dst == other) || (src == other && dst == one)

  def kinds: Vector[Edge.Kind] =
    Vector(Edge.Kind.Challenges, Edge.Kind.Refutes, Edge.Kind.Updates, Edge.Kind.SupersededBy)

  def find(pairs: Vector[Critique], one: Citekey, other: Citekey): Option[Critique] =
    pairs.find(_.joins(one, other))

  def ranked(pairs: Vector[Critique]): Vector[Critique] =
    def tier(pair: Critique): Int =
      (pair.critic.citing, pair.criticised.citing) match
        case (Citing.Uncited, Citing.Cited)                  => 0
        case (Citing.Cited, Citing.Cited)                    => 1
        case (Citing.Cited | Citing.Uncited, Citing.Uncited) => 2
    def weight(pair: Critique): Int =
      pair.kinds
        .map {
          case Edge.Kind.Refutes | Edge.Kind.SupersededBy => 0
          case Edge.Kind.Challenges                       => 1
          case Edge.Kind.References | Edge.Kind.Updates | Edge.Kind.Supersedes | Edge.Kind.Confirms | Edge.Kind.Cites |
              Edge.Kind.FoundationalFor | Edge.Kind.CompilationOf | Edge.Kind.ReviewOf | Edge.Kind.Verifies =>
            2
        }
        .minOption
        .getOrElse(3)
    pairs
      .filter(_.state == State.Open)
      .sortBy(pair =>
        (
          tier(pair),
          weight(pair),
          -(Mentions.count(pair.src.mentions) + Mentions.count(pair.dst.mentions)),
          pair.src.citekey,
          pair.dst.citekey
        )
      )

  def bearing(pairs: Vector[Critique]): Vector[Critique] =
    @tailrec
    def loop(rest: List[Critique], kept: Vector[Critique]): Vector[Critique] = rest match
      case Nil                                                                      => kept
      case pair :: tail if kept.exists(_.joins(pair.src.citekey, pair.dst.citekey)) => loop(tail, kept)
      case pair :: tail                                                             => loop(tail, kept :+ pair)
    loop(ranked(pairs).filter(_.criticised.citing == Citing.Cited).toList, Vector.empty)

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
