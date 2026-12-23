package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.database.{Transactor, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import domain.library.Citekey
import kernel.Words
import util.data.exchange.Carried
import util.database.SharedState
import util.identity.Record
import util.nonempty.NonEmptyVector

import scala.annotation.tailrec

trait ArticleService:
  def inventory: Either[Problems, ResearchInventory]
  def load(slug: Slug): Either[Problems, Option[Article]]
  def canonical(slug: Slug): Either[Problems, Slug]
  def slugs: Either[Problems, Vector[Slug]]
  def every: Either[Problems, Vector[Article]]
  def refs(slugs: Set[Slug]): Either[Problems, Vector[Article.Ref]]
  def backlinks(target: Article.Target, kind: Article.Link.Kind): Either[Problems, Vector[Article.Backlink]]
  def cites(slug: Slug): Either[Problems, Vector[Article.Target]]
  def cited: Either[Problems, Vector[Citekey]]
  def listed(query: Listing.Query): Either[Problems, Listing]
  def critiques(slug: Slug): Either[Problems, Vector[Critique.Reason]]
  def known(slugs: Set[Slug], uids: Set[Id[Record]]): Either[Problems, Article.Known]
  def unread(read: Article.Read, page: Paging): Either[Problems, Paging.Paged[Article.Entry]]
  def versions(slug: Slug, most: Article.Version.Most): Either[Problems, Vector[Article.Version.Saved]]
  def version(slug: Slug, id: Article.Version.Id): Either[Problems, Option[Article.Version.Saved]]
  def rewritten(rewrite: Article.Rewrite, creator: Creator)(using Granted.ResearchRepair): Either[Problems, Article]
  def written(write: Article.Written, creator: Creator)(using Granted.ResearchWrite): Either[Problems, Article]
  def patched(patched: Article.Patched, creator: Creator)(using Granted.ResearchWrite): Either[Problems, Article]
  def mentioning(slug: Slug): Either[Problems, Vector[Article]]
  def renamed(planned: Article.Rename.Planned, creator: Creator, follower: Article.Rename.Follower)(using
      Granted.ResearchWrite
  ): Either[Problems, Article.Rename.Done]
  def deleted(slug: Slug)(using Granted.ResearchWrite): Either[Problems, Article]

object ArticleService:
  def apply(transactor: Transactor, repository: Article.Repository): ArticleService =
    Implementation(transactor = transactor, repository = repository)

  final private class Implementation(transactor: Transactor, repository: Article.Repository) extends ArticleService:
    def inventory: Either[Problems, ResearchInventory] = transactor.read(repository.inventory)
    def load(slug: Slug): Either[Problems, Option[Article]] = transactor.read(repository.load(slug))
    def canonical(slug: Slug): Either[Problems, Slug] = transactor.read(repository.canonical(slug))
    def slugs: Either[Problems, Vector[Slug]] = transactor.read(repository.slugs)
    def every: Either[Problems, Vector[Article]] = transactor.read(repository.every)
    def refs(slugs: Set[Slug]): Either[Problems, Vector[Article.Ref]] = transactor.read(repository.refs(slugs))
    def backlinks(target: Article.Target, kind: Article.Link.Kind): Either[Problems, Vector[Article.Backlink]] =
      transactor.read(repository.backlinks(target, kind))
    def cites(slug: Slug): Either[Problems, Vector[Article.Target]] = transactor.read(repository.cites(slug))
    def cited: Either[Problems, Vector[Citekey]] = transactor.read(repository.cited)
    def listed(query: Listing.Query): Either[Problems, Listing] = transactor.read(repository.listed(query))
    def critiques(slug: Slug): Either[Problems, Vector[Critique.Reason]] =
      transactor.read(repository.critiques(slug))
    def known(slugs: Set[Slug], uids: Set[Id[Record]]): Either[Problems, Article.Known] =
      transactor.read(repository.known(slugs, uids))
    def unread(read: Article.Read, page: Paging): Either[Problems, Paging.Paged[Article.Entry]] =
      transactor.read(repository.unread(read, page))
    def versions(slug: Slug, most: Article.Version.Most): Either[Problems, Vector[Article.Version.Saved]] =
      transactor.read(repository.versions(slug, most))
    def version(slug: Slug, id: Article.Version.Id): Either[Problems, Option[Article.Version.Saved]] =
      transactor.read(repository.version(slug, id))
    def rewritten(rewrite: Article.Rewrite, creator: Creator)(using
        Granted.ResearchRepair
    ): Either[Problems, Article] =
      transactor.write(
        for
          _ <- repository.rewrite(rewrite, creator)
          stored <- repository.load(rewrite.slug)
          found <- stored.toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(rewrite.slug)))
        yield found
      )
    def written(write: Article.Written, creator: Creator)(using Granted.ResearchWrite): Either[Problems, Article] =
      val slug = write.article.slug
      transactor.write(
        for
          _ <- repository.put(write, creator)
          stored <- repository.load(slug)
          found <- stored.toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(slug)))
        yield found
      )
    def patched(patched: Article.Patched, creator: Creator)(using
        Granted.ResearchWrite
    ): Either[Problems, Article] =
      transactor.write(
        for
          _ <- repository.patch(patched, creator)
          stored <- repository.load(patched.slug)
          found <- stored.toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(patched.slug)))
        yield found
      )
    def mentioning(slug: Slug): Either[Problems, Vector[Article]] = transactor.read(repository.mentioning(slug))
    def renamed(planned: Article.Rename.Planned, creator: Creator, follower: Article.Rename.Follower)(using
        Granted.ResearchWrite
    ): Either[Problems, Article.Rename.Done] =
      val rename = planned.rename
      transactor
        .write(
          repository
            .rename(planned, creator)
            .flatMap(_ => follower.followed(from = rename.from, to = rename.to))
        )
        .map(_ =>
          Article.Rename.Done(from = rename.from, to = rename.to, rewritten = planned.retexts.map(_.slug).sorted)
        )
    def deleted(slug: Slug)(using Granted.ResearchWrite): Either[Problems, Article] =
      transactor.write(repository.delete(slug))

  final class InMemory(state: SharedState[ResearchState], site: Option[Carried.Site] = None) extends ArticleService:
    private def recorded(before: ResearchState, after: ResearchState): ResearchState =
      site.fold(after)(after.recorded(before, _))
    def inventory: Either[Problems, ResearchInventory] = Right(ResearchInventory.of(state.get()))
    def load(slug: Slug): Either[Problems, Option[Article]] =
      Right(state.get().articles.get(slug))
    def canonical(slug: Slug): Either[Problems, Slug] =
      Right(state.get().canonical(slug))
    def slugs: Either[Problems, Vector[Slug]] =
      Right(state.get().articles.keys.toVector.sorted)
    def every: Either[Problems, Vector[Article]] =
      Right(state.get().articles.values.toVector.sortBy(_.slug))
    def refs(slugs: Set[Slug]): Either[Problems, Vector[Article.Ref]] = {
      val kept = state.get()
      Right(
        slugs.toVector.sorted.flatMap(slug => kept.articles.get(slug).map(a => Article.Ref(slug, a.title, a.summary)))
      )
    }
    def backlinks(target: Article.Target, kind: Article.Link.Kind): Either[Problems, Vector[Article.Backlink]] = {
      val kept = state.get()
      val found = kept.links
        .filter(link => link.target == target && link.kind == kind)
        .flatMap(link =>
          kept.articles
            .get(link.from)
            .filterNot(a => kind == Article.Link.Kind.Article && Article.Target.lift.carried(a.slug) == target)
        )
        .toVector
      val ordered = kind match
        case Article.Link.Kind.Article => found.sortBy(_.slug)
        case Article.Link.Kind.Source  =>
          found.sortBy(_.slug).sortBy(_.title)(using Article.Title.listed)
      Right(ordered.map(a => Article.Backlink(a.slug, a.title)))
    }
    def cites(slug: Slug): Either[Problems, Vector[Article.Target]] =
      Right(
        state
          .get()
          .links
          .collect { case Article.Link(`slug`, Article.Link.Kind.Source, target) => target }
          .toVector
          .sorted
      )
    def cited: Either[Problems, Vector[Citekey]] =
      Right(sourceTargets(state.get()).flatMap(_.target.citekey).distinct.sorted)
    def listed(query: Listing.Query): Either[Problems, Listing] = {
      val kept = state.get()
      val citing = sourceTargets(kept).groupMap(_.from)(_.target)
      val chosen = kept.articles.values.toVector
        .filter(article => query.selects(article, citing.getOrElse(article.slug, Vector.empty).flatMap(_.citekey)))
        .map(query.ranked)
        .sorted(using query.ordering)
      val page = query.page.of(chosen)
      Right(
        Listing(
          rows = page.items.map(ranked => Listing.Row.of(ranked.article)),
          total = page.total,
          kinds = Listing.Tally.of(chosen.map(_.article.kind))
        )
      )
    }
    private def sourceTargets(kept: ResearchState): Vector[Article.Link] =
      kept.links.toVector.filter(_.kind == Article.Link.Kind.Source)
    def critiques(slug: Slug): Either[Problems, Vector[Critique.Reason]] =
      Right(state.get().critiques.filter(_.slug == slug).sortBy(reason => (reason.src, reason.dst)))
    def known(slugs: Set[Slug], uids: Set[Id[Record]]): Either[Problems, Article.Known] =
      Right(
        state.get().known(slugs, uids)
      )
    def unread(read: Article.Read, page: Paging): Either[Problems, Paging.Paged[Article.Entry]] = {
      val found = state
        .get()
        .articles
        .values
        .filterNot(a => read.slugs.contains(a.slug) || read.uids.contains(a.uid))
        .toVector
        .sortBy(a => (Words.text(a.title), a.slug))
        .map(a => Article.Entry(a.slug, a.uid, a.title, a.period))
      Right(page.of(found))
    }
    def versions(slug: Slug, most: Article.Version.Most): Either[Problems, Vector[Article.Version.Saved]] =
      Right(state.get().history(slug, most))
    def version(slug: Slug, id: Article.Version.Id): Either[Problems, Option[Article.Version.Saved]] =
      Right(state.get().version(slug, id))
    def rewritten(rewrite: Article.Rewrite, creator: Creator)(using
        Granted.ResearchRepair
    ): Either[Problems, Article] =
      state.joined {
        @tailrec
        def attempt(): Either[Problems, Article] =
          val kept = state.get()
          kept.rewritten(rewrite, creator) match
            case Left(problems)            => Left(problems)
            case Right((written, article)) =>
              if state.compareAndSet(before = kept, after = recorded(before = kept, after = written)) then
                Right(article)
              else attempt()
        attempt()
      }
    def written(write: Article.Written, creator: Creator)(using Granted.ResearchWrite): Either[Problems, Article] =
      state.joined {
        @tailrec
        def attempt(): Article =
          val kept = state.get()
          val (written, article) = kept.written(write, creator)
          if state.compareAndSet(before = kept, after = recorded(before = kept, after = written)) then article
          else attempt()
        Right(attempt())
      }
    def patched(patched: Article.Patched, creator: Creator)(using
        Granted.ResearchWrite
    ): Either[Problems, Article] =
      state.joined {
        @tailrec
        def attempt(): Either[Problems, Article] =
          val kept = state.get()
          kept.patched(patched, creator) match
            case Left(problems)            => Left(problems)
            case Right((written, article)) =>
              if state.compareAndSet(before = kept, after = recorded(before = kept, after = written)) then
                Right(article)
              else attempt()
        attempt()
      }
    def mentioning(slug: Slug): Either[Problems, Vector[Article]] =
      Right(state.get().mentioning(slug))
    def renamed(planned: Article.Rename.Planned, creator: Creator, follower: Article.Rename.Follower)(using
        Granted.ResearchWrite
    ): Either[Problems, Article.Rename.Done] =
      state.joined {
        @tailrec
        def attempt(): Either[Problems, Article.Rename.Done] =
          val kept = state.get()
          kept.renamed(planned, creator) match
            case Left(problems)         => Left(problems)
            case Right((written, done)) =>
              if state.compareAndSet(before = kept, after = recorded(before = kept, after = written)) then
                given WriteTx = new WriteTx {}
                follower.followed(from = planned.rename.from, to = planned.rename.to).map(_ => done)
              else attempt()
        attempt()
      }
    def deleted(slug: Slug)(using Granted.ResearchWrite): Either[Problems, Article] =
      state.joined {
        @tailrec
        def attempt(): Either[Problems, Article] =
          val kept = state.get()
          kept.deleted(slug) match
            case Left(problems)         => Left(problems)
            case Right((written, gone)) =>
              if state.compareAndSet(before = kept, after = written) then Right(gone) else attempt()
        attempt()
      }
