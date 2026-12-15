package com.histmersion
package domain.research.articles

import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.SourceService
import util.data.exchange.{Bundle, Carried}
import util.database.{SharedState, SharedTransactor}
import util.identity.Record
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import scala.annotation.tailrec

trait ArticleExchange:
  def snapshot: Either[Problems, ArticleExchange.Snapshot]
  def stored(article: Article, expected: Option[Article.Time])(using Granted.ResearchWrite): Either[Problems, Unit]
  def retained(version: ArticleExchange.Version)(using Granted.ResearchWrite): Either[Problems, Unit]
  def aliased(alias: ArticleExchange.Alias)(using Granted.ResearchWrite): Either[Problems, Unit]
  def linked(slug: Slug, links: Set[Article.Link])(using Granted.ResearchWrite): Either[Problems, Unit]

object ArticleExchange:
  final case class Derivation(articles: ArticleExchange, sources: SourceService, transaction: SharedTransactor):
    def rebuilt(using Granted.ResearchWrite): Either[Problems, Unit] = transaction.atomically {
      for
        snapshot <- articles.snapshot
        known <- sources.known(snapshot.articles.flatMap(_.body.targets.flatMap(_.citekey)).toSet, Set.empty)
        canonical = known.renamed ++ known.sources.map(source => source.citekey -> source.citekey)
        _ <- relinked(snapshot.articles.toList, canonical)
      yield ()
    }

    @tailrec private def relinked(rest: List[Article], canonical: Map[Citekey, Citekey])(using
        Granted.ResearchWrite
    ): Either[Problems, Unit] =
      rest match
        case Nil             => Right(())
        case article :: tail =>
          articles.linked(article.slug, Article.Link.of(article.slug, article.body, canonical)) match
            case Left(problems) => Left(problems)
            case Right(())      => relinked(tail, canonical)

  final case class Version(mark: Carried.Mark, articleUid: Id[Record], saved: Article.Version.Saved):
    def checked: Either[Problems, Unit] = Either.cond(
      mark.updated == Bundle.Time.lift.carried(saved.version.replaced) && mark.creator == saved.version.creator,
      (),
      NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot)
    )
  final case class Alias(alias: Slug, articleUid: Id[Record], createdAt: Article.Time)
  final case class Snapshot(articles: Vector[Article], versions: Vector[Version], aliases: Vector[Alias])

  trait Repository:
    def snapshot(using ReadTx): Either[Problems, Snapshot]
    def store(article: Article, expected: Option[Article.Time])(using WriteTx): Either[Problems, Unit]
    def retain(version: Version)(using WriteTx): Either[Problems, Unit]
    def alias(alias: Alias)(using WriteTx): Either[Problems, Unit]
    def link(slug: Slug, links: Set[Article.Link])(using WriteTx): Either[Problems, Unit]

  def apply(transactor: Transactor, repository: Repository): ArticleExchange = Implementation(transactor, repository)

  final private class Implementation(transactor: Transactor, repository: Repository) extends ArticleExchange:
    def snapshot: Either[Problems, Snapshot] = transactor.snapshot(repository.snapshot)
    def stored(article: Article, expected: Option[Article.Time])(using Granted.ResearchWrite): Either[Problems, Unit] =
      transactor.write(repository.store(article, expected))
    def retained(version: Version)(using Granted.ResearchWrite): Either[Problems, Unit] =
      version.checked.flatMap(_ => transactor.write(repository.retain(version)))
    def aliased(alias: Alias)(using Granted.ResearchWrite): Either[Problems, Unit] =
      transactor.write(repository.alias(alias))
    def linked(slug: Slug, links: Set[Article.Link])(using Granted.ResearchWrite): Either[Problems, Unit] =
      transactor.write(repository.link(slug, links))

  final class InMemory(state: SharedState[ResearchState]) extends ArticleExchange:
    def snapshot: Either[Problems, Snapshot] =
      val kept = state.get()
      val versions = kept.versions.map(saved =>
        for
          mark <- kept.versionMarks.get(saved.id)
          article <- kept.articles.get(saved.version.slug)
        yield Version(mark, article.uid, saved)
      )
      val aliases = kept.aliases.toVector
        .sortBy(_._1)
        .map((alias, slug) =>
          for
            at <- kept.aliasTimes.get(alias)
            article <- kept.articles.get(slug)
          yield Alias(alias, article.uid, at)
        )
      if versions.exists(_.isEmpty) || aliases.exists(_.isEmpty) then
        Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
      else
        Right(
          Snapshot(
            kept.articles.values.toVector.sortWith((one, other) => one.uid.precedes(other.uid)),
            versions.flatten.sortWith((one, other) => one.mark.uid.precedes(other.mark.uid)),
            aliases.flatten
          )
        )

    def stored(article: Article, expected: Option[Article.Time])(using Granted.ResearchWrite): Either[Problems, Unit] =
      state.joined {
        val kept = state.get()
        val current = kept.articles.values.find(_.uid == article.uid)
        if current.map(_.updated) != expected then Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
        else if kept.articles.get(article.slug).exists(_.uid != article.uid) then
          Left(NonEmptyVector.one(Article.Problem.Taken(article.slug)))
        else
          val moved = current
            .filter(_.slug != article.slug)
            .fold[Either[Problems, ResearchState]](Right(kept))(existing =>
              Article.Rename.of(from = existing.slug, to = article.slug).map(kept.moved(_, existing))
            )
          val carried = current.fold(article)(old =>
            article.modify(_.creator).setTo(old.creator).modify(_.created).setTo(old.created)
          )
          moved.map(value => state.set(value.modify(_.articles).using(_.updated(article.slug, carried))))
      }

    def retained(version: Version)(using Granted.ResearchWrite): Either[Problems, Unit] = state.joined {
      version.checked.flatMap { _ =>
        val kept = state.get()
        kept.articles.values.find(_.uid == version.articleUid) match
          case None          => Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
          case Some(article) =>
            val existing = kept.versionMarks.find((_, mark) => mark.uid == version.mark.uid).map(_._1)
            val id = existing.getOrElse(Article.Version.Id.after(kept.issued))
            val creator = kept.versions.find(_.id == id).fold(version.saved.version.creator)(_.version.creator)
            val saved = version.saved
              .modify(_.id)
              .setTo(id)
              .modify(_.version.slug)
              .setTo(article.slug)
              .modify(_.version.creator)
              .setTo(creator)
            state.set(
              kept
                .modify(_.versions)
                .using(_.filterNot(_.id == id) :+ saved)
                .modify(_.versionMarks)
                .using(_.updated(id, version.mark.modify(_.creator).setTo(creator)))
                .modify(_.issued)
                .setTo((kept.issued.toVector :+ id).maxOption)
            )
            Right(())
      }
    }

    def aliased(alias: Alias)(using Granted.ResearchWrite): Either[Problems, Unit] = state.joined {
      val kept = state.get()
      kept.articles.values.find(_.uid == alias.articleUid) match
        case None          => Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
        case Some(article) =>
          if !kept.articles.contains(alias.alias) && !kept.aliases.contains(alias.alias) then
            state.set(
              kept
                .modify(_.aliases)
                .using(_.updated(alias.alias, article.slug))
                .modify(_.aliasTimes)
                .using(_.updated(alias.alias, alias.createdAt))
            )
          Right(())
    }

    def linked(slug: Slug, links: Set[Article.Link])(using Granted.ResearchWrite): Either[Problems, Unit] =
      state.joined {
        if !state.get().articles.contains(slug) then Left(NonEmptyVector.one(Article.Problem.Missing(slug)))
        else
          val _ = state.updateAndGet(_.modify(_.links).using(_.filterNot(_.from == slug) ++ links))
          Right(())
      }
