package com.histmersion
package util.data.exchange

import api.data.exchange.{Bundle as WireBundle, Merge as WireMerge}
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem, Problems}
import operations.registry.Answers
import util.nonempty.NonEmptyVector
import util.runtime.Live

import io.scalaland.chimney.dsl.*

import scala.caps.SharedCapability

final class MergeControllers(
    bundles: BundleService,
    plans: MergePlans,
    sessions: Session.Service,
    file: Resolution.File,
    settings: Live[MergeSettings],
    answers: Answers
) extends SharedCapability:
  private val encoding = MergeEncoding(answers)

  def plan(request: WireMerge.Plan.Request)(using Granted.SettingsRead): Either[Problems, WireMerge.Plan] =
    for
      digest <- parsed(request.bundle)
      current <- selected(request)
      described <- bundles.describe(digest)
      resolutions <- current.forBundle(described.manifest.bundleId)
      result <- bundles.download(digest)(input => plans.planFile(input, resolutions, settings.current))
    yield encoding.plan(result, current)

  def parse(text: WireMerge.Resolution.Text)(using Granted.SettingsRead): Either[Problems, WireMerge.Resolution] =
    val _ = summon[Granted.SettingsRead]
    file.parse(Resolution.Text.lift.carried(text)).map(value => encoding.resolution(value))

  def session(bundle: WireBundle.Digest)(using Granted.SettingsRead): Either[Problems, WireMerge.Session] =
    parsed(bundle).flatMap(sessions.get).map(encoding.session)

  def put(bundle: WireBundle.Digest, change: WireMerge.Session.Change)(using
      Granted.SettingsWrite
  ): Either[Problems, WireMerge.Session] =
    for
      digest <- parsed(bundle)
      resolutions <- encoding.resolution(change.resolutions)
      result <- sessions.put(digest, Session.Change(change.expected.transformInto[Option[Bundle.Time]], resolutions))
    yield encoding.session(result)

  private def parsed(digest: WireBundle.Digest): Either[Problems, Bundle.Digest] =
    Bundle.Digest.lift.parsed(digest).left.map(_ => NonEmptyVector.one(MergeControllers.Refused.InvalidDigest))

  private def selected(request: WireMerge.Plan.Request): Either[Problems, Resolution] =
    resolved(request.resolutions, request.resolutionFile, request.resolve, request.editions)

  def resolved(
      resolutions: Option[WireMerge.Resolution],
      resolutionFile: Option[WireMerge.Resolution.Text],
      resolve: Option[Vector[WireMerge.Resolution.Flag]],
      editions: Option[WireMerge.Editions]
  ): Either[Problems, Resolution] =
    val direct = resolutions.fold[Either[Problems, Resolution]](Right(Resolution.empty))(encoding.resolution)
    val fromFile = resolutionFile.fold[Either[Problems, Resolution]](Right(Resolution.empty))(text =>
      file.parse(Resolution.Text.lift.carried(text))
    )
    val flags = resolve.toVector.flatten.map(flag => Resolution.Flag.parsed(Resolution.Flag.lift.carried(flag)))
    val errors = direct.left.toOption.toVector.flatMap(_.toVector) ++
      fromFile.left.toOption.toVector.flatMap(_.toVector) ++ flags.flatMap(_.left.toOption).flatMap(_.toVector)
    NonEmptyVector.from(errors) match
      case Some(problems) => Left(problems)
      case None           =>
        for
          base <- direct
          document <- fromFile
        yield base
          .overriddenBy(document)
          .overriddenBy(
            Resolution(
              flags.flatMap(_.toOption),
              editions.transformInto[Option[PlanQuestions.Editions]],
              None
            )
          )

object MergeControllers:
  enum Refused extends Problem derives CanEqual:
    case InvalidDigest, ImportChoice, ArchiveEncoding
    case NeedsApply(reason: PlanQuestions.Text)
    case OpenIssue(title: PlanQuestions.Text)
    def outcome: Outcome = Outcome.Usage
