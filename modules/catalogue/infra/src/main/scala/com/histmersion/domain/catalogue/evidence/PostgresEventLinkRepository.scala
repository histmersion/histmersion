package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.stored.CandidatePassageJson
import domain.catalogue.events.{Event, EventImportService, EventService, PostgresEventRepository}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import com.github.plokhotnyuk.jsoniter_scala.core.JsonReaderException

final class PostgresEventLinkRepository(
    events: PostgresEventRepository
) extends EventLinkService.Repository:
  private def unreadable(column: Schema.Column): Problems =
    NonEmptyVector.one(
      DatabaseProblem.Unreadable(table = Schema.Table("event_link_candidates"), column = column)
    )

  private def traversed[A, B](items: Vector[A])(each: A => Either[Problems, B]): Either[Problems, Vector[B]] =
    val read = items.map(each)
    NonEmptyVector.from(read.flatMap(_.left.toOption.toVector.flatMap(_.toVector))).toLeft(read.flatMap(_.toOption))

  def candidates(id: Event.Id, rejected: EventLinkService.Rejected)(using
      ReadTx
  ): Either[Problems, Vector[Event.Candidate]] =
    val listed = rejected == EventLinkService.Rejected.Listed
    for
      rows <-
        sql"""SELECT c.event_id, c.citekey, c.score, c.status, s.title
              FROM event_link_candidates c JOIN sources s ON s.citekey = c.citekey
              WHERE c.event_id = $id AND ($listed OR c.status <> ${Event.Candidate.Status.Rejected.wire})
              ORDER BY c.status = ${Event.Candidate.Status.Confirmed.wire} DESC, c.score DESC, c.citekey COLLATE "C""""
          .query[((Event.Id, Event.Citekey, Double, Event.Candidate.Status.Wire), Option[String])]
          .rows
      findings <-
        sql"""SELECT c.citekey, f.word, f.ord FROM event_link_candidates c,
              unnest(c.findings) WITH ORDINALITY AS f(word, ord)
              WHERE c.event_id = $id
              ORDER BY c.citekey COLLATE "C", f.ord"""
          .query[(Event.Citekey, String, Long)]
          .rows
      passages <-
        sql"""SELECT c.citekey, c.passages::text FROM event_link_candidates c
              WHERE c.event_id = $id
              ORDER BY c.citekey COLLATE "C""""
          .query[(Event.Citekey, String)]
          .rows
      reasons <-
        sql"""SELECT c.citekey, r.word, r.ord FROM event_link_candidates c,
              unnest(c.reasons) WITH ORDINALITY AS r(word, ord)
              WHERE c.event_id = $id
              ORDER BY c.citekey COLLATE "C", r.ord"""
          .query[(Event.Citekey, String, Long)]
          .rows
      decodedPassages <- traversed(passages) { case (citekey, document) =>
        try Right(citekey -> CandidatePassageJson.read(document))
        catch case _: JsonReaderException => Left(unreadable(Schema.Column("passages")))
      }
      decoded <- traversed(rows) { case ((eventId, citekey, score, status), title) =>
        Event.Candidate.Status.parse(status) match
          case Some(parsed) =>
            Right(
              Event.Candidate(
                eventId = eventId,
                citekey = citekey,
                score = Event.Candidate.Score.lifted(score),
                status = parsed,
                findings =
                  findings.collect { case (ck, word, _) if ck == citekey => Event.Candidate.Finding.lifted(word) },
                passages = decodedPassages.find(_._1 == citekey).map(_._2).getOrElse(Vector.empty),
                reasons =
                  reasons.collect { case (ck, word, _) if ck == citekey => Event.Candidate.Reason.lifted(word) },
                title = title.map(Event.Candidate.Title.lifted(_))
              )
            )
          case None => Left(unreadable(Schema.Column("status")))
      }
    yield decoded

  def saveCandidates(id: Event.Id, cs: Vector[Event.Candidate])(using WriteTx, Creator): Either[Problems, Unit] =
    val creator = summon[Creator]
    val _ =
      sql"DELETE FROM event_link_candidates WHERE event_id = $id AND status = ${Event.Candidate.Status.Proposed.wire}".update.written
    cs.foreach { c =>
      val _ =
        sql"""INSERT INTO event_link_candidates (event_id, citekey, score, findings, passages, reasons, creator)
              VALUES ($id, ${c.citekey}, ${c.score}, ${c.findings}::text[], ${CandidatePassageJson
            .written(c.passages)}::jsonb, ${c.reasons}::text[], ${StoredCreator.written(creator)}::jsonb)
              ON CONFLICT (event_id, citekey) DO UPDATE SET score = EXCLUDED.score, findings = EXCLUDED.findings,
                passages = EXCLUDED.passages, reasons = EXCLUDED.reasons, computed_at = now()""".update.written
    }
    val _ =
      sql"""INSERT INTO event_link_checks (event_id) VALUES ($id)
            ON CONFLICT (event_id) DO UPDATE SET checked_at = now()""".update.written
    Right(())

  def setStatus(id: Event.Id, citekey: Event.Citekey, status: Event.Candidate.Status)(using
      WriteTx
  ): Either[Problems, Boolean] =
    Right(
      sql"UPDATE event_link_candidates SET status = ${status.wire} WHERE event_id = $id AND citekey = $citekey".update.written > 0
    )

  def isChecked(id: Event.Id)(using ReadTx): Either[Problems, Boolean] =
    sql"SELECT 1 FROM event_link_checks WHERE event_id = $id".query[Int].rows.map(_.nonEmpty)

  def nearFindings(
      id: Event.Id,
      km: EventService.Tolerance.Km,
      years: EventService.Tolerance.Years,
      limit: EventService.Limit
  )(using ReadTx): Either[Problems, Vector[Event.FindingRef]] =
    events.nearFindingsPublic(id, km, years, limit)

  def namesOf(id: Event.Id)(using ReadTx): Either[Problems, Option[Vector[String]]] =
    for
      label <- sql"SELECT e.label FROM events e WHERE e.id = $id".query[Event.Label].rows.map(_.headOption)
      names <-
        sql"""SELECT n.word FROM events e, unnest(e.names) WITH ORDINALITY AS n(word, ord)
              WHERE e.id = $id ORDER BY n.ord"""
          .query[Event.Names]
          .rows
    yield label.map(l => Event.Label.rawOf(l) +: names.map(Event.Names.rawOf).filterNot(_ == Event.Label.rawOf(l)))

  def labelOf(id: Event.Id)(using ReadTx): Either[Problems, Option[Event.Label]] =
    sql"SELECT e.label FROM events e WHERE e.id = $id".query[Event.Label].rows.map(_.headOption)

  def citekeyOf(id: Event.Id)(using ReadTx): Either[Problems, Option[Event.Citekey]] =
    sql"SELECT e.citekey FROM events e WHERE e.id = $id"
      .query[Option[Event.Citekey]]
      .rows
      .map(_.headOption.flatten)

  def renamedTo(id: Event.Id)(using ReadTx): Either[Problems, Option[Event.Id]] =
    events.renamedTo(id)

  def attests(id: Event.Id, citekey: Event.Citekey)(using ReadTx): Either[Problems, Boolean] =
    sql"SELECT 1 FROM attestations WHERE target_type = ${Attestation.TargetType.Event.wire} AND target_id = $id AND citekey = $citekey"
      .query[Int]
      .rows
      .map(_.nonEmpty)

  def eventsToCheck(
      all: EventImportService.All,
      event: Option[Event.Id],
      limit: Option[Int],
      query: Event.Query,
      sources: Event.Query.SourceFilter
  )(using ReadTx): Either[Problems, Vector[Event.Id]] =
    for
      keys <- sources.sourceKeys(query.filter, query.scope)
      size = limit.getOrElse(1000).max(1)
      where = event match
        case Some(one) => sql"e.id = $one"
        case None      =>
          val notChecked =
            if EventImportService.All.rawOf(all) then sql"TRUE"
            else sql"NOT EXISTS (SELECT 1 FROM event_link_checks k WHERE k.event_id = e.id)"
          keys match
            case Some(found) =>
              sql"""($notChecked AND (e.citekey = ANY($found::text[]) OR EXISTS
                    (SELECT 1 FROM attestations a WHERE a.target_type = ${Attestation.TargetType.Event.wire} AND a.target_id = e.id AND a.citekey = ANY($found::text[]))))"""
            case None => notChecked
      ids <- sql"SELECT e.id FROM events e WHERE $where ORDER BY e.id COLLATE \"C\" LIMIT $size".query[Event.Id].rows
    yield ids
