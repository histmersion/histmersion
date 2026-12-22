package com.histmersion
package domain.research.workflows

import domain.automation.agents.RunSteps
import domain.library.Citekey
import domain.research.articles.{Article, Slug}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

object FilterInference:
  final case class Answer(
      rationale: Rationale,
      query: Option[Article.Filter.Query],
      topics: Vector[Article.Filter.Topic],
      tags: Vector[Article.Tag],
      extraQueries: Vector[Article.Filter.Query]
  ) derives CanEqual

  type Rationale = Rationale.T
  object Rationale extends Newtype[String, Pure]:
    private[FilterInference] def stated(rationale: Rationale): Option[Rationale] =
      Option(unwrap(rationale).trim).filter(_.nonEmpty).map(carry)

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of(values: Vector[?]): Count = carry(values.size)
    def plus(one: Count, other: Count): Count = carry(unwrap(one) + unwrap(other))
    def first[A](count: Count, values: Vector[A]): Vector[A] = values.take(unwrap(count).max(0))
    private[workflows] def number(count: Count): Int = unwrap(count)
    private[FilterInference] def atLeast(count: Count, least: Count): Count = carry(unwrap(count).max(unwrap(least)))
    private[FilterInference] def one: Count = carry(1)
    private[FilterInference] def held(cited: Vector[Citekey], missed: Vector[Citekey]): Count =
      carry(cited.size - missed.size)

  type Share = Share.T
  object Share extends Newtype[Double, Pure]:
    private[FilterInference] def fraction(share: Share): Double = unwrap(share)
    private[FilterInference] def bounded(share: Share): Share = carry(unwrap(share).max(0.0).min(1.0))

  final case class Limits private (minHits: Count, maxHits: Count, minCitedShare: Share) derives CanEqual

  object Limits:
    def bounded(minHits: Count, maxHits: Count, minCitedShare: Share): Limits =
      val least = Count.atLeast(count = minHits, least = Count.one)
      Limits(
        minHits = least,
        maxHits = Count.atLeast(count = maxHits, least = least),
        minCitedShare = Share.bounded(minCitedShare)
      )

  final case class Reach(total: Count, citedIn: Set[Citekey], sample: Vector[Citekey]) derives CanEqual

  final case class Proposal(
      slug: Slug,
      filter: Article.Filter,
      rationale: Rationale,
      total: Count,
      cited: Count,
      citedIn: Count,
      missed: Vector[Citekey],
      sample: Vector[Citekey]
  ) derives CanEqual

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]

  final case class Inferred(proposal: Option[Proposal], reasons: Vector[Reason]) derives CanEqual

  def filtered(answer: Answer): Either[Vector[Reason], Article.Filter] =
    val raw = Article.Filter(
      query = answer.query,
      topics = answer.topics,
      tags = answer.tags,
      status = Vector.empty,
      places = Vector.empty,
      authors = Vector.empty,
      from = None,
      to = None,
      extraQueries = answer.extraQueries
    )
    Article.Filter.normalised(raw) match
      case Left(_) | Right(None) => Left(Vector(Words.selects))
      case Right(Some(filter))   =>
        if Rationale.stated(answer.rationale).isEmpty then Left(Vector(Words.rationale)) else Right(filter)

  def judged(
      slug: Slug,
      filter: Article.Filter,
      rationale: Rationale,
      reach: Reach,
      cited: Vector[Citekey],
      limits: Limits,
      round: RunSteps.Round
  ): Either[RunSteps.Feedback, Inferred] =
    val missed = cited.filterNot(reach.citedIn)
    val held = cited.size - missed.size
    val share = if cited.isEmpty then 1.0 else held.toDouble / cited.size
    val total = Count.number(reach.total)
    val least = Count.number(limits.minHits)
    val most = Count.number(limits.maxHits)
    val leastShare = Share.fraction(limits.minCitedShare)
    val line = Words.line(filter)
    val reasons = Vector(
      Option.when(total < least)(Words.narrow(line, total = total, least = least)),
      Option.when(total > most)(Words.broad(line, total = total, most = most)),
      Option.when(share < leastShare)(
        Words.misses(line, held = held, cited = cited.size, share = share, least = leastShare, missed = missed)
      )
    ).flatten
    if reasons.isEmpty then
      Right(
        Inferred(
          Some(
            Proposal(
              slug = slug,
              filter = filter,
              rationale = Rationale.stated(rationale).getOrElse(rationale),
              total = reach.total,
              cited = Count.of(cited),
              citedIn = Count.held(cited = cited, missed = missed),
              missed = missed,
              sample = reach.sample
            )
          ),
          Vector.empty
        )
      )
    else refused(reasons, round)

  def answered(
      slug: Slug,
      answer: Answer,
      cited: Vector[Citekey],
      limits: Limits,
      round: RunSteps.Round
  )(reach: Article.Filter -> Either[Vector[Reason], Reach]): Either[RunSteps.Feedback, Inferred] =
    filtered(answer).flatMap(filter => reach(filter).map(filter -> _)) match
      case Left(reasons)         => refused(reasons, round)
      case Right((filter, seen)) => judged(slug, filter, answer.rationale, seen, cited, limits, round)

  private def refused(reasons: Vector[Reason], round: RunSteps.Round): Either[RunSteps.Feedback, Inferred] =
    round match
      case RunSteps.Round.More => Left(Words.feedback(reasons))
      case RunSteps.Round.Last => Right(Inferred(None, reasons))

  def unmeasured: Reason = Words.unmeasured

  private object Words extends Newtype[String, Pure]:
    private def reason(text: String): Reason = Reason.lift.carried(carry(text))
    private def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))

    private[FilterInference] def selects: Reason =
      reason("the filter selects nothing: give a query, topics or tags (further searches alone select nothing)")
    private[FilterInference] def rationale: Reason =
      reason("give the filter's rationale: why these sources are the article's")
    private[FilterInference] def unmeasured: Reason = reason("the filter could not be run against the corpus")

    private[FilterInference] def line(filter: Article.Filter): String =
      Vector(
        filter.query.map(query => s"\"${raw(query)}\""),
        Option.when(filter.topics.nonEmpty)(s"topics ${filter.topics.map(raw(_)).mkString(", ")}"),
        Option.when(filter.tags.nonEmpty)(s"tags ${filter.tags.map(raw(_)).mkString(", ")}")
      ).flatten.mkString(" · ")

    private[FilterInference] def narrow(line: String, total: Int, least: Int): Reason =
      reason(s"the filter $line returns $total sources, fewer than $least: widen it")
    private[FilterInference] def broad(line: String, total: Int, most: Int): Reason =
      reason(s"the filter $line returns $total sources, more than $most: narrow it")
    private[FilterInference] def misses(
        line: String,
        held: Int,
        cited: Int,
        share: Double,
        least: Double,
        missed: Vector[Citekey]
    ): Reason =
      reason(
        s"the filter $line returns $held of the $cited sources the article cites (${percent(share)}%), " +
          s"fewer than ${percent(least)}%; it misses ${missed.take(12).map(raw(_)).mkString(", ")}"
      )

    private def percent(share: Double): String = (share * 100).round.toString

    private[FilterInference] def feedback(reasons: Vector[Reason]): RunSteps.Feedback =
      RunSteps.Feedback.lift.carried(carry(reasons.map(raw(_)).mkString("; ")))
