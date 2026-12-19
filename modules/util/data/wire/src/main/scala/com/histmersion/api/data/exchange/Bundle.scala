package com.histmersion
package api.data.exchange

import api.data.backup.Backup
import api.kernel.Markdown
import api.kernel.problem.Problem
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.Schema.annotations.encodedName

import java.time.Instant
import java.util.UUID

object Bundle:
  export Backup.{Bytes, Digest}

  type Id = Id.T
  object Id extends Newtype[UUID, Pure]
  type Format = Format.T
  object Format extends Newtype[String, Pure]
  type Version = Version.T
  object Version extends Newtype[Int, Pure]
  type SchemaVersion = SchemaVersion.T
  object SchemaVersion extends Newtype[String, Pure]
  type Time = Time.T
  object Time extends Newtype[Instant, Pure]
  type Label = Label.T
  object Label extends Newtype[String, Pure]:
    import kernel.boundary.json.WireConfig.Strict.given
    @encodedName("BundleLabel")
    final case class Change(expected: Option[Label], label: Option[Label])
        derives KindlingsJsonValueCodec,
          KindlingsSchema
  type Ok = Ok.T
  object Ok extends Newtype[Boolean, Pure]:
    def passed: Ok = Ok(literal = true)
    def failed: Ok = Ok(literal = false)

  @encodedName("BundleInstance")
  final case class Instance(id: Instance.Id, label: Option[Label]) derives KindlingsJsonValueCodec, KindlingsSchema
  object Instance:
    type Id = Id.T
    object Id extends Newtype[UUID, Pure]

    @encodedName("InstanceInfo")
    final case class Info(id: Id, label: Option[Label], createdAt: Info.CreatedAt)
        derives KindlingsJsonValueCodec,
          KindlingsSchema
    object Info:
      type CreatedAt = CreatedAt.T
      object CreatedAt extends Newtype[String, Pure]

  @encodedName("BundleFile")
  final case class File(path: File.Path, lines: File.Lines, bytes: Bytes, sha256: Digest)
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  object File:
    type Path = Path.T
    object Path extends Newtype[String, Pure]
    type Lines = Lines.T
    object Lines extends Newtype[Int, Pure]

  @encodedName("BundleBlobs")
  final case class Blobs(count: Blobs.Count, bytes: Bytes) derives KindlingsJsonValueCodec, KindlingsSchema
  object Blobs:
    type Count = Count.T
    object Count extends Newtype[Int, Pure]

  @encodedName("BundleReference")
  final case class Reference(
      places: Reference.Count,
      placesDigest: Option[Reference.Digest],
      periods: Reference.Count,
      periodsDigest: Option[Reference.Digest]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  object Reference:
    type Count = Count.T
    object Count extends Newtype[Int, Pure]
    type Digest = Digest.T
    object Digest extends Newtype[String, Pure]

  @encodedName("BundleManifest")
  final case class Manifest(
      format: Format,
      formatVersion: Version,
      schemaVersion: SchemaVersion,
      bundleId: Id,
      instance: Instance,
      since: Option[Time],
      asOf: Option[Time],
      files: Vector[File],
      blobs: Blobs,
      reference: Reference
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("BundleExport")
  final case class Export(sha256: Digest, bytes: Bytes, manifest: Manifest, problems: Vector[Problem])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("BundleVerifyResult")
  final case class Verified(ok: Ok, manifest: Option[Manifest], blobsChecked: Blobs.Count, problems: Vector[Problem])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("BundleUpload")
  final case class Upload(sha256: Digest, bytes: Bytes, manifest: Option[Manifest], problems: Vector[Problem])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  def exported(result: Export): Markdown =
    Markdown.lines(
      Vector(s"Bundle `${result.sha256.shown}`: ${result.bytes.shown} bytes.") ++ result.problems.map(_.text.shown)
    )
  def verified(result: Verified): Markdown = Markdown.lines(
    Vector(
      if result.ok == Ok(literal = true) then "Bundle verified." else "Bundle verification failed."
    ) ++ result.problems.map(_.text.shown)
  )
  def uploaded(result: Upload): Markdown = Markdown.lines(
    Vector(s"Uploaded bundle `${result.sha256.shown}` (${result.bytes.shown} bytes).") ++ result.problems.map(
      _.text.shown
    )
  )
  def instance(result: Instance.Info): Markdown =
    Markdown.lines(
      Vector(s"Instance `${result.id.shown}`") ++ result.label.map(label => s"Label: ${label.shown}") :+
        s"Created: ${result.createdAt.shown}"
    )
