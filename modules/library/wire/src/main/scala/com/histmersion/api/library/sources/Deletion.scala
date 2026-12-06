package com.histmersion.api.library.sources

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.library.Citekey
import com.histmersion.api.library.citations.Edge
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Deletion(
    citekey: Citekey,
    title: Source.Title,
    applied: Deletion.Applied,
    blockers: Vector[Deletion.Blocker],
    counts: Vector[Deletion.Count],
    aliases: Vector[Citekey],
    edgesIn: Vector[Deletion.Citing],
    coverage: Vector[Deletion.Coverage],
    files: Vector[Deletion.File],
    filesFailed: Vector[Deletion.File],
    mentions: Vector[Deletion.Mention],
    calibreId: Option[Source.CalibreId],
    logEntry: Option[Deletion.LogEntry]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Deletion:
  type Applied = Applied.T
  object Applied extends Newtype[Boolean, Pure]

  enum Part derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("findings") case Findings
    @named("finding-places") case FindingPlaces
    @named("edges-out") case EdgesOut
    @named("parked-edges-out") case ParkedOut
    @named("edges-in") case EdgesIn
    @named("chunks") case Chunks
    @named("assets") case Assets
    @named("asset-links") case AssetLinks
    @named("asset-links-to") case AssetLinksTo
    @named("attestations") case Attestations
    @named("attestations-of") case AttestationsOf
    @named("assessments") case Assessments
    @named("aliases") case Aliases
    @named("identifiers") case Identifiers
    @named("event-datings") case EventDatings
    @named("goal-links") case GoalLinks
    @named("coverage-reasons") case CoverageReasons

  enum Kind derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("article") case Article
    @named("event") case Event
    @named("event-edge") case EventEdge
    @named("event-participant") case EventParticipant
    @named("job") case Job

  type Rows = Rows.T
  object Rows extends Newtype[Int, Pure]

  final case class Count(part: Part, rows: Rows) derives KindlingsJsonValueCodec, KindlingsSchema

  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Title = Title.T
  object Title extends Newtype[String, Pure]

  final case class Blocker(kind: Kind, id: Id, title: Option[Title]) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Citing(src: Citekey, dst: Citekey, kind: Edge.Kind) derives KindlingsJsonValueCodec, KindlingsSchema

  type Coverage = Coverage.T
  object Coverage extends Newtype[String, Pure]

  type File = File.T
  object File extends Newtype[String, Pure]

  type Mention = Mention.T
  object Mention extends Newtype[Int, Pure]

  type LogEntry = LogEntry.T
  object LogEntry extends Newtype[Int, Pure]
