package com.histmersion.domain.research.articles.review

import com.histmersion.domain.automation.subjects.{AgentRun, Approval, Goal, Item}
import com.histmersion.domain.research.articles.Slug
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class Review(
    slug: Slug,
    badge: Review.Badge,
    item: Option[Item],
    rounds: Vector[Review.Round],
    goals: Vector[Goal],
    approvals: Vector[Approval]
) derives CanEqual

object Review:
  def manager: Item.Manager = Item.Manager("review")
  def kind: Item.Kind = Item.Kind("article-review")

  enum Waiting(val kind: Approval.Kind) derives CanEqual:
    case Filter extends Waiting(Approval.Kind("article-filter"))
    case Publish extends Waiting(Approval.Kind("article-publish"))

  object Waiting:
    def kinds: Set[Approval.Kind] = values.map(_.kind).toSet

  enum State(val wire: State.Wire) derives CanEqual:
    case Unreviewed extends State(State.Wire("unreviewed"))
    case Queued extends State(State.Wire("queued"))
    case InReview extends State(State.Wire("in-review"))
    case Passed extends State(State.Wire("passed"))
    case MajorsOpen extends State(State.Wire("majors-open"))
    case Stopped extends State(State.Wire("stopped"))

  object State:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[review] def of(size: Int): Count = carry(size)
    private[review] def number(count: Count): Int = unwrap(count)

  final case class Counts(openMajors: Count, openMinors: Count, findings: Count, runs: Count) derives CanEqual

  object Counts:
    def none: Counts = Counts(openMajors = Count(0), openMinors = Count(0), findings = Count(0), runs = Count(0))

    def of(ledger: Ledger): Counts =
      val open = ledger.open
      Counts(
        openMajors = Count.of(open.count(_.finding.severity == Ledger.Severity.Major)),
        openMinors = Count.of(open.count(_.finding.severity == Ledger.Severity.Minor)),
        findings = Count.of(ledger.entries.size),
        runs = Count.of(ledger.runs.size)
      )

  final case class Facts(
      item: Option[Item],
      ledger: Option[Counts],
      round: Option[AgentRun.Round],
      waiting: Vector[Approval]
  ) derives CanEqual

  final case class Badge(
      state: State,
      label: Badge.Label,
      detail: Badge.Detail,
      counts: Counts,
      round: Option[AgentRun.Round]
  ) derives CanEqual

  object Badge:
    type Label = Label.T
    object Label extends Newtype[String, Pure]:
      private[review] def written(text: String): Label = carry(text)

    type Detail = Detail.T
    object Detail extends Newtype[String, Pure]:
      private[review] def written(text: String): Detail = carry(text)

    def of(facts: Facts): Badge = Wording(facts).badge

  type RunNumber = RunNumber.T
  object RunNumber extends Newtype[Int, Pure]:
    private[review] def of(number: Int): RunNumber = carry(number)
    def unknown: RunNumber = RunNumber(0)

  final case class Finding(entry: Ledger.Entry, closedIn: Option[RunNumber]) derives CanEqual

  final case class Round(
      run: AgentRun.Id,
      number: RunNumber,
      round: Ledger.Round,
      started: Option[AgentRun.Start],
      findings: Vector[Finding]
  ) derives CanEqual

  def order(ledger: Ledger, starts: Map[AgentRun.Id, AgentRun.Start]): Vector[AgentRun.Id] =
    ledger.runs.zipWithIndex
      .sortBy((run, index) => (starts.get(run), index))
      .map((run, _) => run)

  def history(ledger: Ledger, starts: Map[AgentRun.Id, AgentRun.Start]): Vector[Round] =
    val numbered = order(ledger, starts).zipWithIndex.map((run, index) => run -> (index + 1)).toMap
    def closedIn(entry: Ledger.Entry): Option[RunNumber] =
      entry.closed.flatMap(closure => numbered.get(closure.run)).map(RunNumber.of)
    ledger.entries
      .map(entry => (entry.run, entry.round))
      .distinct
      .sortBy((run, round) => (numbered.getOrElse(run, Int.MaxValue), round))
      .map { (run, round) =>
        Round(
          run = run,
          number = numbered.get(run).fold(RunNumber.unknown)(RunNumber.of),
          round = round,
          started = starts.get(run),
          findings = ledger.entries
            .filter(entry => entry.run == run && entry.round == round)
            .map(entry => Finding(entry, closedIn(entry)))
        )
      }

  final private case class Wording(facts: Facts):
    private val item = facts.item.filter(_.status != Item.Status.Cancelled)
    private val counts = facts.ledger.getOrElse(Counts.none)
    private val majors = Count.number(counts.openMajors)
    private val minors = Count.number(counts.openMinors)
    private val findings = Count.number(counts.findings)
    private val runs = Count.number(counts.runs)

    def badge: Badge =
      val (state, label, detail) = stated
      val waiting =
        if facts.waiting.isEmpty then ""
        else
          " Waiting for a person: " +
            facts.waiting.map(approval => s"approval #${approval.id} (${approval.kind})").mkString(", ") + "."
      Badge(
        state = state,
        label = Badge.Label.written(label),
        detail = Badge.Detail.written(detail + waiting),
        counts = counts,
        round = facts.round.filter(_ => state == State.InReview)
      )

    private def stated: (State, String, String) = item.map(_.status) match
      case Some(Item.Status.Active) =>
        (
          State.InReview,
          facts.round.fold("in review")(round => s"in review · round $round"),
          s"In review: the review panel is working on it now${facts.round.fold("")(round =>
              s" (round $round of this run)"
            )}.$soFar"
        )
      case Some(Item.Status.Pending | Item.Status.Held) =>
        val again = item
          .filter(found => attempts(found) > 0)
          .fold(" The review manager starts the panel when a run slot is free.")(found =>
            s" Run ${found.attempts} ended without converging${suffix(found.outcome, Lead.Open)}"
          )
        (State.Queued, "queued", s"Queued for review.$again$soFar")
      case Some(Item.Status.Stopped | Item.Status.Failed) =>
        val how = if item.exists(_.status == Item.Status.Failed) then "failed" else "stopped"
        val attempted = item.map(attempts).getOrElse(0)
        (
          State.Stopped,
          s"review $how",
          s"Review $how after ${counted(attempted.max(runs), "run")}${suffix(outcome, Lead.Open)} $majorsLine A person decides what happens next."
        )
      case Some(Item.Status.Done) | Some(Item.Status.Cancelled) | None if item.isEmpty && findings == 0 =>
        (
          State.Unreviewed,
          "not reviewed",
          "Not reviewed yet: no review of this article is recorded and none is queued."
        )
      case Some(Item.Status.Done) | Some(Item.Status.Cancelled) | None if majors > 0 =>
        (
          State.MajorsOpen,
          s"${counted(majors, "major")} open",
          s"Reviewed: $majorsLine Found over ${counted(runs, "run")}${suffix(outcome, Lead.Open)}"
        )
      case Some(Item.Status.Done) | Some(Item.Status.Cancelled) | None =>
        val open = if minors > 0 then s" ${counted(minors, "minor finding")} still open." else ""
        val total =
          if findings > 0 then s" ${counted(findings, "finding")} raised over ${counted(runs, "run")}." else ""
        (
          State.Passed,
          "passed",
          s"Reviewed: passed — no MAJOR finding is open.$open$total${suffix(outcome, Lead.Manager)}"
        )

    private def outcome: Option[Item.Outcome] = item.flatMap(_.outcome)

    private def attempts(found: Item): Int = Count.number(Count.lift.carried(found.attempts))

    private def soFar: String =
      if findings == 0 then "" else s" Open so far: $majors MAJOR, $minors minor."

    private def majorsLine: String =
      s"${counted(majors, "MAJOR finding")} ${if majors == 1 then "is" else "are"} still open."

    private def suffix(outcome: Option[Item.Outcome], lead: Lead): String =
      outcome.flatMap(Item.Outcome.stated) match
        case Some(said) =>
          lead match
            case Lead.Open    => s": $said."
            case Lead.Manager => s" Review manager: $said."
        case None =>
          lead match
            case Lead.Open    => "."
            case Lead.Manager => ""

    private def counted(count: Int, word: String): String = if count == 1 then s"1 $word" else s"$count ${word}s"

  private enum Lead derives CanEqual:
    case Open, Manager
