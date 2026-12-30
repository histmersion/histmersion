package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.SourceService
import domain.research.articles.review.Ledger
import kernel.Newtype
import util.data.exchange.{Bundle, Carried}
import util.database.{SharedState, SharedTransactor}
import util.identity.Record
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

trait ArticleExchange:
  def snapshot: Either[Problems, ArticleExchange.Snapshot]
  def changed(since: Option[Bundle.Time]): Either[Problems, ArticleExchange.Snapshot]
  def stored(article: Article, expected: Option[Article.Time])(using Granted.ResearchWrite): Either[Problems, Unit]
  def retained(version: ArticleExchange.Version)(using Granted.ResearchWrite): Either[Problems, Unit]
  def aliased(alias: ArticleExchange.Alias)(using Granted.ResearchWrite): Either[Problems, Unit]
  def linked(slug: Slug, links: Set[Article.Link])(using Granted.ResearchWrite): Either[Problems, Unit]
  def imported(change: ArticleExchange.Import, creator: Creator)(using Granted.SettingsWrite): Either[Problems, Unit]

object ArticleExchange:
  enum Import:
    case Stored(article: Article, expected: Option[Article.Time])
    case Retained(version: Version)
    case Aliased(alias: Alias)
    case Linked(slug: Slug, links: Set[Article.Link])
    case Annotated(annotation: Annotation)
    case RemovedArticle(uid: Id[Record])
    case RemovedVersion(uid: Id[Record])

  final case class Reason(src: Citekey, dst: Citekey, text: Article.Rationale, by: Critique.Setter, at: Article.Time)
      derives CanEqual

  object Reason:
    def of(reason: Critique.Reason, at: Article.Time): Reason =
      Reason(src = reason.src, dst = reason.dst, reason.text, reason.by, at)

  final case class Review(
      ledger: Ledger,
      creator: Creator,
      created: Option[Article.Time],
      updated: Article.Time,
      document: Option[Review.Document]
  ) derives CanEqual

  object Review:
    type Document = Document.T
    object Document extends Newtype[String, Pure]

  final case class Annotation(
      article: Id[Record],
      filter: Option[Article.Filter],
      reasons: Map[Article.Target, Article.Rationale],
      critiques: Vector[Reason],
      review: Option[Review]
  ) derives CanEqual

  object Annotation:
    def of(article: Article, snapshot: Snapshot): Annotation =
      Annotation(article.uid, article.filter, article.reasons, snapshot.reasonsOf(article), snapshot.reviewOf(article))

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
  final case class Snapshot(
      articles: Vector[Article],
      versions: Vector[Version],
      aliases: Vector[Alias],
      reasons: Map[Slug, Vector[Reason]],
      reviews: Map[Slug, Review]
  ):
    def reasonsOf(article: Article): Vector[Reason] = reasons.getOrElse(article.slug, Vector.empty)
    def reviewOf(article: Article): Option[Review] = reviews.get(article.slug)
    def touched(article: Article): Bundle.Time =
      Bundle.Time.lift.carried(
        (Vector(article.updated) ++ reasonsOf(article).map(_.at) ++ reviewOf(article).map(_.updated)).max
      )

  object Snapshot:
    def changed(whole: Snapshot, since: Option[Bundle.Time]): Snapshot = Snapshot(
      whole.articles.filter(value => Bundle.Time.newer(value, whole.touched(value), since).nonEmpty),
      whole.versions.filter(value => Bundle.Time.newer(value, value.mark.updated, since).nonEmpty),
      whole.aliases.filter(value =>
        Bundle.Time.newer(value, Bundle.Time.lift.carried(value.createdAt), since).nonEmpty
      ),
      whole.reasons,
      whole.reviews
    )

  trait Repository:
    def snapshot(using ReadTx): Either[Problems, Snapshot]
    def changed(since: Option[Bundle.Time])(using ReadTx): Either[Problems, Snapshot]
    def store(article: Article, expected: Option[Article.Time])(using WriteTx): Either[Problems, Unit]
    def retain(version: Version)(using WriteTx): Either[Problems, Unit]
    def alias(alias: Alias)(using WriteTx): Either[Problems, Unit]
    def link(slug: Slug, links: Set[Article.Link])(using WriteTx): Either[Problems, Unit]
    def annotate(annotation: Annotation)(using WriteTx): Either[Problems, Unit]
    def removeArticle(uid: Id[Record])(using WriteTx): Either[Problems, Unit]
    def removeVersion(uid: Id[Record])(using WriteTx): Either[Problems, Unit]

  def apply(transactor: Transactor, repository: Repository): ArticleExchange = Implementation(transactor, repository)

  final private class Implementation(transactor: Transactor, repository: Repository) extends ArticleExchange:
    def snapshot: Either[Problems, Snapshot] = transactor.snapshot(repository.snapshot)
    def changed(since: Option[Bundle.Time]): Either[Problems, Snapshot] =
      transactor.snapshot(repository.changed(since))
    def stored(article: Article, expected: Option[Article.Time])(using Granted.ResearchWrite): Either[Problems, Unit] =
      transactor.write(repository.store(article, expected))
    def retained(version: Version)(using Granted.ResearchWrite): Either[Problems, Unit] =
      version.checked.flatMap(_ => transactor.write(repository.retain(version)))
    def aliased(alias: Alias)(using Granted.ResearchWrite): Either[Problems, Unit] =
      transactor.write(repository.alias(alias))
    def linked(slug: Slug, links: Set[Article.Link])(using Granted.ResearchWrite): Either[Problems, Unit] =
      transactor.write(repository.link(slug, links))

    def imported(change: Import, creator: Creator)(using Granted.SettingsWrite): Either[Problems, Unit] =
      val _ = creator
      transactor.write {
        change match
          case Import.Stored(article, expected) => repository.store(article, expected)
          case Import.Retained(version)         => version.checked.flatMap(_ => repository.retain(version))
          case Import.Aliased(alias)            => repository.alias(alias)
          case Import.Linked(slug, links)       => repository.link(slug, links)
          case Import.Annotated(annotation)     => repository.annotate(annotation)
          case Import.RemovedArticle(uid)       => repository.removeArticle(uid)
          case Import.RemovedVersion(uid)       => repository.removeVersion(uid)
      }

  final class InMemory(state: SharedState[ResearchState]) extends ArticleExchange:
    def changed(since: Option[Bundle.Time]): Either[Problems, Snapshot] = snapshot.map(Snapshot.changed(_, since))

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
            aliases.flatten,
            kept.critiques
              .flatMap(reason =>
                kept.articles.get(reason.slug).map(article => reason.slug -> Reason.of(reason, article.updated))
              )
              .groupMap(_._1)(_._2),
            kept.ledgers.flatMap((slug, ledger) =>
              kept.articles
                .get(slug)
                .map(article => slug -> Review(ledger, Creator.unrecorded, None, article.updated, None))
            )
          )
        )

    def stored(article: Article, expected: Option[Article.Time])(using Granted.ResearchWrite): Either[Problems, Unit] =
      store(article, expected)

    private def store(article: Article, expected: Option[Article.Time]): Either[Problems, Unit] =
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
              Article.Rename
                .of(from = existing.slug, to = article.slug)
                .map(rename =>
                  kept
                    .moved(rename, existing)
                    .modify(_.aliases)
                    .using(_.updated(existing.slug, article.slug))
                    .modify(_.aliasTimes)
                    .using(_.updated(existing.slug, article.updated))
                )
            )
          val carried = current.fold(article)(old =>
            article.modify(_.creator).setTo(old.creator).modify(_.created).setTo(old.created)
          )
          moved.map(value => state.set(value.modify(_.articles).using(_.updated(article.slug, carried))))
      }

    def retained(version: Version)(using Granted.ResearchWrite): Either[Problems, Unit] = retain(version)

    private def retain(version: Version): Either[Problems, Unit] = state.joined {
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

    def aliased(alias: Alias)(using Granted.ResearchWrite): Either[Problems, Unit] = aliasing(alias)

    private def aliasing(alias: Alias): Either[Problems, Unit] = state.joined {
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
          else if !kept.articles.contains(alias.alias) && kept.aliases.get(alias.alias).contains(article.slug) then
            state.set(kept.modify(_.aliasTimes).using(_.updated(alias.alias, alias.createdAt)))
          Right(())
    }

    def linked(slug: Slug, links: Set[Article.Link])(using Granted.ResearchWrite): Either[Problems, Unit] =
      link(slug, links)

    private def link(slug: Slug, links: Set[Article.Link]): Either[Problems, Unit] =
      state.joined {
        if !state.get().articles.contains(slug) then Left(NonEmptyVector.one(Article.Problem.Missing(slug)))
        else
          val _ = state.updateAndGet(_.modify(_.links).using(_.filterNot(_.from == slug) ++ links))
          Right(())
      }

    def imported(change: Import, creator: Creator)(using Granted.SettingsWrite): Either[Problems, Unit] =
      val _ = creator
      change match
        case Import.Stored(article, expected) => store(article, expected)
        case Import.Retained(version)         => retain(version)
        case Import.Aliased(alias)            => aliasing(alias)
        case Import.Linked(slug, links)       => link(slug, links)
        case Import.Annotated(annotation)     =>
          state.joined {
            val kept = state.get()
            kept.articles.values.find(_.uid == annotation.article) match
              case None          => Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
              case Some(article) =>
                state.set(
                  kept
                    .modify(_.articles)
                    .using(
                      _.updated(
                        article.slug,
                        article.modify(_.filter).setTo(annotation.filter).modify(_.reasons).setTo(annotation.reasons)
                      )
                    )
                    .modify(_.critiques)
                    .using(
                      _.filterNot(_.slug == article.slug) ++ annotation.critiques.map(reason =>
                        Critique.Reason(article.slug, src = reason.src, dst = reason.dst, reason.text, reason.by)
                      )
                    )
                    .modify(_.ledgers)
                    .using(ledgers =>
                      annotation.review.fold(ledgers - article.slug)(value =>
                        ledgers.updated(article.slug, value.ledger.modify(_.slug).setTo(article.slug))
                      )
                    )
                )
                Right(())
          }
        case Import.RemovedArticle(uid) =>
          state.joined {
            val kept = state.get()
            kept.articles.values.find(_.uid == uid) match
              case None          => Right(())
              case Some(article) =>
                kept.deleted(article.slug).map { (next, _) =>
                  state.set(
                    next
                      .modify(_.versionMarks)
                      .using(
                        _.filterNot((id, _) =>
                          kept.versions.exists(saved => saved.id == id && saved.version.slug == article.slug)
                        )
                      )
                      .modify(_.aliasTimes)
                      .using(_.filter((alias, _) => next.aliases.contains(alias)))
                  )
                }
          }
        case Import.RemovedVersion(uid) =>
          state.joined {
            val kept = state.get()
            val removed = kept.versionMarks.collect { case (id, mark) if mark.uid == uid => id }.toSet
            state.set(
              kept
                .modify(_.versions)
                .using(_.filterNot(saved => removed(saved.id)))
                .modify(_.versionMarks)
                .using(_ -- removed)
            )
            Right(())
          }
