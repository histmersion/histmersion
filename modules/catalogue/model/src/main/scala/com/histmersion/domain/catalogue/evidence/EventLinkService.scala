package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.evidence.passages.Passage
import domain.catalogue.events.{Event, EventImportService, EventService}
import domain.catalogue.places.CatalogueState
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import util.nonempty.NonEmptyVector
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure

import hearth.kindlings.optics.syntax.*

import java.util.concurrent.atomic.AtomicReference
import java.util.regex.Pattern

trait EventLinkService:
  def links(id: Event.Id)(using
      Creator
  )(using
      Granted.CatalogueRead,
      Granted.CatalogueWrite
  ): Either[Problems, EventLinkService.Links]

  def storedLinks(id: Event.Id)(using Granted.CatalogueRead): Either[Problems, Option[EventLinkService.Links]]
  def recompute(id: Event.Id)(using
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
  def eventsToCheck(
      all: EventImportService.All,
      event: Option[Event.Id],
      limit: Option[Int],
      sources: Event.Query.SourceFilter
  )(using Granted.CatalogueRead): Either[Problems, Vector[Event.Id]]
  def apply(id: Event.Id, request: EventLinkService.Apply)(using
      Creator
  )(using
      Granted.CatalogueRead,
      Granted.CatalogueWrite
  ): Either[Problems, EventLinkService.Result]

object EventLinkService:
  final case class Links(eventId: Event.Id, label: Event.Label, candidates: Vector[Event.Candidate])

  final case class Settings(
      weights: Weights,
      passageTimeoutMs: Passage.Source.Search.TimeoutMs
  )

  enum Rejected derives CanEqual:
    case Hidden, Listed

  final case class Apply(
      recompute: Recompute,
      confirm: Vector[Event.Citekey],
      reject: Vector[Event.Citekey]
  )

  type Recompute = Recompute.T
  object Recompute extends Newtype[Boolean, Pure]:
    private[catalogue] def lifted(raw: Boolean): Recompute = carry(raw)
    private[catalogue] def rawOf(value: Recompute): Boolean = unwrap(value)

  final case class Result(
      links: Links,
      attested: Vector[Attestation],
      refused: Vector[Result.Refused],
      rejected: Vector[Event.Citekey]
  )

  object Result:
    type Refused = Refused.T
    object Refused extends Newtype[String, Pure]:
      private[catalogue] def lifted(raw: String): Refused = carry(raw)
      private[catalogue] def rawOf(value: Refused): String = unwrap(value)

  trait Attester:
    def attest(add: Attestation.Add)(using
        Creator
    )(using
        Granted.CatalogueWrite
    ): Either[Problems, Attestation]
    def attests(id: Event.Id, citekey: Event.Citekey)(using
        Granted.CatalogueRead
    ): Either[Problems, Boolean]

  object Attester:
    val none: Attester = new Attester:
      def attest(add: Attestation.Add)(using
          Creator
      )(using
          Granted.CatalogueWrite
      ): Either[Problems, Attestation] =
        Left(NonEmptyVector.one(Attestation.Problem.MissingSource(add.citekey)))
      def attests(id: Event.Id, citekey: Event.Citekey)(using
          Granted.CatalogueRead
      ): Either[Problems, Boolean] =
        Right(false)

    def of(service: AttestationService): Attester = new Attester:
      def attest(add: Attestation.Add)(using
          Creator
      )(using
          Granted.CatalogueWrite
      ): Either[Problems, Attestation] =
        service.add(add)
      def attests(id: Event.Id, citekey: Event.Citekey)(using
          grant: Granted.CatalogueRead
      ): Either[Problems, Boolean] =
        Right(
          service
            .list(
              citekey = Some(citekey),
              targetType = Some(Attestation.TargetType.Event),
              targetId = Some(Attestation.TargetId.lifted(Event.Id.rawOf(id))),
              limit = AttestationService.Limit.lifted(1),
              offset = AttestationService.Offset.counted(0)
            )
            .toOption
            .exists(page => Attestation.Page.Total.rawOf(page.total) > 0)
        )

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
    def citekeyOf(id: Event.Id)(using ReadTx): Either[Problems, Option[Event.Citekey]]
    def renamedTo(id: Event.Id)(using ReadTx): Either[Problems, Option[Event.Id]]
    def attests(id: Event.Id, citekey: Event.Citekey)(using ReadTx): Either[Problems, Boolean]
    def eventsToCheck(
        all: EventImportService.All,
        event: Option[Event.Id],
        limit: Option[Int],
        query: Event.Query,
        sources: Event.Query.SourceFilter
    )(using ReadTx): Either[Problems, Vector[Event.Id]]

  def apply(
      transactor: Transactor,
      repository: Repository,
      sources: Passage.Source,
      settings: Live[Settings],
      attester: Attester = Attester.none
  ): EventLinkService =
    Implementation(
      transactor = transactor,
      repository = repository,
      sources = sources,
      settings = settings,
      attester = attester
    )

  final private class Implementation(
      transactor: Transactor,
      repository: Repository,
      sources: Passage.Source,
      settings: Live[Settings],
      attester: Attester
  ) extends EventLinkService:
    private def currentOf(id: Event.Id)(using ReadTx): Either[Problems, Event.Id] =
      for
        current <- repository.renamedTo(id).map(_.getOrElse(id))
        label <- repository.labelOf(current)
        _ <- label match
          case Some(_) => Right(())
          case None    => Left(NonEmptyVector.one(Event.Problem.Missing(id)))
      yield current

    private def aliasOf(id: Event.Id)(using ReadTx): Either[Problems, Event.Id] =
      repository.renamedTo(id).map(_.getOrElse(id))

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
      val weights = settings.current.weights
      for
        namesOpt <- repository.namesOf(id)
        names = namesOpt.getOrElse(Vector.empty)
        searchNames = EventMatcher.searchNames(names, weights.minNameChars)
        near <- repository.nearFindings(
          id,
          EventLinkService.kmOf(weights),
          EventLinkService.yearsOf(weights),
          EventService.Limit.lifted(EventMatcher.Weights.NearFindingsLimit.rawOf(weights.nearFindingsLimit))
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
                timeoutMs = settings.current.passageTimeoutMs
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
      transactor.read(currentOf(id)).flatMap { current =>
        transactor.read(repository.isChecked(current)).flatMap { isChecked =>
          if isChecked then transactor.read(listOf(current))
          else transactor.write(compute(current)).flatMap(_ => transactor.read(listOf(current)))
        }
      }

    def storedLinks(id: Event.Id)(using grant: Granted.CatalogueRead): Either[Problems, Option[Links]] =
      transactor.read {
        for
          current <- currentOf(id)
          isChecked <- repository.isChecked(current)
          found <- if isChecked then listOf(current).map(Some(_)) else Right(None)
        yield found
      }

    def recompute(id: Event.Id)(using
        creator: Creator
    )(using
        read: Granted.CatalogueRead,
        write: Granted.CatalogueWrite
    ): Either[Problems, Links] =
      transactor.read(currentOf(id)).flatMap { current =>
        transactor.write(compute(current)).flatMap(_ => transactor.read(listOf(current)))
      }

    def eventsToCheck(
        all: EventImportService.All,
        event: Option[Event.Id],
        limit: Option[Int],
        sources: Event.Query.SourceFilter
    )(using grant: Granted.CatalogueRead): Either[Problems, Vector[Event.Id]] =
      transactor.read(repository.eventsToCheck(all, event, limit, Event.Query(), sources))

    private def confirmAll(
        current: Event.Id,
        ownCitekey: Option[Event.Citekey],
        citekeys: Vector[Event.Citekey]
    )(using
        Creator
    )(using
        Granted.CatalogueWrite
    ): Either[Problems, (Vector[Attestation], Vector[Result.Refused])] =
      citekeys.foldLeft[Either[Problems, (Vector[Attestation], Vector[Result.Refused])]](
        Right((Vector.empty[Attestation], Vector.empty[Result.Refused]))
      ) { (acc: Either[Problems, (Vector[Attestation], Vector[Result.Refused])], citekey: Event.Citekey) =>
        acc.flatMap { (attested: Vector[Attestation], refused: Vector[Result.Refused]) =>
          for
            _ <- transactor.write(repository.setStatus(current, citekey, Event.Candidate.Status.Confirmed))
            already <- transactor.read(repository.attests(current, citekey))
            stored <- transactor.read(repository.candidates(current, Rejected.Hidden))
            outcome <-
              if ownCitekey.contains(citekey) || already then
                Right(Left(Result.Refused.lifted(s"${Event.Citekey.rawOf(citekey)}: already attests it")))
              else
                stored.find(_.citekey == citekey).flatMap(_.passages.headOption) match
                  case Some(passage) =>
                    attester
                      .attest(
                        Attestation.Add(
                          citekey = citekey,
                          targetType = Attestation.TargetType.Event,
                          targetId = Attestation.TargetId.lifted(Event.Id.rawOf(current)),
                          quote = Some(
                            Attestation.Quote.lifted(Event.Candidate.Passage.Quote.rawOf(passage.quote))
                          ),
                          charStart = Some(
                            Attestation.CharStart.lifted(Event.Candidate.Passage.Start.rawOf(passage.start).toInt)
                          ),
                          charEnd = Some(
                            Attestation.CharEnd.lifted(Event.Candidate.Passage.End.rawOf(passage.end).toInt)
                          )
                        )
                      )
                      .map(created => Right(created): Either[Result.Refused, Attestation])
                  case None =>
                    Right(Left(Result.Refused.lifted(s"${Event.Citekey.rawOf(citekey)}: no passage names it")))
          yield outcome match
            case Right(created) => (attested :+ created, refused)
            case Left(refusal)  => (attested, refused :+ refusal)
        }
      }

    def apply(id: Event.Id, request: Apply)(using
        creator: Creator
    )(using
        read: Granted.CatalogueRead,
        write: Granted.CatalogueWrite
    ): Either[Problems, Result] =
      transactor.read(currentOf(id)).flatMap { current =>
        for
          _ <- if Recompute.rawOf(request.recompute) then transactor.write(compute(current)) else Right(())
          ownCitekey <- transactor.read(repository.citekeyOf(current))
          worked <- confirmAll(current, ownCitekey, request.confirm)
          _ <- request.reject.foldLeft(Right(()): Either[Problems, Unit]) { (acc, citekey) =>
            acc.flatMap(_ =>
              transactor.write(repository.setStatus(current, citekey, Event.Candidate.Status.Rejected)).map(_ => ())
            )
          }
          listed <- transactor.read(listOf(current))
        yield Result(
          links = listed,
          attested = worked._1,
          refused = worked._2,
          rejected = request.reject
        )
      }

    def candidates(id: Event.Id, rejected: Rejected)(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[Event.Candidate]] =
      transactor.read(aliasOf(id)).flatMap(current => transactor.read(repository.candidates(current, rejected)))

    def save(id: Event.Id, cs: Vector[Event.Candidate])(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Unit] =
      transactor.read(aliasOf(id)).flatMap(current => transactor.write(repository.saveCandidates(current, cs)))

    def setStatus(id: Event.Id, citekey: Event.Citekey, status: Event.Candidate.Status)(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Boolean] =
      transactor.read(aliasOf(id)).flatMap(current => transactor.write(repository.setStatus(current, citekey, status)))

    def checked(id: Event.Id)(using grant: Granted.CatalogueRead): Either[Problems, Boolean] =
      transactor.read(aliasOf(id)).flatMap(current => transactor.read(repository.isChecked(current)))

  final class InMemory(
      state: AtomicReference[CatalogueState],
      geometry: Event.Geometry.Codec,
      proximity: EventService.Proximity,
      sources: Event.Query => Option[Vector[Event.Citekey]] = _ => None,
      source: Event.Citekey => Option[(Option[Event.SourceRef.Title], Option[Year])] = _ => None,
      naming: Passage.Source.Name => Vector[Event.Citekey] = _ => Vector.empty,
      find: (Event.Citekey, Passage.Source.Search) => Vector[Passage] = (_, _) => Vector.empty,
      titles: Event.Citekey => Option[Event.Candidate.Title] = _ => None,
      settings: Live[Settings],
      catalogues: Vector[Event.CatalogueInfo] = Vector.empty,
      attester: Attester = Attester.none
  ) extends EventLinkService:
    private val events =
      EventService.InMemory(state, geometry, proximity, catalogues, sources, source)

    private def catalogue: CatalogueState = state.get()

    private def currentOf(id: Event.Id): Either[Problems, Event.Id] =
      val current = catalogue.eventAliases.get(Event.Id.rawOf(id)).getOrElse(id)
      catalogue.events.get(current) match
        case Some(_) => Right(current)
        case None    => Left(NonEmptyVector.one(Event.Problem.Missing(id)))

    private def aliasOf(id: Event.Id): Event.Id =
      catalogue.eventAliases.get(Event.Id.rawOf(id)).getOrElse(id)

    private def stored(id: Event.Id): Vector[Event.Candidate] =
      catalogue.candidates.getOrElse(id, Vector.empty).map { c =>
        if c.title.isEmpty then c.modify(_.title).setTo(titles(c.citekey)) else c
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
      currentOf(id).map { current =>
        val isChecked = catalogue.linkChecks.contains(current)
        if isChecked then answerOf(current)
        else
          compute(current)
          answerOf(current)
      }

    def storedLinks(id: Event.Id)(using grant: Granted.CatalogueRead): Either[Problems, Option[Links]] =
      currentOf(id).map { current =>
        if catalogue.linkChecks.contains(current) then Some(answerOf(current)) else None
      }

    private def answerOf(id: Event.Id): Links =
      val label = catalogue.events.get(id).map(_.label).getOrElse(Event.Label.lifted(Event.Id.rawOf(id)))
      Links(
        eventId = id,
        label = label,
        candidates = ordered(stored(id).filter(_.status != Event.Candidate.Status.Rejected))
      )

    private def compute(id: Event.Id): Unit =
      val weights = settings.current.weights
      catalogue.events.get(id).foreach { event =>
        val names = EventMatcher.searchNames(
          Event.Label.rawOf(event.label) +: event.names.map(Event.Names.rawOf),
          weights.minNameChars
        )
        val near = events.nearFindingsOf(
          id,
          EventLinkService.kmOf(weights),
          EventLinkService.yearsOf(weights),
          EventService.Limit.lifted(EventMatcher.Weights.NearFindingsLimit.rawOf(weights.nearFindingsLimit))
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
        val _ = state.updateAndGet(s => computed(s, id, cands))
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
              timeoutMs = settings.current.passageTimeoutMs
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
      val current = aliasOf(id)
      val rows = stored(current).filter(c => rejected == Rejected.Listed || c.status != Event.Candidate.Status.Rejected)
      Right(ordered(rows))

    def save(id: Event.Id, cs: Vector[Event.Candidate])(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Unit] =
      val current = aliasOf(id)
      val _ = state.updateAndGet { s =>
        val kept = s.candidates.getOrElse(current, Vector.empty).filterNot(_.status == Event.Candidate.Status.Proposed)
        val merged = cs.foldLeft(kept) { (acc, c) =>
          val at = acc.indexWhere(o => o.citekey == c.citekey)
          if at >= 0 then
            acc.updated(
              at,
              acc(at)
                .modify(_.score)
                .setTo(c.score)
                .modify(_.findings)
                .setTo(c.findings)
                .modify(_.passages)
                .setTo(c.passages)
                .modify(_.reasons)
                .setTo(c.reasons)
            )
          else acc :+ c.modify(_.eventId).setTo(current).modify(_.status).setTo(Event.Candidate.Status.Proposed)
        }
        saved(s, current, merged)
      }
      Right(())

    def setStatus(id: Event.Id, citekey: Event.Citekey, status: Event.Candidate.Status)(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Boolean] =
      val current = aliasOf(id)
      val had = catalogue.candidates.getOrElse(current, Vector.empty).exists(_.citekey == citekey)
      val _ = state.updateAndGet(s => statusSet(s, current, citekey, status))
      Right(had)

    def checked(id: Event.Id)(using grant: Granted.CatalogueRead): Either[Problems, Boolean] =
      Right(catalogue.linkChecks.contains(aliasOf(id)))

    private def saved(s: CatalogueState, current: Event.Id, merged: Vector[Event.Candidate]): CatalogueState =
      s.modify(_.candidates)
        .setTo(s.candidates.updated(current, merged))
        .modify(_.linkChecks)
        .setTo(s.linkChecks + current)

    private def statusSet(
        s: CatalogueState,
        current: Event.Id,
        citekey: Event.Citekey,
        status: Event.Candidate.Status
    ): CatalogueState =
      withCandidate(s, current, citekey, _.modify(_.status).setTo(status))

    private def withCandidate(
        s: CatalogueState,
        id: Event.Id,
        citekey: Event.Citekey,
        f: Event.Candidate => Event.Candidate
    ): CatalogueState =
      s.modify(_.candidates)
        .setTo(
          s.candidates.updated(
            id,
            s.candidates.getOrElse(id, Vector.empty).map(c => if c.citekey == citekey then f(c) else c)
          )
        )

    private def computed(s: CatalogueState, id: Event.Id, cands: Vector[Event.Candidate]): CatalogueState =
      val kept = s.candidates.getOrElse(id, Vector.empty).filterNot(_.status == Event.Candidate.Status.Proposed)
      val merged = cands.foldLeft(kept) { (acc, c) =>
        val at = acc.indexWhere(o => o.citekey == c.citekey)
        if at >= 0 then
          acc.updated(
            at,
            acc(at)
              .modify(_.score)
              .setTo(c.score)
              .modify(_.findings)
              .setTo(c.findings)
              .modify(_.passages)
              .setTo(c.passages)
              .modify(_.reasons)
              .setTo(c.reasons)
          )
        else acc :+ c
      }
      s.modify(_.candidates)
        .setTo(s.candidates.updated(id, merged))
        .modify(_.linkChecks)
        .setTo(s.linkChecks + id)

    def recompute(id: Event.Id)(using
        creator: Creator
    )(using
        read: Granted.CatalogueRead,
        write: Granted.CatalogueWrite
    ): Either[Problems, Links] =
      currentOf(id).map { current =>
        compute(current)
        answerOf(current)
      }

    def eventsToCheck(
        all: EventImportService.All,
        event: Option[Event.Id],
        limit: Option[Int],
        sources: Event.Query.SourceFilter
    )(using grant: Granted.CatalogueRead): Either[Problems, Vector[Event.Id]] =
      val ids = event match
        case Some(one) =>
          Vector(aliasOf(one))
        case None =>
          catalogue.events.keys.toVector
            .filter(id => EventImportService.All.rawOf(all) || !catalogue.linkChecks.contains(id))
            .sortBy(Event.Id.rawOf(_))
      Right(ids.take(limit.getOrElse(Int.MaxValue).max(1)))

    private def confirmAll(
        current: Event.Id,
        ownCitekey: Option[Event.Citekey],
        citekeys: Vector[Event.Citekey]
    )(using
        Creator
    )(using
        Granted.CatalogueWrite
    ): Either[Problems, (Vector[Attestation], Vector[Result.Refused])] =
      citekeys.foldLeft[Either[Problems, (Vector[Attestation], Vector[Result.Refused])]](
        Right((Vector.empty[Attestation], Vector.empty[Result.Refused]))
      ) { (acc: Either[Problems, (Vector[Attestation], Vector[Result.Refused])], citekey: Event.Citekey) =>
        acc.flatMap { (attested: Vector[Attestation], refused: Vector[Result.Refused]) =>
          val _ = state.updateAndGet(s =>
            withCandidate(s, current, citekey, _.modify(_.status).setTo(Event.Candidate.Status.Confirmed))
          )
          val already =
            ownCitekey.contains(citekey) ||
              catalogue.attestations.exists(a =>
                a.citekey == citekey && a.targets(
                  Attestation.TargetType.Event,
                  Attestation.TargetId.lifted(Event.Id.rawOf(current))
                )
              )
          val passage = stored(current).find(_.citekey == citekey).flatMap(_.passages.headOption)
          if already then
            Right((attested, refused :+ Result.Refused.lifted(s"${Event.Citekey.rawOf(citekey)}: already attests it")))
          else
            passage match
              case Some(p) =>
                attester
                  .attest(
                    Attestation.Add(
                      citekey = citekey,
                      targetType = Attestation.TargetType.Event,
                      targetId = Attestation.TargetId.lifted(Event.Id.rawOf(current)),
                      quote = Some(Attestation.Quote.lifted(Event.Candidate.Passage.Quote.rawOf(p.quote))),
                      charStart =
                        Some(Attestation.CharStart.lifted(Event.Candidate.Passage.Start.rawOf(p.start).toInt)),
                      charEnd = Some(Attestation.CharEnd.lifted(Event.Candidate.Passage.End.rawOf(p.end).toInt))
                    )
                  )
                  .map(created => (attested :+ created, refused))
              case None =>
                Right(
                  (attested, refused :+ Result.Refused.lifted(s"${Event.Citekey.rawOf(citekey)}: no passage names it"))
                )
        }
      }

    def apply(id: Event.Id, request: Apply)(using
        creator: Creator
    )(using
        read: Granted.CatalogueRead,
        write: Granted.CatalogueWrite
    ): Either[Problems, Result] =
      currentOf(id).flatMap { current =>
        if Recompute.rawOf(request.recompute) then compute(current)
        val ownCitekey = catalogue.events.get(current).flatMap(_.citekey)
        val worked = confirmAll(current, ownCitekey, request.confirm)
        val _ = request.reject.foreach { citekey =>
          val _ = state.updateAndGet(s =>
            withCandidate(s, current, citekey, _.modify(_.status).setTo(Event.Candidate.Status.Rejected))
          )
        }
        worked.map { (attested, refused) =>
          Result(links = answerOf(current), attested = attested, refused = refused, rejected = request.reject)
        }
      }
