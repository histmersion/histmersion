package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.evidence.passages.Passage
import domain.catalogue.events.{Event, EventService}
import domain.catalogue.places.CatalogueState
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import java.util.concurrent.atomic.AtomicReference
import java.util.regex.Pattern

trait EventLinkService:
  def links(id: Event.Id)(using
      Creator
  )(using
      Granted.CatalogueRead,
      Granted.CatalogueWrite
  ): Either[Problems, EventLinkService.Links]
  def candidates(id: Event.Id, rejected: EventLinkService.Rejected)(using
      Granted.CatalogueRead
  ): Either[Problems, Vector[Event.Candidate]]
  def save(id: Event.Id, cs: Vector[Event.Candidate])(using
      Creator
  )(using
      Granted.CatalogueWrite
  ): Either[Problems, Unit]
  def setStatus(id: Event.Id, citekey: Event.Citekey, status: Event.Candidate.Status)(using
      Granted.CatalogueWrite
  ): Either[Problems, Boolean]
  def checked(id: Event.Id)(using Granted.CatalogueRead): Either[Problems, Boolean]

object EventLinkService:
  final case class Links(eventId: Event.Id, label: Event.Label, candidates: Vector[Event.Candidate])

  enum Rejected derives CanEqual:
    case Hidden, Listed

  type Weights = EventMatcher.Weights

  private[catalogue] def kmOf(weights: Weights): EventService.Tolerance.Km =
    EventService.Tolerance.Km.lifted(EventMatcher.Weights.Km.rawOf(weights.km))

  private[catalogue] def yearsOf(weights: Weights): EventService.Tolerance.Years =
    EventService.Tolerance.Years.lifted(EventMatcher.Weights.Years.rawOf(weights.years))

  trait Repository:
    def candidates(id: Event.Id, rejected: Rejected)(using
        ReadTx
    ): Either[Problems, Vector[Event.Candidate]]
    def saveCandidates(id: Event.Id, cs: Vector[Event.Candidate])(using WriteTx, Creator): Either[Problems, Unit]
    def setStatus(id: Event.Id, citekey: Event.Citekey, status: Event.Candidate.Status)(using
        WriteTx
    ): Either[Problems, Boolean]
    def isChecked(id: Event.Id)(using ReadTx): Either[Problems, Boolean]
    def nearFindings(
        id: Event.Id,
        km: EventService.Tolerance.Km,
        years: EventService.Tolerance.Years,
        limit: EventService.Limit
    )(using ReadTx): Either[Problems, Vector[Event.FindingRef]]
    def namesOf(id: Event.Id)(using ReadTx): Either[Problems, Option[Vector[String]]]
    def labelOf(id: Event.Id)(using ReadTx): Either[Problems, Option[Event.Label]]

  def apply(
      transactor: Transactor,
      repository: Repository,
      sources: Passage.Source,
      weights: Weights
  ): EventLinkService =
    Implementation(transactor = transactor, repository = repository, sources = sources, weights = weights)

  final private class Implementation(
      transactor: Transactor,
      repository: Repository,
      sources: Passage.Source,
      weights: Weights
  ) extends EventLinkService:
    private def listOf(id: Event.Id)(using ReadTx): Either[Problems, Links] =
      for
        label <- repository.labelOf(id)
        found <- repository.candidates(id, Rejected.Hidden)
      yield Links(
        eventId = id,
        label = label.getOrElse(Event.Label.lifted(Event.Id.rawOf(id))),
        candidates = found
      )

    private def compute(id: Event.Id)(using WriteTx, Creator): Either[Problems, Unit] =
      for
        namesOpt <- repository.namesOf(id)
        names = namesOpt.getOrElse(Vector.empty)
        searchNames = EventMatcher.searchNames(names, weights.minNameChars)
        near <- repository.nearFindings(
          id,
          EventLinkService.kmOf(weights),
          EventLinkService.yearsOf(weights),
          EventService.Limit.lifted(500)
        )
        namedCks = searchNames
          .flatMap(n =>
            sources
              .naming(
                Passage.Source.Name.of(n),
                Passage.Source.Limit.of(EventMatcher.Weights.SourcesPerName.rawOf(weights.sourcesPerName))
              )
              .toOption
              .toVector
              .flatten
          )
          .distinct
        named = namedCks
          .map(ck => ck -> passagesIn(ck, searchNames))
          .filter(_._2.nonEmpty)
          .toMap
        cands = EventMatcher.candidates(
          id,
          near.map(f => EventMatcher.NearFinding(f.id, f.citekey, f.km, f.yearGap)),
          named,
          weights
        )
        _ <- repository.saveCandidates(id, cands)
      yield ()

    private def passagesIn(ck: Event.Citekey, names: Vector[String])(using ReadTx): Vector[Event.Candidate.Passage] =
      names
        .flatMap { n =>
          val words = n.split("\\s+").toVector.filter(_.nonEmpty).map(Pattern.quote)
          val rx = words.mkString("\\b", "\\s+", "\\b")
          sources
            .find(
              ck,
              Passage.Source.Search(
                query = Passage.Source.Search.Query.of(rx),
                regex = Passage.Source.Search.Regex.Pattern,
                limit = Passage.Source.Limit.of(5),
                context = Passage.Source.Search.Context.of(160),
                maxMatches = Passage.Source.Search.MaxMatches.of(50),
                timeoutMs = Passage.Source.Search.TimeoutMs.of(2000L)
              )
            )
            .toOption
            .toVector
            .flatten
            .flatMap { h =>
              val text = Passage.Text.rawOf(h.text)
              h.matches.map { m =>
                val start = Passage.Match.Start.rawOf(m.start)
                val end = Passage.Match.End.rawOf(m.end)
                Event.Candidate.Passage(
                  name = Event.Candidate.Passage.Name.lifted(n),
                  quote = Event.Candidate.Passage.Quote.lifted(text.substring(start, end)),
                  start = Event.Candidate.Passage.Start.lifted(Passage.Offset.rawOf(h.offset).toLong + start.toLong),
                  end = Event.Candidate.Passage.End.lifted(Passage.Offset.rawOf(h.offset).toLong + end.toLong),
                  context = Event.Candidate.Passage.Context.lifted(text)
                )
              }
            }
        }
        .distinctBy(p => Event.Candidate.Passage.Start.rawOf(p.start))
        .sortBy(p => Event.Candidate.Passage.Start.rawOf(p.start))

    def links(id: Event.Id)(using
        creator: Creator
    )(using
        read: Granted.CatalogueRead,
        write: Granted.CatalogueWrite
    ): Either[Problems, Links] =
      transactor.read(repository.isChecked(id)).flatMap { isChecked =>
        transactor.read(repository.candidates(id, Rejected.Hidden)).flatMap { stored =>
          if isChecked && stored.nonEmpty then transactor.read(listOf(id))
          else transactor.write(compute(id)).flatMap(_ => transactor.read(listOf(id)))
        }
      }

    def candidates(id: Event.Id, rejected: Rejected)(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[Event.Candidate]] =
      transactor.read(repository.candidates(id, rejected))

    def save(id: Event.Id, cs: Vector[Event.Candidate])(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Unit] =
      transactor.write(repository.saveCandidates(id, cs))

    def setStatus(id: Event.Id, citekey: Event.Citekey, status: Event.Candidate.Status)(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Boolean] =
      transactor.write(repository.setStatus(id, citekey, status))

    def checked(id: Event.Id)(using grant: Granted.CatalogueRead): Either[Problems, Boolean] =
      transactor.read(repository.isChecked(id))

  final class InMemory(
      state: AtomicReference[CatalogueState],
      geometry: Event.Geometry.Codec,
      proximity: EventService.Proximity,
      sources: Event.Query => Option[Vector[Event.Citekey]] = _ => None,
      source: Event.Citekey => Option[(Option[Event.SourceRef.Title], Option[Year])] = _ => None,
      naming: Passage.Source.Name => Vector[Event.Citekey] = _ => Vector.empty,
      find: (Event.Citekey, Passage.Source.Search) => Vector[Passage] = (_, _) => Vector.empty,
      titles: Event.Citekey => Option[Event.Candidate.Title] = _ => None,
      weights: Weights,
      catalogues: Vector[Event.CatalogueInfo] = Vector.empty
  ) extends EventLinkService:
    private val events =
      EventService.InMemory(state, geometry, proximity, catalogues, sources, source)

    private def catalogue: CatalogueState = state.get()

    private def stored(id: Event.Id): Vector[Event.Candidate] =
      catalogue.candidates.getOrElse(id, Vector.empty).map { c =>
        if c.title.isEmpty then c.copy(title = titles(c.citekey)) else c
      }

    private def ordered(rows: Vector[Event.Candidate]): Vector[Event.Candidate] =
      rows.sortBy(c =>
        (
          c.status != Event.Candidate.Status.Confirmed,
          -Event.Candidate.Score.rawOf(c.score),
          Event.Citekey.rawOf(c.citekey)
        )
      )

    def links(id: Event.Id)(using
        creator: Creator
    )(using
        read: Granted.CatalogueRead,
        write: Granted.CatalogueWrite
    ): Either[Problems, Links] =
      val isChecked = catalogue.linkChecks.contains(id)
      val storedNow = ordered(stored(id).filter(_.status != Event.Candidate.Status.Rejected))
      if isChecked && storedNow.nonEmpty then Right(answerOf(id))
      else
        compute(id)
        Right(answerOf(id))

    private def answerOf(id: Event.Id): Links =
      val current = catalogue.eventAliases.get(Event.Id.rawOf(id)).getOrElse(id)
      val label = catalogue.events.get(current).map(_.label).getOrElse(Event.Label.lifted(Event.Id.rawOf(id)))
      Links(
        eventId = id,
        label = label,
        candidates = ordered(stored(id).filter(_.status != Event.Candidate.Status.Rejected))
      )

    private def compute(id: Event.Id): Unit =
      val current = catalogue.eventAliases.get(Event.Id.rawOf(id)).getOrElse(id)
      catalogue.events.get(current).foreach { event =>
        val names = EventMatcher.searchNames(
          Event.Label.rawOf(event.label) +: event.names.map(Event.Names.rawOf),
          weights.minNameChars
        )
        val near = events.nearFindingsOf(
          id,
          EventLinkService.kmOf(weights),
          EventLinkService.yearsOf(weights),
          EventService.Limit.lifted(500)
        )
        val namedCks = names.flatMap(n => naming(Passage.Source.Name.of(n))).distinct
        val named = namedCks
          .map(ck => ck -> passagesIn(ck, names))
          .filter(_._2.nonEmpty)
          .toMap
        val cands = EventMatcher.candidates(
          id,
          near.map(f => EventMatcher.NearFinding(f.id, f.citekey, f.km, f.yearGap)),
          named,
          weights
        )
        val _ = state.updateAndGet { s =>
          val kept = s.candidates.getOrElse(id, Vector.empty).filterNot(_.status == Event.Candidate.Status.Proposed)
          val merged = cands.foldLeft(kept) { (acc, c) =>
            val at = acc.indexWhere(o => o.citekey == c.citekey)
            if at >= 0 then
              acc.updated(
                at,
                acc(at).copy(
                  score = c.score,
                  findings = c.findings,
                  passages = c.passages,
                  reasons = c.reasons
                )
              )
            else acc :+ c
          }
          s.copy(
            candidates = s.candidates.updated(id, merged),
            linkChecks = s.linkChecks + id
          )
        }
      }

    private def passagesIn(ck: Event.Citekey, names: Vector[String]): Vector[Event.Candidate.Passage] =
      names
        .flatMap { n =>
          val words = n.split("\\s+").toVector.filter(_.nonEmpty).map(Pattern.quote)
          val rx = words.mkString("\\b", "\\s+", "\\b")
          find(
            ck,
            Passage.Source.Search(
              query = Passage.Source.Search.Query.of(rx),
              regex = Passage.Source.Search.Regex.Pattern,
              limit = Passage.Source.Limit.of(5),
              context = Passage.Source.Search.Context.of(160),
              maxMatches = Passage.Source.Search.MaxMatches.of(50),
              timeoutMs = Passage.Source.Search.TimeoutMs.of(2000L)
            )
          )
            .flatMap { h =>
              val text = Passage.Text.rawOf(h.text)
              h.matches.map { m =>
                val start = Passage.Match.Start.rawOf(m.start)
                val end = Passage.Match.End.rawOf(m.end)
                Event.Candidate.Passage(
                  name = Event.Candidate.Passage.Name.lifted(n),
                  quote = Event.Candidate.Passage.Quote.lifted(text.substring(start, end)),
                  start = Event.Candidate.Passage.Start.lifted(Passage.Offset.rawOf(h.offset).toLong + start.toLong),
                  end = Event.Candidate.Passage.End.lifted(Passage.Offset.rawOf(h.offset).toLong + end.toLong),
                  context = Event.Candidate.Passage.Context.lifted(text)
                )
              }
            }
        }
        .distinctBy(p => Event.Candidate.Passage.Start.rawOf(p.start))
        .sortBy(p => Event.Candidate.Passage.Start.rawOf(p.start))

    def candidates(id: Event.Id, rejected: Rejected)(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[Event.Candidate]] =
      val rows = stored(id).filter(c => rejected == Rejected.Listed || c.status != Event.Candidate.Status.Rejected)
      Right(ordered(rows))

    def save(id: Event.Id, cs: Vector[Event.Candidate])(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Unit] =
      val _ = state.updateAndGet { s =>
        val kept = s.candidates.getOrElse(id, Vector.empty).filterNot(_.status == Event.Candidate.Status.Proposed)
        val merged = cs.foldLeft(kept) { (acc, c) =>
          val at = acc.indexWhere(o => o.citekey == c.citekey)
          if at >= 0 then
            acc.updated(
              at,
              acc(at).copy(
                score = c.score,
                findings = c.findings,
                passages = c.passages,
                reasons = c.reasons
              )
            )
          else acc :+ c.copy(eventId = id, status = Event.Candidate.Status.Proposed)
        }
        s.copy(
          candidates = s.candidates.updated(id, merged),
          linkChecks = s.linkChecks + id
        )
      }
      Right(())

    def setStatus(id: Event.Id, citekey: Event.Citekey, status: Event.Candidate.Status)(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Boolean] =
      val had = catalogue.candidates.getOrElse(id, Vector.empty).exists(_.citekey == citekey)
      val _ = state.updateAndGet(s =>
        s.copy(candidates =
          s.candidates.updated(
            id,
            s.candidates
              .getOrElse(id, Vector.empty)
              .map(c => if c.citekey == citekey then c.copy(status = status) else c)
          )
        )
      )
      Right(had)

    def checked(id: Event.Id)(using grant: Granted.CatalogueRead): Either[Problems, Boolean] =
      Right(catalogue.linkChecks.contains(id))
