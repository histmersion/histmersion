package com.histmersion
package domain.research.workflows

import domain.automation.agents.RunSteps
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.citations.{Cited, Edge}
import domain.library.findings.Finding
import domain.library.sources.Source
import domain.research.articles.Article
import domain.research.articles.review.Ledger
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

object CompileEvidence:
  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[workflows] def stated(text: Text): Option[Text] = Option(unwrap(text).trim).filter(_.nonEmpty).map(carry)

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of(values: Vector[?]): Count = carry(values.size)
    def first[A](count: Count, values: Vector[A]): Vector[A] = values.take(unwrap(count).max(0))
    private[workflows] def number(count: Count): Int = unwrap(count)
    private[workflows] def counted(number: Int): Count = carry(number)
    extension (count: Count) private[workflows] def positive: Boolean = unwrap(count) > 0

  type Line = Line.T
  object Line extends Newtype[String, Pure]

  type Index = Index.T
  object Index extends Newtype[Int, Pure]:
    private[workflows] def first: Index = carry(1)
    extension (index: Index) private[workflows] def next: Index = carry(unwrap(index) + 1)
    private[workflows] def number(index: Index): Int = unwrap(index)

  enum Relevant derives CanEqual:
    case Relevant, Irrelevant

  final case class ClaimAnswer(
      claim: Text,
      quote: Text,
      date: Option[Text],
      place: Option[Text],
      confidence: Text
  ) derives CanEqual

  final case class Answer(relevant: Relevant, reason: Text, claims: Vector[ClaimAnswer]) derives CanEqual

  final case class Fact(citekey: Citekey, title: Source.Title, year: Option[Year], status: Source.Status)
      derives CanEqual

  final case class Claim(
      citekey: Citekey,
      claim: Text,
      quote: Text,
      date: Option[Text],
      place: Option[Text],
      confidence: Finding.Confidence,
      ratio: Ledger.Evidence.Ratio
  ) derives CanEqual

  final case class Extracted(
      citekey: Citekey,
      claims: Vector[Claim],
      notUsed: Option[Article.Rationale],
      dropped: Vector[Text]
  ) derives CanEqual

  final case class Weight(citekey: Citekey, claims: Count) derives CanEqual

  final case class Omitted(citekey: Citekey, reason: Article.Rationale) derives CanEqual

  final case class Evidence(
      filter: Line,
      total: Count,
      sources: Vector[Fact],
      weights: Vector[Weight],
      edges: Vector[Cited.Graph.Link],
      disputed: Vector[Citekey],
      notUsed: Vector[Omitted]
  ) derives CanEqual:
    def claims(citekey: Citekey): Count =
      weights.find(_.citekey == citekey).fold(Count.counted(0))(_.claims)
    def used: Vector[Citekey] = sources.map(_.citekey).filter(citekey => claims(citekey).positive)

  final case class Limits(maxClaims: Count, minRatio: ReviewPanel.MinRatio) derives CanEqual

  def stated: Set[Source.Status] =
    Set(
      Source.Status.Contested,
      Source.Status.Superseded,
      Source.Status.Debunked,
      Source.Status.Retracted,
      Source.Status.Unassessed
    )

  def checked(
      answer: Answer,
      citekey: Citekey,
      record: Text,
      limits: Limits,
      round: RunSteps.Round
  ): Either[RunSteps.Feedback, Extracted] =
    val judged = answer.claims.zipWithIndex.map((claim, index) => Words.claim(claim, index, citekey, record, limits))
    val claims = judged.collect { case Right(claim) => claim }.distinctBy(claim => Words.normalised(claim.claim))
    val cap = Count.number(limits.maxClaims)
    val tooMany = Option.when(claims.size > cap)(Words.tooMany(cap = cap, stated = claims.size))
    val reason = Text.stated(answer.reason)
    val unreasoned = Option.when(
      (answer.relevant == Relevant.Irrelevant || answer.claims.isEmpty) && reason.isEmpty
    )(Words.unreasoned)
    val problems = judged.collect { case Left(problem) => problem } ++ tooMany.toVector ++ unreasoned.toVector
    if problems.nonEmpty && round == RunSteps.Round.More then Left(Words.feedback(problems))
    else
      val kept = if answer.relevant == Relevant.Relevant then claims.take(cap) else Vector.empty
      Right(
        Extracted(
          citekey = citekey,
          claims = kept,
          notUsed = Option.when(kept.isEmpty)(Words.notUsed(reason)),
          dropped = problems.map(problem => Words.dropped(citekey, problem))
        )
      )

  def evidence(
      filter: Line,
      total: Count,
      facts: Vector[Fact],
      extracted: Vector[Extracted],
      edges: Vector[Cited.Graph.Link]
  ): Evidence =
    val in = facts.map(_.citekey).toSet
    val weights = facts.flatMap(fact =>
      extracted.find(_.citekey == fact.citekey).map(found => Weight(found.citekey, Count.of(found.claims)))
    )
    val claimed = weights.filter(_.claims.positive).map(_.citekey).toSet
    val kept = edges.filter(edge => edge.kind.stance == Edge.Stance.Disagrees && in(edge.from) && in(edge.to)).distinct
    val disputed = facts
      .filterNot(fact => fact.status == Source.Status.Current || fact.status == Source.Status.Foundational)
      .map(_.citekey)
    val unused = extracted.collect {
      case found if found.claims.isEmpty => Omitted(found.citekey, found.notUsed.getOrElse(Words.noClaim))
    } ++ facts.collect {
      case fact if fact.status == Source.Status.Retracted && claimed(fact.citekey) =>
        Omitted(fact.citekey, Words.retracted)
    }
    Evidence(filter, total, facts, weights, kept, disputed, unused.distinctBy(_.citekey))

  def confidence(text: Text): Option[Finding.Confidence] =
    Finding.Confidence.values.find(value => Words.word(value) == Words.lowered(text))

  private object Words extends Newtype[String, Pure]:
    private def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))
    private def text(value: String): Text = Text.lift.carried(carry(value))

    private[CompileEvidence] def lowered(value: Text): String = raw(value).trim.toLowerCase(Locale.ROOT)
    private[CompileEvidence] def word(confidence: Finding.Confidence): String =
      confidence.toString.toLowerCase(Locale.ROOT)
    private[CompileEvidence] def normalised(value: Text): String =
      raw(value).toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim

    private[CompileEvidence] def claim(
        answer: ClaimAnswer,
        index: Int,
        citekey: Citekey,
        record: Text,
        limits: Limits
    ): Either[String, Claim] =
      val stated = Option(answer.claim).flatMap(Text.stated)
      val at = s"claim ${index + 1} (${stated.fold("")(raw(_).take(50))})"
      val quote = Option(answer.quote).fold("")(raw(_).trim)
      stated match
        case None        => Left(s"$at: state the claim")
        case Some(claim) =>
          Option(answer.confidence).flatMap(confidence) match
            case None =>
              Left(
                s"$at: confidence '${Option(answer.confidence).fold("")(raw(_))}' is not one of high, medium, low, contested"
              )
            case Some(sure) =>
              if quote.isEmpty then Left(s"$at: give the sentence of the record that states it")
              else
                ReviewPanel.found(quote = quote, body = raw(record), minRatio = limits.minRatio) match
                  case None        => Left(s"$at: the quote is not in the record of [[${raw(citekey)}]]")
                  case Some(ratio) =>
                    Right(
                      Claim(
                        citekey = citekey,
                        claim = claim,
                        quote = text(quote),
                        date = answer.date.flatMap(Text.stated),
                        place = answer.place.flatMap(Text.stated),
                        confidence = sure,
                        ratio = ratio
                      )
                    )

    private[CompileEvidence] def tooMany(cap: Int, stated: Int): String =
      s"$stated claims: keep the $cap that bear most on the question"
    private[CompileEvidence] def unreasoned: String =
      "say why the record does not bear on the question (or give its claims)"
    private[CompileEvidence] def feedback(problems: Vector[String]): RunSteps.Feedback =
      RunSteps.Feedback.lift.carried(carry(problems.mkString("; ")))
    private[CompileEvidence] def notUsed(reason: Option[Text]): Article.Rationale =
      Article.Rationale.lift.carried(carry(reason.fold("no claim could be verified in its record")(raw(_))))
    private[CompileEvidence] def dropped(citekey: Citekey, problem: String): Text =
      text(s"extract [[${raw(citekey)}]]: dropped — $problem")
    private[CompileEvidence] def noClaim: Article.Rationale = Article.Rationale.lift.carried(carry("no claim"))
    private[CompileEvidence] def retracted: Article.Rationale =
      Article.Rationale.lift.carried(carry("retracted: may be cited only to note the retraction"))
