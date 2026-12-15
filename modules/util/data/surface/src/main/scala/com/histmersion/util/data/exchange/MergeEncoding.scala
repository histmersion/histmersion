package com.histmersion
package util.data.exchange

import api.data.exchange.{Bundle as WireBundle, Merge as WireMerge}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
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
