package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.Event
import domain.catalogue.evidence.passages.Passage
import domain.catalogue.places.{CatalogueState, Place}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.{Bundle, Carried}
import util.database.SharedState
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

trait AttestationService:
  def list(
      citekey: Option[Event.Citekey],
      targetType: Option[Attestation.TargetType],
      targetId: Option[Attestation.TargetId],
      limit: AttestationService.Limit,
      offset: AttestationService.Offset
  )(using Granted.CatalogueRead): Either[Problems, Attestation.Page]
  def get(id: Attestation.Id)(using Granted.CatalogueRead): Either[Problems, Attestation]
  def add(att: Attestation.Add)(using Creator)(using Granted.CatalogueWrite): Either[Problems, Attestation]
  def patch(id: Attestation.Id, edit: Attestation.Patch)(using
      Creator
  )(using
      Granted.CatalogueWrite
  ): Either[Problems, Attestation]
  def remove(id: Attestation.Id)(using Granted.CatalogueWrite): Either[Problems, Attestation]

object AttestationService:
  trait Sources:
    def canonical(citekey: Event.Citekey): Either[Problems, Option[Event.Citekey]]

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    private[catalogue] def lifted(raw: Int): Limit = carry(raw)
    private[catalogue] def rawOf(value: Limit): Int = unwrap(value)

  type Offset = Offset.T
  object Offset extends Newtype[Int, Pure]:
    private[catalogue] def counted(raw: Int): Offset = carry(raw)
    private[catalogue] def rawOf(value: Offset): Int = unwrap(value)

  trait Repository:
    def list(
        citekey: Option[Event.Citekey],
        targetType: Option[Attestation.TargetType],
        targetId: Option[Attestation.TargetId],
        limit: Limit,
        offset: Offset
    )(using ReadTx): Either[Problems, Attestation.Page]
    def get(id: Attestation.Id)(using ReadTx): Either[Problems, Option[Attestation]]
    def create(att: Attestation)(using WriteTx, Creator): Either[Problems, Attestation]
    def update(id: Attestation.Id, edit: Attestation.Patch)(using WriteTx): Either[Problems, Boolean]
    def delete(id: Attestation.Id)(using WriteTx): Either[Problems, Boolean]
    def placeAlias(alias: Place.Id)(using ReadTx): Either[Problems, Option[Place.Id]]
    def eventAlias(alias: Event.Id)(using ReadTx): Either[Problems, Option[Event.Id]]

  def apply(
      transactor: Transactor,
      repository: Repository,
      sources: Passage.Source
  ): AttestationService =
    Implementation(transactor = transactor, repository = repository, sources = sources)

  final private class Implementation(
      transactor: Transactor,
      repository: Repository,
      sources: Passage.Source
  ) extends AttestationService:
    def list(
        citekey: Option[Event.Citekey],
        targetType: Option[Attestation.TargetType],
        targetId: Option[Attestation.TargetId],
        limit: Limit,
        offset: Offset
    )(using grant: Granted.CatalogueRead): Either[Problems, Attestation.Page] =
      transactor.read {
        for
          canonical <- citekey match
            case None     => Right(None)
            case Some(ck) => sources.canonical(ck).map(_.orElse(Some(ck)))
          target <- (targetType, targetId) match
            case (Some(Attestation.TargetType.Place), Some(tid)) =>
              repository
                .placeAlias(Place.Id.lifted(Attestation.TargetId.rawOf(tid)))
                .map(resolved =>
                  Some(
                    Attestation.TargetId.lifted(resolved.map(Place.Id.rawOf).getOrElse(Attestation.TargetId.rawOf(tid)))
                  )
                )
            case (Some(Attestation.TargetType.Event), Some(tid)) =>
              repository
                .eventAlias(Event.Id.lifted(Attestation.TargetId.rawOf(tid)))
                .map(resolved =>
                  Some(
                    Attestation.TargetId.lifted(resolved.map(Event.Id.rawOf).getOrElse(Attestation.TargetId.rawOf(tid)))
                  )
                )
            case _ => Right(targetId)
          page <- repository.list(canonical, targetType, target, limit, offset)
        yield page
      }

    def get(id: Attestation.Id)(using grant: Granted.CatalogueRead): Either[Problems, Attestation] =
      transactor.read(repository.get(id)).flatMap {
        case Some(found) => Right(found)
        case None        => Left(NonEmptyVector.one(Attestation.Problem.Missing(id)))
      }

    def add(att: Attestation.Add)(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Attestation] =
      transactor.write {
        for
          canonical <- sources.canonical(att.citekey).flatMap {
            case Some(ck) => Right(ck)
            case None     => Left(NonEmptyVector.one(Attestation.Problem.MissingSource(att.citekey)))
          }
          targetId <- att.targetType match
            case Attestation.TargetType.Place =>
              repository
                .placeAlias(Place.Id.lifted(Attestation.TargetId.rawOf(att.targetId)))
                .map(_.map(Place.Id.rawOf).getOrElse(Attestation.TargetId.rawOf(att.targetId)))
            case Attestation.TargetType.Event =>
              repository
                .eventAlias(Event.Id.lifted(Attestation.TargetId.rawOf(att.targetId)))
                .map(_.map(Event.Id.rawOf).getOrElse(Attestation.TargetId.rawOf(att.targetId)))
            case Attestation.TargetType.Finding | Attestation.TargetType.EventDating | Attestation.TargetType.Edge =>
              Right(Attestation.TargetId.rawOf(att.targetId))
          created <- repository.create(
            Attestation(
              id = Attestation.Id.lifted(0L),
              citekey = canonical,
              targetType = att.targetType,
              targetId = Attestation.TargetId.lifted(targetId),
              quote = att.quote,
              prefix = att.prefix,
              suffix = att.suffix,
              charStart = att.charStart,
              charEnd = att.charEnd,
              chunkOrd = att.chunkOrd,
              page = att.page,
              canvas = att.canvas,
              xywh = att.xywh,
              ctsUrn = att.ctsUrn,
              note = att.note
            )
          )
        yield created
      }

    def patch(id: Attestation.Id, edit: Attestation.Patch)(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Attestation] =
      transactor.write {
        for
          found <- repository.get(id)
          _ <- found.toRight(NonEmptyVector.one(Attestation.Problem.Missing(id)))
          _ <- repository.update(id, edit)
          after <- repository.get(id)
          patched <- after.toRight(NonEmptyVector.one(Attestation.Problem.Missing(id)))
        yield patched
      }

    def remove(id: Attestation.Id)(using grant: Granted.CatalogueWrite): Either[Problems, Attestation] =
      transactor.write {
        for
          found <- repository.get(id)
          removed <- found match
            case Some(att) =>
              repository.delete(id).flatMap { deleted =>
                if deleted then Right(att) else Left(NonEmptyVector.one(Attestation.Problem.Missing(id)))
              }
            case None => Left(NonEmptyVector.one(Attestation.Problem.Missing(id)))
        yield removed
      }

  final class InMemory(
      state: SharedState[CatalogueState],
      lookup: Option[Sources] = None,
      exchange: Option[Carried.Site] = None,
      creation: Option[Clock] = None
  ) extends AttestationService:
    private def catalogue: CatalogueState = state.get()

    private def sources(citekey: Event.Citekey): Either[Problems, Option[Event.Citekey]] =
      lookup.fold[Either[Problems, Option[Event.Citekey]]](
        Right(catalogue.canonicalSources.get(Event.Citekey.rawOf(citekey)))
      )(_.canonical(citekey))

    private def placeAlias(alias: Place.Id): Option[Place.Id] =
      catalogue.aliases.get(Place.Alias.Alias.lifted(Place.Id.rawOf(alias)))

    private def eventAlias(alias: Event.Id): Option[Event.Id] =
      catalogue.eventAliases.get(Event.Id.rawOf(alias))

    private def named(raw: Option[String]): Option[String] =
      raw.map(_.trim).filter(_.nonEmpty)

    def list(
        citekey: Option[Event.Citekey],
        targetType: Option[Attestation.TargetType],
        targetId: Option[Attestation.TargetId],
        limit: Limit,
        offset: Offset
    )(using grant: Granted.CatalogueRead): Either[Problems, Attestation.Page] = {
      val canonical = citekey match
        case None      => Right(None)
        case Some(key) => sources(key).map(_.orElse(Some(key)))
      canonical.flatMap { resolved =>
        val ck = named(resolved.map(Event.Citekey.rawOf))
        val tt = targetType.map(Attestation.TargetType.wireOf)
        val ti = named(targetId.map(Attestation.TargetId.rawOf)).map { raw =>
          targetType match
            case Some(Attestation.TargetType.Place) =>
              placeAlias(Place.Id.lifted(raw)).map(Place.Id.rawOf).getOrElse(raw)
            case Some(Attestation.TargetType.Event) =>
              eventAlias(Event.Id.lifted(raw)).map(Event.Id.rawOf).getOrElse(raw)
            case _ => raw
        }
        val all = catalogue.attestations.filter { a =>
          ck.forall(_ == Event.Citekey.rawOf(a.citekey)) &&
          tt.forall(_ == Attestation.TargetType.wireOf(a.targetType)) &&
          ti.forall(_ == Attestation.TargetId.rawOf(a.targetId))
        }
        val sorted = all.sortBy(a => Attestation.Id.rawOf(a.id))
        val from = Offset.rawOf(offset).max(0)
        val size = Limit.rawOf(limit).max(1)
        val page = sorted.slice(from, from + size)
        val next = Option.when(from.toLong + size < sorted.size)(from + size)
        Right(
          Attestation.Page(
            total = Attestation.Page.Total.counted(sorted.size),
            attestations = page,
            offset = Attestation.Page.Offset.counted(from),
            next = next.map(Attestation.Page.Offset.counted)
          )
        )
      }
    }

    private def find(id: Attestation.Id): Either[Problems, Attestation] =
      catalogue.attestations.find(a => a.id == id) match
        case Some(found) => Right(found)
        case None        => Left(NonEmptyVector.one(Attestation.Problem.Missing(id)))

    def get(id: Attestation.Id)(using grant: Granted.CatalogueRead): Either[Problems, Attestation] =
      find(id)

    def add(att: Attestation.Add)(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Attestation] =
      state.joined {
        sources(att.citekey).flatMap {
          case None            => Left(NonEmptyVector.one(Attestation.Problem.MissingSource(att.citekey)))
          case Some(canonical) =>
            val rawTarget = Attestation.TargetId.rawOf(att.targetId)
            val targetId = att.targetType match
              case Attestation.TargetType.Place =>
                placeAlias(Place.Id.lifted(rawTarget)).map(Place.Id.rawOf).getOrElse(rawTarget)
              case Attestation.TargetType.Event =>
                eventAlias(Event.Id.lifted(rawTarget)).map(Event.Id.rawOf).getOrElse(rawTarget)
              case Attestation.TargetType.Finding | Attestation.TargetType.EventDating | Attestation.TargetType.Edge =>
                rawTarget
            val after = CatalogueState.updated(state) { s =>
              val id = CatalogueState.LastAttestationId.rawOf(s.lastAttestationId) + 1
              val created = Attestation(
                id = Attestation.Id.lifted(id),
                citekey = canonical,
                targetType = att.targetType,
                targetId = Attestation.TargetId.lifted(targetId),
                quote = att.quote,
                prefix = att.prefix,
                suffix = att.suffix,
                charStart = att.charStart,
                charEnd = att.charEnd,
                chunkOrd = att.chunkOrd,
                page = att.page,
                canvas = att.canvas,
                xywh = att.xywh,
                ctsUrn = att.ctsUrn,
                note = att.note
              )
              val added = appended(s, id, created)
              exchange.fold(added) { site =>
                val mark = site.fresh(creator)
                added
                  .modify(_.attestationMarks)
                  .using(_.updated(created.id, mark))
                  .modify(_.attestationCreated)
                  .using(_.updated(created.id, creation.fold(mark.updated)(Bundle.Time.now)))
              }
            }
            Right(after.attestations.last)
        }
      }

    def patch(id: Attestation.Id, edit: Attestation.Patch)(using
        creator: Creator
    )(using
        grant: Granted.CatalogueWrite
    ): Either[Problems, Attestation] =
      state.joined {
        find(id).map { found =>
          val patched = found
            .modify(_.quote)
            .setTo(edit.quote.orElse(found.quote))
            .modify(_.prefix)
            .setTo(edit.prefix.orElse(found.prefix))
            .modify(_.suffix)
            .setTo(edit.suffix.orElse(found.suffix))
            .modify(_.charStart)
            .setTo(edit.charStart.orElse(found.charStart))
            .modify(_.charEnd)
            .setTo(edit.charEnd.orElse(found.charEnd))
            .modify(_.chunkOrd)
            .setTo(edit.chunkOrd.orElse(found.chunkOrd))
            .modify(_.page)
            .setTo(edit.page.orElse(found.page))
            .modify(_.canvas)
            .setTo(edit.canvas.orElse(found.canvas))
            .modify(_.xywh)
            .setTo(edit.xywh.orElse(found.xywh))
            .modify(_.ctsUrn)
            .setTo(edit.ctsUrn.orElse(found.ctsUrn))
            .modify(_.note)
            .setTo(edit.note.orElse(found.note))
          val _ = CatalogueState.updated(state) { s =>
            replaced(s, id, patched)
              .modify(_.attestationMarks)
              .using(marks =>
                marks.get(id).fold(marks)(mark => marks.updated(id, exchange.fold(mark)(_.touched(mark))))
              )
          }
          patched
        }
      }

    def remove(id: Attestation.Id)(using grant: Granted.CatalogueWrite): Either[Problems, Attestation] =
      state.joined {
        find(id).map { found =>
          val _ = CatalogueState.updated(state)(s => removed(s, id))
          found
        }
      }

    private def appended(s: CatalogueState, id: Long, created: Attestation): CatalogueState =
      s.modify(_.attestations)
        .setTo(s.attestations :+ created)
        .modify(_.lastAttestationId)
        .setTo(CatalogueState.LastAttestationId.counted(id))

    private def replaced(s: CatalogueState, id: Attestation.Id, patched: Attestation): CatalogueState =
      s.modify(_.attestations).setTo(s.attestations.map(a => if a.id == id then patched else a))

    private def removed(s: CatalogueState, id: Attestation.Id): CatalogueState =
      s.modify(_.attestations).setTo(s.attestations.filterNot(_.id == id))
