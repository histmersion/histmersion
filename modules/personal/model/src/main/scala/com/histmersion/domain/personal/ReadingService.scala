package com.histmersion.domain.personal

import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.domain.kernel.entity.{Id, IdSource}
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.identity.Origin
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.optics.syntax.*
import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

trait ReadingService:
  def marks(owner: Personal.Owner, asked: ReadingService.Asked): Either[Problems, Vector[Listed[ReadMark]]]
  def mark(owner: Personal.Owner, marked: ReadingService.Marked): Either[Problems, ReadMark]
  def unread(owner: Personal.Owner, kind: Target.Kind, page: Paging): Either[Problems, Paging.Paged[Readable.Unread]]

object ReadingService:
  final case class Marked(item: Target.Item, change: ReadMark.Change, shown: Option[Target.Label])

  final case class Asked(kind: Option[Target.Kind], show: ReadMark.Show, size: Paging.Size)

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
    site.referables.listed(asked.size.first(chosen))(target = _.item, stored = _.shown)

  private def readable(kind: Target.Kind): Either[Problems, Target.Kind] = kind match
    case Target.Kind.Source | Target.Kind.Article                                       => Right(kind)
    case Target.Kind.Event | Target.Kind.Place | Target.Kind.Picture | Target.Kind.Goal =>
      Left(NonEmptyVector.one(ReadMark.Problem.Unreadable(kind)))

  private def resolved(marked: Marked, site: Site): Either[Problems, Marked] =
    readable(marked.item.kind).flatMap(_ =>
      site.referables.resolved(marked.item).map(item => marked.modify(_.item).setTo(item))
    )

  private def unreadOf(
      marks: Vector[ReadMark],
      kind: Target.Kind,
      page: Paging,
      site: Site
  ): Either[Problems, Paging.Paged[Readable.Unread]] =
    val read = marks.filter(mark => mark.item.kind == kind && mark.read.isDefined).map(_.item).toSet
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
    def marks(owner: Personal.Owner, asked: Asked): Either[Problems, Vector[Listed[ReadMark]]] =
      transactor.read(repository.marks(owner)).flatMap(marks => listed(marks, asked, site))

    def unread(
        owner: Personal.Owner,
        kind: Target.Kind,
        page: Paging
    ): Either[Problems, Paging.Paged[Readable.Unread]] =
      readable(kind).flatMap(_ =>
        transactor.read(repository.marks(owner)).flatMap(marks => unreadOf(marks, kind, page, site))
      )

    def mark(owner: Personal.Owner, marked: Marked): Either[Problems, ReadMark] =
      val at = Personal.Time.of(site.clock)
      resolved(marked, site).flatMap(asked =>
        transactor.write(
          repository
            .find(owner, asked.item)
            .flatMap(found =>
              repository.write(applied(owner = owner, marked = asked, found = found, site = site, at = at))
            )
        )
      )

  final class InMemory(state: AtomicReference[Map[(Personal.Owner, Target.Kind, Target.Key), ReadMark]], site: Site)
      extends ReadingService:
    def marks(owner: Personal.Owner, asked: Asked): Either[Problems, Vector[Listed[ReadMark]]] =
      listed(mine(owner), asked, site)

    def unread(
        owner: Personal.Owner,
        kind: Target.Kind,
        page: Paging
    ): Either[Problems, Paging.Paged[Readable.Unread]] =
      readable(kind).flatMap(_ => unreadOf(mine(owner), kind, page, site))

    private def mine(owner: Personal.Owner): Vector[ReadMark] = state.get().values.filter(_.owner == owner).toVector

    def mark(owner: Personal.Owner, marked: Marked): Either[Problems, ReadMark] =
      val at = Personal.Time.of(site.clock)
      resolved(marked, site).map { asked =>
        val key = (owner, asked.item.kind, asked.item.key)
        def next(found: Option[ReadMark]): ReadMark =
          applied(owner = owner, marked = asked, found = found, site = site, at = at)
        state.updateAndGet(marks => marks.updated(key, next(marks.get(key))))(key)
      }
