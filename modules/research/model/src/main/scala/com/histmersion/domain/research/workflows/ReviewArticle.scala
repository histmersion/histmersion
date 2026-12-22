package com.histmersion
package domain.research.workflows

import domain.automation.agents.{Checkpoint, RunProgram, RunService, RunSteps}
import domain.automation.approvals.ApprovalService
import domain.automation.models.{ModelStep, ToolLoop}
import domain.automation.subjects.AgentRun
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.citations.Cited
import domain.library.sources.Source
import domain.research.articles.review.Ledger
import domain.research.articles.{Article, Coverage, Critique, Draft, Slug}
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

import scala.annotation.tailrec
import scala.caps.SharedCapability
import scala.math.max

object ReviewArticle:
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
