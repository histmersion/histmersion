package com.histmersion
package util.data.exchange

import api.data.exchange.Bundle as WireBundle
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import operations.registry.Answers
import util.data.maintenance.Permit
import util.identity.{Origin, OriginService}
import util.nonempty.NonEmptyVector
import util.runtime.{Request, Response}

import io.scalaland.chimney.dsl.*

import scala.caps.SharedCapability

final class BundleControllers(
    service: BundleService,
    origins: OriginService,
    answers: Answers,
    permit: Permit
) extends SharedCapability:
  private val manifests = ManifestEncoding()
  def create(since: Option[WireBundle.Time])(using Granted.SettingsWrite): Either[Problems, WireBundle.Export] =
    service.create(Bundle.Scope(since.map(Bundle.Time.lift.carried(_)))).map(exported)

  def describe(digest: WireBundle.Digest)(using Granted.SettingsRead): Either[Problems, WireBundle.Export] =
    parsed(digest).flatMap(service.describe).map(exported)

  def verify(request: Request^)(using Granted.SettingsRead): Either[Problems, WireBundle.Verified] =
    service
      .verify(input(request))
      .map(
        _.into[WireBundle.Verified]
          .withFieldComputed(_.manifest, value => value.manifest.map(manifest))
          .withFieldComputed(
            _.ok,
            value => if value.ok == Bundle.Check.Passed then WireBundle.Ok.passed else WireBundle.Ok.failed
          )
          .withFieldComputed(_.problems, value => value.problems.flatMap(_.toVector).map(answers.wire))
          .transform
      )

  def upload(request: Request^)(using Granted.SettingsWrite): Either[Problems, WireBundle.Upload] =
    service
      .upload(input(request))
      .map(
        _.into[WireBundle.Upload]
          .withFieldComputed(_.manifest, value => value.manifest.map(manifest))
          .withFieldComputed(_.problems, value => value.problems.flatMap(_.toVector).map(answers.wire))
          .transform
      )

  def instance()(using Granted.SettingsRead): Either[Problems, WireBundle.Instance.Info] =
    val _ = summon[Granted.SettingsRead]
    origins.here().map(manifests.info)

  def label(change: WireBundle.Label.Change)(using
      Granted.SettingsWrite
  ): Either[Problems, WireBundle.Instance.Info] =
    permit(Permit.Operation.Bundle)(
      origins
        .label(
          expected = change.expected.map(Origin.Label.lift.carried(_)),
          label = change.label.map(Origin.Label.lift.carried(_))
        )
        .map(manifests.info)
    )

  def streamed(since: Option[WireBundle.Time], response: Response^)(using
      Granted.SettingsWrite
  ): Either[Problems, Unit] =
    val output = new Bundle.Output:
      def write(bytes: Bundle.Part): Either[Problems, Unit] = response.write(Bundle.Part.vector(bytes))
    service.write(Bundle.Scope(since.map(Bundle.Time.lift.carried(_))), output).map(_ => ())

  def stream(digest: WireBundle.Digest, response: Response^)(using Granted.SettingsRead): Either[Problems, Unit] =
    parsed(digest).flatMap { parsed =>
      service.download(parsed) { input =>
        var result: Either[Problems, Unit] = Right(())
        var ended = false
        while !ended && result.isRight do
          input.next() match
            case Left(problems)     => result = Left(problems)
            case Right(None)        => ended = true
            case Right(Some(bytes)) => result = response.write(Bundle.Part.vector(bytes))
        result
      }
    }

  private def parsed(digest: WireBundle.Digest): Either[Problems, Bundle.Digest] =
    Bundle.Digest.lift.parsed(digest).left.map(_ => NonEmptyVector.one(Bundle.Refused.InvalidManifest))

  private def manifest(value: Bundle.Manifest): WireBundle.Manifest = manifests.wire(value)

  private def exported(value: Bundle.Export): WireBundle.Export =
    value
      .into[WireBundle.Export]
      .withFieldComputed(_.manifest, value => manifest(value.manifest))
      .withFieldComputed(_.problems, value => value.problems.flatMap(_.toVector).map(answers.wire))
      .transform

  private def input(request: Request^): Bundle.Input^ =
    new Bundle.Input:
      def next(): Either[Problems, Option[Bundle.Part]] =
        request.next().map(_.map(Bundle.Part.from))
