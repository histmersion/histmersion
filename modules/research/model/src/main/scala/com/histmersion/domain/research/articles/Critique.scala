package com.histmersion
package domain.research.articles

import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.citations.{Cited, Edge}
import domain.library.sources.Source
import domain.research.verified.critique.{
  Check as ProvedCheck,
  Checklist,
  Kind as ProvedKind,
  Link as ProvedLink,
  Pair as ProvedPair,
  State as ProvedState,
  Work
}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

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
  object Setter extends Newtype[String, Pure]:
    def person: Setter = Setter("person")

    private[articles] def named(asked: Option[Setter], otherwise: Setter): Setter =
      asked.map(by => unwrap(by).trim).filter(_.nonEmpty).map(by => carry(by.take(200))).getOrElse(otherwise)

  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    private[articles] def citekey(name: Name): Either[Problems, Citekey] =
      Citekey.lift
        .parsed(carry(unwrap(name).trim.toLowerCase(Locale.ROOT)))
        .left
        .map(_ => NonEmptyVector.one(Article.Problem.Unsourced(name)))

  final case class Asked(src: Name, dst: Name, text: Article.Rationale, by: Option[Setter])

  final case class Named(src: Citekey, dst: Citekey, text: Option[Article.Rationale], by: Option[Setter])

  enum Change derives CanEqual:
    case Stated(src: Citekey, dst: Citekey, text: Article.Rationale, by: Setter)
    case Cleared(one: Citekey, other: Citekey)

  def named(asked: Vector[Asked], most: Article.Rationale.Chars): Either[Problems, Vector[Named]] =
    @tailrec
    def loop(rest: List[Asked], kept: Vector[Named]): Either[Problems, Vector[Named]] = rest match
      case Nil         => Right(kept)
      case one :: tail =>
        val text = Article.Rationale.collapsed(one.text)
        val length = Article.Rationale.length(text)
        if length.exceeds(most) then
          Left(
            NonEmptyVector.one(
              Article.Problem.OverlongCritique(src = one.src, dst = one.dst, length = length, most = most)
            )
          )
        else
          Name.citekey(one.src).flatMap(src => Name.citekey(one.dst).map((src, _))) match
            case Left(problems)    => Left(problems)
            case Right((src, dst)) =>
              val stated = Option.when(Article.Rationale.stated(text))(text)
              loop(tail, kept :+ Named(src = src, dst = dst, text = stated, by = one.by))
    loop(asked.toList, Vector.empty)

  def changes(
      named: Vector[Named],
      canonical: Map[Citekey, Citekey],
      edges: Vector[Cited.Graph.Link],
      setter: Setter
  ): Either[Problems, Vector[Change]] =
    def known(citekey: Citekey): Either[Problems, Citekey] =
      canonical.get(citekey).toRight(NonEmptyVector.one(Article.Problem.Unsourced(Name.lift.carried(citekey))))
    def directed(one: Citekey, other: Citekey): Option[(Citekey, Citekey)] =
      val joined = edges
        .filter(edge => kinds.contains(edge.kind))
        .map(edge => (edge.from, edge.to))
        .filter(pair => pair == (one, other) || pair == (other, one))
      joined.find(_ == (one, other)).orElse(joined.headOption)
    @tailrec
    def loop(rest: List[Named], kept: Vector[Change]): Either[Problems, Vector[Change]] = rest match
      case Nil         => Right(kept)
      case one :: tail =>
        known(one.src).flatMap(src => known(one.dst).map((src, _))) match
          case Left(problems)    => Left(problems)
          case Right((src, dst)) =>
            one.text match
              case None       => loop(tail, kept :+ Change.Cleared(one = src, other = dst))
              case Some(text) =>
                directed(one = src, other = dst) match
                  case None => Left(NonEmptyVector.one(Article.Problem.Undisputed(one = src, other = dst)))
                  case Some((critic, criticised)) =>
                    val by = Setter.named(one.by, setter)
                    loop(tail, kept :+ Change.Stated(src = critic, dst = criticised, text = text, by = by))
    loop(named.toList, Vector.empty)

  def changed(reasons: Vector[Reason], slug: Slug, changes: Vector[Change]): Vector[Reason] =
    @tailrec
    def loop(rest: List[Change], kept: Vector[Reason]): Vector[Reason] = rest match
      case Nil                                => kept
      case Change.Cleared(one, other) :: tail =>
        loop(tail, kept.filterNot(reason => reason.slug == slug && reason.pairs(one = one, other = other)))
      case Change.Stated(src, dst, text, by) :: tail =>
        val others = kept.filterNot(reason =>
          reason.slug == slug && ((reason.src == dst && reason.dst == src) || (reason.src == src && reason.dst == dst))
        )
        loop(tail, others :+ Reason(slug = slug, src = src, dst = dst, text = text, by = by))
    loop(changes.toList, reasons)

  final case class Reason(slug: Slug, src: Citekey, dst: Citekey, text: Article.Rationale, by: Setter):
    private[articles] def pairs(one: Citekey, other: Citekey): Boolean =
      (src == one && dst == other) || (src == other && dst == one)

  def kinds: Vector[Edge.Kind] =
    Vector(Edge.Kind.Challenges, Edge.Kind.Refutes, Edge.Kind.Updates, Edge.Kind.SupersededBy)

  def find(pairs: Vector[Critique], one: Citekey, other: Citekey): Option[Critique] =
    pairs.find(_.joins(one = one, other = other))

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
      case Nil                                                                                    => kept
      case pair :: tail if kept.exists(_.joins(one = pair.src.citekey, other = pair.dst.citekey)) => loop(tail, kept)
      case pair :: tail => loop(tail, kept :+ pair)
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
    val stated = reasons.filter(reason => Article.Rationale.stated(reason.text))
    val ranks = Ranks.of(
      citekeys = units.flatMap(_.toVector) ++ edges.flatMap(edge => Vector(edge.from, edge.to)) ++
        stated.flatMap(reason => Vector(reason.src, reason.dst)),
      names = Vector.empty
    )
    val opened = fed(units.toList, Checklist.asked)((asked, unit) =>
      Checklist.closing(fed(unit.toList, asked)((open, citekey) => Checklist.citing(open, ranks.work(citekey))))
    )
    val linked = fed(edges.toList, opened)((asked, edge) => Checklist.linking(asked, link(ranks, edge)))
    val asked = fed(stated.toList, linked)((reasoned, reason) =>
      Checklist.giving(reasoned, ProvedPair(src = ranks.work(reason.src), dst = ranks.work(reason.dst)))
    )
    val decided = Checklist.decided(asked)
    Vector.range(0, Checklist.count(decided).toInt).map { index =>
      val check = Checklist.at(decided, BigInt(index), unchecked)
      val (src, dst) = (ranks.citekey(check.src), ranks.citekey(check.dst))
      Critique(
        src = side(src),
        kinds = Vector(
          Edge.Kind.Challenges -> check.challenges,
          Edge.Kind.Refutes -> check.refutes,
          Edge.Kind.Updates -> check.updates,
          Edge.Kind.SupersededBy -> check.superseded
        ).collect { case (kind, true) => kind },
        dst = side(dst),
        state = check.state match
          case ProvedState.Addressed => State.Addressed
          case ProvedState.Reasoned  => State.Reasoned
          case ProvedState.Open      => State.Open,
        reason = stated.find(reason => reason.pairs(one = src, other = dst))
      )
    }

  @tailrec
  private[articles] def fed[A, B](rest: List[A], asked: B)(step: (B, A) -> B): B = rest match
    case Nil          => asked
    case item :: tail => fed(tail, step(asked, item))(step)

  private def unchecked: ProvedCheck =
    val nobody = Work(BigInt(-1))
    ProvedCheck(
      src = nobody,
      dst = nobody,
      challenges = false,
      refutes = false,
      updates = false,
      superseded = false,
      state = ProvedState.Open
    )

  private[articles] def link(ranks: Ranks, edge: Cited.Graph.Link): ProvedLink =
    ProvedLink(src = ranks.work(edge.from), dst = ranks.work(edge.to), kind = proved(edge.kind))

  private def proved(found: Edge.Kind): ProvedKind = found match
    case Edge.Kind.Challenges   => ProvedKind.Challenges
    case Edge.Kind.Refutes      => ProvedKind.Refutes
    case Edge.Kind.Updates      => ProvedKind.Updates
    case Edge.Kind.SupersededBy => ProvedKind.SupersededBy
    case Edge.Kind.References | Edge.Kind.Supersedes | Edge.Kind.Confirms | Edge.Kind.Cites |
        Edge.Kind.FoundationalFor | Edge.Kind.CompilationOf | Edge.Kind.ReviewOf | Edge.Kind.Verifies =>
      ProvedKind.Unrelated
