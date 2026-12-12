package com.histmersion.domain.research.articles

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.identity.Record
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.optics.syntax.*

final case class ResearchState(
    articles: Map[Slug, Article],
    aliases: Map[Slug, Slug],
    links: Set[Article.Link],
    critiques: Vector[Critique.Reason],
    versions: Vector[Article.Version.Saved],
    issued: Option[Article.Version.Id]
):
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
