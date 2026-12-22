package com.histmersion
package domain.research.workflows

import domain.automation.agents.OutputComparison
import domain.research.articles.review.Ledger
import kernel.Newtype
import util.jobs.RunJobs

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

final class ReviewComparison(codecs: ReviewArticle.Codecs) extends OutputComparison:
  def pipeline: RunJobs.Pipeline = RunJobs.Pipeline.lift.carried(ReviewArticle.definition.id)

  def compare(runs: Vector[OutputComparison.Run]): OutputComparison.Compared =
    val read = runs.map(outputs)
    ReviewComparison.compared(read.map(ReviewComparison.side), ReviewComparison.overlaps(read.map(_.majors)))

  private def outputs(run: OutputComparison.Run): ReviewComparison.Outputs =
    val first = Ledger.Round.zero.next
    @tailrec def merges(round: Ledger.Round, found: Vector[ReviewArticle.Merged]): Vector[ReviewArticle.Merged] =
      run.output(ReviewArticle.Step.merge(round), codecs.merged) match
        case Some(merged) => merges(round.next, found :+ merged)
        case None         => found
    ReviewComparison.Outputs(
      run = run.label,
      merges = merges(first, Vector.empty),
      reports =
        Ledger.Reviewer.panel.flatMap(reviewer => run.output(ReviewArticle.Step.panel(reviewer, first), codecs.report)),
      mechanical = run.output(ReviewArticle.Step.mechanical(first), codecs.mechanical)
    )

object ReviewComparison:
  final case class Outputs(
      run: OutputComparison.Label,
      merges: Vector[ReviewArticle.Merged],
      reports: Vector[ReviewArticle.Report],
      mechanical: Option[Vector[Ledger.Finding]]
  ):
    def first: Option[ReviewArticle.Merged] = merges.headOption
    def majors: Majors = Majors(run, first.toVector.flatMap(_.majors))

  final case class Majors(run: OutputComparison.Label, findings: Vector[Ledger.Finding]) derives CanEqual

  final case class Reviewed(
      reviewer: Ledger.Reviewer,
      verdict: Option[ReviewArticle.Verdict],
      majors: ReviewPanel.Count,
      minors: ReviewPanel.Count
  ) derives CanEqual

  final case class Kinds(kind: Ledger.Finding.Kind, count: ReviewPanel.Count) derives CanEqual

  final case class Side(
      run: OutputComparison.Label,
      verdict: Option[ReviewArticle.Verdict],
      rounds: ReviewPanel.Count,
      reviewers: Vector[Reviewed],
      kinds: Vector[Kinds],
      majors: Vector[Ledger.Finding.Line]
  ) derives CanEqual

  final case class Matched(first: Ledger.Finding, second: Ledger.Finding) derives CanEqual

  final case class Pair(first: Ledger.Finding.Id, second: Ledger.Finding.Id) derives CanEqual

  final case class Overlap(
      first: OutputComparison.Label,
      second: OutputComparison.Label,
      firstMajors: ReviewPanel.Count,
      secondMajors: ReviewPanel.Count,
      pairs: Vector[Pair]
  ) derives CanEqual

  private object Tally extends Newtype[Int, Pure]:
    private[ReviewComparison] def of(count: Int): ReviewPanel.Count = ReviewPanel.Count.lift.carried(carry(count))

  def side(outputs: Outputs): Side =
    def counted(reviewer: Ledger.Reviewer, verdict: Option[ReviewArticle.Verdict], findings: Vector[Ledger.Finding]) =
      Reviewed(
        reviewer,
        verdict,
        majors = Tally.of(findings.count(_.severity == Ledger.Severity.Major)),
        minors = Tally.of(findings.count(_.severity == Ledger.Severity.Minor))
      )
    val first = outputs.first.toVector
    val kinds = first.flatMap(_.findings).map(finding => Ledger.Finding.Kind.counted(finding.kind))
    Side(
      run = outputs.run,
      verdict = outputs.merges.lastOption.map(_.verdict),
      rounds = Tally.of(outputs.merges.size),
      reviewers = outputs.reports.map(report => counted(report.reviewer, Some(report.verdict), report.findings)) ++
        outputs.mechanical.toVector.map(findings => counted(Ledger.Reviewer.Mechanical, None, findings)),
      kinds = kinds.distinct
        .map(kind => Kinds(kind, Tally.of(kinds.count(_ == kind))))
        .sortBy(found => (-ReviewPanel.Count.number(found.count), found.kind)),
      majors = first.flatMap(_.majors).map(Ledger.Finding.Line.of)
    )

  def shared(first: Vector[Ledger.Finding], second: Vector[Ledger.Finding]): Vector[Matched] =
    @tailrec def loop(
        rest: List[Ledger.Finding],
        left: Vector[Ledger.Finding],
        found: Vector[Matched]
    ): Vector[Matched] =
      rest match
        case Nil             => found
        case finding :: more =>
          left.indexWhere(candidate => Ledger.sameMajor(one = finding, other = candidate)) match
            case -1    => loop(more, left, found)
            case index => loop(more, left.patch(index, Nil, 1), found :+ Matched(first = finding, second = left(index)))
    loop(first.toList, second, Vector.empty)

  def overlaps(majors: Vector[Majors]): Vector[Overlap] =
    for
      i <- majors.indices.toVector
      j <- (i + 1 until majors.size).toVector
    yield Overlap(
      first = majors(i).run,
      second = majors(j).run,
      firstMajors = Tally.of(majors(i).findings.size),
      secondMajors = Tally.of(majors(j).findings.size),
      pairs = shared(first = majors(i).findings, second = majors(j).findings)
        .map(matched => Pair(first = matched.first.id, second = matched.second.id))
    )

  private object Shown extends Newtype[String, Pure]:
    def verdict(verdict: Option[ReviewArticle.Verdict]): T = carry(verdict.fold("—")(spelled))
    def count(count: ReviewPanel.Count): T = carry(s"${ReviewPanel.Count.number(count)}")
    def reviewer(reviewer: Ledger.Reviewer): T = carry(s"${reviewer.wire} (round 1)")
    def kind(kind: Ledger.Finding.Kind): T = carry(s"kind: $kind (round 1)")
    def reviewed(found: Option[Reviewed]): T = carry(
      found.fold("—")(reviewed =>
        reviewed.verdict.fold("")(verdict => s"${spelled(verdict)} · ") +
          s"${ReviewPanel.Count.number(reviewed.majors)} major, ${ReviewPanel.Count.number(reviewed.minors)} minor"
      )
    )
    def overlap(overlap: Overlap): T =
      val pairs = overlap.pairs.map(pair => s"${pair.first} ↔ ${pair.second}")
      carry(
        s"${overlap.first} × ${overlap.second}: ${pairs.size} shared of " +
          s"${ReviewPanel.Count.number(overlap.firstMajors)} and ${ReviewPanel.Count.number(overlap.secondMajors)}" +
          (if pairs.isEmpty then "" else pairs.mkString(" (", ", ", ")"))
      )
    def majorsOf(run: OutputComparison.Label): T = carry(s"Major findings of $run (round 1)")

    private def spelled(verdict: ReviewArticle.Verdict): String = verdict match
      case ReviewArticle.Verdict.Pass  => "PASS"
      case ReviewArticle.Verdict.Minor => "MINOR"
      case ReviewArticle.Verdict.Major => "MAJOR"

  private def label(shown: Shown.T): OutputComparison.Label = OutputComparison.Label.lift.carried(shown)
  private def cell(shown: Shown.T): OutputComparison.Cell = OutputComparison.Cell.lift.carried(shown)

  def compared(sides: Vector[Side], overlaps: Vector[Overlap]): OutputComparison.Compared =
    val reviewers = sides.flatMap(_.reviewers.map(_.reviewer)).distinct
    val kinds = sides.flatMap(_.kinds.map(_.kind)).distinct
    val rows =
      Vector(
        OutputComparison.Row(
          OutputComparison.Label("verdict (last round)"),
          sides.map(side => cell(Shown.verdict(side.verdict)))
        ),
        OutputComparison.Row(OutputComparison.Label("rounds"), sides.map(side => cell(Shown.count(side.rounds))))
      ) ++ reviewers.map(reviewer =>
        OutputComparison.Row(
          label(Shown.reviewer(reviewer)),
          sides.map(side => cell(Shown.reviewed(side.reviewers.find(_.reviewer == reviewer))))
        )
      ) ++ kinds.map(kind =>
        OutputComparison.Row(
          label(Shown.kind(kind)),
          sides.map(side =>
            side.kinds.find(_.kind == kind).fold(OutputComparison.Cell("0"))(found => cell(Shown.count(found.count)))
          )
        )
      )
    val common =
      Option
        .when(overlaps.nonEmpty)(
          OutputComparison.Section(
            OutputComparison.Label("Major findings in common (round 1)"),
            overlaps.map(overlap => cell(Shown.overlap(overlap)))
          )
        )
        .toVector
    val majors = sides.map(side =>
      OutputComparison.Section(label(Shown.majorsOf(side.run)), side.majors.map(OutputComparison.Cell.lift.carried(_)))
    )
    OutputComparison.Compared(rows, common ++ majors)
