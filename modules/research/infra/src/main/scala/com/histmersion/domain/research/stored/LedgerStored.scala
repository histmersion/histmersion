package com.histmersion
package domain.research.stored

import domain.automation.subjects.AgentRun
import domain.library.Citekey
import domain.research.articles.{ArticleExchange, Slug}
import domain.research.articles.review.Ledger
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

final private[research] case class LedgerStored(
    slug: Slug,
    entries: Option[Vector[LedgerStored.Entry]],
    lessons: Option[Vector[LedgerStored.Lesson]],
    task: Option[Ledger.Task]
) derives KindlingsJsonValueCodec:
  def ledger: Option[Ledger] =
    for
      kept <- LedgerStored.all(entries.getOrElse(Vector.empty).map(_.entry))
      learnt <- LedgerStored.all(lessons.getOrElse(Vector.empty).map(_.lesson))
    yield Ledger(slug = slug, entries = kept, lessons = learnt, task = task)

private[research] object LedgerStored:
  final case class Pair(src: Citekey, dst: Citekey) derives KindlingsJsonValueCodec

  final case class Evidence(
      citekey: Citekey,
      offset: Option[Ledger.Evidence.Offset],
      quote: Ledger.Evidence.Quote,
      ratio: Ledger.Evidence.Ratio
  ) derives KindlingsJsonValueCodec

  final case class Finding(
      id: Ledger.Finding.Id,
      reviewer: Ledger.Reviewer.Wire,
      severity: Ledger.Severity.Wire,
      kind: Ledger.Finding.Kind,
      where: Ledger.Finding.Where,
      quote: Ledger.Finding.Quote,
      problem: Ledger.Finding.Issue,
      fix: Ledger.Finding.Fix,
      evidence: Option[Vector[Evidence]],
      escalated: Option[Boolean],
      pair: Option[Pair]
  ) derives KindlingsJsonValueCodec:
    def finding: Option[Ledger.Finding] =
      for
        named <- Ledger.Reviewer.read(reviewer)
        weight <- Ledger.Severity.read(severity)
      yield Ledger.Finding(
        id = id,
        reviewer = named,
        severity = weight,
        kind = kind,
        where = where,
        quote = quote,
        issue = problem,
        fix = fix,
        evidence = evidence
          .getOrElse(Vector.empty)
          .map(found => Ledger.Evidence(found.citekey, found.offset, found.quote, found.ratio)),
        escalated = if escalated.contains(true) then Ledger.Escalated.Escalated else Ledger.Escalated.Regular,
        pair = pair.map(found => Ledger.Pair(src = found.src, dst = found.dst))
      )

  final case class Closure(
      by: Ledger.Closure.By,
      round: Ledger.Round,
      run: AgentRun.Id,
      note: Option[Ledger.Closure.Note],
      quote: Option[Ledger.Closure.Quote],
      citekey: Option[Citekey]
  ) derives KindlingsJsonValueCodec

  final case class Entry(
      finding: Finding,
      run: AgentRun.Id,
      round: Ledger.Round,
      status: Option[Ledger.Status.Wire],
      claimed: Option[Boolean],
      notFixed: Option[Ledger.Entry.NotFixed],
      reopened: Option[Ledger.Entry.Reopened],
      closed: Option[Closure],
      notFixedCount: Option[Ledger.Entry.NotFixedCount],
      deferred: Option[AgentRun.Id]
  ) derives KindlingsJsonValueCodec:
    def entry: Option[Ledger.Entry] =
      for
        found <- finding.finding
        state <- status.fold(Option(Ledger.Status.Open))(Ledger.Status.read)
      yield Ledger.Entry(
        finding = found,
        run = run,
        round = round,
        status = state,
        claimed = if claimed.contains(true) then Ledger.Claimed.Claimed else Ledger.Claimed.Open,
        notFixed = notFixed,
        reopened = reopened.getOrElse(Ledger.Entry.Reopened(0)),
        closed = closed.map(closure =>
          Ledger.Closure(
            by = closure.by,
            round = closure.round,
            run = closure.run,
            note = closure.note,
            quote = closure.quote,
            citekey = closure.citekey
          )
        ),
        notFixedCount = notFixedCount.getOrElse(Ledger.Entry.NotFixedCount(0)),
        deferred = deferred
      )

  final case class Lesson(
      text: Ledger.Lesson.Text,
      source: Ledger.Lesson.Source.Wire,
      run: AgentRun.Id,
      round: Ledger.Round
  ) derives KindlingsJsonValueCodec:
    def lesson: Option[Ledger.Lesson] =
      Ledger.Lesson.Source.read(source).map(from => Ledger.Lesson(text = text, source = from, run = run, round = round))

  private def all[A](found: Vector[Option[A]]): Option[Vector[A]] =
    Option.when(found.forall(_.isDefined))(found.flatten)

  def ledger(document: String): Option[Ledger] =
    try Option(readFromString[LedgerStored](document)).flatMap(_.ledger)
    catch case _: JsonReaderException => None

  def written(ledger: Ledger): String = writeToString(of(ledger))

  def document(text: String): ArticleExchange.Review.Document = Raw.document(text)

  def text(document: ArticleExchange.Review.Document): String = Raw.text(document)

  private object Raw extends Newtype[String, Pure]:
    def document(text: String): ArticleExchange.Review.Document =
      ArticleExchange.Review.Document.lift.carried(carry(text))
    def text(document: ArticleExchange.Review.Document): String = unwrap(lift.carried(document))

  def of(ledger: Ledger): LedgerStored =
    LedgerStored(
      slug = ledger.slug,
      entries = Some(ledger.entries.map(stored)),
      lessons = Some(
        ledger.lessons.map(lesson =>
          Lesson(text = lesson.text, source = lesson.source.wire, run = lesson.run, round = lesson.round)
        )
      ),
      task = ledger.task
    )

  def finding(finding: Ledger.Finding): Finding =
    Finding(
      id = finding.id,
      reviewer = finding.reviewer.wire,
      severity = finding.severity.wire,
      kind = finding.kind,
      where = finding.where,
      quote = finding.quote,
      problem = finding.issue,
      fix = finding.fix,
      evidence = Some(
        finding.evidence.map(found => Evidence(found.citekey, found.offset, found.quote, found.ratio))
      ),
      escalated = Some(finding.escalated == Ledger.Escalated.Escalated),
      pair = finding.pair.map(found => Pair(src = found.src, dst = found.dst))
    )

  private def stored(entry: Ledger.Entry): Entry =
    Entry(
      finding = finding(entry.finding),
      run = entry.run,
      round = entry.round,
      status = Some(entry.status.wire),
      claimed = Some(entry.claimed == Ledger.Claimed.Claimed),
      notFixed = entry.notFixed,
      reopened = Some(entry.reopened),
      closed = entry.closed.map(closure =>
        Closure(
          by = closure.by,
          round = closure.round,
          run = closure.run,
          note = closure.note,
          quote = closure.quote,
          citekey = closure.citekey
        )
      ),
      notFixedCount = Some(entry.notFixedCount),
      deferred = entry.deferred
    )
