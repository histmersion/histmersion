package com.histmersion.domain.research.articles.review

import com.histmersion.domain.automation.subjects.AgentRun
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.research.articles.Slug
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class Ledger(
    slug: Slug,
    entries: Vector[Ledger.Entry],
    lessons: Vector[Ledger.Lesson],
    task: Option[Ledger.Task]
) derives CanEqual:
  def open: Vector[Ledger.Entry] = entries.filter(_.status == Ledger.Status.Open)

  def runs: Vector[AgentRun.Id] =
    entries
      .flatMap(entry => entry.run +: entry.closed.map(_.run).toVector)
      .flatMap(Ledger.named)
      .distinct

object Ledger:
  type Task = Task.T
  object Task extends Newtype[Int, Pure]

  type Round = Round.T
  object Round extends Newtype[Int, Pure]

  private[review] def named(run: AgentRun.Id): Option[AgentRun.Id] = Option.when(run != AgentRun.Id(""))(run)

  enum Status(val wire: Status.Wire) derives CanEqual:
    case Open extends Status(Status.Wire("open"))
    case Fixed extends Status(Status.Wire("fixed"))
    case Rejected extends Status(Status.Wire("rejected"))
    case WontFix extends Status(Status.Wire("wont-fix"))
    case SetAside extends Status(Status.Wire("set-aside"))

  object Status:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

    def read(wire: Wire): Option[Status] = values.find(_.wire == wire)

  enum Reviewer(val wire: Reviewer.Wire) derives CanEqual:
    case Mechanical extends Reviewer(Reviewer.Wire("mechanical"))
    case Rules extends Reviewer(Reviewer.Wire("rules"))
    case ColdReader extends Reviewer(Reviewer.Wire("cold-reader"))
    case Skeptic extends Reviewer(Reviewer.Wire("skeptic"))

  object Reviewer:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

    def read(wire: Wire): Option[Reviewer] = values.find(_.wire == wire)

  enum Severity(val wire: Severity.Wire) derives CanEqual:
    case Major extends Severity(Severity.Wire("major"))
    case Minor extends Severity(Severity.Wire("minor"))

  object Severity:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

    def read(wire: Wire): Option[Severity] = values.find(_.wire == wire)

  enum Claimed derives CanEqual:
    case Claimed, Open

  enum Escalated derives CanEqual:
    case Escalated, Regular

  final case class Finding(
      id: Finding.Id,
      reviewer: Reviewer,
      severity: Severity,
      kind: Finding.Kind,
      where: Finding.Where,
      quote: Finding.Quote,
      issue: Finding.Issue,
      fix: Finding.Fix,
      evidence: Vector[Evidence],
      escalated: Escalated,
      pair: Option[Pair]
  ) derives CanEqual

  object Finding:
    type Id = Id.T
    object Id extends Newtype[String, Pure]

    type Kind = Kind.T
    object Kind extends Newtype[String, Pure]

    type Where = Where.T
    object Where extends Newtype[String, Pure]

    type Quote = Quote.T
    object Quote extends Newtype[String, Pure]

    type Issue = Issue.T
    object Issue extends Newtype[String, Pure]

    type Fix = Fix.T
    object Fix extends Newtype[String, Pure]

  final case class Evidence(
      citekey: Citekey,
      offset: Option[Evidence.Offset],
      quote: Evidence.Quote,
      ratio: Evidence.Ratio
  ) derives CanEqual

  object Evidence:
    type Offset = Offset.T
    object Offset extends Newtype[Int, Pure]

    type Quote = Quote.T
    object Quote extends Newtype[String, Pure]

    type Ratio = Ratio.T
    object Ratio extends Newtype[Double, Pure]

  final case class Pair(src: Citekey, dst: Citekey) derives CanEqual

  final case class Closure(
      by: Closure.By,
      round: Round,
      run: AgentRun.Id,
      note: Option[Closure.Note],
      quote: Option[Closure.Quote],
      citekey: Option[Citekey]
  ) derives CanEqual

  object Closure:
    type By = By.T
    object By extends Newtype[String, Pure]

    type Note = Note.T
    object Note extends Newtype[String, Pure]:
      def stated(note: Note): Option[Note] = Option.when(unwrap(note).trim.nonEmpty)(carry(unwrap(note).trim))

    type Quote = Quote.T
    object Quote extends Newtype[String, Pure]

  final case class Entry(
      finding: Finding,
      run: AgentRun.Id,
      round: Round,
      status: Status,
      claimed: Claimed,
      notFixed: Option[Entry.NotFixed],
      reopened: Entry.Reopened,
      closed: Option[Closure],
      notFixedCount: Entry.NotFixedCount,
      deferred: Option[AgentRun.Id]
  ) derives CanEqual

  object Entry:
    type NotFixed = NotFixed.T
    object NotFixed extends Newtype[String, Pure]

    type Reopened = Reopened.T
    object Reopened extends Newtype[Int, Pure]

    type NotFixedCount = NotFixedCount.T
    object NotFixedCount extends Newtype[Int, Pure]

  final case class Lesson(text: Lesson.Text, source: Lesson.Source, run: AgentRun.Id, round: Round) derives CanEqual

  object Lesson:
    type Text = Text.T
    object Text extends Newtype[String, Pure]

    enum Source(val wire: Source.Wire) derives CanEqual:
      case Rejection extends Source(Source.Wire("rejection"))
      case Recheck extends Source(Source.Wire("recheck"))

    object Source:
      type Wire = Wire.T
      object Wire extends Newtype[String, Pure]

      def read(wire: Wire): Option[Source] = values.find(_.wire == wire)

  enum Problem extends KernelProblem derives CanEqual:
    case Unreadable(slug: Slug)

    def outcome: Outcome = this match
      case Unreadable(_) => Outcome.Fault

  private[review] trait Repository:
    def ledgers(slugs: Set[Slug])(using ReadTx): Either[Problems, Map[Slug, Ledger]]
