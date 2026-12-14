package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.{Event, EventService}
import domain.catalogue.evidence.passages.Passage
import domain.catalogue.places.CatalogueState
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.{Bundle, Carried}
import util.database.SharedState
import util.database.SharedTransactor
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.util.regex.Pattern

import scala.annotation.tailrec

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
      selection: EventLinkService.Selection,
      event: Option[Event.Id],
      limit: Option[EventLinkService.Limit],
      query: Event.Query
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

  enum Recompute derives CanEqual:
    case Recompute, Reuse

  final case class Apply(
      recompute: Recompute,
      confirm: Vector[Event.Citekey],
      reject: Vector[Event.Citekey]
  )

  enum Selection derives CanEqual:
    case All, Due

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): Limit = carry(raw)
    private[catalogue] def rawOf(value: Limit): Int = unwrap(value)

  enum Refusal derives CanEqual:
    case NoSuchSource(citekey: Event.Citekey)
    case AlreadyAttests(citekey: Event.Citekey)
    case NoPassage(citekey: Event.Citekey, names: Vector[Event.Candidate.Passage.Name])

  final case class Result(
      links: Links,
      attested: Vector[Attestation],
      refused: Vector[Refusal],
      rejected: Vector[Event.Citekey]
  )

  final private[catalogue] case class Decided(
      attested: Vector[Attestation],
      refused: Vector[Refusal],
      rejected: Vector[Event.Citekey]
  )

  private[catalogue] def confirmedByHand(
      id: Event.Id,
      citekey: Event.Citekey,
      passage: Event.Candidate.Passage
  ): Event.Candidate =
    Event.Candidate(
      eventId = id,
      citekey = citekey,
      score = Event.Candidate.Score.lifted(0.0),
      status = Event.Candidate.Status.Proposed,
      findings = Vector.empty,
      passages = Vector(passage),
      reasons = Vector(Event.Candidate.Reason.lifted("confirmed by hand")),
      title = None
    )

  private[catalogue] def attestationOf(
      id: Event.Id,
      citekey: Event.Citekey,
      passage: Event.Candidate.Passage
  ): Attestation =
    Attestation(
      id = Attestation.Id.lifted(0L),
      citekey = citekey,
      targetType = Attestation.TargetType.Event,
      targetId = Attestation.TargetId.lifted(Event.Id.rawOf(id)),
      quote = Some(Attestation.Quote.lifted(Event.Candidate.Passage.Quote.rawOf(passage.quote))),
      charStart = Some(Attestation.CharStart.lifted(Event.Candidate.Passage.Start.rawOf(passage.start).toInt)),
      charEnd = Some(Attestation.CharEnd.lifted(Event.Candidate.Passage.End.rawOf(passage.end).toInt)),
      note = Some(
        Attestation.Note.lifted(
          s"names the event as \"${Event.Candidate.Passage.Name.rawOf(passage.name)}\" (confirmed from `events links`)"
        )
      )
    )

  private[catalogue] def trimmed(citekeys: Vector[Event.Citekey]): Vector[Event.Citekey] =
    citekeys
      .map(ck => Event.Citekey.lifted(Event.Citekey.rawOf(ck).trim))
      .filter(ck => Event.Citekey.rawOf(ck).nonEmpty)
      .distinct

  private[catalogue] def search(name: String, timeout: Passage.Source.Search.TimeoutMs): Passage.Source.Search =
    Passage.Source.Search(
      query = Passage.Source.Search.Query.of(
        name.split("\\s+").toVector.filter(_.nonEmpty).map(Pattern.quote).mkString("\\b", "\\s+", "\\b")
      ),
      regex = Passage.Source.Search.Regex.Pattern,
      limit = Passage.Source.Limit.of(5),
      context = Passage.Source.Search.Context.of(160),
      maxMatches = Passage.Source.Search.MaxMatches.of(50),
      timeoutMs = timeout
    )

  private[catalogue] def passagesOf(name: String, found: Vector[Passage]): Vector[Event.Candidate.Passage] =
    found.flatMap { hit =>
      val text = Passage.Text.rawOf(hit.text)
      hit.matches.map { matched =>
        val start = Passage.Match.Start.rawOf(matched.start)
        val end = Passage.Match.End.rawOf(matched.end)
        Event.Candidate.Passage(
          name = Event.Candidate.Passage.Name.lifted(name),
          quote = Event.Candidate.Passage.Quote.lifted(text.substring(start, end)),
          start = Event.Candidate.Passage.Start.lifted(Passage.Offset.rawOf(hit.offset).toLong + start.toLong),
          end = Event.Candidate.Passage.End.lifted(Passage.Offset.rawOf(hit.offset).toLong + end.toLong),
          context = Event.Candidate.Passage.Context.lifted(text)
        )
      }
    }

  private[catalogue] def ordered(passages: Vector[Event.Candidate.Passage]): Vector[Event.Candidate.Passage] =
    passages
      .distinctBy(passage => Event.Candidate.Passage.Start.rawOf(passage.start))
      .sortBy(passage => Event.Candidate.Passage.Start.rawOf(passage.start))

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
    def renamedTo(id: Event.Id)(using ReadTx): Either[Problems, Option[Event.Id]]
    def attests(id: Event.Id, citekey: Event.Citekey)(using ReadTx): Either[Problems, Boolean]
    def eventsToCheck(
        selection: Selection,
        limit: Option[Limit],
        keys: Option[Vector[Event.Citekey]]
    )(using ReadTx): Either[Problems, Vector[Event.Id]]

  def apply(
      transactor: Transactor & SharedTransactor,
      repository: Repository,
      sources: Passage.Source,
      settings: Live[Settings],
      attestations: AttestationService.Repository,
      filter: Event.Query.SourceFilter
  ): EventLinkService =
    Implementation(
      transactor = transactor,
      repository = repository,
      sources = sources,
      settings = settings,
      attestations = attestations,
      filter = filter
    )

  final private class Implementation(
      transactor: Transactor & SharedTransactor,
      repository: Repository,
      sources: Passage.Source,
      settings: Live[Settings],
      attestations: AttestationService.Repository,
      filter: Event.Query.SourceFilter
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
    ): Either[Problems, Links] = transactor.atomically {
      transactor.read(currentOf(id)).flatMap { current =>
        transactor.read(repository.isChecked(current)).flatMap { isChecked =>
          if isChecked then transactor.read(listOf(current))
          else transactor.write(compute(current)).flatMap(_ => transactor.read(listOf(current)))
        }
      }
    }

    def storedLinks(id: Event.Id)(using grant: Granted.CatalogueRead): Either[Problems, Option[Links]] =
      transactor.readOnly {
        transactor.read {
          for
            current <- currentOf(id)
            isChecked <- repository.isChecked(current)
            found <- if isChecked then listOf(current).map(Some(_)) else Right(None)
          yield found
        }
      }

    def recompute(id: Event.Id)(using
        creator: Creator
    )(using
        read: Granted.CatalogueRead,
        write: Granted.CatalogueWrite
    ): Either[Problems, Links] = transactor.atomically {
      transactor.read(currentOf(id)).flatMap { current =>
        transactor.write(compute(current)).flatMap(_ => transactor.read(listOf(current)))
      }
    }

    def eventsToCheck(
        selection: Selection,
        event: Option[Event.Id],
        limit: Option[Limit],
        query: Event.Query
    )(using grant: Granted.CatalogueRead): Either[Problems, Vector[Event.Id]] = transactor.readOnly {
      transactor.read(
        event match
          case Some(one) => currentOf(one).map(Vector(_))
          case None      =>
            filter
              .sourceKeys(query.filter, query.scope)
              .flatMap(keys => repository.eventsToCheck(selection, limit, keys))
      )
    }

    private def passagesNow(
        citekey: Event.Citekey,
        names: Vector[String]
    )(using ReadTx): Either[Problems, Vector[Event.Candidate.Passage]] =
      @tailrec
      def loop(
          rest: List[String],
          done: Vector[Event.Candidate.Passage]
      ): Either[Problems, Vector[Event.Candidate.Passage]] =
        rest match
          case Nil          => Right(done)
          case name :: tail =>
            sources.find(citekey, EventLinkService.search(name, settings.current.passageTimeoutMs)) match
              case Left(problems) => Left(problems)
              case Right(found)   => loop(tail, done ++ EventLinkService.passagesOf(name, found))
      loop(names.toList, Vector.empty).map(EventLinkService.ordered)

    @tailrec
    private def confirmed(
        current: Event.Id,
        names: Vector[String],
        rest: List[Event.Citekey],
        attested: Vector[Attestation],
        refused: Vector[Refusal]
    )(using WriteTx, Creator): Either[Problems, (Vector[Attestation], Vector[Refusal])] =
      rest match
        case Nil           => Right((attested, refused))
        case asked :: tail =>
          val decided: Either[Problems, Either[Refusal, Attestation]] =
            sources.canonical(asked).flatMap {
              case None            => Right(Left(Refusal.NoSuchSource(asked)))
              case Some(canonical) =>
                repository.attests(current, canonical).flatMap { already =>
                  if already then
                    repository
                      .setStatus(current, canonical, Event.Candidate.Status.Confirmed)
                      .map(_ => Left(Refusal.AlreadyAttests(canonical)))
                  else
                    passagesNow(canonical, names).flatMap { found =>
                      EventMatcher.attestationPassage(found) match
                        case None =>
                          Right(
                            Left(Refusal.NoPassage(canonical, names.map(Event.Candidate.Passage.Name.lifted)))
                          )
                        case Some(passage) =>
                          for
                            created <- attestations.create(EventLinkService.attestationOf(current, canonical, passage))
                            had <- repository.setStatus(current, canonical, Event.Candidate.Status.Confirmed)
                            _ <-
                              if had then Right(())
                              else
                                for
                                  stored <- repository.candidates(current, Rejected.Hidden)
                                  _ <- repository.saveCandidates(
                                    current,
                                    stored.filter(_.status == Event.Candidate.Status.Proposed) :+
                                      EventLinkService.confirmedByHand(current, canonical, passage)
                                  )
                                  _ <- repository.setStatus(current, canonical, Event.Candidate.Status.Confirmed)
                                yield ()
                          yield Right(created)
                    }
                }
            }
          decided match
            case Left(problems)        => Left(problems)
            case Right(Left(refusal))  => confirmed(current, names, tail, attested, refused :+ refusal)
            case Right(Right(created)) => confirmed(current, names, tail, attested :+ created, refused)

    @tailrec
    private def rejected(
        current: Event.Id,
        rest: List[Event.Citekey],
        done: Vector[Event.Citekey]
    )(using WriteTx): Either[Problems, Vector[Event.Citekey]] =
      rest match
        case Nil           => Right(done)
        case asked :: tail =>
          sources
            .canonical(asked)
            .flatMap(canonical =>
              repository.setStatus(current, canonical.getOrElse(asked), Event.Candidate.Status.Rejected)
            ) match
            case Left(problems) => Left(problems)
            case Right(had)     => rejected(current, tail, if had then done :+ asked else done)

    def apply(id: Event.Id, request: Apply)(using
        creator: Creator
    )(using
        read: Granted.CatalogueRead,
        write: Granted.CatalogueWrite
    ): Either[Problems, Result] = transactor.atomically {
      val weights = settings.current.weights
      transactor
        .write(
          for
            current <- currentOf(id)
            _ <- if request.recompute == Recompute.Recompute then compute(current) else Right(())
            stated <- repository.namesOf(current)
            names = EventMatcher.searchNames(stated.getOrElse(Vector.empty), weights.minNameChars)
            decided <- confirmed(
              current,
              names,
              EventLinkService.trimmed(request.confirm).toList,
              Vector.empty,
              Vector.empty
            )
            dropped <- rejected(current, EventLinkService.trimmed(request.reject).toList, Vector.empty)
          yield (current, Decided(decided._1, decided._2, dropped))
        )
        .flatMap((current, decided) =>
          transactor
            .read(listOf(current))
            .map(listed => Result(listed, decided.attested, decided.refused, decided.rejected))
        )
    }

    def candidates(id: Event.Id, rejected: Rejected)(using
        grant: Granted.CatalogueRead
    ): Either[Problems, Vector[Event.Candidate]] =
      transactor.readOnly(
        transactor.read(aliasOf(id)).flatMap(current => transactor.read(repository.candidates(current, rejected)))
      )

    def save(id: Event.Id, cs: Vector[Event.Candidate])(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Unit] =
      transactor.atomically(
        transactor.read(aliasOf(id)).flatMap(current => transactor.write(repository.saveCandidates(current, cs)))
      )

    def setStatus(id: Event.Id, citekey: Event.Citekey, status: Event.Candidate.Status)(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Boolean] =
      transactor.atomically(
        transactor
          .read(aliasOf(id))
          .flatMap(current => transactor.write(repository.setStatus(current, citekey, status)))
      )

    def checked(id: Event.Id)(using grant: Granted.CatalogueRead): Either[Problems, Boolean] =
      transactor.readOnly(
        transactor.read(aliasOf(id)).flatMap(current => transactor.read(repository.isChecked(current)))
      )

  final class InMemory(
      state: SharedState[CatalogueState],
      geometry: Event.Geometry.Codec,
      sources: Event.Query => Option[Vector[Event.Citekey]] = _ => None,
      naming: Passage.Source.Name => Vector[Event.Citekey] = _ => Vector.empty,
      find: (Event.Citekey, Passage.Source.Search) => Vector[Passage] = (_, _) => Vector.empty,
      titles: Event.Citekey => Option[Event.Candidate.Title] = _ => None,
      settings: Live[Settings],
      exchange: Option[Carried.Site] = None,
      findings: Option[Event.FindingRef.Source] = None,
      canonical: Event.Citekey => Option[Event.Citekey] = _ => None
  ) extends EventLinkService:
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
      state.atomically {
        currentOf(id).flatMap { current =>
          if catalogue.linkChecks.contains(current) then Right(answerOf(current))
          else compute(current).map(_ => answerOf(current))
        }
      }

    def storedLinks(id: Event.Id)(using grant: Granted.CatalogueRead): Either[Problems, Option[Links]] =
      state.readOnly {
        currentOf(id).map { current =>
          if catalogue.linkChecks.contains(current) then Some(answerOf(current)) else None
        }
      }

    private def answerOf(id: Event.Id): Links =
      val label = catalogue.events.get(id).map(_.label).getOrElse(Event.Label.lifted(Event.Id.rawOf(id)))
      Links(
        eventId = id,
        label = label,
        candidates = ordered(stored(id).filter(_.status != Event.Candidate.Status.Rejected))
      )

    private def namesIn(s: CatalogueState, id: Event.Id): Vector[String] =
      s.events
        .get(id)
        .toVector
        .flatMap(event => Event.Label.rawOf(event.label) +: event.names.map(Event.Names.rawOf))
        .distinct

    private def candidatesIn(s: CatalogueState, id: Event.Id): Either[Problems, Vector[Event.Candidate]] =
      val weights = settings.current.weights
      if !s.events.contains(id) then Right(Vector.empty)
      else
        val names = EventMatcher.searchNames(namesIn(s, id), weights.minNameChars)
        findings
          .fold[Either[Problems, Vector[Event.FindingRef.Located]]](Right(s.eventFindings))(_.located)
          .flatMap { located =>
            EventService.nearFindingsIn(
              s.modify(_.eventFindings).setTo(located),
              geometry,
              id,
              EventLinkService.kmOf(weights),
              EventLinkService.yearsOf(weights),
              EventService.Limit.lifted(EventMatcher.Weights.NearFindingsLimit.rawOf(weights.nearFindingsLimit))
            )
          }
          .map { near =>
            val namedCks = names.flatMap(n => naming(Passage.Source.Name.of(n))).distinct
            val named = namedCks
              .map(ck => ck -> passagesIn(ck, names))
              .filter(_._2.nonEmpty)
              .toMap
            EventMatcher.candidates(
              id,
              near.map(f => EventMatcher.NearFinding(f.id, f.citekey, f.km, f.yearGap)),
              named,
              weights
            )
          }

    private def compute(id: Event.Id): Either[Problems, Unit] =
      CatalogueState.changed(state)(s => candidatesIn(s, id).map(found => (computed(s, id, found), ())))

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
    ): Either[Problems, Vector[Event.Candidate]] = state.readOnly {
      val current = aliasOf(id)
      val rows = stored(current).filter(c => rejected == Rejected.Listed || c.status != Event.Candidate.Status.Rejected)
      Right(ordered(rows))
    }

    private def saved(s: CatalogueState, current: Event.Id, merged: Vector[Event.Candidate]): CatalogueState =
      s.modify(_.candidates)
        .setTo(s.candidates.updated(current, merged))
        .modify(_.candidateTimes)
        .using(times =>
          exchange.fold(times)(site =>
            merged.foldLeft(times)((kept, candidate) =>
              kept.updated(current -> candidate.citekey, Bundle.Time.now(site.clock))
            )
          )
        )
        .modify(_.eventCheckTimes)
        .using(times => exchange.fold(times)(site => times.updated(current, Bundle.Time.now(site.clock))))
        .modify(_.linkChecks)
        .setTo(s.linkChecks + current)

    def save(id: Event.Id, cs: Vector[Event.Candidate])(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Unit] =
      state.atomically {
        val current = aliasOf(id);
        val _ = CatalogueState.updated(state) { s =>
          val kept =
            s.candidates.getOrElse(current, Vector.empty).filterNot(_.status == Event.Candidate.Status.Proposed)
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
        };
        Right(())
      }

    def setStatus(id: Event.Id, citekey: Event.Citekey, status: Event.Candidate.Status)(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Boolean] =
      state.atomically {
        CatalogueState.changed(state) { s =>
          val current = s.eventAliases.get(Event.Id.rawOf(id)).getOrElse(id)
          Right((statusSet(s, current, citekey, status), had(s, current, citekey)))
        }
      }

    private def had(s: CatalogueState, current: Event.Id, citekey: Event.Citekey): Boolean =
      s.candidates.getOrElse(current, Vector.empty).exists(_.citekey == citekey)

    def checked(id: Event.Id)(using grant: Granted.CatalogueRead): Either[Problems, Boolean] =
      state.readOnly {
        Right(catalogue.linkChecks.contains(aliasOf(id)))
      }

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
      saved(s, id, merged)

    def recompute(id: Event.Id)(using
        creator: Creator
    )(using
        read: Granted.CatalogueRead,
        write: Granted.CatalogueWrite
    ): Either[Problems, Links] =
      state.atomically {
        currentOf(id).flatMap(current => compute(current).map(_ => answerOf(current)))
      }

    def eventsToCheck(
        selection: Selection,
        event: Option[Event.Id],
        limit: Option[Limit],
        query: Event.Query
    )(using grant: Granted.CatalogueRead): Either[Problems, Vector[Event.Id]] = state.readOnly {
      val s = catalogue;
      event match
        case Some(one) => currentIn(s, one).map(Vector(_))
        case None      =>
          val keys = sources(query)
          val ids = s.events.values.toVector
            .filter(found => selection == Selection.All || !s.linkChecks.contains(found.id))
            .filter(found =>
              keys.forall(selected =>
                found.citekey.exists(selected.contains) || s.attestations.exists(a =>
                  selected.contains(a.citekey) &&
                    a.targets(Attestation.TargetType.Event, Attestation.TargetId.lifted(Event.Id.rawOf(found.id)))
                )
              )
            )
            .sortBy(found => (found.catalogue.isEmpty, Event.Id.rawOf(found.id)))
            .map(_.id)
          Right(limit.fold(ids)(most => ids.take(Limit.rawOf(most).max(0))))
    }

    private def currentIn(s: CatalogueState, id: Event.Id): Either[Problems, Event.Id] =
      val current = s.eventAliases.get(Event.Id.rawOf(id)).getOrElse(id)
      if s.events.contains(current) then Right(current) else Left(NonEmptyVector.one(Event.Problem.Missing(id)))

    private def canonicalIn(s: CatalogueState, citekey: Event.Citekey): Option[Event.Citekey] =
      canonical(citekey).orElse(s.canonicalSources.get(Event.Citekey.rawOf(citekey)))

    private def attestsIn(s: CatalogueState, current: Event.Id, citekey: Event.Citekey): Boolean =
      s.attestations.exists(a =>
        a.citekey == citekey &&
          a.targets(Attestation.TargetType.Event, Attestation.TargetId.lifted(Event.Id.rawOf(current)))
      )

    private def attestedIn(s: CatalogueState, attestation: Attestation): (CatalogueState, Attestation) =
      val next = CatalogueState.LastAttestationId.rawOf(s.lastAttestationId) + 1L
      val created = attestation.modify(_.id).setTo(Attestation.Id.lifted(next))
      (
        s.modify(_.attestations)
          .using(_ :+ created)
          .modify(_.lastAttestationId)
          .setTo(CatalogueState.LastAttestationId.counted(next)),
        created
      )

    @tailrec
    private def confirmedIn(
        s: CatalogueState,
        current: Event.Id,
        names: Vector[String],
        rest: List[Event.Citekey],
        attested: Vector[Attestation],
        refused: Vector[Refusal]
    ): (CatalogueState, Vector[Attestation], Vector[Refusal]) =
      rest match
        case Nil           => (s, attested, refused)
        case asked :: tail =>
          canonicalIn(s, asked) match
            case None =>
              confirmedIn(s, current, names, tail, attested, refused :+ Refusal.NoSuchSource(asked))
            case Some(canonical) if attestsIn(s, current, canonical) =>
              confirmedIn(
                statusSet(s, current, canonical, Event.Candidate.Status.Confirmed),
                current,
                names,
                tail,
                attested,
                refused :+ Refusal.AlreadyAttests(canonical)
              )
            case Some(canonical) =>
              EventMatcher.attestationPassage(passagesIn(canonical, names)) match
                case None =>
                  confirmedIn(
                    s,
                    current,
                    names,
                    tail,
                    attested,
                    refused :+ Refusal.NoPassage(canonical, names.map(Event.Candidate.Passage.Name.lifted))
                  )
                case Some(passage) =>
                  val (written, created) = attestedIn(s, EventLinkService.attestationOf(current, canonical, passage))
                  val listed =
                    if had(written, current, canonical) then written
                    else
                      computed(
                        written,
                        current,
                        written.candidates
                          .getOrElse(current, Vector.empty)
                          .filter(_.status == Event.Candidate.Status.Proposed) :+
                          EventLinkService.confirmedByHand(current, canonical, passage)
                      )
                  confirmedIn(
                    statusSet(listed, current, canonical, Event.Candidate.Status.Confirmed),
                    current,
                    names,
                    tail,
                    attested :+ created,
                    refused
                  )

    @tailrec
    private def rejectedIn(
        s: CatalogueState,
        current: Event.Id,
        rest: List[Event.Citekey],
        done: Vector[Event.Citekey]
    ): (CatalogueState, Vector[Event.Citekey]) =
      rest match
        case Nil           => (s, done)
        case asked :: tail =>
          val canonical = canonicalIn(s, asked).getOrElse(asked)
          rejectedIn(
            statusSet(s, current, canonical, Event.Candidate.Status.Rejected),
            current,
            tail,
            if had(s, current, canonical) then done :+ asked else done
          )

    def apply(id: Event.Id, request: Apply)(using
        creator: Creator
    )(using
        read: Granted.CatalogueRead,
        write: Granted.CatalogueWrite
    ): Either[Problems, Result] =
      state.atomically {
        val weights = settings.current.weights;
        CatalogueState
          .changed(state) { kept =>
            for
              current <- currentIn(kept, id)
              recomputed <-
                if request.recompute == Recompute.Recompute then
                  candidatesIn(kept, current).map(found => computed(kept, current, found))
                else Right(kept)
            yield
              val names = EventMatcher.searchNames(namesIn(recomputed, current), weights.minNameChars)
              val (confirmedState, attested, refused) =
                confirmedIn(
                  recomputed,
                  current,
                  names,
                  EventLinkService.trimmed(request.confirm).toList,
                  Vector.empty,
                  Vector.empty
                )
              val (rejectedState, dropped) =
                rejectedIn(confirmedState, current, EventLinkService.trimmed(request.reject).toList, Vector.empty)
              (rejectedState, (current, Decided(attested = attested, refused = refused, rejected = dropped)))
          }
          .map((current, decided) =>
            Result(
              links = answerOf(current),
              attested = decided.attested,
              refused = decided.refused,
              rejected = decided.rejected
            )
          )
      }
