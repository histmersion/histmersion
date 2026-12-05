package com.histmersion.domain.personal

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.Transactor
import com.histmersion.domain.kernel.entity.{Id, IdSource}
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.Words
import com.histmersion.util.identity.{Origin, Referables}
import com.histmersion.util.nonempty.NonEmptyVector
import java.time.Clock
import java.util.concurrent.atomic.AtomicReference

trait BookmarkService:
  def list(owner: Personal.Owner, asked: BookmarkService.Asked): Either[Problems, Vector[Listed[Bookmark]]]
  def add(owner: Personal.Owner, added: BookmarkService.Added, creator: Creator): Either[Problems, Bookmark]
  def relabel(owner: Personal.Owner, bookmark: Id[Bookmark], label: Option[Bookmark.Label]): Either[Problems, Bookmark]
  def remove(owner: Personal.Owner, bookmark: Id[Bookmark]): Either[Problems, Bookmark]

object BookmarkService:
  final case class Added(target: Target, label: Option[Bookmark.Label], shown: Option[Target.Label])

  final case class Asked(shape: Option[Target.Shape], words: Words, size: Paging.Size)

  final case class Site(clock: Clock, ids: IdSource, origin: Id[Origin], referables: Referables)

  def apply(transactor: Transactor, repository: Bookmark.Repository, site: Site): BookmarkService =
    Implementation(transactor = transactor, repository = repository, site = site)

  private def missing(bookmark: Id[Bookmark]): Problems = NonEmptyVector.one(Bookmark.Problem.Missing(bookmark))

  private def present(bookmark: Id[Bookmark], found: Option[Bookmark]): Either[Problems, Bookmark] =
    found.toRight(missing(bookmark))

  private def listed(
      bookmarks: Vector[Bookmark],
      asked: Asked,
      site: Site
  ): Either[Problems, Vector[Listed[Bookmark]]] =
    Listed
      .of(site.referables, bookmarks.filter(bookmark => asked.shape.forall(_ == Target.shape(bookmark.target))))(
        target = _.target,
        stored = _.shown
      )
      .map(all => asked.size.first(asked.words.found(all)(texts)))

  private def texts(listed: Listed[Bookmark]): Vector[Words.Text] =
    listed.record.label.map(Words.text(_)).toVector ++ listed.shown.texts

  private def made(owner: Personal.Owner, added: Added, creator: Creator, site: Site): Either[Problems, Bookmark] =
    val at = Personal.Time.of(site.clock)
    Target
      .resolved(added.target, site.referables)
      .map(target =>
        Bookmark(
          id = site.ids.next[Bookmark](),
          owner = owner,
          target = target,
          label = added.label,
          shown = added.shown,
          creator = creator,
          origin = site.origin,
          created = at,
          updated = at
        )
      )

  private def kept(existing: Bookmark, label: Option[Bookmark.Label], at: Personal.Time): Option[Bookmark] =
    label.map(relabelled => existing.relabelled(Some(relabelled), at))

  private def marks(bookmark: Bookmark, item: Target.Item): Boolean =
    Target.item(bookmark.target).exists(marked => marked.kind == item.kind && marked.key == item.key)

  final private class Implementation(transactor: Transactor, repository: Bookmark.Repository, site: Site)
      extends BookmarkService:
    def list(owner: Personal.Owner, asked: Asked): Either[Problems, Vector[Listed[Bookmark]]] =
      transactor.read(repository.live(owner)).flatMap(bookmarks => listed(bookmarks, asked, site))

    def add(owner: Personal.Owner, added: Added, creator: Creator): Either[Problems, Bookmark] =
      made(owner = owner, added = added, creator = creator, site = site).flatMap(bookmark =>
        transactor.write(
          Target
            .item(bookmark.target)
            .fold[Either[Problems, Option[Bookmark]]](Right(None))(marked => repository.ofItem(owner, marked))
            .flatMap {
              case Some(existing) =>
                kept(existing, added.label, bookmark.created).fold(Right(existing))(repository.relabel)
              case None => repository.insert(bookmark)
            }
        )
      )

    def relabel(
        owner: Personal.Owner,
        bookmark: Id[Bookmark],
        label: Option[Bookmark.Label]
    ): Either[Problems, Bookmark] =
      val at = Personal.Time.of(site.clock)
      transactor.write(
        repository
          .find(owner, bookmark)
          .flatMap(found => present(bookmark, found))
          .flatMap(current => repository.relabel(current.relabelled(label, at)))
      )

    def remove(owner: Personal.Owner, bookmark: Id[Bookmark]): Either[Problems, Bookmark] =
      val at = Personal.Time.of(site.clock)
      transactor.write(
        repository
          .find(owner, bookmark)
          .flatMap(found => present(bookmark, found))
          .flatMap(current => repository.remove(current, at).map(_ => current))
      )

  final class InMemory(state: AtomicReference[Map[Id[Bookmark], Bookmark]], site: Site) extends BookmarkService:
    def list(owner: Personal.Owner, asked: Asked): Either[Problems, Vector[Listed[Bookmark]]] =
      listed(state.get().values.filter(_.owner == owner).toVector.sorted(using Bookmark.newestFirst), asked, site)

    def add(owner: Personal.Owner, added: Added, creator: Creator): Either[Problems, Bookmark] =
      made(owner = owner, added = added, creator = creator, site = site).map { bookmark =>
        val after = state.updateAndGet(bookmarks =>
          existing(bookmarks, owner, bookmark.target) match
            case Some(found) =>
              kept(found, added.label, bookmark.created).fold(bookmarks)(next => bookmarks.updated(found.id, next))
            case None => bookmarks.updated(bookmark.id, bookmark)
        )
        existing(after, owner, bookmark.target).getOrElse(bookmark)
      }

    def relabel(
        owner: Personal.Owner,
        bookmark: Id[Bookmark],
        label: Option[Bookmark.Label]
    ): Either[Problems, Bookmark] =
      val at = Personal.Time.of(site.clock)
      val before = state.getAndUpdate(bookmarks =>
        owned(bookmarks, owner, bookmark).fold(bookmarks)(current =>
          bookmarks.updated(bookmark, current.relabelled(label, at))
        )
      )
      present(bookmark, owned(before, owner, bookmark)).map(_.relabelled(label, at))

    def remove(owner: Personal.Owner, bookmark: Id[Bookmark]): Either[Problems, Bookmark] =
      val before = state.getAndUpdate(bookmarks =>
        owned(bookmarks, owner, bookmark).fold(bookmarks)(_ => bookmarks.removed(bookmark))
      )
      present(bookmark, owned(before, owner, bookmark))

    private def owned(
        bookmarks: Map[Id[Bookmark], Bookmark],
        owner: Personal.Owner,
        bookmark: Id[Bookmark]
    ): Option[Bookmark] =
      bookmarks.get(bookmark).filter(_.owner == owner)

    private def existing(
        bookmarks: Map[Id[Bookmark], Bookmark],
        owner: Personal.Owner,
        target: Target
    ): Option[Bookmark] =
      Target.item(target).flatMap(marked => bookmarks.values.find(kept => kept.owner == owner && marks(kept, marked)))
