package com.histmersion
package util.data.exchange

import api.data.exchange.Bundle as WireBundle
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.database.Schema
import util.identity.Origin
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import io.scalaland.chimney.dsl.*

final class ManifestEncoding extends Bundle.Manifests:
  def encoded(manifest: Bundle.Manifest): Bundle.Payload = Bundle.Payload.read(writeToString(wire(manifest)))
  def decoded(payload: Bundle.Payload): Either[Problems, Bundle.Manifest] =
    try model(readFromString[WireBundle.Manifest](Bundle.Payload.text(payload)))
    catch case _: JsonReaderException => Left(NonEmptyVector.one(Bundle.Refused.InvalidManifest))

  def wire(value: Bundle.Manifest): WireBundle.Manifest = value
    .into[WireBundle.Manifest]
    .withFieldComputed(_.schemaVersion, value => WireBundle.SchemaVersion.lift.carried(value.schemaVersion))
    .withFieldComputed(_.bundleId, value => WireBundle.Id.lift.carried(value.bundleId))
    .withFieldComputed(_.instance, value => instance(value.instance))
    .withFieldComputed(
      _.files,
      value =>
        value.files.map(file =>
          file
            .into[WireBundle.File]
            .withFieldComputed(_.path, value => WireBundle.File.Path.lift.carried(value.path))
            .transform
        )
    )
    .transform

  def instance(value: Bundle.Instance): WireBundle.Instance = value
    .into[WireBundle.Instance]
    .withFieldComputed(_.id, value => WireBundle.Instance.Id.lift.carried(value.id))
    .transform

  private def model(value: WireBundle.Manifest): Either[Problems, Bundle.Manifest] =
    val parsed = value.files.map { file =>
      for
        bytes <- Bundle.Bytes.lift.parsed(file.bytes).left.map(_ => NonEmptyVector.one(Bundle.Refused.InvalidManifest))
        digest <- Bundle.Digest.lift
          .parsed(file.sha256)
          .left
          .map(_ => NonEmptyVector.one(Bundle.Refused.InvalidManifest))
      yield file
        .into[Bundle.File]
        .withFieldComputed(_.path, value => Entry.Name.lift.carried(value.path))
        .withFieldConst(_.bytes, bytes)
        .withFieldConst(_.sha256, digest)
        .transform
    }
    for
      files <- NonEmptyVector
        .from(parsed.collect { case Left(problems) => problems }.flatMap(_.toVector))
        .toLeft(parsed.collect { case Right(file) => file })
      bytes <- Bundle.Bytes.lift
        .parsed(value.blobs.bytes)
        .left
        .map(_ => NonEmptyVector.one(Bundle.Refused.InvalidManifest))
    yield value
      .into[Bundle.Manifest]
      .withFieldComputed(_.schemaVersion, value => Schema.Version.lift.carried(value.schemaVersion))
      .withFieldComputed(_.bundleId, value => Id.lift[Bundle].carried(value.bundleId))
      .withFieldComputed(
        _.instance,
        value =>
          value.instance
            .into[Bundle.Instance]
            .withFieldComputed(_.id, value => Id.lift[Origin].carried(value.id))
            .transform
      )
      .withFieldConst(_.files, files)
      .withFieldComputed(_.blobs, value => value.blobs.into[Bundle.Blobs].withFieldConst(_.bytes, bytes).transform)
      .transform
