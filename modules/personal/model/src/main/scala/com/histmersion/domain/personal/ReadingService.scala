package com.histmersion
package domain.personal

import domain.kernel.database.Transactor
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import util.database.{SharedState, Writes}
import util.identity.{Origin, Readable, Readables, Referable, Referables, Reference}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

trait ReadingService:
  def restored(origin: Id[Origin])(using Granted.SettingsWrite, Writes.Quiet): Either[Problems, Unit]
  def marks(owner: Personal.Owner, asked: ReadingService.Asked): Either[Problems, Vector[Listed[ReadMark]]]
  def mark(owner: Personal.Owner, marked: ReadingService.Marked): Either[Problems, Listed[ReadMark]]
  def unread(owner: Personal.Owner, kind: Reference.Kind, page: Paging): Either[Problems, Paging.Paged[Readable.Unread]]

object ReadingService:
  final case class Marked(item: Target.Item, change: ReadMark.Change, shown: Option[Target.Label])

  final case class Asked(kind: Option[Reference.Kind], show: ReadMark.Show, size: Paging.Size)

  final case class Site(
      clock: Clock,
      ids: IdSource,
      origin: Id[Origin],
      referables: Referables,
      readables: Readables
  )

  def apply(transactor: Transactor, repository: ReadMark.Repository, site: Site): ReadingService =
    Implementation(transactor = transactor, repository = repository, site = site)

  private def listed(marks: Vector[ReadMark], asked: Asked, site: Site): Either[Problems, Vector[Listed[ReadMark]]] =
    val chosen = ReadMark.shown(marks.filter(mark => asked.kind.forall(_ == mark.item.kind)), asked.show)
    Listed.of(site.referables, asked.size.first(chosen))(target = _.item, stored = _.shown)

  private def filtered(asked: Asked): Either[Problems, Asked] =
    asked.kind.fold[Either[Problems, Asked]](Right(asked))(kind => readable(kind).map(_ => asked))

  private def shown(mark: ReadMark, site: Site): Either[Problems, Listed[ReadMark]] =
    Listed
      .of(site.referables, Vector(mark))(target = _.item, stored = _.shown)
      .map(_.headOption.getOrElse(Listed(mark, Listed.Shown(mark.item, mark.shown, Referable.State.Live))))

  private def readable(kind: Reference.Kind): Either[Problems, Reference.Kind] = kind match
    case Reference.Kind.Source | Reference.Kind.Article                                             => Right(kind)
    case Reference.Kind.Event | Reference.Kind.Place | Reference.Kind.Picture | Reference.Kind.Goal =>
      Left(NonEmptyVector.one(ReadMark.Problem.Unreadable(kind)))

  private def resolved(marked: Marked, site: Site): Either[Problems, Marked] =
    readable(marked.item.kind).flatMap(_ =>
      site.referables
        .resolved(marked.item.reference)
        .map(reference => marked.modify(_.item).setTo(Target.referenced(reference)))
    )

  private def unreadOf(
      marks: Vector[ReadMark],
      kind: Reference.Kind,
      page: Paging,
      site: Site
  ): Either[Problems, Paging.Paged[Readable.Unread]] =
    val read = marks.filter(mark => mark.item.kind == kind && mark.read.isDefined).map(_.item.reference).toSet
    site.readables.unread(kind, read, page)

  private def applied(
      owner: Personal.Owner,
      marked: Marked,
      found: Option[ReadMark],
      site: Site,
      at: Personal.Time
  ): ReadMark =
    found
      .map(mark => if marked.item.uid.isDefined then mark.modify(_.item).setTo(marked.item) else mark)
      .getOrElse(
        ReadMark(
          id = site.ids.next[ReadMark](),
          owner = owner,
          item = marked.item,
          shown = None,
          read = None,
          opened = None,
          origin = site.origin,
          created = at,
          updated = at
        )
      )
      .changed(change = marked.change, shown = marked.shown, at = at)

  final private class Implementation(transactor: Transactor, repository: ReadMark.Repository, site: Site)
      extends ReadingService:
    private val restoredSite = AtomicReference(site)
    private def currentSite: Site = restoredSite.get()
    def restored(
        origin: Id[Origin]
    )(using granted: Granted.SettingsWrite, quiet: Writes.Quiet): Either[Problems, Unit] =
      quiet {
        val _ = restoredSite.updateAndGet((current: Site) => current.modify(_.origin).setTo(origin))
      }
    def marks(owner: Personal.Owner, asked: Asked): Either[Problems, Vector[Listed[ReadMark]]] =
      filtered(asked).flatMap(kept =>
        transactor.read(repository.marks(owner)).flatMap(marks => listed(marks, kept, currentSite))
      )

    def unread(
        owner: Personal.Owner,
        kind: Reference.Kind,
        page: Paging
    ): Either[Problems, Paging.Paged[Readable.Unread]] =
      readable(kind).flatMap(_ =>
        transactor.read(repository.marks(owner)).flatMap(marks => unreadOf(marks, kind, page, currentSite))
      )

    def mark(owner: Personal.Owner, marked: Marked): Either[Problems, Listed[ReadMark]] =
      val at = Personal.Time.of(currentSite.clock)
      resolved(marked, currentSite)
        .flatMap(asked =>
          transactor.write(
            repository
              .find(owner, asked.item)
              .flatMap(found =>
                repository.write(applied(owner = owner, marked = asked, found = found, site = currentSite, at = at))
              )
          )
        )
        .flatMap(shown(_, currentSite))

  final class InMemory(state: SharedState[Map[(Personal.Owner, Reference.Kind, Target.Key), ReadMark]], initial: Site)
      extends ReadingService:
    private val restoredSite = AtomicReference(initial)
    private def site: Site = restoredSite.get()
    def restored(
        origin: Id[Origin]
    )(using granted: Granted.SettingsWrite, quiet: Writes.Quiet): Either[Problems, Unit] =
      quiet {
        val _ = restoredSite.updateAndGet((current: Site) => current.modify(_.origin).setTo(origin))
      }
    def marks(owner: Personal.Owner, asked: Asked): Either[Problems, Vector[Listed[ReadMark]]] =
      filtered(asked).flatMap(kept => listed(mine(owner), kept, site))

    def unread(
        owner: Personal.Owner,
        kind: Reference.Kind,
        page: Paging
    ): Either[Problems, Paging.Paged[Readable.Unread]] =
      readable(kind).flatMap(_ => unreadOf(mine(owner), kind, page, site))

    private def mine(owner: Personal.Owner): Vector[ReadMark] = state.get().values.filter(_.owner == owner).toVector

    def mark(owner: Personal.Owner, marked: Marked): Either[Problems, Listed[ReadMark]] =
      state.joined {
        val at = Personal.Time.of(site.clock)
        resolved(marked, site)
          .map { asked =>
            val key = (owner, asked.item.kind, asked.item.key)
            def next(found: Option[ReadMark]): ReadMark =
              applied(owner = owner, marked = asked, found = found, site = site, at = at)
            state.updateAndGet(marks => marks.updated(key, next(marks.get(key))))(key)
          }
          .flatMap(shown(_, site))
      }
