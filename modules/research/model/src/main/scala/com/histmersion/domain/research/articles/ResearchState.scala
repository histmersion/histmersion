package com.histmersion
package domain.research.articles

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.research.articles.review.Ledger
import util.data.exchange.{Bundle, Carried}
import util.identity.Record
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import scala.annotation.tailrec

final case class ResearchState(
    articles: Map[Slug, Article],
    aliases: Map[Slug, Slug],
    links: Set[Article.Link],
    critiques: Vector[Critique.Reason],
    versions: Vector[Article.Version.Saved],
    issued: Option[Article.Version.Id],
    ledgers: Map[Slug, Ledger] = Map.empty,
    versionMarks: Map[Article.Version.Id, Carried.Mark] = Map.empty,
    aliasTimes: Map[Slug, Article.Time] = Map.empty
):
  def recorded(before: ResearchState, site: Carried.Site): ResearchState =
    val marks = versions.filterNot(saved => before.versions.exists(_.id == saved.id)).flatMap { saved =>
      Option.when(articles.contains(saved.version.slug))(
        saved.id -> Carried.Mark(
          site.ids.next[Record](),
          site.origin,
          Bundle.Time.lift.carried(saved.version.replaced),
          saved.version.creator
        )
      )
    }
    val added = aliases.keySet -- before.aliases.keySet
    this
      .modify(_.versionMarks)
      .using(_ ++ marks)
      .modify(_.aliasTimes)
      .using(times =>
        (times -- (before.aliases.keySet -- aliases.keySet)) ++
          added.toVector.map(_ -> Article.Time.of(site.clock))
      )

  def canonical(slug: Slug): Slug =
    if articles.contains(slug) then slug else aliases.getOrElse(slug, slug)

  def rewritten(rewrite: Article.Rewrite, creator: Creator): Either[Problems, (ResearchState, Article)] =
    articles
      .get(rewrite.slug)
      .toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(rewrite.slug)))
      .flatMap(article => Article.Rewrite.replaced(article, rewrite, creator))
      .map((written, version) =>
        (
          saved(Some(version))
            .modify(_.articles)
            .setTo(articles.updated(written.slug, written))
            .modify(_.links)
            .setTo(links.filterNot(_.from == written.slug) ++ rewrite.links),
          written
        )
      )

  def written(write: Article.Written, creator: Creator): (ResearchState, Article) =
    val (article, version) = write.over(articles.get(write.article.slug), creator)
    (
      saved(version)
        .modify(_.articles)
        .setTo(articles.updated(article.slug, article))
        .modify(_.links)
        .setTo(links.filterNot(_.from == article.slug) ++ write.links),
      article
    )

  private def saved(version: Option[Article.Version]): ResearchState =
    version.fold(this) { replaced =>
      val id = Article.Version.Id.after(issued)
      this
        .modify(_.versions)
        .setTo(versions :+ Article.Version.Saved(id = id, version = replaced))
        .modify(_.issued)
        .setTo(Some(id))
    }

  def patched(patched: Article.Patched, creator: Creator): Either[Problems, (ResearchState, Article)] =
    articles
      .get(patched.slug)
      .toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(patched.slug)))
      .flatMap(current =>
        Either.cond(
          current.updated == patched.expected,
          current,
          NonEmptyVector.one(Article.Problem.Stale(patched.slug, patched.expected))
        )
      )
      .map { current =>
        val (rewritten, article) = patched.written.fold((this, current))(written(_, creator))
        val noted = rewritten
          .modify(_.critiques)
          .setTo(Critique.changed(rewritten.critiques, patched.slug, patched.changes))
        (noted, article)
      }

  def mentioning(slug: Slug): Vector[Article] =
    articles.values.filter(Article.Rename.mentions(slug, _)).toVector.sortBy(_.slug)

  def renamed(
      planned: Article.Rename.Planned,
      creator: Creator
  ): Either[Problems, (ResearchState, Article.Rename.Done)] =
    val rename = planned.rename
    for
      article <- articles.get(rename.from).toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(rename.from)))
      _ <- Either.cond(!articles.contains(rename.to), (), NonEmptyVector.one(Article.Problem.Taken(rename.to)))
      _ <- aliases
        .get(rename.to)
        .filter(_ != rename.from)
        .fold[Either[Problems, Unit]](Right(()))(other =>
          Left(NonEmptyVector.one(Article.Problem.Aliased(slug = rename.to, other = other)))
        )
      _ <- Either.cond(
        mentioning(rename.from).map(_.slug).toSet == planned.mentioning,
        (),
        NonEmptyVector.one(Article.Problem.Stale(rename.from, planned.expected))
      )
      retexted <- moved(rename, article).retextedAll(planned.retexts.toList, creator)
    yield (
      retexted.modify(_.aliases).using(_.updated(rename.from, rename.to)),
      Article.Rename.Done(from = rename.from, to = rename.to, rewritten = planned.retexts.map(_.slug).sorted)
    )

  private[articles] def moved(rename: Article.Rename, article: Article): ResearchState =
    val (from, to) = (Article.Target.lift.carried(rename.from), Article.Target.lift.carried(rename.to))
    this
      .modify(_.articles)
      .setTo(articles.removed(rename.from).updated(rename.to, article.modify(_.slug).setTo(rename.to)))
      .modify(_.versions)
      .setTo(
        versions.map(saved =>
          if saved.version.slug == rename.from then saved.modify(_.version.slug).setTo(rename.to) else saved
        )
      )
      .modify(_.links)
      .setTo(
        links.map(link =>
          link
            .modify(_.from)
            .setTo(rename.after(link.from))
            .modify(_.target)
            .setTo(if link.kind == Article.Link.Kind.Article && link.target == from then to else link.target)
        )
      )
      .modify(_.critiques)
      .setTo(critiques.map(reason => reason.modify(_.slug).setTo(rename.after(reason.slug))))
      .modify(_.aliases)
      .setTo((aliases - rename.to).map((former, now) => former -> rename.after(now)))
      .modify(_.ledgers)
      .setTo(ledgers.map((slug, ledger) => rename.after(slug) -> ledger))

  def repointed(from: Citekey, to: Citekey): (ResearchState, Article.Rows) =
    val (source, target) = (Article.Target.lift.carried(from), Article.Target.lift.carried(to))
    val moving = links.filter(link => link.kind == Article.Link.Kind.Source && link.target == source)
    def kept(citekey: Citekey): Citekey = if citekey == from then to else citekey
    (
      this
        .modify(_.links)
        .setTo(links -- moving ++ moving.map(link => Article.Link(from = link.from, kind = link.kind, target = target)))
        .modify(_.critiques)
        .setTo(
          critiques.map(reason => reason.modify(_.src).setTo(kept(reason.src)).modify(_.dst).setTo(kept(reason.dst)))
        ),
      Article.Rows.of(moving.size)
    )

  def unsourced(citekey: Citekey): ResearchState =
    this.modify(_.critiques).setTo(critiques.filterNot(reason => reason.src == citekey || reason.dst == citekey))

  @tailrec
  final def reasoned(rest: List[Article.Reasoned]): Either[Problems, ResearchState] =
    rest match
      case Nil            => Right(this)
      case change :: tail =>
        articles.get(change.slug) match
          case Some(article) if article.updated == change.expected =>
            val written = article.modify(_.reasons).setTo(change.reasons).modify(_.updated).setTo(change.at)
            this.modify(_.articles).setTo(articles.updated(change.slug, written)).reasoned(tail)
          case Some(_) | None => Left(NonEmptyVector.one(Article.Problem.Stale(change.slug, change.expected)))

  @tailrec
  final private[articles] def retextedAll(
      rest: List[Article.Rename.Retext],
      creator: Creator
  ): Either[Problems, ResearchState] =
    rest match
      case Nil            => Right(this)
      case retext :: tail =>
        retexted(retext, creator) match
          case Left(problems) => Left(problems)
          case Right(next)    => next.retextedAll(tail, creator)

  private def retexted(retext: Article.Rename.Retext, creator: Creator): Either[Problems, ResearchState] =
    articles
      .get(retext.slug)
      .toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(retext.slug)))
      .flatMap(article => Article.Rename.Retext.applied(article, retext, creator))
      .map((written, version) =>
        saved(Some(version))
          .modify(_.articles)
          .setTo(articles.updated(written.slug, written))
          .modify(_.links)
          .setTo(links.filterNot(_.from == written.slug) ++ retext.links)
      )

  def deleted(slug: Slug): Either[Problems, (ResearchState, Article)] =
    articles
      .get(slug)
      .toRight[Problems](NonEmptyVector.one(Article.Problem.Missing(slug)))
      .map(article =>
        (
          this
            .modify(_.articles)
            .setTo(articles.removed(slug))
            .modify(_.versions)
            .setTo(versions.filterNot(_.version.slug == slug))
            .modify(_.links)
            .setTo(links.filterNot(_.from == slug))
            .modify(_.aliases)
            .setTo(aliases.filterNot((_, now) => now == slug))
            .modify(_.critiques)
            .setTo(critiques.filterNot(_.slug == slug))
            .modify(_.ledgers)
            .setTo(ledgers.removed(slug)),
          article
        )
      )

  def history(slug: Slug, most: Article.Version.Most): Vector[Article.Version.Saved] =
    most.first(versions.filter(_.version.slug == slug).sorted(using Article.Version.Saved.newestFirst))

  def version(slug: Slug, id: Article.Version.Id): Option[Article.Version.Saved] =
    versions.find(saved => saved.id == id && saved.version.slug == slug)

  def known(slugs: Set[Slug], uids: Set[Id[Record]]): Article.Known =
    val selected = slugs.map(canonical) ++ articles.values.filter(article => uids.contains(article.uid)).map(_.slug)
    Article.Known(
      articles = articles.values
        .filter(article => selected.contains(article.slug))
        .toVector
        .sortBy(_.slug)
        .map(article => Article.Identity(article.slug, article.uid, article.title)),
      aliases = aliases.filter((former, _) => slugs.contains(former))
    )

object ResearchState:
  def empty: ResearchState =
    ResearchState(
      articles = Map.empty,
      aliases = Map.empty,
      links = Set.empty,
      critiques = Vector.empty,
      versions = Vector.empty,
      issued = None
    )
