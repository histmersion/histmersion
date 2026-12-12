package com.histmersion.domain.library.acquisition.stored

import com.augustnagro.magnum.{sql, Frag}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.acquisition.{Candidate, Worklist}
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.nonempty.NonEmptyVector

final case class CandidateRow(
    id: Candidate.Id,
    goal: Worklist.Goal,
    doi: Candidate.Doi,
    title: Candidate.Title,
    year: Option[Year],
    authors: Vector[Candidate.Author],
    venue: Option[Candidate.Venue],
    abstractText: Option[Candidate.Abstract],
    isOa: Boolean,
    arxiv: Option[Candidate.Arxiv],
    foundBy: Vector[Candidate.FoundBy],
    state: Candidate.State.Wire,
    firstSeen: Worklist.Time,
    lastSeen: Worklist.Time,
    creator: String
):
  def candidate: Either[Problems, Candidate] =
    for
      known <- Candidate.State.values.find(_.wire == state).toRight(CandidateRow.unreadable(Schema.Column("state")))
      by <- StoredCreator.read(creator).toRight(CandidateRow.unreadable(Schema.Column("creator")))
    yield Candidate(
      id,
      goal,
      doi,
      title,
      year,
      authors,
      venue,
      abstractText,
      if isOa then Candidate.OpenAccess.Open else Candidate.OpenAccess.Closed,
      arxiv,
      foundBy,
      known,
      firstSeen = firstSeen,
      lastSeen = lastSeen,
      by
    )

object CandidateRow:
  type Tuple = (
      (Candidate.Id, Worklist.Goal, Candidate.Doi, Candidate.Title),
      (Option[Year], Vector[Candidate.Author], Option[Candidate.Venue], Option[Candidate.Abstract]),
      (Boolean, Option[Candidate.Arxiv], Vector[Candidate.FoundBy], Candidate.State.Wire),
      (Worklist.Time, Worklist.Time, String)
  )
  def fromTuple(tuple: Tuple): CandidateRow =
    CandidateRow(
      id = tuple._1._1,
      goal = tuple._1._2,
      doi = tuple._1._3,
      title = tuple._1._4,
      year = tuple._2._1,
      authors = tuple._2._2,
      venue = tuple._2._3,
      abstractText = tuple._2._4,
      isOa = tuple._3._1,
      arxiv = tuple._3._2,
      foundBy = tuple._3._3,
      state = tuple._3._4,
      firstSeen = tuple._4._1,
      lastSeen = tuple._4._2,
      creator = tuple._4._3
    )

  def columns: Frag = sql"""id, goal, doi, title, year::bigint, authors, venue, abstract, is_oa, arxiv_id,
    found_by, state, first_seen, last_seen, creator::text"""
  def unreadable(column: Schema.Column): Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(table = Schema.Table("source_candidates"), column = column))
  def decoded(rows: Vector[CandidateRow]): Either[Problems, Vector[Candidate]] =
    val read = rows.map(_.candidate)
    NonEmptyVector.from(read.flatMap(_.left.toOption.toVector.flatMap(_.toVector))).toLeft(read.flatMap(_.toOption))
