package com.histmersion.api.jobs

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.problem.Problem
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class JobInfo(
    id: JobInfo.Id,
    kind: JobInfo.Kind,
    status: JobInfo.Status,
    citekey: Option[JobInfo.Citekey],
    progress: Option[JobInfo.Progress],
    problems: Option[NonEmptyVector[Problem]],
    sha256: Option[JobInfo.Sha256],
    createdAt: JobInfo.CreatedAt,
    updatedAt: JobInfo.UpdatedAt,
    acquireItem: Option[JobInfo.AcquireItem],
    detail: Option[JobDetail]
) derives KindlingsJsonValueCodec,
      KindlingsSchema,
      CanEqual

object JobInfo:
  final case class Ingest(citekey: Citekey, sha256: Sha256, acquireItem: Option[Ingest.Item])
      derives KindlingsJsonValueCodec

  object Ingest:
    type Item = Item.T
    object Item extends Newtype[Int, Pure]

  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]:
    val Init: Kind = Kind("init")
    val PlacesFetch: Kind = Kind("places-fetch")
    val PlacesHierarchy: Kind = Kind("places-hierarchy")
    val SiteTypes: Kind = Kind("site-types")
    val BasemapFetch: Kind = Kind("basemap-fetch")

  type Status = Status.T
  object Status extends Newtype[String, Pure]:
    val Queued: Status = Status("queued")
    val Running: Status = Status("running")
    val Paused: Status = Status("paused")
    val Done: Status = Status("done")
    val Failed: Status = Status("failed")
    val Cancelled: Status = Status("cancelled")

  type Citekey = Citekey.T
  object Citekey extends Newtype[String, Pure]

  type Progress = Progress.T
  object Progress extends Newtype[String, Pure]

  type Sha256 = Sha256.T
  object Sha256 extends Newtype[String, Pure]

  type CreatedAt = CreatedAt.T
  object CreatedAt extends Newtype[String, Pure]

  type UpdatedAt = UpdatedAt.T
  object UpdatedAt extends Newtype[String, Pure]

  type AcquireItem = AcquireItem.T
  object AcquireItem extends Newtype[String, Pure]
