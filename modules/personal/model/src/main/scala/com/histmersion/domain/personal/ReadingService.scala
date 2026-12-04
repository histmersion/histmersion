package com.histmersion.domain.personal

import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.domain.kernel.entity.{Id, IdSource}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.identity.Origin
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.optics.syntax.*
import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

trait ReadingService:
  def marks(owner: Personal.Owner): Either[Problems, Vector[Listed[ReadMark]]]
  def mark(owner: Personal.Owner, marked: ReadingService.Marked): Either[Problems, ReadMark]

object ReadingService:
  final case class Marked(item: Target.Item, change: ReadMark.Change, shown: Option[Target.Label])

  final case class Site(clock: Clock, ids: IdSource, origin: Id[Origin], referables: Referables)

  def apply(transactor: Transactor, repository: ReadMark.Repository, site: Site): ReadingService =
    Implementation(transactor = transactor, repository = repository, site = site)

  private def listed(marks: Vector[ReadMark], site: Site): Either[Problems, Vector[Listed[ReadMark]]] =
    site.referables.listed(marks)(target = _.item, stored = _.shown)

  private def resolved(marked: Marked, site: Site): Either[Problems, Marked] = marked.item.kind match
    case Target.Kind.Source | Target.Kind.Article =>
      site.referables.resolved(marked.item).map(item => marked.modify(_.item).setTo(item))
    case Target.Kind.Event | Target.Kind.Place | Target.Kind.Picture | Target.Kind.Goal =>
      Left(NonEmptyVector.one(ReadMark.Problem.Unreadable(marked.item.kind)))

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
    def marks(owner: Personal.Owner): Either[Problems, Vector[Listed[ReadMark]]] =
      transactor.read(repository.marks(owner)).flatMap(marks => listed(marks, site))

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
    def marks(owner: Personal.Owner): Either[Problems, Vector[Listed[ReadMark]]] =
      listed(state.get().values.filter(_.owner == owner).toVector.sorted(using ReadMark.latestFirst), site)

    def mark(owner: Personal.Owner, marked: Marked): Either[Problems, ReadMark] =
      val at = Personal.Time.of(site.clock)
      resolved(marked, site).map { asked =>
        val key = (owner, asked.item.kind, asked.item.key)
        def next(found: Option[ReadMark]): ReadMark =
          applied(owner = owner, marked = asked, found = found, site = site, at = at)
        state.updateAndGet(marks => marks.updated(key, next(marks.get(key))))(key)
      }
