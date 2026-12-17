package com.histmersion
package domain.research.data

import api.research.articles.Slug as WireSlug
import domain.kernel.problem.Problems
import domain.research.articles.{Article, ArticleService, ExportControllers}
import util.data.mirror.{Export, Mirror}

final class NoteMirror(articles: ArticleService, renderer: ExportControllers) extends Mirror.Notes:
  def name: Export.Name = ResearchProtocol.notes.name

  def listed: Either[Problems, Vector[Export.Listed]] =
    articles.slugs.flatMap(
      _.foldLeft[Either[Problems, Vector[Export.Listed]]](Right(Vector.empty)) { (before, slug) =>
        for
          done <- before
          stored <- articles.load(slug)
        yield done ++ stored.map(article =>
          Export.Listed(
            Export.Record.lift.carried(article.slug),
            Some(Export.Directory.lift.carried(Article.Kind.word(article.kind)))
          )
        )
      }
    )

  def retired: Either[Problems, Vector[Export.Record]] = Right(Vector.empty)

  def note(record: Export.Record): Either[Problems, Mirror.Text] =
    renderer.exported(WireSlug.lift.carried(record)).map(Mirror.Text.lift.carried(_))
