package com.histmersion
package util.data.stored

import domain.kernel.entity.Id
import kernel.boundary.json.NewtypeJson.given
import util.data.exchange.{Bundle, Entry}
import util.database.Schema
import util.identity.Origin

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec

final private[data] case class StoredManifest(
    format: Bundle.Format,
    formatVersion: Bundle.Version,
    schemaVersion: Schema.Version,
    bundleId: Id[Bundle],
    instance: StoredManifest.Instance,
    since: Option[Bundle.Time],
    asOf: Option[Bundle.Time],
    files: Vector[StoredManifest.File],
    blobs: StoredManifest.Blobs,
    reference: StoredManifest.Reference
) derives KindlingsJsonValueCodec:
  def model: Bundle.Manifest = Bundle.Manifest(
    format,
    formatVersion,
    schemaVersion,
    bundleId,
    Bundle.Instance(instance.id, instance.label),
    since = since,
    asOf = asOf,
    files.map(file => Bundle.File(file.path, file.lines, file.bytes, file.sha256)),
    Bundle.Blobs(blobs.count, blobs.bytes),
    reference.model
  )

private[data] object StoredManifest:
  final case class Instance(id: Id[Origin], label: Option[Origin.Label]) derives KindlingsJsonValueCodec
  final case class File(path: Entry.Name, lines: Bundle.File.Lines, bytes: Bundle.Bytes, sha256: Bundle.Digest)
      derives KindlingsJsonValueCodec
  final case class Blobs(count: Bundle.Blobs.Count, bytes: Bundle.Bytes) derives KindlingsJsonValueCodec
  final case class Reference(
      places: Bundle.Reference.Count,
      placesDigest: Option[Bundle.Reference.Digest],
      periods: Bundle.Reference.Count,
      periodsDigest: Option[Bundle.Reference.Digest]
  ) derives KindlingsJsonValueCodec:
    def model: Bundle.Reference =
      Bundle.Reference(
        places = places,
        placesDigest = placesDigest,
        periods = periods,
        periodsDigest = periodsDigest
      )

  def of(manifest: Bundle.Manifest): StoredManifest = StoredManifest(
    manifest.format,
    manifest.formatVersion,
    manifest.schemaVersion,
    manifest.bundleId,
    Instance(manifest.instance.id, manifest.instance.label),
    since = manifest.since,
    asOf = manifest.asOf,
    manifest.files.map(file => File(file.path, file.lines, file.bytes, file.sha256)),
    Blobs(manifest.blobs.count, manifest.blobs.bytes),
    Reference(
      places = manifest.reference.places,
      placesDigest = manifest.reference.placesDigest,
      periods = manifest.reference.periods,
      periodsDigest = manifest.reference.periodsDigest
    )
  )
