package com.histmersion.config.library

import com.histmersion.domain.library.checks.Check
import com.histmersion.domain.library.citations.Cited
import com.histmersion.domain.library.sources.{Body, Passages as Found, Source}
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class LibraryConfig(
    passages: LibraryConfig.Passages,
    graph: LibraryConfig.Graph,
    fullTextChars: Body.Length,
    chunkChars: Body.Length,
    reindexChars: Check.Budget
) derives ConfigReader:
  def limits: Found.Limits =
    Found.Limits(
      shown = passages.limit,
      maxShown = passages.maxLimit,
      context = passages.context,
      maxContext = passages.maxContext,
      maxMatches = passages.maxMatches,
      time = passages.regexTimeoutMs
    )

object LibraryConfig:
  final case class Passages(
      limit: Found.Count,
      maxLimit: Found.Count,
      context: Body.Length,
      maxContext: Body.Length,
      maxMatches: Found.Count,
      regexTimeoutMs: Found.Millis
  ) derives ConfigReader

  final case class Graph(depth: Cited.Graph.Depth, maxDepth: Cited.Graph.Depth) derives ConfigReader

  final case class Block(limits: LibraryConfig) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  final case class Pages(doiResolver: Source.Doi.Resolver) derives ConfigReader

  final case class Shown(ui: Pages) derives ConfigReader

  final case class Page(histmersion: Shown) derives ConfigReader

  final case class Lint(suggestions: Check.Suggestions) derives ConfigReader

  final case class Checked(lint: Lint) derives ConfigReader

  final case class Checks(histmersion: Checked) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, LibraryConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.limits)

  def checks(root: Config): Either[ConfigDecodingError, Lint] =
    ConfigReader[Checks].from(root.root).map(_.histmersion.lint)

  def pages(root: Config): Either[ConfigDecodingError, Pages] =
    ConfigReader[Page].from(root.root).map(_.histmersion.ui)
