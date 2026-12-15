package com.histmersion
package api.research.articles

import api.kernel.Markdown
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Instant
import java.time.temporal.ChronoUnit

final case class Review(
    slug: Slug,
    badge: Review.Badge,
    outcome: Option[Review.Outcome],
    updatedAt: Option[Review.At],
    rounds: Vector[Review.Round],
    goals: Vector[Review.Goal],
    approvals: Vector[Review.Approval]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Review:
  type Outcome = Outcome.T
  object Outcome extends Newtype[String, Pure]

  type At = At.T
  object At extends Newtype[Instant, Pure]:
    def toSecond(at: At): At = carry(unwrap(at).truncatedTo(ChronoUnit.SECONDS))

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    extension (count: Count) private[articles] def number: Int = unwrap(count)

  type Number = Number.T
  object Number extends Newtype[Int, Pure]

  type Label = Label.T
  object Label extends Newtype[String, Pure]:
    def reviewer(named: Reviewer): Label = carry(Review.reviewer(named))
    def stage(stage: Goal.Stage): Label = carry(Goal.word(stage))

  type Detail = Detail.T
  object Detail extends Newtype[String, Pure]:
    def fate(finding: Finding): Detail = carry(Review.fate(finding))
    def stage(stage: Goal.Stage): Detail = carry(stage match
      case Goal.Stage.Planned  => "created; nothing works on it yet"
      case Goal.Stage.Seeding  => "finding and reading sources, writing its articles"
      case Goal.Stage.Compiled => "its articles are written; not all have passed review yet"
      case Goal.Stage.Reviewed => "every article (and sub-goal) passed the review panel"
      case Goal.Stage.Done     => "finished: only you set this, the autopilot never does")

  enum State derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("unreviewed") case Unreviewed
    @named("queued") case Queued
    @named("in-review") case InReview
    @named("passed") case Passed
    @named("majors-open") case MajorsOpen
    @named("stopped") case Stopped

  final case class Badge(
      state: State,
      label: Label,
      detail: Detail,
      openMajors: Count,
      openMinors: Count,
      findings: Count,
      runs: Count,
      round: Option[Number]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  type Run = Run.T
  object Run extends Newtype[String, Pure]

  final case class Round(
      run: Run,
      runNumber: Number,
      round: Number,
      startedAt: Option[At],
      findings: Vector[Finding]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  enum Reviewer derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("mechanical") case Mechanical
    @named("rules") case Rules
    @named("cold-reader") case ColdReader
    @named("skeptic") case Skeptic

  enum Severity derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("major") case Major
    @named("minor") case Minor

  enum Fate derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("open") case Open
    @named("fixed") case Fixed
    @named("rejected") case Rejected
    @named("wont-fix") case WontFix
    @named("set-aside") case SetAside

  final case class Finding(
      id: Finding.Id,
      reviewer: Reviewer,
      severity: Severity,
      kind: Finding.Kind,
      where: Finding.Where,
      problem: Finding.Issue,
      fix: Finding.Fix,
      quote: Finding.Quote,
      outcome: Fate,
      note: Finding.Note,
      closedBy: Option[Finding.Closer],
      closedRound: Option[Number],
      closedRunNumber: Option[Number],
      reopened: Count,
      deferred: Finding.Deferred
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Finding:
    type Id = Id.T
    object Id extends Newtype[String, Pure]

    type Kind = Kind.T
    object Kind extends Newtype[String, Pure]

    type Where = Where.T
    object Where extends Newtype[String, Pure]

    type Issue = Issue.T
    object Issue extends Newtype[String, Pure]

    type Fix = Fix.T
    object Fix extends Newtype[String, Pure]

    type Quote = Quote.T
    object Quote extends Newtype[String, Pure]

    type Note = Note.T
    object Note extends Newtype[String, Pure]:
      def written(note: Option[Note]): Note = note.getOrElse(Note(""))

    type Closer = Closer.T
    object Closer extends Newtype[String, Pure]

    type Deferred = Deferred.T
    object Deferred extends Newtype[Boolean, Pure]:
      def deferred: Deferred = Deferred(literal = true)
      def open: Deferred = Deferred(literal = false)

  final case class Goal(slug: Goal.Slug, title: Goal.Title, status: Goal.Stage)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Goal:
    type Slug = Slug.T
    object Slug extends Newtype[String, Pure]

    type Title = Title.T
    object Title extends Newtype[String, Pure]

    enum Stage derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("planned") case Planned
      @named("seeding") case Seeding
      @named("compiled") case Compiled
      @named("reviewed") case Reviewed
      @named("done") case Done

    private[articles] def word(stage: Stage): String = stage match
      case Stage.Planned  => "planned"
      case Stage.Seeding  => "seeding"
      case Stage.Compiled => "compiled"
      case Stage.Reviewed => "reviewed"
      case Stage.Done     => "done"

  final case class Approval(id: Approval.Id, kind: Approval.Kind) derives KindlingsJsonValueCodec, KindlingsSchema

  object Approval:
    type Id = Id.T
    object Id extends Newtype[Long, Pure]

    type Kind = Kind.T
    object Kind extends Newtype[String, Pure]

  private[articles] def reviewer(named: Reviewer): String = named match
    case Reviewer.Rules      => "rules reviewer"
    case Reviewer.ColdReader => "cold reader"
    case Reviewer.Skeptic    => "skeptic"
    case Reviewer.Mechanical => "mechanical check"

  private def closers: Vector[(Finding.Closer, Reviewer)] = Vector(
    Finding.Closer("rules") -> Reviewer.Rules,
    Finding.Closer("cold-reader") -> Reviewer.ColdReader,
    Finding.Closer("skeptic") -> Reviewer.Skeptic,
    Finding.Closer("mechanical") -> Reviewer.Mechanical
  )

  private def closer(by: Finding.Closer): String =
    closers.collectFirst { case (wire, named) if wire == by => reviewer(named) }.getOrElse(by.shown)

  private[articles] def fate(finding: Finding): String =
    val base = finding.outcome match
      case Fate.Open if finding.deferred == Finding.Deferred.deferred => "open (left for the next run)"
      case Fate.Open                                                  => "open"
      case Fate.Fixed                                                 => "fixed"
      case Fate.Rejected                                              => "rejected"
      case Fate.WontFix                                               => "won't fix"
      case Fate.SetAside                                              => "set aside"
    val when = finding.closedRunNumber
      .zip(finding.closedRound)
      .fold("")((run, round) => s" in run ${run.shown}, round ${round.shown}")
    val by = finding.closedBy.map(closer).filter(_.nonEmpty).fold("")(name => s" by $name")
    val note = Option(finding.note.shown.trim).filter(_.nonEmpty).fold("")(text => s": $text")
    val reopened = finding.reopened.number
    val back =
      if reopened == 1 then " (reopened 1 time)" else if reopened > 1 then s" (reopened $reopened times)" else ""
    s"$base$by$when$back$note"

  def markdown(review: Review): Markdown =
    val head =
      s"## Review of [[${review.slug.shown}]]\n\n**${review.badge.label.shown}** — ${review.badge.detail.shown}" +
        review.outcome
          .map(_.shown)
          .filter(_.nonEmpty)
          .fold("")(said => s"\n\nReview manager: $said" + review.updatedAt.fold("")(at => s" (${at.shown})"))
    val goals =
      if review.goals.isEmpty then ""
      else
        "\n\n### Research goals\n\n" + review.goals
          .map(goal => s"- `${goal.slug.shown}` (${Goal.word(goal.status)}) ${goal.title.shown}")
          .mkString("\n")
    val approvals =
      if review.approvals.isEmpty then ""
      else
        "\n\n### Waiting for a person\n\n" + review.approvals
          .map(approval => s"- approval #${approval.id.shown} (${approval.kind.shown})")
          .mkString("\n")
    val history =
      if review.rounds.isEmpty then "\n\n### Review history\n\nNo finding recorded."
      else "\n\n### Review history\n\n" + review.rounds.map(round).mkString("\n\n")
    Markdown.lines(Vector(head + goals + approvals + history))

  private def round(round: Round): String =
    s"#### Run ${round.runNumber.shown}, round ${round.round.shown}${round.startedAt.fold("")(at => s" (${at.shown})")}\n\n" +
      round.findings.map(finding).mkString("\n")

  private def finding(finding: Finding): String =
    val severity = finding.severity match
      case Severity.Major => "MAJOR"
      case Severity.Minor => "MINOR"
    val kind = Option(finding.kind.shown).filter(_.nonEmpty).fold("")(text => s" · $text")
    val where = Option(finding.where.shown).filter(_.nonEmpty).fold("")(text => s" · $text")
    s"- **${finding.id.shown}** $severity · ${reviewer(finding.reviewer)}$kind$where: ${finding.problem.shown} — *${fate(finding)}*"
