package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.stored.CandidatePassageJson
import domain.catalogue.events.{Event, EventImportService, EventService, PostgresEventRepository}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator

import com.augustnagro.magnum.sql

final class PostgresEventLinkRepository(
    events: PostgresEventRepository
) extends EventLinkService.Repository:
  private def statusOf(raw: String): Option[Event.Candidate.Status] = raw match
    case "proposed"  => Some(Event.Candidate.Status.Proposed)
    case "confirmed" => Some(Event.Candidate.Status.Confirmed)
    case "rejected"  => Some(Event.Candidate.Status.Rejected)
    case _           => None

  private def statusWire(status: Event.Candidate.Status): String = status match
    case Event.Candidate.Status.Proposed  => "proposed"
    case Event.Candidate.Status.Confirmed => "confirmed"
    case Event.Candidate.Status.Rejected  => "rejected"

  def candidates(id: Event.Id, rejected: EventLinkService.Rejected)(using
      ReadTx
  ): Either[Problems, Vector[Event.Candidate]] =
    val listed = rejected == EventLinkService.Rejected.Listed
    for
      rows <-
        sql"""SELECT c.event_id, c.citekey, c.score, c.status, s.title
              FROM event_link_candidates c JOIN sources s ON s.citekey = c.citekey
              WHERE c.event_id = $id AND ($listed OR c.status <> 'rejected')
              ORDER BY c.status = 'confirmed' DESC, c.score DESC, c.citekey"""
          .query[((Event.Id, Event.Citekey, Double, String), Option[String])]
          .rows
      findings <-
        sql"SELECT c.citekey, f FROM event_link_candidates c, unnest(c.findings) f WHERE c.event_id = $id"
          .query[(Event.Citekey, String)]
          .rows
      passages <-
        sql"""SELECT c.citekey, p->>'name', p->>'quote', (p->>'start')::bigint, (p->>'end')::bigint, p->>'context'
              FROM event_link_candidates c, jsonb_array_elements(c.passages) p
              WHERE c.event_id = $id"""
          .query[((Event.Citekey, String, String), (Long, Long, String))]
          .rows
      reasons <-
        sql"SELECT c.citekey, r FROM event_link_candidates c, unnest(c.reasons) r WHERE c.event_id = $id"
          .query[(Event.Citekey, String)]
          .rows
    yield
      val findingsBy = findings.groupMap(_._1)(_._2)
      val passagesBy = passages.groupMap(_._1._1) { case ((_, name, quote), (start, end, context)) =>
        Event.Candidate.Passage(
          name = Event.Candidate.Passage.Name.lifted(name),
          quote = Event.Candidate.Passage.Quote.lifted(quote),
          start = Event.Candidate.Passage.Start.lifted(start),
          end = Event.Candidate.Passage.End.lifted(end),
          context = Event.Candidate.Passage.Context.lifted(context)
        )
      }
      val reasonsBy = reasons.groupMap(_._1)(_._2)
      rows.flatMap { case ((eventId, citekey, score, status), title) =>
        statusOf(status).map { parsed =>
          Event.Candidate(
            eventId = eventId,
            citekey = citekey,
            score = Event.Candidate.Score.lifted(score),
            status = parsed,
            findings = findingsBy.getOrElse(citekey, Vector.empty).map(Event.Candidate.Finding.lifted(_)),
            passages = passagesBy.getOrElse(citekey, Vector.empty),
            reasons = reasonsBy.getOrElse(citekey, Vector.empty).map(Event.Candidate.Reason.lifted(_)),
            title = title.map(Event.Candidate.Title.lifted(_))
          )
        }
      }

  def saveCandidates(id: Event.Id, cs: Vector[Event.Candidate])(using WriteTx, Creator): Either[Problems, Unit] =
    val creator = summon[Creator]
    val _ = sql"DELETE FROM event_link_candidates WHERE event_id = $id AND status = 'proposed'".update.written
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
      sql"UPDATE event_link_candidates SET status = ${statusWire(status)} WHERE event_id = $id AND citekey = $citekey".update.written > 0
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
      names <- sql"SELECT unnest(e.names) FROM events e WHERE e.id = $id".query[Event.Names].rows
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
    sql"SELECT 1 FROM attestations WHERE target_type = 'event' AND target_id = $id AND citekey = $citekey"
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
                    (SELECT 1 FROM attestations a WHERE a.target_type = 'event' AND a.target_id = e.id AND a.citekey = ANY($found::text[]))))"""
            case None => notChecked
      ids <- sql"SELECT e.id FROM events e WHERE $where ORDER BY e.id LIMIT $size".query[Event.Id].rows
    yield ids
