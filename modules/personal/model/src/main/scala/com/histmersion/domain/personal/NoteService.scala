package com.histmersion
package domain.personal

import domain.kernel.creator.Creator
import domain.kernel.database.Transactor
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import kernel.Words
import util.database.{SharedState, Writes}
import util.identity.{Origin, Referables}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

trait NoteService:
  def restored(origin: Id[Origin])(using Granted.SettingsWrite, Writes.Quiet): Either[Problems, Unit]
  def list(owner: Personal.Owner, asked: NoteService.Asked): Either[Problems, Vector[Listed[Note]]]
  def find(owner: Personal.Owner, note: Id[Note]): Either[Problems, Listed[Note]]
  def add(owner: Personal.Owner, added: NoteService.Added, creator: Creator): Either[Problems, Note]
  def edit(owner: Personal.Owner, edited: NoteService.Edited): Either[Problems, Note]
  def remove(owner: Personal.Owner, note: Id[Note]): Either[Problems, Note]

object NoteService:
  final case class Added(target: Target, body: Note.Body, shown: Option[Target.Label])

  final case class Edited(note: Id[Note], body: Note.Body, read: Option[Personal.Time])

  final case class Asked(shape: Option[Target.Shape], item: Option[Target.Key], words: Words, size: Paging.Size)

  final case class Site(clock: Clock, ids: IdSource, origin: Id[Origin], referables: Referables)

  def apply(transactor: Transactor, repository: Note.Repository, site: Site): NoteService =
    Implementation(transactor = transactor, repository = repository, site = site)

  private def listed(notes: Vector[Note], asked: Asked, site: Site): Either[Problems, Vector[Listed[Note]]] =
    asked.shape
      .fold[Either[Problems, Option[Target.Shape]]](Right(None))(shape => attachable(shape).map(Some(_)))
      .flatMap(_ =>
        Listed.of(site.referables, notes.filter(note => asked.shape.forall(_ == Target.shape(note.target))))(
          target = _.target,
          stored = _.shown
        )
      )
      .map(all => asked.size.first(asked.words.found(all.filter(listed => about(listed, asked.item)))(texts)))

  private def about(listed: Listed[Note], item: Option[Target.Key]): Boolean =
    item.forall(key =>
      Vector(listed.record.target, listed.shown.target).flatMap(Target.item).exists(marked => marked.key == key)
    )

  private def texts(listed: Listed[Note]): Vector[Words.Text] = Words.text(listed.record.body) +: listed.shown.texts

  private def present(note: Id[Note], found: Option[Note]): Either[Problems, Note] =
    found.toRight(NonEmptyVector.one(Note.Problem.Missing(note)))

  private def shown(note: Note, site: Site): Either[Problems, Listed[Note]] =
    Listed
      .of(site.referables, Vector(note))(target = _.target, stored = _.shown)
      .flatMap(listed => listed.headOption.toRight(NonEmptyVector.one(Note.Problem.Missing(note.id))))

  private def unchanged(current: Note, read: Option[Personal.Time]): Either[Problems, Note] =
    if read.forall(_ == current.updated) then Right(current)
    else Left(NonEmptyVector.one(Note.Problem.Changed(current.id, current.updated)))

  private def attachable(shape: Target.Shape): Either[Problems, Target.Shape] = shape match
    case Target.Shape.Item(_) | Target.Shape.Point => Right(shape)
    case Target.Shape.View | Target.Shape.Span     => Left(NonEmptyVector.one(Note.Problem.Unattached(shape)))

  private def attached(target: Target): Either[Problems, Target] = attachable(Target.shape(target)).map(_ => target)

  private def made(owner: Personal.Owner, added: Added, creator: Creator, site: Site): Either[Problems, Note] =
    val at = Personal.Time.of(site.clock)
    attached(added.target)
      .flatMap(Target.resolved(_, site.referables))
      .map(target =>
        Note(
          id = site.ids.next[Note](),
          owner = owner,
          target = target,
          body = added.body,
          shown = added.shown,
          creator = creator,
          origin = site.origin,
          created = at,
          updated = at
        )
      )

  final private class Implementation(transactor: Transactor, repository: Note.Repository, site: Site)
      extends NoteService:
    private val restoredSite = AtomicReference(site)
    private def currentSite: Site = restoredSite.get()
    def restored(
        origin: Id[Origin]
    )(using granted: Granted.SettingsWrite, quiet: Writes.Quiet): Either[Problems, Unit] =
      quiet {
        val _ = restoredSite.updateAndGet((current: Site) => current.modify(_.origin).setTo(origin))
      }
    def list(owner: Personal.Owner, asked: Asked): Either[Problems, Vector[Listed[Note]]] =
      transactor.read(repository.live(owner)).flatMap(notes => listed(notes, asked, currentSite))

    def find(owner: Personal.Owner, note: Id[Note]): Either[Problems, Listed[Note]] =
      transactor
        .read(repository.find(owner, note))
        .flatMap(found => present(note, found))
        .flatMap(current => shown(current, currentSite))

    def add(owner: Personal.Owner, added: Added, creator: Creator): Either[Problems, Note] =
      made(owner = owner, added = added, creator = creator, site = currentSite).flatMap(note =>
        transactor.write(repository.insert(note))
      )

    def edit(owner: Personal.Owner, edited: Edited): Either[Problems, Note] =
      val at = Personal.Time.of(currentSite.clock)
      transactor.write(
        for
          found <- repository.find(owner, edited.note)
          current <- present(edited.note, found)
          read <- unchanged(current, edited.read)
          written <- repository.edit(read.edited(edited.body, at), current.updated)
        yield written
      )

    def remove(owner: Personal.Owner, note: Id[Note]): Either[Problems, Note] =
      val at = Personal.Time.of(currentSite.clock)
      transactor.write(
        repository
          .find(owner, note)
          .flatMap(found => present(note, found))
          .flatMap(current => repository.remove(current, at).map(_ => current))
      )

  final class InMemory(state: SharedState[Map[Id[Note], Note]], initial: Site) extends NoteService:
    private val restoredSite = AtomicReference(initial)
    private def site: Site = restoredSite.get()
    def restored(
        origin: Id[Origin]
    )(using granted: Granted.SettingsWrite, quiet: Writes.Quiet): Either[Problems, Unit] =
      quiet {
        val _ = restoredSite.updateAndGet((current: Site) => current.modify(_.origin).setTo(origin))
      }
    def list(owner: Personal.Owner, asked: Asked): Either[Problems, Vector[Listed[Note]]] =
      listed(state.get().values.filter(_.owner == owner).toVector.sorted(using Note.latestFirst), asked, site)

    def find(owner: Personal.Owner, note: Id[Note]): Either[Problems, Listed[Note]] =
      present(note, owned(state.get(), owner, note)).flatMap(current => shown(current, site))

    def add(owner: Personal.Owner, added: Added, creator: Creator): Either[Problems, Note] =
      state.joined {
        made(owner = owner, added = added, creator = creator, site = site).map { note =>
          val _ = state.updateAndGet(notes => notes.updated(note.id, note))
          note
        }
      }

    def edit(owner: Personal.Owner, edited: Edited): Either[Problems, Note] =
      state.joined {
        val at = Personal.Time.of(site.clock)
        def change(current: Note): Either[Problems, Note] =
          unchanged(current, edited.read).map(_.edited(edited.body, at))
        val before = state.getAndUpdate(notes =>
          owned(notes, owner, edited.note).map(change) match
            case Some(Right(next))    => notes.updated(edited.note, next)
            case Some(Left(_)) | None => notes
        )
        present(edited.note, owned(before, owner, edited.note)).flatMap(change)
      }

    def remove(owner: Personal.Owner, note: Id[Note]): Either[Problems, Note] =
      state.joined {
        val before = state.getAndUpdate(notes => owned(notes, owner, note).fold(notes)(_ => notes.removed(note)))
        present(note, owned(before, owner, note))
      }

    private def owned(notes: Map[Id[Note], Note], owner: Personal.Owner, note: Id[Note]): Option[Note] =
      notes.get(note).filter(_.owner == owner)
