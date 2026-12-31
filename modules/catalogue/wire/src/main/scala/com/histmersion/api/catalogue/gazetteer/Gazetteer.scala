package com.histmersion
package api.catalogue.gazetteer

import api.kernel.time.Year
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

object Gazetteer:
  type Key = Key.T
  object Key extends Newtype[String, Pure]

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]

  type Title = Title.T
  object Title extends Newtype[String, Pure]

  type File = File.T
  object File extends Newtype[String, Pure]

  type Present = Present.T
  object Present extends Newtype[Boolean, Pure]:
    private[gazetteer] def lifted(raw: Boolean): Present = carry(raw)
    private[gazetteer] def rawOf(value: Present.T): Boolean = unwrap(value)

  type PinnedVersion = PinnedVersion.T
  object PinnedVersion extends Newtype[String, Pure]

  type ImportedVersion = ImportedVersion.T
  object ImportedVersion extends Newtype[String, Pure]

  type ImportedAt = ImportedAt.T
  object ImportedAt extends Newtype[String, Pure]

  type Places = Places.T
  object Places extends Newtype[Int, Pure]

  type Names = Names.T
  object Names extends Newtype[Int, Pure]

  type Links = Links.T
  object Links extends Newtype[Int, Pure]

  type Licence = Licence.T
  object Licence extends Newtype[String, Pure]

  type Citation = Citation.T
  object Citation extends Newtype[String, Pure]

  final case class SourceInfo(
      key: Key,
      kind: Kind,
      title: Title,
      file: Option[File],
      present: Present,
      pinnedVersion: Option[PinnedVersion],
      importedVersion: Option[ImportedVersion],
      importedAt: Option[ImportedAt],
      places: Option[Places],
      names: Option[Names],
      links: Option[Links],
      licence: Option[Licence],
      citation: Option[Citation],
      periodStart: Option[Year],
      periodEnd: Option[Year]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual

  type Count = Count.T
  object Count extends Newtype[Long, Pure]

  type Message = Message.T
  object Message extends Newtype[String, Pure]

  type Job = Job.T
  object Job extends Newtype[String, Pure]

  final case class ImportResult(
      places: Count,
      names: Count,
      relations: Count,
      failed: Vector[Message],
      job: Option[Job]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual

  final case class RebuildResult(
      links: Count,
      byGeometry: Count,
      byName: Count,
      located: Count,
      unlocated: Count,
      places: Count
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual

  final case class HierarchyResult(
      edgesCreated: Count,
      polygonPlaces: Count,
      pointPlaces: Count,
      job: Job
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema,
        CanEqual

  type Source = Source.T
  object Source extends Newtype[String, Pure]

  type Apply = Apply.T
  object Apply extends Newtype[Boolean, Pure]:
    private[gazetteer] def lifted(raw: Boolean): Apply = carry(raw)
    private[gazetteer] def rawOf(value: Apply.T): Boolean = unwrap(value)

  type DryRun = DryRun.T
  object DryRun extends Newtype[Boolean, Pure]

  type Fetch = Fetch.T
  object Fetch extends Newtype[Boolean, Pure]:
    private[gazetteer] def lifted(raw: Boolean): Fetch = carry(raw)
    private[gazetteer] def rawOf(value: Fetch.T): Boolean = unwrap(value)

  type KindHint = KindHint.T
  object KindHint extends Newtype[String, Pure]

  type Batch = Batch.T
  object Batch extends Newtype[Int, Pure]

  type Dataset = Dataset.T
  object Dataset extends Newtype[String, Pure]
