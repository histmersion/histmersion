package com.histmersion
package config.research

import domain.library.search.Search
import domain.research.articles.Article
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class ResearchConfig(
    coverageSources: Search.Selection.Most,
    coverageReasonChars: Article.Rationale.Chars,
    articleVersions: Article.Version.Most,
    articleSummaryChars: Article.Summary.Chars
) derives ConfigReader

object ResearchConfig:
  final case class Block(limits: ResearchConfig) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, ResearchConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.limits)
