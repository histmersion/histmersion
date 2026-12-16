package com.histmersion
package util.data.exchange

import api.data.exchange.{Bundle as WireBundle, HistoricalProblem, Merge as WireMerge, MergeHistory as WireHistory}
import api.kernel.problem.Problem as WireProblem
import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem, Problems}
import operations.registry.Answers
import util.nonempty.NonEmptyVector

import io.scalaland.chimney.dsl.*

final class MergeEncoding(answers: Answers):
  private val manifests = ManifestEncoding()

  def resolution(value: WireMerge.Resolution): Either[Problems, Resolution] =
    val selected = value.resolve.map { answer =>
      PlanQuestions.Choice.read(PlanQuestions.Text.lift.carried(answer.decision)).map { choice =>
        answer.into[PlanQuestions.Answer].withFieldConst(_.choice, choice).transform
      }
    }
    NonEmptyVector.from(selected.flatMap(_.left.toOption).flatMap(_.toVector)) match
      case Some(problems) => Left(problems)
      case None           =>
        Right(
          value
            .into[Resolution]
            .withFieldConst(_.resolve, selected.flatMap(_.toOption))
            .withFieldComputed(_.editions, _.policy.editions.transformInto[Option[PlanQuestions.Editions]])
            .withFieldComputed(_.bundle, _.bundle.map(Id.lift[Bundle].carried(_)))
            .transform
        )

  def resolution(value: Resolution): WireMerge.Resolution = value
    .into[WireMerge.Resolution]
    .withFieldComputed(
      _.resolve,
      _.resolve.map { answer =>
        answer
          .into[WireMerge.Answer]
          .withFieldComputed(_.decision, _.choice.wire.transformInto[WireMerge.Text])
          .transform
      }
    )
    .withFieldComputed(_.policy, value => WireMerge.Policy(value.editions.transformInto[Option[WireMerge.Editions]]))
    .withFieldComputed(_.bundle, _.bundle.map(WireBundle.Id.lift.carried(_)))
    .transform

  def session(value: Session): WireMerge.Session = value
    .into[WireMerge.Session]
    .withFieldComputed(_.resolutions, value => resolution(value.resolutions))
    .transform

  def question(value: Report.Question): WireMerge.Issue = value
    .into[WireMerge.Issue]
    .withFieldRenamed(_.rationale, _.why)
    .withFieldComputed(_.suggested, _.suggested.map(_.wire).transformInto[Option[WireMerge.Text]])
    .withFieldComputed(_.left, _.left.map(side))
    .withFieldComputed(_.right, _.right.map(side))
    .withFieldComputed(_.decision, _.decision.map(_.choice.wire).transformInto[Option[WireMerge.Text]])
    .withFieldComputed(_.decidedBy, _.decision.map(_.by).transformInto[Option[WireMerge.Issue.DecidedBy]])
    .withFieldComputed(_.detail, _.detail.map(detail))
    .transform

  def plan(value: MergePlanner.Result, current: Resolution): WireMerge.Plan = value
    .into[WireMerge.Plan]
    .withFieldComputed(_.bundleId, value => WireBundle.Id.lift.carried(value.manifest.bundleId))
    .withFieldComputed(_.from, value => manifests.instance(value.manifest.instance))
    .withFieldComputed(_.into, value => manifests.instance(value.here))
    .withFieldComputed(_.formatVersion, _.manifest.formatVersion.transformInto[WireBundle.Version])
    .withFieldComputed(_.schemaVersion, value => WireBundle.SchemaVersion.lift.carried(value.manifest.schemaVersion))
    .withFieldComputed(_.asOf, _.manifest.asOf.transformInto[Option[WireBundle.Time]])
    .withFieldComputed(_.planHash, _.hash.transformInto[WireMerge.Hash])
    .withFieldComputed(_.matches, _.matches.counts.transformInto[WireMerge.Plan.Counts])
    .withFieldComputed(
      _.sources,
      _.matches.sources.map { source =>
        source
          .into[WireMerge.Plan.Source]
          .withFieldComputed(_.rightUid, source => WireMerge.Uid.lift.carried(source.right.uid))
          .withFieldComputed(_.rightCitekey, source => WireMerge.Text.lift.carried(source.right.label))
          .withFieldComputed(_.leftUid, _.left.map(side => WireMerge.Uid.lift.carried(side.uid)))
          .withFieldComputed(_.leftCitekey, _.left.map(side => WireMerge.Text.lift.carried(side.label)))
          .withFieldComputed(_.score, _.score.map(WireMerge.Score.lift.carried(_)))
          .withFieldRenamed(_.rationale, _.why)
          .transform
      }
    )
    .withFieldComputed(_.issues, _.issues.issues.map(issue))
    .withFieldComputed(
      _.info,
      value => (value.merge.information ++ value.merge.notes).transformInto[Vector[WireMerge.Text]]
    )
    .withFieldComputed(_.problems, _.problems.flatMap(_.toVector).map(answers.wire))
    .withFieldComputed(_.resolutionErrors, _.issues.errors.flatMap(_.toVector).map(answers.wire))
    .withFieldComputed(_.resolved, value => WireMerge.Count.size(value.issues.used))
    .withFieldComputed(_.changes, value => WireMerge.Count.lift.carried(value.changes))
    .withFieldComputed(
      _.template,
      value => Resolution.Text.template(value, current).transformInto[WireMerge.Resolution.Text]
    )
    .withFieldComputed(
      _.ok,
      value =>
        if value.problems.isEmpty && value.issues.errors.isEmpty then WireBundle.Ok.passed else WireBundle.Ok.failed
    )
    .transform

  private def issue(value: PlanQuestions.Resolved): WireMerge.Issue = value.issue
    .into[WireMerge.Issue]
    .withFieldRenamed(_.rationale, _.why)
    .withFieldComputed(_.suggested, _.suggested.map(_.wire).transformInto[Option[WireMerge.Text]])
    .withFieldComputed(_.left, _.left.map(side))
    .withFieldComputed(_.right, _.right.map(side))
    .withFieldConst(_.condition, value.condition.transformInto[Option[WireMerge.Issue.Condition]])
    .withFieldConst(_.decision, value.decision.map(_.choice.wire).transformInto[Option[WireMerge.Text]])
    .withFieldConst(_.decidedBy, value.decision.map(_.by).transformInto[Option[WireMerge.Issue.DecidedBy]])
    .withFieldComputed(_.detail, _.detail.map(detail))
    .transform

  private def side(value: PlanQuestions.Side): WireMerge.Issue.Side = value
    .into[WireMerge.Issue.Side]
    .withFieldComputed(_.uid, value => WireMerge.Uid.lift.carried(value.uid))
    .withFieldComputed(_.label, value => WireMerge.Text.lift.carried(value.label))
    .transform

  private def detail(value: PlanQuestions.Detail): WireMerge.Issue.Detail = value
    .into[WireMerge.Issue.Detail]
    .withFieldComputed(
      _.fields,
      _.fields.map(field => field.into[WireMerge.Issue.Field].withFieldRenamed(_.name, _.field).transform)
    )
    .withFieldComputed(
      _.text,
      _.text.map(comparison =>
        comparison
          .into[WireMerge.Issue.Comparison]
          .withFieldComputed(
            _.hunks,
            _.result.hunks.map {
              case Diff3.Hunk.Agreed(lines) =>
                WireMerge.Issue.Hunk(
                  WireMerge.Conflict(literal = false),
                  base = Vector.empty,
                  left = lines.map(WireMerge.Text.lift.carried(_)),
                  right = Vector.empty
                )
              case Diff3.Hunk.Conflict(base, left, right) =>
                WireMerge.Issue.Hunk(
                  WireMerge.Conflict(literal = true),
                  base = base.map(WireMerge.Text.lift.carried(_)),
                  left = left.map(WireMerge.Text.lift.carried(_)),
                  right = right.map(WireMerge.Text.lift.carried(_))
                )
            }
          )
          .transform
      )
    )
    .withFieldComputed(
      _.place,
      _.place.map { place =>
        place
          .into[WireMerge.Issue.Place]
          .withFieldComputed(_.leftGeometry, _.leftGeometry.map(WireMerge.Text.lift.carried(_)))
          .withFieldComputed(_.rightGeometry, _.rightGeometry.map(WireMerge.Text.lift.carried(_)))
          .transform
      }
    )
    .transform

object MergeEncoding:
  final class Historical(answers: Answers):
    private val merges = MergeEncoding(answers)
    private val manifests = ManifestEncoding()

    def info(value: History.Info): WireHistory.Info = value.header
      .into[WireHistory.Info]
      .withFieldComputed(_.id, value => WireMerge.Uid.lift.carried(value.id))
      .withFieldComputed(_.bundleId, value => WireBundle.Id.lift.carried(value.bundleId))
      .withFieldComputed(_.from, value => manifests.instance(value.from))
      .withFieldConst(_.ledgerRows, value.ledgerRows.transformInto[WireMerge.Count])
      .withFieldConst(_.redirects, value.redirects.transformInto[WireMerge.Count])
      .transform

    def ledger(value: History.Ledger): WireHistory.Ledger = value
      .into[WireHistory.Ledger]
      .withFieldComputed(
        _.entries,
        _.entries.map { labeled =>
          labeled.entry
            .into[WireHistory.Entry]
            .withFieldComputed(_.foreignUid, value => WireMerge.Uid.lift.carried(value.foreignUid))
            .withFieldComputed(_.localUid, value => WireMerge.Uid.lift.carried(value.localUid))
            .withFieldComputed(_.mergeId, value => WireMerge.Uid.lift.carried(value.mergeId))
            .withFieldComputed(_.foreignRev, value => WireHistory.Revision.lift.carried(value.foreignRev))
            .withFieldComputed(_.localRevAfter, _.localRevAfter.map(WireHistory.Revision.lift.carried(_)))
            .withFieldConst(_.label, labeled.label.map(WireMerge.Text.lift.carried(_)))
            .transform
        }
      )
      .withFieldComputed(
        _.redirects,
        _.redirects.map { redirect =>
          redirect
            .into[WireHistory.Redirect]
            .withFieldComputed(_.aliasUid, value => WireMerge.Uid.lift.carried(value.retired))
            .withFieldComputed(_.uid, value => WireMerge.Uid.lift.carried(value.current))
            .withFieldComputed(_.mergeId, _.merge.map(WireMerge.Uid.lift.carried(_)))
            .withFieldComputed(_.kind, value => WireMerge.Text.lift.carried(value.kind))
            .transform
        }
      )
      .transform

    def applied(report: Report): Either[Problems, WireHistory.Applied] = report.mode match
      case Report.Mode.Applied(hash, backup, tally, reviews, logEntry, changes) =>
        val notices = report.problems.map(notice)
        NonEmptyVector.from(notices.flatMap(_.left.toOption).flatMap(_.toVector)) match
          case Some(problems) => Left(problems)
          case None           =>
            Right(
              report
                .into[WireHistory.Applied]
                .withFieldComputed(_.bundleId, value => WireBundle.Id.lift.carried(value.bundleId))
                .withFieldComputed(_.from, value => manifests.instance(value.from))
                .withFieldConst(
                  _.applied,
                  if report.applied == Report.Status.Applied then WireBundle.Ok.passed else WireBundle.Ok.failed
                )
                .withFieldConst(_.planHash, hash.transformInto[WireMerge.Hash])
                .withFieldConst(_.backup, backup.transformInto[Option[api.data.backup.Backup.File]])
                .withFieldComputed(_.counts, _.counts.transformInto[Vector[WireHistory.Counts]])
                .withFieldConst(_.tally, quantities(tally))
                .withFieldConst(_.reviews, reviews.transformInto[Option[Vector[WireMerge.Text]]])
                .withFieldConst(_.logEntry, logEntry.map(WireMerge.Count.lift.carried(_)))
                .withFieldConst(_.replanChanges, changes.transformInto[Option[WireMerge.Count]])
                .withFieldConst(_.problems, notices.flatMap(_.toOption))
                .withFieldComputed(_.issues, _.issues.map(_.map(merges.question)))
                .withFieldComputed(_.mergeId, _.mergeId.map(WireMerge.Uid.lift.carried(_)))
                .transform
            )
      case Report.Mode.Imported(_, _, _, _) => Left(NonEmptyVector.one(History.Refused.InvalidState))

    def detail(value: History.Detail): Either[Problems, WireHistory.Detail] =
      val notices = value.report.problems.map(notice)
      NonEmptyVector.from(notices.flatMap(_.left.toOption).flatMap(_.toVector)) match
        case Some(problems) => Left(problems)
        case None           =>
          val report = value.report
          val diagnostics = notices.flatMap(_.toOption)
          val counts = report.counts.transformInto[Vector[WireHistory.Counts]]
          val questions = report.issues.map(_.map(merges.question))
          val applied = if report.applied == Report.Status.Applied then WireBundle.Ok.passed else WireBundle.Ok.failed
          val (imported, merged) = report.mode match
            case Report.Mode.Imported(preview, blobs, conflicts, hash) =>
              val result = report
                .into[WireHistory.Imported]
                .withFieldComputed(_.bundleId, value => WireBundle.Id.lift.carried(value.bundleId))
                .withFieldComputed(_.from, value => manifests.instance(value.from))
                .withFieldConst(
                  _.dryRun,
                  if preview == Report.Preview.Preview then WireBundle.Ok.passed else WireBundle.Ok.failed
                )
                .withFieldConst(_.applied, applied)
                .withFieldConst(_.counts, counts)
                .withFieldConst(_.blobs, blobs.transformInto[WireMerge.Count])
                .withFieldConst(_.conflicts, conflicts.transformInto[Vector[WireMerge.Text]])
                .withFieldConst(_.planHash, hash.transformInto[Option[WireMerge.Hash]])
                .withFieldConst(_.problems, diagnostics)
                .withFieldConst(_.issues, questions)
                .withFieldComputed(_.mergeId, _.mergeId.map(WireMerge.Uid.lift.carried(_)))
                .transform
              (Some(result), None)
            case Report.Mode.Applied(hash, backup, tally, reviews, logEntry, changes) =>
              val result = report
                .into[WireHistory.Applied]
                .withFieldComputed(_.bundleId, value => WireBundle.Id.lift.carried(value.bundleId))
                .withFieldComputed(_.from, value => manifests.instance(value.from))
                .withFieldConst(_.applied, applied)
                .withFieldConst(_.planHash, hash.transformInto[WireMerge.Hash])
                .withFieldConst(_.backup, backup.transformInto[Option[api.data.backup.Backup.File]])
                .withFieldConst(_.counts, counts)
                .withFieldConst(_.tally, quantities(tally))
                .withFieldConst(_.reviews, reviews.transformInto[Option[Vector[WireMerge.Text]]])
                .withFieldConst(_.logEntry, logEntry.map(WireMerge.Count.lift.carried(_)))
                .withFieldConst(_.replanChanges, changes.transformInto[Option[WireMerge.Count]])
                .withFieldConst(_.problems, diagnostics)
                .withFieldConst(_.issues, questions)
                .withFieldComputed(_.mergeId, _.mergeId.map(WireMerge.Uid.lift.carried(_)))
                .transform
              (None, Some(result))
          Right(
            WireHistory.Detail(
              info(value.merge),
              merged,
              imported,
              value.resolutions.map(merges.resolution),
              merges.resolution(Resolution(value.remembered, None, None)).resolve
            )
          )

    private def notice(value: Report.Notice): Either[Problems, HistoricalProblem] =
      val group = WireProblem.Group.lift.carried(value.group)
      val kind = WireProblem.Case.lift.carried(value.kind)
      HistoricalProblem.Payload
        .read(group, kind, HistoricalProblem.Payload.lift.carried(value.data))
        .toRight(NonEmptyVector.one(Historical.Unexposed(group = value.group, kind = value.kind)))
        .map(data => HistoricalProblem(group, kind, data, value.text.transformInto[WireProblem.Text]))

    private def quantities(value: Map[PlanMerge.Count, Report.Count]): WireHistory.Tally =
      def count(key: PlanMerge.Count): WireMerge.Count =
        value.getOrElse(key, Report.Count(0)).transformInto[WireMerge.Count]
      WireHistory.Tally(
        sourcesMerged = count(PlanMerge.Count.SourcesMerged),
        sourcesByScore = count(PlanMerge.Count.SourcesByScore),
        sourcesRenamed = count(PlanMerge.Count.SourcesRenamed),
        aliases = count(PlanMerge.Count.Aliases),
        findingsMerged = count(PlanMerge.Count.FindingsMerged),
        assetsMerged = count(PlanMerge.Count.AssetsMerged),
        attestationsReanchored = count(PlanMerge.Count.AttestationsReanchored),
        attestationsDropped = count(PlanMerge.Count.AttestationsDropped),
        selfLoopsDropped = count(PlanMerge.Count.SelfLoopsDropped),
        articlesThreeWay = count(PlanMerge.Count.ArticlesThreeWay),
        articlesFastForward = count(PlanMerge.Count.ArticlesFastForward),
        articlesBoth = count(PlanMerge.Count.ArticlesBoth),
        articlesFromFile = count(PlanMerge.Count.ArticlesFromFile),
        eventsMerged = count(PlanMerge.Count.EventsMerged),
        goalsMerged = count(PlanMerge.Count.GoalsMerged),
        queueMerged = count(PlanMerge.Count.QueueMerged),
        redirects = count(PlanMerge.Count.Redirects),
        placesMerged = count(PlanMerge.Count.PlacesMerged),
        periodsMerged = count(PlanMerge.Count.PeriodsMerged)
      )

  object Historical:
    final case class Unexposed(group: PlanQuestions.Text, kind: PlanQuestions.Text) extends Problem derives CanEqual:
      def outcome: Outcome = Outcome.Fault
