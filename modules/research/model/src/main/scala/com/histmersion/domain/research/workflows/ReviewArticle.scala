package com.histmersion
package domain.research.workflows

import domain.automation.agents.{AgentDefinition, AgentRole, Checkpoint, RunProgram, RunService, RunSteps}
import domain.automation.approvals.ApprovalService
import domain.automation.models.{ModelStep, ToolLoop}
import domain.automation.subjects.AgentRun
import domain.automation.workflows.WorkflowDefinition
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.citations.Cited
import domain.library.sources.Source
import domain.research.articles.{Article, Coverage, Critique, Draft, Slug}
import domain.research.articles.review.Ledger
import kernel.Newtype
import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

import scala.annotation.tailrec
import scala.caps.SharedCapability
import scala.math.{max, min}

final class ReviewArticle(
    owner: ReviewArticle.Owner,
    panel: ReviewArticle.Panel,
    fixer: ReviewArticle.Fixer,
    codecs: ReviewArticle.Codecs
) extends RunProgram:
  import ReviewArticle.*

  def pipeline: RunJobs.Pipeline = RunJobs.Pipeline.lift.carried(definition.id)
  def version: RunJobs.Version = RunJobs.Version.lift.carried(definition.version)

  def run(record: RunService.Record, steps: RunSteps, models: RunProgram.Models^)(using
      Creator
  ): Either[RunSteps.Halt, Unit] =
    val settings = owner.settings
    for
      options <- owner.options(record).left.map(RunSteps.Halt.Fail(_))
      live = Loop.of(options, settings)
      started <- steps.code(Step.ledger, codecs.started)(_ =>
        owner.ledger(record).map(ledger => Started(ledger, Some(live)))
      )
      shape = started.loop.getOrElse(live)
      first <- full(
        record,
        steps,
        models,
        shape,
        Ledger.Round.zero.next,
        Carry(
          started.ledger,
          Totals(applied = Counted.none, rejected = Counted.none, fixed = Fixing.Reviews),
          Vector.empty
        ),
        None,
        Confirming.Reviewing,
        None
      )
      end <- loop(
        record,
        steps,
        models,
        shape,
        round = Ledger.Round.zero.next,
        fixing = options.fixing,
        state = first,
        start = first.snapshot
      )
      _ <- steps.code(Step.record, codecs.record)(writes => owner.record(record, end, writes, steps.observations))
    yield ()

  private def loop(
      record: RunService.Record,
      steps: RunSteps,
      models: RunProgram.Models^,
      shape: Loop,
      round: Ledger.Round,
      fixing: Fixing,
      state: State,
      start: Snapshot
  )(using Creator): Either[RunSteps.Halt, End] =
    if done(state.merged, round = round, rounds = shape.rounds, fixing = fixing) then
      finish(record, steps, models, shape, round, state, start)
    else if state.snapshot.truncated == Snapshot.Truncated.Truncated then
      owner
        .warn(steps.observations, truncated)
        .left
        .map(RunSteps.Halt.Fail(_))
        .flatMap(_ => finish(record, steps, models, shape, round, state, start))
    else
      val carry = state.carry
      val run = owner.run(record)
      for
        fixed <- fixer.fix(record, round, state.snapshot, state.merged, carry.ledger, models)
        after = carry.ledger.fixed(fixed.answer, run, round)
        patched <- steps.code(Step.patch(round), codecs.patched) { writes =>
          owner.patch(record, state.snapshot, fixed, writes, steps.observations).flatMap { patched =>
            patched.conflict match
              case Patched.Conflict.Conflict => Right(patched)
              case Patched.Conflict.Clean    => owner.persist(record, after, writes).map(_ => patched)
          }
        }
        conflicted = patched.conflict == Patched.Conflict.Conflict
        moved = Carry(
          if conflicted then carry.ledger else after,
          Totals(
            applied = Counted.plus(carry.totals.applied, fixed.applied.size),
            rejected = Counted.plus(carry.totals.rejected, fixed.rejected.size),
            fixed = Fixing.Fixes
          ),
          if conflicted then carry.reasons else carry.reasons ++ Counted.asides(fixed)
        )
        unwritten = Option.when(!conflicted && record.row.dry == RunJobs.Dry.Yes)(fixed.body)
        next <-
          if conflicted then full(record, steps, models, shape, round.next, moved, None, Confirming.Reviewing, None)
          else targeted(record, steps, models, round.next, state.snapshot, moved, unwritten)
        end <- loop(
          record,
          steps,
          models,
          shape,
          round = round.next,
          fixing = fixing,
          state = next,
          start = if conflicted then next.snapshot else start
        )
      yield end

  private def finish(
      record: RunService.Record,
      steps: RunSteps,
      models: RunProgram.Models^,
      shape: Loop,
      round: Ledger.Round,
      state: State,
      start: Snapshot
  )(using Creator): Either[RunSteps.Halt, End] =
    if !confirms(state.pass, state.merged, shape.finalPanel) then Right(ended(state, round, Confirming.Reviewing))
    else
      full(record, steps, models, shape, round.next, state.carry, state.unwritten, Confirming.Confirming, Some(start))
        .map(confirmed => ended(confirmed, round.next, Confirming.Confirming))

  private def ended(state: State, round: Ledger.Round, confirming: Confirming): End =
    End(
      merged = state.merged,
      snapshot = state.snapshot,
      ledger = state.carry.ledger,
      totals = state.carry.totals,
      unwritten = state.unwritten,
      reasons = state.carry.reasons,
      round = round,
      confirming = confirming
    )

  private def full(
      record: RunService.Record,
      steps: RunSteps,
      models: RunProgram.Models^,
      shape: Loop,
      round: Ledger.Round,
      carry: Carry,
      unwritten: Option[Article.Body],
      confirming: Confirming,
      start: Option[Snapshot]
  )(using Creator): Either[RunSteps.Halt, State] =
    val run = owner.run(record)
    for
      snapshot <- steps.code(Step.snapshot(round), codecs.snapshot)(_ =>
        owner.snapshot(record, unwritten, Counted.counted(record, carry.reasons))
      )
      mechanical <- steps.code(Step.mechanical(round), codecs.mechanical)(_ =>
        owner.mechanical(record, snapshot, None, steps.observations)
      )
      reports <- panel.full(record, round, snapshot, carry.ledger, confirming, steps, models)
      asides = reports
        .filter(_.reviewer == Ledger.Reviewer.Skeptic)
        .flatMap(_.notMaterial)
        .map(_.modify(_.by).setTo(Some(skeptic(run))))
      ledger <- steps.code(Step.ledger(round), codecs.ledger) { writes =>
        for
          _ <- owner.reasons(record, snapshot.slug, asides, writes, steps.observations)
          absorbed = carry.ledger.fullPass(
            ReviewPanel.pass(mechanical, reports, carry.ledger, snapshot.critiques),
            run,
            round
          )
          settled = start.fold(absorbed) { first =>
            val edited = Edited.of(before = first.body, after = snapshot.body, margin = Edited.Margin(1)).text
            val minRatio = shape.minRatio
            carry.ledger
              .deferredFinal(
                absorbed,
                run,
                finding =>
                  ReviewPanel.regression(
                    finding,
                    start = first.critiques,
                    now = snapshot.critiques,
                    edited = edited,
                    minRatio = minRatio
                  )
              )
              .ledger
          }
          written <- owner.persist(record, settled, writes)
        yield written
      }
      cold = reports.find(_.reviewer == Ledger.Reviewer.ColdReader)
      merged <- steps.code(Step.merge(round), codecs.merged)(_ =>
        Right(
          Merged.of(
            ledger,
            round,
            Merged.Panel(
              explainBack = cold.flatMap(_.explainBack),
              emptySlots = cold.toVector.flatMap(_.emptySlots),
              proposals = reports.flatMap(_.proposals).distinct
            ),
            Some(run)
          )
        )
      )
      _ <- steps
        .code(Step.proposals(round), codecs.proposals)(writes =>
          owner.propose(record, merged, writes, steps.observations)
        )
        .map(_ => ())
    yield State(
      merged,
      snapshot,
      carry.modify(_.ledger).setTo(ledger).modify(_.reasons).using(_ ++ asides),
      unwritten,
      Pass.Full
    )

  private def targeted(
      record: RunService.Record,
      steps: RunSteps,
      models: RunProgram.Models^,
      round: Ledger.Round,
      previous: Snapshot,
      carry: Carry,
      unwritten: Option[Article.Body]
  )(using Creator): Either[RunSteps.Halt, State] =
    val run = owner.run(record)
    for
      snapshot <- steps.code(Step.snapshot(round), codecs.snapshot)(_ =>
        owner.snapshot(record, unwritten, Counted.counted(record, carry.reasons))
      )
      mechanical <- steps.code(Step.mechanical(round), codecs.mechanical)(_ =>
        owner.mechanical(record, snapshot, Some(previous.body), steps.observations)
      )
      edited = Edited.of(before = previous.body, after = snapshot.body, margin = Edited.Margin(1))
      rechecks <- panel.recheck(record, round, snapshot, carry.ledger, edited, steps, models)
      ledger <- steps.code(Step.ledger(round), codecs.ledger)(writes =>
        owner.persist(
          record,
          carry.ledger.targetedPass(
            mechanical,
            ReviewPanel.targeted(rechecks, carry.ledger, snapshot.critiques),
            run,
            round
          ),
          writes
        )
      )
      merged <- steps.code(Step.merge(round), codecs.merged)(_ =>
        Right(Merged.of(ledger, round, Merged.Panel.none, Some(run)))
      )
    yield State(merged, snapshot, carry.modify(_.ledger).setTo(ledger), unwritten, Pass.Targeted)

object ReviewArticle:
  private object Counted extends Newtype[Int, Pure]:
    private[ReviewArticle] def none: ReviewPanel.Count = ReviewPanel.Count.lift.carried(carry(0))
    private[ReviewArticle] def plus(count: ReviewPanel.Count, more: Int): ReviewPanel.Count =
      ReviewPanel.Count.lift.carried(carry(ReviewPanel.Count.number(count) + more))
    private[ReviewArticle] def counted(record: RunService.Record, reasons: Vector[Aside]): Vector[Aside] =
      if record.row.dry == RunJobs.Dry.Yes then reasons else Vector.empty
    private[ReviewArticle] def asides(fix: Fix): Vector[Aside] =
      fix.setAside.map(aside => Aside(aside.pair, Article.Rationale.lift.carried(aside.reason), None)) ++ fix.pairsAside

  type Step = Step.T
  object Step extends Newtype[String, Pure]:
    def ledger: Checkpoint.Name = Checkpoint.Name("ledger")
    def record: Checkpoint.Name = Checkpoint.Name("record")
    def snapshot(round: Ledger.Round): Checkpoint.Name = numbered("snapshot", round)
    def mechanical(round: Ledger.Round): Checkpoint.Name = numbered("mechanical", round)
    def panel(reviewer: Ledger.Reviewer, round: Ledger.Round): Checkpoint.Name = numbered(spelled(reviewer), round)
    def ledger(round: Ledger.Round): Checkpoint.Name = numbered("ledger", round)
    def merge(round: Ledger.Round): Checkpoint.Name = numbered("merge", round)
    def proposals(round: Ledger.Round): Checkpoint.Name = numbered("proposals", round)
    def fixer(round: Ledger.Round): Checkpoint.Name = numbered("fixer", round)
    def patch(round: Ledger.Round): Checkpoint.Name = numbered("patch", round)
    def recheck(reviewer: Ledger.Reviewer, round: Ledger.Round): Checkpoint.Name =
      numbered(s"${spelled(reviewer)}-check", round)

    private def spelled(reviewer: Ledger.Reviewer): String = reviewer match
      case Ledger.Reviewer.Mechanical => "mechanical"
      case Ledger.Reviewer.Rules      => "rules"
      case Ledger.Reviewer.ColdReader => "cold-reader"
      case Ledger.Reviewer.Skeptic    => "skeptic"

    private def numbered(stem: String, round: Ledger.Round): Checkpoint.Name =
      Checkpoint.Name.lift.carried(carry(s"$stem-${Ledger.Round.number(round)}"))

  enum Verdict derives CanEqual:
    case Pass, Minor, Major

  object Verdict:
    def of(findings: Vector[Ledger.Finding]): Verdict =
      if findings.exists(_.severity == Ledger.Severity.Major) then Major
      else if findings.nonEmpty then Minor
      else Pass

  final case class Snapshot(
      slug: Slug,
      title: Article.Title,
      kind: Article.Kind.Word,
      body: Article.Body,
      updatedAt: Option[Article.Time],
      truncated: Snapshot.Truncated,
      coverage: Option[Snapshot.Filtered],
      cited: Vector[Snapshot.Reference],
      critiques: Vector[Critique]
  ) derives CanEqual

  object Snapshot:
    enum Truncated derives CanEqual:
      case Truncated, Whole

    final case class Reference(
        citekey: Citekey,
        title: Option[Source.Title],
        year: Option[Year],
        status: Option[Source.Status],
        authors: Vector[Source.Author],
        doi: Option[Source.Doi]
    ) derives CanEqual

    final case class Unused(source: Reference, reason: Option[Article.Rationale]) derives CanEqual

    type Line = Line.T
    object Line extends Newtype[String, Pure]

    final case class Filtered(
        filter: Article.Filter,
        line: Line,
        total: Coverage.Count,
        checked: Coverage.Count,
        cited: Vector[Reference],
        notUsed: Vector[Unused],
        citedOutside: Vector[Citekey],
        statuses: Vector[Coverage.Tally],
        edges: Vector[Cited.Graph.Link],
        searches: Vector[Coverage.Search],
        reasons: Vector[Coverage.Reason],
        drift: Vector[Coverage.Drift],
        leads: Vector[Lead],
        critiques: Vector[Critique]
    ) derives CanEqual:
      def unplaced: Vector[Article.Target] = drift.filter(_.kind == Coverage.Drift.Kind.Unplaced).flatMap(_.targets)

    final case class Lead(
        event: Lead.Event,
        label: Lead.Label,
        kind: Lead.Kind,
        years: Lead.Years,
        size: Option[Lead.Size],
        near: Lead.Near,
        provider: Lead.Provider
    ) derives CanEqual

    object Lead:
      type Event = Event.T
      object Event extends Newtype[String, Pure]
      type Label = Label.T
      object Label extends Newtype[String, Pure]
      type Kind = Kind.T
      object Kind extends Newtype[String, Pure]
      type Years = Years.T
      object Years extends Newtype[String, Pure]
      type Size = Size.T
      object Size extends Newtype[String, Pure]
      type Near = Near.T
      object Near extends Newtype[Int, Pure]
      type Provider = Provider.T
      object Provider extends Newtype[String, Pure]

  type Slot = Slot.T
  object Slot extends Newtype[String, Pure]

  type ExplainBack = ExplainBack.T
  object ExplainBack extends Newtype[String, Pure]

  final case class SpotCheck(
      citekey: Citekey,
      claim: SpotCheck.Claim,
      verdict: SpotCheck.Verdict,
      recordQuote: Ledger.Evidence.Quote,
      ratio: Ledger.Evidence.Ratio,
      tool: SpotCheck.Tool
  ) derives CanEqual

  object SpotCheck:
    type Claim = Claim.T
    object Claim extends Newtype[String, Pure]
    type Verdict = Verdict.T
    object Verdict extends Newtype[String, Pure]
    type Tool = Tool.T
    object Tool extends Newtype[String, Pure]

  final case class Aside(pair: Ledger.Pair, reason: Article.Rationale, by: Option[Critique.Setter]) derives CanEqual

  final case class Report(
      reviewer: Ledger.Reviewer,
      verdict: Verdict,
      findings: Vector[Ledger.Finding],
      explainBack: Option[ExplainBack],
      emptySlots: Vector[Slot],
      proposals: Vector[ApprovalService.SourceProposal],
      checks: Vector[Ledger.Check],
      spotChecks: Vector[SpotCheck],
      notMaterial: Vector[Aside]
  ) derives CanEqual

  final case class Merged(
      round: Ledger.Round,
      verdict: Verdict,
      findings: Vector[Ledger.Finding],
      explainBack: Option[ExplainBack],
      emptySlots: Vector[Slot],
      proposals: Vector[ApprovalService.SourceProposal],
      deferred: Vector[Ledger.Finding.Id]
  ) derives CanEqual:
    def majors: Vector[Ledger.Finding] =
      findings.filter(finding => finding.severity == Ledger.Severity.Major && !deferred.contains(finding.id))

    def escalated: Vector[Ledger.Finding] = findings.filter(_.escalated == Ledger.Escalated.Escalated)

  object Merged:
    final case class Panel(
        explainBack: Option[ExplainBack],
        emptySlots: Vector[Slot],
        proposals: Vector[ApprovalService.SourceProposal]
    )

    object Panel:
      def none: Panel = Panel(explainBack = None, emptySlots = Vector.empty, proposals = Vector.empty)

    def of(ledger: Ledger, round: Ledger.Round, panel: Panel, run: Option[AgentRun.Id]): Merged =
      val findings = ledger.open
        .map(_.finding)
        .sortBy(finding => (finding.reviewer.ordinal, Ledger.Finding.Id.number(finding.id, finding.reviewer)))
      val deferred = run.toVector.flatMap(current =>
        ledger.open
          .filter(entry => entry.finding.severity == Ledger.Severity.Major && entry.deferredIn(current))
          .map(_.finding.id)
      )
      val counted = findings.map(finding =>
        if deferred.contains(finding.id) then finding.modify(_.severity).setTo(Ledger.Severity.Minor) else finding
      )
      Merged(
        round = round,
        verdict = Verdict.of(counted),
        findings = findings,
        explainBack = panel.explainBack,
        emptySlots = panel.emptySlots,
        proposals = panel.proposals,
        deferred = deferred
      )

  final case class Fix(
      body: Article.Body,
      edits: Vector[Fix.Edit],
      applied: Vector[Ledger.Finding.Id],
      rejected: Vector[Ledger.Rejection],
      unverified: Vector[Ledger.Finding.Id],
      unresolvedMoved: Vector[Fix.Moved],
      notes: Fix.Notes,
      wordsBefore: Draft.Words,
      wordsAfter: Draft.Words,
      reasons: Vector[Fix.Reason],
      wontFix: Vector[Ledger.Declined],
      setAside: Vector[Ledger.SetAside],
      repaired: Vector[Ledger.Finding.Id],
      repairs: Vector[Fix.Repair],
      notFixed: Vector[Ledger.Declined],
      pairsAside: Vector[Aside]
  ) derives CanEqual:
    def answer: Ledger.Answer =
      Ledger.Answer(
        applied = applied,
        repaired = repaired,
        notFixed = notFixed,
        rejected = rejected,
        wontFix = wontFix,
        setAside = setAside
      )

  object Fix:
    final case class Edit(
        index: Draft.Index,
        op: Draft.Op,
        anchor: Draft.Anchor,
        text: Draft.Passage,
        skipped: Option[Skipped]
    ) derives CanEqual

    type Skipped = Skipped.T
    object Skipped extends Newtype[String, Pure]

    type Moved = Moved.T
    object Moved extends Newtype[String, Pure]

    type Notes = Notes.T
    object Notes extends Newtype[String, Pure]

    type Repair = Repair.T
    object Repair extends Newtype[String, Pure]

    final case class Reason(citekey: Citekey, text: Article.Rationale) derives CanEqual

  final case class Patched(written: Patched.Written, previous: Option[Article.Version.Id], conflict: Patched.Conflict)
      derives CanEqual

  object Patched:
    enum Written derives CanEqual:
      case Written, Unwritten

    enum Conflict derives CanEqual:
      case Conflict, Clean

  type Line = Line.T
  object Line extends Newtype[String, Pure]

  final case class Edited(passages: Vector[Edited.Passage], removed: Vector[Edited.Paragraph]) derives CanEqual:
    def text: Article.Body = Edited.Paragraph.joined(passages.map(_.text))

  object Edited:
    type Heading = Heading.T
    object Heading extends Newtype[String, Pure]

    type Margin = Margin.T
    object Margin extends Newtype[Int, Pure]:
      private[Edited] def number(margin: Margin): Int = max(0, unwrap(margin))

    final case class Passage(heading: Option[Heading], text: Paragraph) derives CanEqual

    type Paragraph = Paragraph.T
    object Paragraph extends Newtype[String, Pure]:
      private def headingLine = "^#{1,6}\\s+(.+?)\\s*#*\\s*$".r

      private[Edited] def of(body: Article.Body): Vector[Paragraph] =
        unwrap(lift.carried(body))
          .replace("\r\n", "\n")
          .split("\n[ \t]*\n")
          .map(_.trim)
          .filter(_.nonEmpty)
          .toVector
          .map(carry)

      private[Edited] def key(paragraph: Paragraph): String = unwrap(paragraph).replaceAll("\\s+", " ")

      private[Edited] def heading(paragraph: Paragraph): Option[Heading] =
        unwrap(paragraph).linesIterator
          .nextOption()
          .collect { case headingLine(title) => Option(title) }
          .flatten
          .map(title => Heading.lift.carried(carry(title.trim)))

      private[Edited] def run(paragraphs: Vector[Paragraph]): Paragraph = carry(paragraphs.map(unwrap).mkString("\n\n"))

      private[ReviewArticle] def joined(paragraphs: Vector[Paragraph]): Article.Body =
        Article.Body.lift.carried(carry(paragraphs.map(unwrap).mkString("\n\n")))

    def of(before: Article.Body, after: Article.Body, margin: Margin): Edited =
      val old = Paragraph.of(before)
      val now = Paragraph.of(after)
      val (oldKeys, newKeys) = (old.map(Paragraph.key), now.map(Paragraph.key))
      def row(i: Int, below: Vector[Int]): Vector[Int] =
        @tailrec
        def fill(j: Int, right: List[Int]): Vector[Int] =
          if j < 0 then right.toVector
          else
            val longest =
              if oldKeys(i) == newKeys(j) then below(j + 1) + 1 else max(below(j), right.headOption.getOrElse(0))
            fill(j - 1, longest :: right)
        fill(now.size - 1, List(0))
      @tailrec
      def rows(i: Int, done: List[Vector[Int]]): Vector[Vector[Int]] =
        if i < 0 then done.toVector
        else rows(i - 1, row(i, done.headOption.getOrElse(Vector.fill(now.size + 1)(0))) :: done)
      val table = rows(old.size - 1, List(Vector.fill(now.size + 1)(0)))
      @tailrec
      def walk(i: Int, j: Int, keptOld: Set[Int], keptNew: Set[Int]): (Set[Int], Set[Int]) =
        if i >= old.size || j >= now.size then (keptOld, keptNew)
        else if oldKeys(i) == newKeys(j) then walk(i = i + 1, j = j + 1, keptOld = keptOld + i, keptNew = keptNew + j)
        else if table(i + 1)(j) >= table(i)(j + 1) then walk(i = i + 1, j = j, keptOld = keptOld, keptNew = keptNew)
        else walk(i = i, j = j + 1, keptOld = keptOld, keptNew = keptNew)
      val (keptOld, keptNew) = walk(i = 0, j = 0, keptOld = Set.empty, keptNew = Set.empty)
      val wide = Margin.number(margin)
      val shown = now.indices
        .filterNot(keptNew)
        .flatMap(index => (index - wide) to (index + wide))
        .filter(now.indices.contains)
        .distinct
        .sorted
        .toVector
      @tailrec
      def runs(rest: List[Int], current: Vector[Int], done: Vector[Vector[Int]]): Vector[Vector[Int]] = rest match
        case Nil => if current.isEmpty then done else done :+ current
        case index :: tail if current.lastOption.contains(index - 1) => runs(tail, current :+ index, done)
        case index :: tail                                           =>
          runs(tail, Vector(index), if current.isEmpty then done else done :+ current)
      def headingOf(index: Int): Option[Heading] =
        (index to 0 by -1).iterator.flatMap(at => Paragraph.heading(now(at))).nextOption()
      Edited(
        passages = runs(shown.toList, Vector.empty, Vector.empty).flatMap(indices =>
          indices.headOption.map(first => Passage(headingOf(first), Paragraph.run(indices.map(now))))
        ),
        removed = old.indices.filterNot(keptOld).toVector.map(old)
      )

  enum FinalPanel derives CanEqual:
    case Clear, Always, Never

  final case class Settings(
      maxRounds: ReviewPanel.Count,
      roundsCap: ReviewPanel.Count,
      articleChars: ReviewPanel.Count,
      fixerMaxTokens: ToolLoop.MaxTokens,
      fixerTurnsPerFinding: ReviewPanel.Count,
      fixerTurnsCap: ReviewPanel.Count,
      recheckTurns: ReviewPanel.Count,
      spotChecks: ReviewPanel.Count,
      ledgerClosedLines: ReviewPanel.Count,
      finalPanel: FinalPanel,
      critiquePairs: ReviewPanel.Count,
      critiqueReasoned: ReviewPanel.Count,
      minRatio: ReviewPanel.MinRatio,
      reasonChars: ReviewPanel.Count,
      backlogChars: Ledger.Backlog.Chars,
      steps: ModelStep.Limits,
      limit: Duration
  )

  enum Confirming derives CanEqual:
    case Reviewing, Confirming

  final case class Loop(rounds: Ledger.Round, finalPanel: FinalPanel, minRatio: ReviewPanel.MinRatio) derives CanEqual

  object Loop:
    def of(options: Options, settings: Settings): Loop =
      Loop(ReviewArticle.rounds(options, settings), settings.finalPanel, settings.minRatio)

  final case class Started(ledger: Ledger, loop: Option[Loop]) derives CanEqual

  trait Panel extends SharedCapability:
    def full(
        record: RunService.Record,
        round: Ledger.Round,
        snapshot: Snapshot,
        ledger: Ledger,
        confirming: Confirming,
        steps: RunSteps,
        models: RunProgram.Models^
    ): Either[RunSteps.Halt, Vector[Report]]

    def recheck(
        record: RunService.Record,
        round: Ledger.Round,
        snapshot: Snapshot,
        ledger: Ledger,
        edited: Edited,
        steps: RunSteps,
        models: RunProgram.Models^
    ): Either[RunSteps.Halt, Vector[Ledger.Recheck]]

  enum Fixing derives CanEqual:
    case Fixes, Reviews

  enum Pass derives CanEqual:
    case Full, Targeted

  final case class Options(fixing: Fixing, rounds: Option[ReviewPanel.Count])

  final case class Totals(applied: ReviewPanel.Count, rejected: ReviewPanel.Count, fixed: Fixing)

  final case class End(
      merged: Merged,
      snapshot: Snapshot,
      ledger: Ledger,
      totals: Totals,
      unwritten: Option[Article.Body],
      reasons: Vector[Aside],
      round: Ledger.Round,
      confirming: Confirming
  )

  trait Owner:
    def settings: Settings
    def run(record: RunService.Record): AgentRun.Id
    def options(record: RunService.Record): Either[Problems, Options]
    def ledger(record: RunService.Record): Either[Problems, Ledger]
    def snapshot(
        record: RunService.Record,
        unwritten: Option[Article.Body],
        reasons: Vector[Aside]
    ): Either[Problems, Snapshot]
    def mechanical(
        record: RunService.Record,
        snapshot: Snapshot,
        before: Option[Article.Body],
        observations: RunSteps.Observations
    ): Either[Problems, Vector[Ledger.Finding]]
    def persist(record: RunService.Record, ledger: Ledger, writes: RunSteps.Writes)(using
        Creator
    ): Either[Problems, Ledger]
    def reasons(
        record: RunService.Record,
        slug: Slug,
        asides: Vector[Aside],
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, Unit]
    def propose(
        record: RunService.Record,
        merged: Merged,
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, Vector[Line]]
    def patch(
        record: RunService.Record,
        snapshot: Snapshot,
        fix: Fix,
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, Patched]
    def warn(observations: RunSteps.Observations, line: Line): Either[Problems, Unit]
    def record(
        record: RunService.Record,
        end: End,
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, Line]

  def rounds(options: Options, settings: Settings): Ledger.Round =
    val floor = options.fixing match
      case Fixing.Fixes   => 2
      case Fixing.Reviews => 1
    val cap = max(floor, ReviewPanel.Count.number(settings.roundsCap))
    val asked = ReviewPanel.Count.number(options.rounds.getOrElse(settings.maxRounds))
    Ledger.Round.lift.carried(Numbers.of(max(floor, min(cap, asked))))

  private[workflows] def done(merged: Merged, round: Ledger.Round, rounds: Ledger.Round, fixing: Fixing): Boolean =
    merged.majors.isEmpty || fixing == Fixing.Reviews ||
      Ledger.Round.number(round) >= Ledger.Round.number(rounds)

  private[workflows] def confirms(pass: Pass, merged: Merged, finalPanel: FinalPanel): Boolean =
    pass == Pass.Targeted && (finalPanel match
      case FinalPanel.Always => true
      case FinalPanel.Clear  => merged.majors.isEmpty
      case FinalPanel.Never  => false)

  def line(end: End, run: AgentRun.Id): Line =
    val counts =
      Vector(Ledger.Reviewer.Rules, Ledger.Reviewer.ColdReader, Ledger.Reviewer.Skeptic, Ledger.Reviewer.Mechanical)
        .map(reviewer => s"${Lines.prefix(reviewer)}:${end.merged.findings.count(_.reviewer == reviewer)}")
        .mkString(" ")
    val fixer = end.totals.fixed match
      case Fixing.Fixes =>
        s", fixer applied ${ReviewPanel.Count.number(end.totals.applied)} / rejected ${ReviewPanel.Count.number(end.totals.rejected)}"
      case Fixing.Reviews => ""
    val verdict = end.merged.verdict match
      case Verdict.Pass  => "PASS"
      case Verdict.Minor => "MINOR"
      case Verdict.Major => "MAJOR"
    val confirmed = end.confirming match
      case Confirming.Confirming => ", confirmed by a full panel"
      case Confirming.Reviewing  => ""
    val deferred = end.merged.deferred.size match
      case 0     => ""
      case 1     => "; 1 new MAJOR of the final pass deferred to the next run"
      case count => s"; $count new MAJORs of the final pass deferred to the next run"
    val fixed = end.ledger.entries.count(_.status == Ledger.Status.Fixed)
    Lines.of(
      s"review-article [[${Lines.raw(end.snapshot.slug)}]]: round ${Ledger.Round.number(end.round)} → $verdict ($counts)$fixer " +
        s"(agent run ${Lines.raw(run).take(8)})$confirmed$deferred; ledger $fixed fixed, ${end.ledger.open.size} open"
    )

  private object Numbers extends Newtype[Int, Pure]:
    private[ReviewArticle] def of(number: Int): T = carry(number)

  private object Lines extends Newtype[String, Pure]:
    private[ReviewArticle] def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(
      lift.carried(value)
    )
    private[ReviewArticle] def of(text: String): Line = Line.lift.carried(carry(text))
    private[ReviewArticle] def prefix(reviewer: Ledger.Reviewer): String = reviewer match
      case Ledger.Reviewer.Mechanical => "M"
      case Ledger.Reviewer.Rules      => "R"
      case Ledger.Reviewer.ColdReader => "C"
      case Ledger.Reviewer.Skeptic    => "S"
    private[ReviewArticle] def skeptic(run: AgentRun.Id): Critique.Setter =
      Critique.Setter.lift.carried(carry(s"skeptic (agent run ${raw(run).take(8)})"))
    private[ReviewArticle] def truncated: Line =
      of("the article is longer than agents.review.article-chars; it was reviewed cut and is not revised")

  def definition: WorkflowDefinition = Definition()

  final private class Definition extends WorkflowDefinition:
    def id: WorkflowDefinition.Id = WorkflowDefinition.Id("review-article")
    def version: WorkflowDefinition.Version = WorkflowDefinition.Version(6)
    def target: WorkflowDefinition.Target = WorkflowDefinition.Target.Article
    def roles: Vector[AgentRole] = Vector(AgentRole.Reviewer, AgentRole.ColdReader, AgentRole.Skeptic, AgentRole.Fixer)
    def definitions: Vector[AgentDefinition[?]] = Vector(
      AgentDefinition.ArticleRulesReviewer,
      AgentDefinition.ArticleColdReader,
      AgentDefinition.ArticleSkeptic,
      AgentDefinition.ArticleFixer
    )
    def description: WorkflowDefinition.Description = WorkflowDefinition.Description(
      "the adversarial review panel (rules reviewer, cold reader, skeptic) around the article's review ledger; with fix, the fixer revises it between passes and a verification pass re-checks the edited passages"
    )

  final private[workflows] case class Carry(ledger: Ledger, totals: Totals, reasons: Vector[Aside])

  final private[workflows] case class State(
      merged: Merged,
      snapshot: Snapshot,
      carry: Carry,
      unwritten: Option[Article.Body],
      pass: Pass
  )

  private[workflows] def skeptic(run: AgentRun.Id): Critique.Setter = Lines.skeptic(run)
  private[workflows] def truncated: Line = Lines.truncated

  trait Fixer extends SharedCapability:
    def fix(
        record: RunService.Record,
        round: Ledger.Round,
        snapshot: Snapshot,
        merged: Merged,
        ledger: Ledger,
        models: RunProgram.Models^
    ): Either[RunSteps.Halt, Fix]

  trait Codecs:
    def started: RunSteps.Codec[Started]
    def ledger: RunSteps.Codec[Ledger]
    def snapshot: RunSteps.Codec[Snapshot]
    def mechanical: RunSteps.Codec[Vector[Ledger.Finding]]
    def report: RunSteps.Codec[Report]
    def merged: RunSteps.Codec[Merged]
    def proposals: RunSteps.Codec[Vector[Line]]
    def fix: RunSteps.Codec[Fix]
    def patched: RunSteps.Codec[Patched]
    def recheck: RunSteps.Codec[Ledger.Recheck]
    def record: RunSteps.Codec[Line]
