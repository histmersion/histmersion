package com.histmersion
package domain.library.workflows

import domain.automation.agents.RunSteps
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.kernel.time.{Period, Year}
import domain.library.findings.Finding
import domain.library.sources.Source
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.{Greater, Interval}

import java.util.Locale
import java.util.regex.Pattern

object EnrichmentCheck:
  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[EnrichmentCheck] def clean(values: Vector[Text]): Vector[Text] =
      values.map(value => carry(unwrap(value).trim)).filter(value => unwrap(value).nonEmpty).distinct
    private[EnrichmentCheck] def trimmed(value: Text): Text = carry(unwrap(value).trim)
    private[EnrichmentCheck] def blank(value: Text): Boolean = unwrap(value).trim.isEmpty
    private[EnrichmentCheck] def lower(value: Text): String = unwrap(value).trim.toLowerCase(Locale.ROOT)
    private[EnrichmentCheck] def tag(value: Text): Text = carry(
      lower(value).replaceAll("[^\\p{L}\\p{N}]+", "_").stripPrefix("_").stripSuffix("_")
    )
    private[EnrichmentCheck] def feedback(values: Vector[Text]): RunSteps.Feedback =
      RunSteps.Feedback.lift.carried(carry(values.map(unwrap).mkString("; ")))
    private[EnrichmentCheck] def retryFeedback(values: Vector[Text]): RunSteps.Feedback =
      RunSteps.Feedback.lift.carried(carry(values.map(unwrap).mkString("\n")))
    private[EnrichmentCheck] def location(index: Int, claim: Finding.Claim): Text =
      carry(s"finding ${(index + 1).toString} (${unwrap(lift.carried(claim)).take(60)})")
    private[EnrichmentCheck] def quoteMissing(at: Text, best: Enrichment.Ratio): Text =
      val score = Enrichment.Ratio.decimal(best).setScale(2, BigDecimal.RoundingMode.HALF_UP)
      carry(s"${unwrap(at)}: the quote is not in the text (best match ${score.toString}) — copy it exactly")
    private[EnrichmentCheck] def dropped(reason: Text): Text = carry(s"period dropped — ${unwrap(reason)}")
    private[EnrichmentCheck] def unknownStatus(value: Text): Text = carry(s"unknown source status '${unwrap(value)}'")
    private[EnrichmentCheck] def badLink(target: String): Text = carry(
      s"notes link [[$target]] names no source or article"
    )
    private[EnrichmentCheck] def pointer(claim: Finding.Claim, phrases: Vector[Text]): Vector[Text] =
      val text = lower(lift.carried(claim))
      phrases
        .find(phrase =>
          s"(?<![\\p{L}\\p{N}])${Pattern.quote(lower(phrase))}(?![\\p{L}\\p{N}])".r.findFirstIn(text).nonEmpty
        )
        .map(phrase => carry(s"make the claim stand alone instead of '${unwrap(phrase)}'"))
        .toVector
    private def centuries(text: String): Vector[Int] =
      val words = Vector(
        "first",
        "second",
        "third",
        "fourth",
        "fifth",
        "sixth",
        "seventh",
        "eighth",
        "ninth",
        "tenth",
        "eleventh",
        "twelfth",
        "thirteenth",
        "fourteenth",
        "fifteenth",
        "sixteenth",
        "seventeenth",
        "eighteenth",
        "nineteenth",
        "twentieth",
        "twenty-first"
      )
      val ordinal = words.sortBy(-_.length).mkString("|")
      val named = s"(?i)\\b($ordinal)(?=(?:\\s*(?:-|–|and|or|to)\\s*(?:$ordinal))?\\s+centur)".r
        .findAllMatchIn(text)
        .flatMap(found => Option(found.group(1)).map(_.toLowerCase(Locale.ROOT)))
        .flatMap(word =>
          words.indexOf(word) match
            case -1    => None
            case index => Some(index + 1)
        )
        .toVector
      val numbered =
        if "(?i)\\bcentur(?:y|ies)\\b|\\b\\d{1,2}\\s*(?:st|nd|rd|th)\\s*c\\.".r.findFirstIn(text).isEmpty then
          Vector.empty
        else
          "(?i)\\b(\\d{1,2})\\s*(?:st|nd|rd|th)\\b".r
            .findAllMatchIn(text)
            .flatMap(found => Option(found.group(1)).flatMap(_.toIntOption))
            .filter(_ > 0)
            .toVector
      (named ++ numbered).distinct
    private[EnrichmentCheck] def century(
        proposed: Proposal,
        period: Option[Period],
        within: Option[Period],
        gap: Gap
    ): Vector[Text] =
      val said = unwrap(lift.carried(proposed.claim)) + "\n" + unwrap(
        lift.carried(proposed.quote)
      ) + "\n" + proposed.periodName.fold("")(name => unwrap(lift.carried(name)))
      val mentioned = centuries(said)
      val hasCentury = mentioned.nonEmpty || "(?i)\\bcentur(?:y|ies)\\b".r.findFirstIn(said).nonEmpty
      val era = "(?:AD|A\\.D\\.|CE|C\\.E\\.|BCE|B\\.C\\.E\\.|BC|B\\.C\\.)"
      period.toVector
        .flatMap(span => Vector(span.start, span.end))
        .distinct
        .filter { year =>
          val absolute = year.signed.abs
          val digits = absolute.toString
          val stated =
            s"(?i)(?:\\b$era\\s*$digits(?!\\d)|(?<!\\d)$digits\\s*$era(?![A-Za-z]))".r.findFirstIn(said).nonEmpty
          absolute < 100 && !stated && ((hasCentury && !mentioned.exists(century =>
            absolute >= (century - 1) * 100 + 1 && absolute <= century * 100
          )) || within.exists(source => Gap.far(gap, source = source.start, year = year)))
        }
        .take(1)
        .map(year => carry(s"check whether ${year.signed.toString} is a century written as a year"))
    private[EnrichmentCheck] def outside(finding: Verified, source: Period): Vector[Text] =
      finding.period
        .filter(span => span.start.signed < source.start.signed || span.end.signed > source.end.signed)
        .map(_ =>
          carry(
            s"check '${unwrap(lift.carried(finding.claim)).take(60)}': its period is outside the source's own period"
          )
        )
        .toVector
    private[EnrichmentCheck] def links(value: Text): Vector[Text] =
      "\\[\\[([^\\]]+)\\]\\]".r
        .findAllMatchIn(unwrap(value))
        .flatMap(found =>
          Option(found.group(1))
            .map(_.takeWhile(character => character != '|' && character != '#').trim)
            .filter(_.nonEmpty)
        )
        .toVector
        .distinct
        .map(carry)

  type MaximumYear = MaximumYear.T
  object MaximumYear extends Newtype[Long, Greater[0]]:
    private[EnrichmentCheck] def permits(value: MaximumYear, year: Year): Boolean =
      year.signed.abs <= BigInt(unwrap(value))

  final case class StatedYear(value: StatedYear.Number, unit: Text) derives CanEqual
  object StatedYear:
    type Number = Number.T
    object Number extends Newtype[Long, Pure]:
      private[StatedYear] def signed(value: Number, unit: Text): Either[Text, Year] =
        Text.lower(unit) match
          case "bce" if unwrap(value) > 0 =>
            Year.fromLong(-unwrap(value)).left.map(_ => Text("year is outside the supported historical range"))
          case "ce" if unwrap(value) > 0 =>
            Year.fromLong(unwrap(value)).left.map(_ => Text("year is outside the supported historical range"))
          case "calbp" =>
            Year.CalibratedBP
              .historical(Year.CalibratedBP.lift.carried(value))
              .left
              .map(_ => Text("year is outside the supported historical range"))
          case "bp"         => Left(Text("uncalibrated BP must be calibrated before it is stored"))
          case "bce" | "ce" => Left(Text("state a positive year with its era"))
          case _            => Left(Text("state the year unit as BCE, CE, calBP or BP"))
    private[EnrichmentCheck] def signed(year: StatedYear): Either[Text, Year] = Number.signed(year.value, year.unit)

  final case class StatedPeriod(start: StatedYear, end: StatedYear, name: Option[Finding.PeriodName]) derives CanEqual
  final case class Classification(
      summary: Source.Summary,
      topics: Vector[Source.Topic],
      regions: Vector[Source.Region],
      tags: Vector[Source.Tag],
      period: Option[StatedPeriod],
      status: Text,
      statusEvidence: Text
  ) derives CanEqual
  final case class Classified(
      summary: Source.Summary,
      topics: Vector[Source.Topic],
      regions: Vector[Source.Region],
      tags: Vector[Source.Tag],
      period: Option[Period],
      periodName: Option[Finding.PeriodName],
      status: Source.Status,
      statusEvidence: Text
  ) derives CanEqual
  final case class Checked[A](value: A, warnings: Vector[Text]) derives CanEqual

  final case class Proposal(
      claim: Finding.Claim,
      quote: Enrichment.Quote,
      place: Option[Finding.Region],
      placeKind: Option[Text],
      start: Option[StatedYear],
      end: Option[StatedYear],
      periodName: Option[Finding.PeriodName],
      tags: Vector[Finding.Tag],
      confidence: Text
  ) derives CanEqual
  final case class Findings(findings: Vector[Proposal]) derives CanEqual
  final case class Verified(
      claim: Finding.Claim,
      quote: Enrichment.Quote,
      ratio: Enrichment.Ratio,
      place: Option[Finding.Region],
      placeKind: Option[Text],
      period: Option[Period],
      periodName: Option[Finding.PeriodName],
      tags: Vector[Finding.Tag],
      confidence: Finding.Confidence
  ) derives CanEqual
  final case class VerifiedFindings(findings: Vector[Verified], proposed: Count, quoteFailed: Count) derives CanEqual

  type Count = Count.T
  object Count extends Newtype[Int, Greater[-1]]:
    private[workflows] def of[A](values: Vector[A]): Count =
      refine(values.size).fold(refusal => throw IllegalStateException(refusal.toString), identity)

  type Share = Share.T
  object Share extends Newtype[Double, Interval.Closed[0.0, 1.0]]:
    private[EnrichmentCheck] def missed(value: Share, located: Vector[Located]): Boolean =
      located.nonEmpty && located.count(_ == Located.Yes).toDouble < unwrap(value) * located.size

  type Gap = Gap.T
  object Gap extends Newtype[Long, Greater[-1]]:
    private[EnrichmentCheck] def far(gap: Gap, source: Year, year: Year): Boolean =
      source.signed >= year.signed.abs + BigInt(unwrap(gap))

  enum Located derives CanEqual:
    case Yes, No
  trait Places:
    def resolves(place: Finding.Region, kind: Option[Text], period: Option[Period]): Located

  final case class Guards(minPlacedShare: Share, centuryGapYears: Gap, pointerPhrases: Vector[Text])

  final private case class FindingChecked(
      value: Option[Verified],
      errors: Vector[Text],
      problem: Option[Refused],
      presence: Enrichment.Presence,
      period: Option[Period]
  )

  def findings(
      raw: Findings,
      window: Enrichment.Window,
      minimum: Enrichment.Minimum,
      maximum: MaximumYear,
      within: Option[Period],
      existing: Set[Finding.Claim],
      guards: Guards,
      places: Places,
      round: RunSteps.Round
  ): Either[RunSteps.Feedback, Checked[VerifiedFindings]] =
    checkedFindings(raw, window, minimum, maximum, within, existing, guards, places, round).left.map(_.feedback)

  def checkedFindings(
      raw: Findings,
      window: Enrichment.Window,
      minimum: Enrichment.Minimum,
      maximum: MaximumYear,
      within: Option[Period],
      existing: Set[Finding.Claim],
      guards: Guards,
      places: Places,
      round: RunSteps.Round
  ): Either[RunSteps.Rejection, Checked[VerifiedFindings]] =
    val checked: Vector[FindingChecked] = raw.findings.zipWithIndex.map { (proposed, index) =>
      val quote = Enrichment.Quote.matched(proposed.quote, window.text, minimum)
      val problem = Option.when(quote.presence == Enrichment.Presence.Missing)(
        Refused.QuoteNotInWindow(Text.location(index, proposed.claim), quote.ratio)
      )
      val confidence = Finding.Confidence.values.find(value =>
        value.toString.toLowerCase(Locale.ROOT) == Text.lower(proposed.confidence)
      )
      val period = proposed.start.orElse(proposed.end).map { first =>
        EnrichmentCheck.period(
          StatedPeriod(start = first, end = proposed.end.getOrElse(first), name = proposed.periodName),
          maximum
        )
      }
      val errors: Vector[Text] =
        Option.when(Text.blank(Text.lift.carried(proposed.claim)))(Text("give the finding's claim")).toVector ++
          problem.map(Refused.sentence) ++
          Option.when(confidence.isEmpty)(Text("state confidence as high, medium, low or contested")) ++ period
            .flatMap(
              _.left.toOption
            )
      val kept = confidence.flatMap { accepted =>
        Option.when(errors.isEmpty)(
          Verified(
            Finding.Claim.lift.carried(Text.trimmed(Text.lift.carried(proposed.claim))),
            proposed.quote,
            quote.ratio,
            proposed.place
              .map(place => Text.trimmed(Text.lift.carried(place)))
              .filterNot(Text.blank)
              .map(Finding.Region.lift.carried(_)),
            proposed.placeKind.map(Text.trimmed).filterNot(Text.blank),
            period.flatMap(_.toOption),
            proposed.periodName,
            Text.clean(proposed.tags.map(tag => Text.tag(Text.lift.carried(tag)))).map(Finding.Tag.lift.carried(_)),
            accepted
          )
        )
      }
      FindingChecked(kept, errors, problem, quote.presence, period.flatMap(_.toOption))
    }
    val located = raw.findings.zip(checked).flatMap { (proposed, result) =>
      proposed.place
        .map(place => Text.trimmed(Text.lift.carried(place)))
        .filterNot(Text.blank)
        .map(place => places.resolves(Finding.Region.lift.carried(place), proposed.placeKind, result.period))
    }
    val rejected = checked.flatMap(_.errors)
    val soft = raw.findings
      .zip(checked)
      .flatMap((proposal, result) =>
        Text.pointer(proposal.claim, guards.pointerPhrases) ++ Text
          .century(proposal, period = result.period, within = within, guards.centuryGapYears)
      ) ++
      Option.when(Share.missed(guards.minPlacedShare, located))(Text("too few named places resolve in the gazetteer"))
    if round == RunSteps.Round.More && (rejected.nonEmpty || soft.nonEmpty) then
      val quoted = checked.flatMap(_.problem)
      val problems: Option[Problems] =
        if soft.isEmpty && quoted.size == rejected.size then NonEmptyVector.from(quoted) else None
      val feedback =
        if problems.nonEmpty then Text.retryFeedback(rejected) else Text.feedback(rejected ++ soft)
      Left(RunSteps.Rejection(feedback, problems))
    else
      val known = existing.map(claim => Enrichment.Quote.normalized(Enrichment.Quote.lift.carried(claim)))
      val kept = checked
        .flatMap(_.value)
        .filterNot(finding => known.contains(Enrichment.Quote.normalized(Enrichment.Quote.lift.carried(finding.claim))))
        .distinctBy(finding => Enrichment.Quote.normalized(finding.quote))
      Right(
        Checked(
          VerifiedFindings(
            kept,
            proposed = Count.of(raw.findings),
            quoteFailed = Count.of(checked.filter(_.presence == Enrichment.Presence.Missing))
          ),
          rejected ++ soft ++ kept.flatMap(finding => within.toVector.flatMap(source => Text.outside(finding, source)))
        )
      )

  def period(stated: StatedPeriod, maximum: MaximumYear): Either[Text, Period] =
    for
      start <- StatedYear.signed(stated.start)
      end <- StatedYear.signed(stated.end)
      _ <- Either.cond(
        MaximumYear.permits(maximum, start) && MaximumYear.permits(maximum, end),
        (),
        Text("year exceeds the configured absolute-year limit")
      )
      span <- Period.from(start = start, end = end).left.map(_ => Text("the period starts after it ends"))
    yield span

  def classification(
      raw: Classification,
      maximum: MaximumYear,
      round: RunSteps.Round
  ): Either[RunSteps.Feedback, Checked[Classified]] =
    val status = Source.Status.values.find(value => value.toString.toLowerCase(Locale.ROOT) == Text.lower(raw.status))
    val summary = Text.trimmed(Text.lift.carried(raw.summary))
    val evidence = Text.trimmed(raw.statusEvidence)
    val span = raw.period.map(period(_, maximum))
    val fatal = Option.when(status.isEmpty)(Text.unknownStatus(raw.status)).toVector ++
      Option.when(Text.blank(summary))(Text("give the source's summary"))
    val soft = span.flatMap(_.left.toOption).toVector ++ Option.when(
      status.exists(_ != Source.Status.Unassessed) && Text.blank(evidence)
    )(Text("give evidence for the proposed status"))
    if fatal.nonEmpty || (soft.nonEmpty && round == RunSteps.Round.More) then Left(Text.feedback(fatal ++ soft))
    else
      status match
        case None           => Left(Text.feedback(fatal))
        case Some(accepted) =>
          Right(
            Checked(
              Classified(
                Source.Summary.lift.carried(summary),
                Text.clean(raw.topics.map(Text.lift.carried(_))).map(Source.Topic.lift.carried(_)),
                Text.clean(raw.regions.map(Text.lift.carried(_))).map(Source.Region.lift.carried(_)),
                Text.clean(raw.tags.map(tag => Text.tag(Text.lift.carried(tag)))).map(Source.Tag.lift.carried(_)),
                span.flatMap(_.toOption),
                raw.period.flatMap(_.name),
                accepted,
                evidence
              ),
              span.flatMap(_.left.toOption).map(Text.dropped).toVector ++ Option.when(
                status.exists(_ != Source.Status.Unassessed) && Text.blank(evidence)
              )(Text("give evidence for the proposed status"))
            )
          )

  enum Known derives CanEqual:
    case Yes, No

  enum Refused extends Problem derives CanEqual:
    case QuoteNotInWindow(at: Text, best: Enrichment.Ratio)
    def outcome: Outcome = Outcome.Fault

  object Refused:
    def sentence(problem: Refused): Text = problem match
      case Refused.QuoteNotInWindow(at, best) => Text.quoteMissing(at, best)
  trait Links:
    def known(target: Text): Known

  def notes(raw: Source.Notes, links: Links): Either[RunSteps.Feedback, Source.Notes] =
    val text = Text.trimmed(Text.lift.carried(raw))
    val problems = Option.when(Text.blank(text))(Text("give notes for the source")).toVector ++
      Text.links(text).filter(target => links.known(target) == Known.No).map(target => Text.badLink(Text.lower(target)))
    if problems.nonEmpty then Left(Text.feedback(problems)) else Right(Source.Notes.lift.carried(text))
