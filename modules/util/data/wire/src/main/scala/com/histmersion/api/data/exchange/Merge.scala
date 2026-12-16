package com.histmersion
package api.data.exchange

import api.jobs.JobInfo
import api.kernel.Markdown
import api.kernel.problem.Problem
import api.kernel.time.Year
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

import java.util.{Base64, UUID}

object Merge:
  @encodedName("MergeApplyJob")
  final case class Apply(
      job: JobInfo.Id,
      state: Apply.State,
      bundle: Bundle.Digest,
      planHash: Hash,
      elapsedMs: Apply.Elapsed,
      result: Option[MergeHistory.Applied],
      problems: Option[NonEmptyVector[Problem]]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Apply:
    enum State derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("running") case Running
      @named("done") case Done
      @named("failed") case Failed
      @named("interrupted") case Interrupted

    type Elapsed = Elapsed.T
    object Elapsed extends Newtype[Long, Pure]

    @encodedName("MergeApplyRequest")
    final case class Request(
        bundle: Bundle.Digest,
        planHash: Hash,
        resolutions: Option[Resolution],
        resolutionFile: Option[Resolution.Text],
        resolve: Option[Vector[Resolution.Flag]],
        editions: Option[Editions]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

    @encodedName("MergeApplyDetail")
    final case class Detail(bundle: Bundle.Digest, planHash: Hash, result: Option[MergeHistory.Applied])
        derives KindlingsJsonValueCodec,
          KindlingsSchema

    def markdown(value: Apply): Markdown = Markdown.lines(
      Vector(
        "### Merge apply",
        "",
        s"- **job:** ${value.job.shown}; **state:** ${word(value.state)}",
        s"- **bundle:** ${value.bundle.shown}; **plan:** ${value.planHash.shown}",
        s"- **elapsed:** ${value.elapsedMs.shown} ms"
      ) ++ value.problems.toVector.flatMap(_.toVector).map(_.text.shown) ++
        value.result.toVector.flatMap(result =>
          Vector(
            s"- **merge:** ${result.mergeId.fold("none")(_.shown)}; **backup:** ${result.backup.fold("none")(_.shown)}",
            s"- **replan changes:** ${result.replanChanges.fold("not recorded")(_.shown)}"
          ) ++ result.reviews.toVector.flatten.map(review => s"- **review:** ${review.shown}")
        )
    )

    private def word(state: State): String = state match
      case State.Running     => "running"
      case State.Done        => "done"
      case State.Failed      => "failed"
      case State.Interrupted => "interrupted"

  type Text = Text.T
  object Text extends Newtype[String, Pure]
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def size[A](values: Vector[A]): Count = carry(values.size)
  type Score = Score.T
  object Score extends Newtype[Double, Pure]
  type Hash = Hash.T
  object Hash extends Newtype[String, Pure]
  type Uid = Uid.T
  object Uid extends Newtype[UUID, Pure]
  type Conflict = Conflict.T
  object Conflict extends Newtype[Boolean, Pure]

  enum Editions derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("merge") case Merge
    @named("separate") case Separate

  @encodedName("MergePolicy")
  final case class Policy(editions: Option[Editions]) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("MergeResolution")
  final case class Answer(issue: Issue.Id, decision: Text, text: Option[Text])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("MergeResolutions")
  final case class Resolution(resolve: Vector[Answer], policy: Policy, bundle: Option[Bundle.Id])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Resolution:
    type Text = Text.T
    object Text extends Newtype[String, Pure]
    type Flag = Flag.T
    object Flag extends Newtype[String, Pure]

  @encodedName("MergeSession")
  final case class Session(bundle: Bundle.Digest, resolutions: Resolution, updatedAt: Option[Bundle.Time])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Session:
    @encodedName("MergeSessionChange")
    final case class Change(expected: Option[Bundle.Time], resolutions: Resolution)
        derives KindlingsJsonValueCodec,
          KindlingsSchema

  @encodedName("BundleImportResult")
  final case class Imported(
      bundleId: Bundle.Id,
      from: Bundle.Instance,
      dryRun: Bundle.Ok,
      applied: Bundle.Ok,
      counts: Vector[MergeHistory.Counts],
      blobs: Count,
      problems: Vector[Problem],
      conflicts: Vector[Text],
      notes: Vector[Text],
      mergeId: Option[Uid],
      issues: Vector[Issue],
      planHash: Option[Hash],
      ok: Bundle.Ok
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Imported:
    type DryRun = DryRun.T
    object DryRun extends Newtype[Boolean, Pure]

    type Archive = Archive.T
    object Archive extends Newtype[String, Pure]:
      def decoded(value: Archive): Option[Vector[Byte]] =
        try Some(Base64.getDecoder.decode(unwrap(value)).toVector)
        catch case _: IllegalArgumentException => None

    @encodedName("BundleImportRequest")
    final case class Request(
        bundle: Option[Bundle.Digest],
        archive: Option[Archive],
        dryRun: Option[DryRun],
        resolutions: Option[Resolution],
        resolutionFile: Option[Resolution.Text],
        resolve: Option[Vector[Resolution.Flag]],
        editions: Option[Editions]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

  @encodedName("MergePlan")
  final case class Plan(
      bundleId: Bundle.Id,
      from: Bundle.Instance,
      into: Bundle.Instance,
      formatVersion: Bundle.Version,
      schemaVersion: Bundle.SchemaVersion,
      asOf: Option[Bundle.Time],
      planHash: Hash,
      matches: Plan.Counts,
      sources: Vector[Plan.Source],
      issues: Vector[Issue],
      info: Vector[Text],
      problems: Vector[Problem],
      resolutionErrors: Vector[Problem],
      resolved: Count,
      changes: Count,
      template: Resolution.Text,
      ok: Bundle.Ok
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Plan:
    type All = All.T
    object All extends Newtype[Boolean, Pure]

    @encodedName("MergePlanRequest")
    final case class Request(
        bundle: Bundle.Digest,
        resolutions: Option[Resolution],
        resolutionFile: Option[Resolution.Text],
        resolve: Option[Vector[Resolution.Flag]],
        editions: Option[Editions],
        all: Option[All]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

    @encodedName("MergeMatchCounts")
    final case class Counts(
        sources: Count,
        byUid: Count,
        byLedger: Count,
        byStrongKey: Count,
        byScore: Count,
        undecided: Count,
        unmatched: Count,
        deletedHere: Count
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

    enum Method derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("strongkey") case StrongKey
      @named("score") case Score
      @named("unmatched") case Unmatched

    enum Outcome derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("auto-merge") case AutoMerge
      @named("needs-decision") case NeedsDecision
      @named("new") case New
      @named("deleted-here") case DeletedHere

    @encodedName("MergeSourceMatch")
    final case class Source(
        rightUid: Uid,
        rightCitekey: Text,
        leftUid: Option[Uid],
        leftCitekey: Option[Text],
        method: Method,
        outcome: Outcome,
        score: Option[Merge.Score],
        why: Vector[Text],
        issue: Option[Issue.Id]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

  @encodedName("MergeIssue")
  final case class Issue(
      id: Issue.Id,
      kind: Issue.Kind,
      severity: Issue.Severity,
      entity: Issue.Entity,
      title: Text,
      left: Option[Issue.Side],
      right: Option[Issue.Side],
      why: Vector[Text],
      options: Vector[Issue.Alternative],
      suggested: Option[Text],
      condition: Option[Issue.Condition],
      decision: Option[Text],
      decidedBy: Option[Issue.DecidedBy],
      detail: Option[Issue.Detail]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Issue:
    type Id = Id.T
    object Id extends Newtype[String, Pure]

    @encodedName("MergeIssueKind")
    enum Kind derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("same-work") case SameWork
      @named("citekey-collision") case CitekeyCollision
      @named("doi-differs") case DoiDiffers
      @named("year-differs") case YearDiffers
      @named("status-differs") case StatusDiffers
      @named("title-differs") case TitleDiffers
      @named("authors-differs") case AuthorsDiffers
      @named("summary-differs") case SummaryDiffers
      @named("notes-differs") case NotesDiffers
      @named("period-differs") case PeriodDiffers
      @named("body-differs") case BodyDiffers
      @named("changed-both-sides") case ChangedBothSides
      @named("deleted-there-changed-here") case DeletedThereChangedHere
      @named("article-diverged") case ArticleDiverged
      @named("label-taken") case LabelTaken
      @named("alias-conflict") case AliasConflict
      @named("finding-near-duplicate") case FindingNearDuplicate
      @named("attestation-unanchored") case AttestationUnanchored
      @named("place-differs") case PlaceDiffers
      @named("named-period-differs") case NamedPeriodDiffers
      @named("goal-plan-differs") case GoalPlanDiffers

    enum Entity derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("source") case Source
      @named("finding") case Finding
      @named("article") case Article
      @named("article-version") case ArticleVersion
      @named("asset") case Asset
      @named("asset-link") case AssetLink
      @named("attestation") case Attestation
      @named("event") case Event
      @named("goal") case Goal
      @named("queue-item") case QueueItem
      @named("place") case Place
      @named("period") case Period

    enum Severity derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("blocking") case Blocking
      @named("default") case Default
      @named("info") case Info

    enum DecidedBy derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("resolution") case Resolution
      @named("policy") case Policy
      @named("default") case Default
      @named("remembered") case Remembered

    enum Alternative derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("map") case Map
      @named("both") case Both
      @named("rename-left") case RenameLeft
      @named("rename-right") case RenameRight
      @named("keep-left") case KeepLeft
      @named("keep-right") case KeepRight
      @named("concat") case Concat
      @named("hull") case Hull
      @named("file") case File
      @named("merge") case Merge
      @named("keep-unanchored") case KeepUnanchored
      @named("drop") case Drop

    @encodedName("MergeIssueSide")
    final case class Side(uid: Uid, label: Text, lines: Vector[Text]) derives KindlingsJsonValueCodec, KindlingsSchema
    @encodedName("MergeIssueCondition")
    final case class Condition(issue: Id, when: Alternative) derives KindlingsJsonValueCodec, KindlingsSchema
    @encodedName("MergeIssueField")
    final case class Field(field: Text, left: Option[Text], right: Option[Text])
        derives KindlingsJsonValueCodec,
          KindlingsSchema
    @encodedName("MergeIssueHunk")
    final case class Hunk(conflict: Conflict, base: Vector[Text], left: Vector[Text], right: Vector[Text])
        derives KindlingsJsonValueCodec,
          KindlingsSchema
    @encodedName("MergeIssueText")
    final case class Comparison(base: Option[Text], left: Text, right: Text, hunks: Vector[Hunk])
        derives KindlingsJsonValueCodec,
          KindlingsSchema
    @encodedName("MergeIssueSpan")
    final case class Span(start: Option[Year], end: Option[Year]) derives KindlingsJsonValueCodec, KindlingsSchema
    @encodedName("MergeIssuePlace")
    final case class Place(
        leftGeometry: Option[Text],
        rightGeometry: Option[Text],
        leftSpan: Option[Span],
        rightSpan: Option[Span]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema
    @encodedName("MergeIssueDetail")
    final case class Detail(fields: Vector[Field], text: Option[Comparison], place: Option[Place])
        derives KindlingsJsonValueCodec,
          KindlingsSchema
