package com.histmersion.domain.research.articles.review

import com.histmersion.domain.automation.subjects.AgentRun
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.research.articles.Slug
import com.histmersion.kernel.Newtype
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.text.Normalizer
import java.util.Locale

import scala.annotation.tailrec
import scala.math.{max, min}

final case class Ledger(
    slug: Slug,
    entries: Vector[Ledger.Entry],
    lessons: Vector[Ledger.Lesson],
    task: Option[Ledger.Task]
) derives CanEqual:
  def open: Vector[Ledger.Entry] = entries.filter(_.status == Ledger.Status.Open)

  def openMajors: Vector[Ledger.Entry] = open.filter(_.finding.severity == Ledger.Severity.Major)

  def entry(id: Ledger.Finding.Id): Option[Ledger.Entry] = entries.find(_.finding.id == id)

  def claimed(reviewer: Ledger.Reviewer): Vector[Ledger.Entry] =
    open.filter(entry => entry.claimed == Ledger.Claimed.Claimed && entry.finding.reviewer == reviewer)

  def runs: Vector[AgentRun.Id] =
    entries
      .flatMap(entry => entry.run +: entry.closed.map(_.run).toVector)
      .flatMap(Ledger.named)
      .distinct

  def nextId(reviewer: Ledger.Reviewer): Ledger.Finding.Id =
    Ledger.Finding.Id.next(reviewer, entries.map(_.finding.id))

  def absorbed(found: Vector[Ledger.Finding], run: AgentRun.Id, round: Ledger.Round): Ledger.Absorbed =
    @tailrec
    def loop(
        rest: List[Ledger.Finding],
        ledger: Ledger,
        out: Vector[Ledger.Finding],
        seen: Set[Ledger.Finding.Id]
    ): Ledger.Absorbed =
      rest match
        case Nil             => Ledger.Absorbed(ledger, out)
        case finding :: tail =>
          ledger.entries.find(entry =>
            !seen(entry.finding.id) && Ledger.same(one = entry.finding, other = finding)
          ) match
            case Some(entry) =>
              val again = entry.raisedAgain(finding, round)
              loop(tail, ledger.replaced(again), out :+ again.finding, seen + entry.finding.id)
            case None =>
              val numbered = finding.modify(_.id).setTo(ledger.nextId(finding.reviewer))
              loop(
                tail,
                ledger.modify(_.entries).using(_ :+ Ledger.Entry.raised(numbered, run, round)),
                out :+ numbered,
                seen + numbered.id
              )
    loop(found.toList, this, Vector.empty, Set.empty)

  def checked(
      reviewer: Ledger.Reviewer,
      checks: Vector[Ledger.Check],
      run: AgentRun.Id,
      round: Ledger.Round
  ): Ledger =
    @tailrec
    def loop(rest: List[Ledger.Check], ledger: Ledger): Ledger = rest match
      case Nil           => ledger
      case check :: tail =>
        ledger.entry(check.id).filter(entry => entry.open && entry.finding.reviewer == reviewer) match
          case None        => loop(tail, ledger)
          case Some(entry) => loop(tail, ledger.replaced(entry.verified(check, reviewer, run, round)))
    loop(checks.toList, this)

  def mechanicalRechecked(now: Vector[Ledger.Finding], run: AgentRun.Id, round: Ledger.Round): Ledger.Absorbed =
    val gone = open
      .filter(_.finding.reviewer == Ledger.Reviewer.Mechanical)
      .filterNot(entry => now.exists(found => Ledger.same(one = entry.finding, other = found)))
    closedAll(gone, Ledger.Closure.Note("no longer found by the checks"), run, round).absorbed(now, run, round)

  def termCountRechecked(cold: Vector[Ledger.Finding], run: AgentRun.Id, round: Ledger.Round): Ledger =
    if cold.exists(Ledger.termCount) then this
    else
      closedAll(
        open.filter(entry => Ledger.termCount(entry.finding)),
        Ledger.Closure.Note("the cold reader's count is no longer above the threshold"),
        run,
        round
      )

  def learnt(
      texts: Vector[Ledger.Lesson.Text],
      source: Ledger.Lesson.Source,
      run: AgentRun.Id,
      round: Ledger.Round
  ): Ledger =
    @tailrec
    def loop(rest: List[Ledger.Lesson.Text], kept: Vector[Ledger.Lesson]): Vector[Ledger.Lesson] = rest match
      case Nil          => kept
      case text :: tail =>
        if kept.exists(lesson => Ledger.Lesson.Text.alike(one = lesson.text, other = text)) then loop(tail, kept)
        else loop(tail, kept :+ Ledger.Lesson(text = text, source = source, run = run, round = round))
    val fresh = texts.flatMap(Ledger.Lesson.Text.trimmed)
    this.modify(_.lessons).setTo(loop(fresh.toList, lessons).takeRight(Ledger.Lesson.kept))

  def rechecked(recheck: Ledger.Recheck, run: AgentRun.Id, round: Ledger.Round): Ledger =
    checked(recheck.reviewer, recheck.checks, run, round)
      .absorbed(recheck.findings, run, round)
      .ledger
      .learnt(recheck.lessons, Ledger.Lesson.Source.Recheck, run, round)

  def fullPass(pass: Ledger.Pass, run: AgentRun.Id, round: Ledger.Round): Ledger =
    @tailrec
    def checking(rest: List[Ledger.Checked], ledger: Ledger): Ledger = rest match
      case Nil          => ledger
      case done :: tail => checking(tail, ledger.checked(done.reviewer, done.checks, run, round))
    val mechanical = mechanicalRechecked(pass.mechanical, run, round).ledger
    val verified = checking(pass.checks.toList, mechanical)
    val counted = pass.cold.fold(verified)(cold => verified.termCountRechecked(cold, run, round))
    counted.absorbed(pass.findings, run, round).ledger

  def targetedPass(
      mechanical: Vector[Ledger.Finding],
      rechecks: Vector[Ledger.Recheck],
      run: AgentRun.Id,
      round: Ledger.Round
  ): Ledger =
    @tailrec
    def loop(rest: List[Ledger.Recheck], ledger: Ledger): Ledger = rest match
      case Nil             => ledger
      case recheck :: tail => loop(tail, ledger.rechecked(recheck, run, round))
    loop(rechecks.toList, mechanicalRechecked(mechanical, run, round).ledger)

  def fixed(answer: Ledger.Answer, run: AgentRun.Id, round: Ledger.Round): Ledger =
    val claiming = (answer.applied ++ answer.repaired).distinct
    val claimed =
      updated(claiming, (entry, _) => Option.when(entry.open)(entry.modify(_.claimed).setTo(Ledger.Claimed.Claimed)))
    val unanswered = claimed.updated(
      answer.notFixed.map(_.id),
      (entry, _) =>
        answer.notFixed
          .find(_.id == entry.finding.id)
          .filter(_ => entry.open && entry.claimed == Ledger.Claimed.Open)
          .map(declined => entry.unanswered(declined.reason, round))
    )
    val rejected = unanswered.updated(
      answer.rejected.map(_.id),
      (entry, _) =>
        answer.rejected
          .find(_.id == entry.finding.id)
          .filter(_ => entry.open)
          .map(rejection => entry.rejected(rejection, run, round))
    )
    val declined = rejected.updated(
      answer.wontFix.map(_.id),
      (entry, _) =>
        answer.wontFix
          .find(_.id == entry.finding.id)
          .filter(_ => entry.open && entry.finding.severity == Ledger.Severity.Minor)
          .map(declined => entry.declined(declined.reason, run, round))
    )
    val setAside = declined.updated(
      answer.setAside.map(_.id),
      (entry, _) =>
        answer.setAside
          .find(_.id == entry.finding.id)
          .filter(_ => entry.open)
          .map(aside => entry.setAside(aside, run, round))
    )
    setAside.learnt(
      answer.rejected.map(rejection => Ledger.Lesson.Text.rejected(rejection.citekey, rejection.reason)),
      Ledger.Lesson.Source.Rejection,
      run,
      round
    )

  def deferredFinal(after: Ledger, run: AgentRun.Id, regression: Ledger.Finding -> Boolean): Ledger.Deferral =
    val fresh = after.open
      .filter(raised =>
        raised.finding.severity == Ledger.Severity.Major &&
          entry(raised.finding.id).forall(before => before.open && before.finding.severity == Ledger.Severity.Minor)
      )
      .filterNot(entry => regression(entry.finding))
      .map(_.finding.id)
    val ids = fresh.toSet
    Ledger.Deferral(
      after
        .modify(_.entries)
        .using(_.map(entry => if ids(entry.finding.id) then entry.modify(_.deferred).setTo(Some(run)) else entry)),
      fresh
    )

  def notes: Map[Ledger.Finding.Id, Ledger.Entry.Note] =
    open
      .flatMap(entry => entry.notFixed.map(said => entry.finding.id -> Ledger.Entry.Note.of(said, entry.notFixedCount)))
      .toMap

  def stubborn(times: Ledger.Entry.NotFixedCount): Vector[Ledger.Entry] =
    open.filter(entry =>
      entry.finding.pair.isDefined && Ledger.Entry.NotFixedCount.reaches(count = entry.notFixedCount, times = times)
    )

  def backlog(run: AgentRun.Id, limit: Ledger.Backlog.Chars): Option[Ledger.Backlog] =
    Option.when(openMajors.nonEmpty)(Ledger.Backlog.of(slug, openMajors, run, limit))

  private def replaced(entry: Ledger.Entry): Ledger =
    this.modify(_.entries).using(_.map(held => if held.finding.id == entry.finding.id then entry else held))

  private def updated(
      ids: Vector[Ledger.Finding.Id],
      change: (Ledger.Entry, Ledger.Finding.Id) -> Option[Ledger.Entry]
  ): Ledger =
    @tailrec
    def loop(rest: List[Ledger.Finding.Id], ledger: Ledger): Ledger = rest match
      case Nil        => ledger
      case id :: tail =>
        ledger.entry(id).flatMap(change(_, id)) match
          case None          => loop(tail, ledger)
          case Some(changed) => loop(tail, ledger.replaced(changed))
    loop(ids.toList, this)

  private def closedAll(
      gone: Vector[Ledger.Entry],
      note: Ledger.Closure.Note,
      run: AgentRun.Id,
      round: Ledger.Round
  ): Ledger =
    updated(gone.map(_.finding.id), (entry, _) => Some(entry.closedByCode(note, run, round)))

object Ledger:
  type Task = Task.T
  object Task extends Newtype[Int, Pure]

  type Round = Round.T
  object Round extends Newtype[Int, Pure]:
    private[research] def number(round: Round): Int = unwrap(round)
    def zero: Round = carry(0)
    extension (round: Round) def next: Round = carry(unwrap(round) + 1)

  private[review] def named(run: AgentRun.Id): Option[AgentRun.Id] = Option.when(run != AgentRun.Id(""))(run)

  final case class Absorbed(ledger: Ledger, findings: Vector[Finding])

  final case class Deferral(ledger: Ledger, deferred: Vector[Finding.Id])

  final case class Checked(reviewer: Reviewer, checks: Vector[Check])

  final case class Pass(
      mechanical: Vector[Finding],
      checks: Vector[Checked],
      cold: Option[Vector[Finding]],
      findings: Vector[Finding]
  )

  final case class Recheck(
      reviewer: Reviewer,
      checks: Vector[Check],
      findings: Vector[Finding],
      lessons: Vector[Lesson.Text]
  ) derives CanEqual

  final case class Check(id: Finding.Id, fixed: Check.Fixed, quote: Closure.Quote, note: Closure.Note) derives CanEqual

  object Check:
    enum Fixed derives CanEqual:
      case Fixed, Unfixed

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]

  final case class Declined(id: Finding.Id, reason: Reason) derives CanEqual

  final case class Rejection(
      id: Finding.Id,
      reason: Reason,
      citekey: Citekey,
      quote: Closure.Quote,
      ratio: Evidence.Ratio
  ) derives CanEqual

  final case class SetAside(id: Finding.Id, pair: Pair, reason: Reason) derives CanEqual

  final case class Answer(
      applied: Vector[Finding.Id],
      repaired: Vector[Finding.Id],
      notFixed: Vector[Declined],
      rejected: Vector[Rejection],
      wontFix: Vector[Declined],
      setAside: Vector[SetAside]
  )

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

    def by: Closure.By = Closure.By.lift.carried(wire)

  object Reviewer:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

    def read(wire: Wire): Option[Reviewer] = values.find(_.wire == wire)

    def panel: Vector[Reviewer] = Vector(Rules, ColdReader, Skeptic)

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
    object Id extends Newtype[String, Pure]:
      private def prefix(reviewer: Reviewer): String = reviewer match
        case Reviewer.Mechanical => "M"
        case Reviewer.Rules      => "R"
        case Reviewer.ColdReader => "C"
        case Reviewer.Skeptic    => "S"

      private[research] def number(id: Id, reviewer: Reviewer): Int =
        val text = unwrap(id)
        if text.startsWith(prefix(reviewer)) then text.drop(prefix(reviewer).length).toIntOption.getOrElse(0) else 0

      private[review] def next(reviewer: Reviewer, used: Vector[Id]): Id =
        val numbers = used
          .map(unwrap)
          .filter(_.startsWith(prefix(reviewer)))
          .flatMap(_.drop(prefix(reviewer).length).toIntOption)
        carry(s"${prefix(reviewer)}${numbers.maxOption.getOrElse(0) + 1}")

    type Kind = Kind.T
    object Kind extends Newtype[String, Pure]:
      private[review] def text(kind: Kind): String = unwrap(kind)
      def counted(kind: Kind): Kind = carry(Some(unwrap(kind).trim).filter(_.nonEmpty).getOrElse("other"))

    type Line = Line.T
    object Line extends Newtype[String, Pure]:
      def of(finding: Finding): Line =
        val at = Some(Where.text(finding.where).trim).filter(_.nonEmpty).fold("")(place => s" ($place)")
        carry(s"${finding.id} ${finding.severity.wire}$at: ${Issue.text(finding.issue).trim}")

    type Where = Where.T
    object Where extends Newtype[String, Pure]:
      private[review] def text(where: Where): String = unwrap(where)

    type Quote = Quote.T
    object Quote extends Newtype[String, Pure]:
      private[review] def text(quote: Quote): String = unwrap(quote)

    type Issue = Issue.T
    object Issue extends Newtype[String, Pure]:
      private[review] def text(issue: Issue): String = unwrap(issue)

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
      private[review] def text(note: Note): String = unwrap(note)

    type Quote = Quote.T
    object Quote extends Newtype[String, Pure]:
      def pair(pair: Pair): Quote = carry(s"${pair.src}>${pair.dst}")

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
  ) derives CanEqual:
    private[research] def open: Boolean = status == Status.Open

    private[research] def deferredIn(run: AgentRun.Id): Boolean = open && deferred.contains(run)

    private[review] def raisedAgain(found: Finding, round: Round): Entry =
      val same = found.modify(_.id).setTo(finding.id)
      status match
        case Status.Open =>
          val escalated =
            if found.escalated == Escalated.Escalated || finding.escalated == Escalated.Escalated then
              Escalated.Escalated
            else Escalated.Regular
          this.modify(_.finding).setTo(same.modify(_.escalated).setTo(escalated)).modify(_.claimed).setTo(Claimed.Open)
        case Status.Fixed =>
          reopenedWith(same, Some(Entry.NotFixed.raisedAgain(closed.map(_.round), round)))
            .modify(_.reopened)
            .using(Entry.Reopened.more)
        case Status.Rejected =>
          reopenedWith(same.modify(_.escalated).setTo(Escalated.Escalated), closed.map(Entry.NotFixed.rejectedBefore))
        case Status.WontFix | Status.SetAside if found.severity == Severity.Major =>
          reopenedWith(
            same,
            closed.filter(_ => status == Status.SetAside).map(closure => Entry.NotFixed.setAsideBefore(closure.note))
          )
        case Status.WontFix | Status.SetAside => this

    private def reopenedWith(found: Finding, said: Option[Entry.NotFixed]): Entry =
      this
        .modify(_.finding)
        .setTo(found)
        .modify(_.status)
        .setTo(Status.Open)
        .modify(_.claimed)
        .setTo(Claimed.Open)
        .modify(_.notFixed)
        .setTo(said)
        .modify(_.closed)
        .setTo(None)

    private[review] def verified(check: Check, reviewer: Reviewer, run: AgentRun.Id, round: Round): Entry =
      check.fixed match
        case Check.Fixed.Fixed =>
          closedAs(
            Status.Fixed,
            Closure(
              by = reviewer.by,
              round = round,
              run = run,
              note = Some(check.note),
              quote = Some(check.quote),
              citekey = None
            )
          ).modify(_.notFixed).setTo(None)
        case Check.Fixed.Unfixed =>
          this
            .modify(_.claimed)
            .setTo(Claimed.Open)
            .modify(_.notFixed)
            .setTo(Some(Entry.NotFixed.unfixed(check.note)))
            .modify(_.notFixedCount)
            .using(Entry.NotFixedCount.more)

    private[review] def closedByCode(note: Closure.Note, run: AgentRun.Id, round: Round): Entry =
      closedAs(
        Status.Fixed,
        Closure(by = Reviewer.Mechanical.by, round = round, run = run, note = Some(note), quote = None, citekey = None)
      ).modify(_.notFixed).setTo(None)

    private[review] def unanswered(reason: Reason, round: Round): Entry =
      this
        .modify(_.notFixed)
        .setTo(Some(Entry.NotFixed.unanswered(round, reason)))
        .modify(_.notFixedCount)
        .using(Entry.NotFixedCount.more)

    private[review] def rejected(rejection: Rejection, run: AgentRun.Id, round: Round): Entry =
      closedAs(
        Status.Rejected,
        Closure(
          by = Closure.By("fixer"),
          round = round,
          run = run,
          note = Some(Closure.Note.lift.carried(rejection.reason)),
          quote = Some(rejection.quote),
          citekey = Some(rejection.citekey)
        )
      )

    private[review] def declined(reason: Reason, run: AgentRun.Id, round: Round): Entry =
      closedAs(
        Status.WontFix,
        Closure(
          by = Closure.By("fixer"),
          round = round,
          run = run,
          note = Some(Closure.Note.lift.carried(reason)),
          quote = None,
          citekey = None
        )
      )

    private[review] def setAside(aside: SetAside, run: AgentRun.Id, round: Round): Entry =
      closedAs(
        Status.SetAside,
        Closure(
          by = Closure.By("fixer"),
          round = round,
          run = run,
          note = Some(Closure.Note.lift.carried(aside.reason)),
          quote = Some(Closure.Quote.pair(aside.pair)),
          citekey = None
        )
      ).modify(_.finding.pair).setTo(Some(aside.pair))

    private def closedAs(state: Status, closure: Closure): Entry =
      this.modify(_.status).setTo(state).modify(_.claimed).setTo(Claimed.Open).modify(_.closed).setTo(Some(closure))

  object Entry:
    private[review] def raised(finding: Finding, run: AgentRun.Id, round: Round): Entry =
      Entry(
        finding = finding,
        run = run,
        round = round,
        status = Status.Open,
        claimed = Claimed.Open,
        notFixed = None,
        reopened = Reopened(0),
        closed = None,
        notFixedCount = NotFixedCount(0),
        deferred = None
      )

    type NotFixed = NotFixed.T
    object NotFixed extends Newtype[String, Pure]:
      private def most: Int = 300

      private[review] def raisedAgain(fixedIn: Option[Round], round: Round): NotFixed =
        carry(s"fixed in pass ${fixedIn.fold(0)(Round.number)}, raised again in pass ${Round.number(round)}")

      private[review] def rejectedBefore(closure: Closure): NotFixed =
        val cited = closure.citekey.fold("")(citekey => s" ([[$citekey]])")
        carry(s"rejected before$cited: ${closure.note.fold("")(Closure.Note.text)}".take(most))

      private[review] def setAsideBefore(note: Option[Closure.Note]): NotFixed =
        carry(s"set aside before: ${note.fold("")(Closure.Note.text)}".take(most))

      private[review] def unfixed(note: Closure.Note): NotFixed =
        carry(Some(Closure.Note.text(note)).filter(_.nonEmpty).getOrElse("not fixed"))

      private[review] def unanswered(round: Round, reason: Reason): NotFixed =
        carry(s"pass ${Round.number(round)}: $reason".take(most))

      private[review] def text(said: NotFixed): String = unwrap(said)

    type Reopened = Reopened.T
    object Reopened extends Newtype[Int, Pure]:
      private[review] def more(reopened: Reopened): Reopened = carry(unwrap(reopened) + 1)

    type NotFixedCount = NotFixedCount.T
    object NotFixedCount extends Newtype[Int, Pure]:
      private[review] def more(count: NotFixedCount): NotFixedCount = carry(unwrap(count) + 1)
      private[review] def reaches(count: NotFixedCount, times: NotFixedCount): Boolean = unwrap(count) >= unwrap(times)
      private[review] def text(count: NotFixedCount): Option[String] =
        Option.when(unwrap(count) > 1)(s"${unwrap(count)}")

    type Note = Note.T
    object Note extends Newtype[String, Pure]:
      private[review] def of(said: NotFixed, count: NotFixedCount): Note =
        carry(
          s"not fixed yet${NotFixedCount.text(count).fold("")(times => s" ($times times)")} — ${NotFixed.text(said)}"
        )

  final case class Lesson(text: Lesson.Text, source: Lesson.Source, run: AgentRun.Id, round: Round) derives CanEqual

  object Lesson:
    private[review] def kept: Int = 15

    type Text = Text.T
    object Text extends Newtype[String, Pure]:
      private def chars: Int = 200

      private[review] def trimmed(text: Text): Option[Text] =
        Some(unwrap(text).trim.replaceAll("\\s+", " ").take(chars)).filter(_.nonEmpty).map(carry)

      private[review] def alike(one: Text, other: Text): Boolean = compared(unwrap(one)) == compared(unwrap(other))

      private[review] def rejected(citekey: Citekey, reason: Reason): Text = carry(s"[[$citekey]]: $reason")

    enum Source(val wire: Source.Wire) derives CanEqual:
      case Rejection extends Source(Source.Wire("rejection"))
      case Recheck extends Source(Source.Wire("recheck"))

    object Source:
      type Wire = Wire.T
      object Wire extends Newtype[String, Pure]

      def read(wire: Wire): Option[Source] = values.find(_.wire == wire)

  type Backlog = Backlog.T
  object Backlog extends Newtype[String, Pure]:
    type Chars = Chars.T
    object Chars extends Newtype[Int, Pure]:
      private[review] def number(chars: Chars): Int = unwrap(chars)

    private def head(slug: Slug): String = s"review-article [[$slug]]: "

    private[review] def of(slug: Slug, majors: Vector[Entry], run: AgentRun.Id, limit: Chars): Backlog =
      val lines = majors.map { entry =>
        val escalated =
          (if entry.finding.escalated == Escalated.Escalated then " [raised again after a rejection]" else "") +
            (if entry.deferredIn(run) then " [new in the final pass: deferred to the next run]" else "")
        s"${entry.finding.id}${placed(entry.finding.where)}: ${Finding.Issue.text(entry.finding.issue).trim.take(160)}$escalated"
      }
      val opening = head(slug) + s"${majors.size} open ${if majors.size == 1 then "MAJOR" else "MAJORs"} — "
      val closing = s" (agent run ${s"$run".take(8)})"
      val body = lines.mkString("; ")
      val room = max(40, Chars.number(limit) - opening.length - closing.length)
      carry(opening + (if body.length <= room then body else body.take(room - 1) + "…") + closing)

    private[research] def collapsed(slug: Slug, text: Backlog): Boolean =
      val trimmed = unwrap(text).trim
      !legacy(slug, text) &&
      (trimmed.startsWith(head(slug)) || trimmed.startsWith(s"review-article $slug: ")) &&
      "^review-article \\S+: \\d+ open MAJORs?\\b".r.findPrefixOf(trimmed).isDefined

    private[research] def legacy(slug: Slug, text: Backlog): Boolean = unwrap(text).startsWith(head(slug) + "MAJOR ")

    private[review] def placed(where: Finding.Where): String =
      Some(Finding.Where.text(where).trim).filter(_.nonEmpty).fold("")(place => s" (${place.take(60)})")

  private[research] def same(one: Finding, other: Finding): Boolean =
    one.reviewer == other.reviewer && {
      if one.reviewer == Reviewer.Mechanical then mechanicalKey(one) == mechanicalKey(other)
      else if termCount(one) || termCount(other) then termCount(one) && termCount(other)
      else
        val (first, second) = (compared(Finding.Quote.text(one.quote)), compared(Finding.Quote.text(other.quote)))
        val quoted = first.nonEmpty && second.nonEmpty &&
          (first == second || (min(first.length, second.length) >= 20 &&
            (first.contains(second) || second.contains(first))))
        quoted || (compared(Finding.Where.text(one.where)) == compared(Finding.Where.text(other.where)) &&
          similarity(one = Finding.Issue.text(one.issue), other = Finding.Issue.text(other.issue)) >= 0.5)
    }

  private[research] def sameMajor(one: Finding, other: Finding): Boolean =
    val (first, second) = (compared(Finding.Quote.text(one.quote)), compared(Finding.Quote.text(other.quote)))
    (first.nonEmpty && first == second) ||
    (compared(Finding.Where.text(one.where)) == compared(Finding.Where.text(other.where)) &&
      similarity(one = Finding.Issue.text(one.issue), other = Finding.Issue.text(other.issue)) >= 0.5)

  private[research] def termCount(finding: Finding): Boolean =
    finding.reviewer == Reviewer.ColdReader && Finding.Quote.text(finding.quote).trim.isEmpty &&
      compared(Finding.Where.text(finding.where)) == compared("explain-back") &&
      (Finding.Kind.text(finding.kind) == "term-count" ||
        (Finding.Kind.text(finding.kind) == "term" && termsUndefined.matches(Finding.Issue.text(finding.issue).trim)))

  private def termsUndefined = "^(\\d+) terms ((?:are )?undefined\\b.*)$".r

  private def mechanicalKey(finding: Finding): (String, String, String, String) =
    (
      Finding.Kind.text(finding.kind),
      compared(Finding.Where.text(finding.where)),
      compared(Finding.Issue.text(finding.issue).takeWhile(_ != ':')),
      compared(Finding.Quote.text(finding.quote))
    )

  private def ligatures: Vector[(String, String)] =
    Vector(
      "ﬀ" -> "ff",
      "ﬁ" -> "fi",
      "ﬂ" -> "fl",
      "ﬃ" -> "ffi",
      "ﬄ" -> "ffl",
      "ﬅ" -> "st",
      "ﬆ" -> "st",
      "æ" -> "ae",
      "œ" -> "oe"
    )

  private[review] def compared(text: String): String =
    @tailrec
    def unligatured(rest: List[(String, String)], done: String): String = rest match
      case Nil                => done
      case (from, to) :: tail => unligatured(tail, done.replace(from, to))
    unligatured(ligatures.toList, Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT))
      .replace("­", "")
      .replaceAll("[‘’‚‛′`]", "'")
      .replaceAll("[“”„‟″«»]", "\"")
      .replaceAll("[‐‑‒–—―−]", "-")
      .replaceAll("(\\w)-[ \\t]*\\r?\\n[ \\t]*(\\w)", "$1$2")
      .replaceAll("[*_#>|]", " ")
      .replaceAll("\\s+", " ")
      .trim

  private def words(text: String): Set[String] =
    compared(text).split("[^\\p{L}\\p{N}]+").filter(_.length > 2).toSet

  private def similarity(one: String, other: String): Double =
    val (first, second) = (words(one), words(other))
    if first.isEmpty && second.isEmpty then 0.0 else first.intersect(second).size.toDouble / first.union(second).size

  enum Problem extends KernelProblem derives CanEqual:
    case Unreadable(slug: Slug)

    def outcome: Outcome = this match
      case Unreadable(_) => Outcome.Fault

  private[review] trait Repository:
    def ledgers(slugs: Set[Slug])(using ReadTx): Either[Problems, Map[Slug, Ledger]]
    def put(ledger: Ledger, creator: Creator)(using WriteTx): Either[Problems, Unit]
