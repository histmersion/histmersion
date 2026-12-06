package com.histmersion.api.library.acquisition

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.api.kernel.problem.Problem
import com.histmersion.api.kernel.time.Year
import com.histmersion.kernel.Newtype
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import java.time.LocalDate

final case class Candidate(
    id: Candidate.Id,
    goal: Worklist.Goal,
    doi: Candidate.Doi,
    title: Candidate.Title,
    year: Option[Year],
    authors: Vector[Candidate.Author],
    venue: Option[Candidate.Venue],
    abstractText: Option[Candidate.Abstract],
    isOa: Candidate.OpenAccess,
    arxivId: Option[Candidate.Arxiv],
    foundBy: Vector[Candidate.FoundBy],
    state: Candidate.State,
    firstSeen: Worklist.At,
    lastSeen: Worklist.At
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Candidate:
  type Id = Id.T
  object Id extends Newtype[Long, Pure]
  type Doi = Doi.T
  object Doi extends Newtype[String, Pure]
  type Title = Title.T
  object Title extends Newtype[String, Pure]
  type Author = Author.T
  object Author extends Newtype[String, Pure]
  type Venue = Venue.T
  object Venue extends Newtype[String, Pure]
  type Abstract = Abstract.T
  object Abstract extends Newtype[String, Pure]
  type OpenAccess = OpenAccess.T
  object OpenAccess extends Newtype[Boolean, Pure]
  type Arxiv = Arxiv.T
  object Arxiv extends Newtype[String, Pure]
  type FoundBy = FoundBy.T
  object FoundBy extends Newtype[String, Pure]
  type State = State.T
  object State extends Newtype[String, Pure]
  type Count = Count.T
  object Count extends Newtype[Int, Pure]
  type Offset = Offset.T
  object Offset extends Newtype[Int, Pure]
  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]
  type Subject = Subject.T
  object Subject extends Newtype[String, Pure]
  type Index = Index.T
  object Index extends Newtype[String, Pure]
  final case class Listed(
      goal: Option[Worklist.Goal],
      state: State,
      candidates: Vector[Candidate],
      counts: Vector[Tally],
      offset: Offset,
      next: Option[Offset]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Tally(state: State, count: Count) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class Mark(ids: Vector[Id], state: State) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class Marked(state: State, updated: Count) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class Watch(
      goal: Worklist.Goal,
      kind: Kind,
      subject: Subject,
      index: Index,
      watermark: Option[LocalDate],
      lastRun: Option[Worklist.At],
      lastError: Option[NonEmptyVector[Problem]],
      lastFound: Count
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
