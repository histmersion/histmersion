package com.histmersion.config.library

import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.library.citations.Cited
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.search.{Histogram, Search}
import com.histmersion.domain.library.sources.{Body, Passages as Found}
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class LibraryConfig(
    passages: LibraryConfig.Passages,
    graph: LibraryConfig.Graph,
    fullTextChars: Body.Length,
    search: Paging.Size,
    maxPage: Paging.Size,
    snippetChars: Search.SnippetChars,
    findings: Search.Points
) derives ConfigReader:
  def searching: Search.Limits =
    Search.Limits(page = search, most = maxPage, snippet = snippetChars, points = findings)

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

  def settings(root: Config): Either[ConfigDecodingError, LibraryConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.limits)

  final case class Time(min: Year, max: Year, defaultFrom: Year, defaultTo: Year) derives ConfigReader

  final case class Ui(
      time: Time,
      maxBuckets: Histogram.Count,
      treeDepth: Histogram.Depth,
      treeSamples: Histogram.Samples
  ) derives ConfigReader

  final case class UiBlock(ui: Ui) derives ConfigReader

  final case class UiRoot(histmersion: UiBlock) derives ConfigReader

  def timeline(root: Config): Either[ConfigDecodingError, Histogram.Limits] =
    ConfigReader[UiRoot]
      .from(root.root)
      .map(_.histmersion.ui)
      .map(ui =>
        Histogram.Limits(
          window = Histogram.Window(
            earliest = ui.time.min,
            latest = ui.time.max,
            from = ui.time.defaultFrom,
            to = ui.time.defaultTo
          ),
          most = ui.maxBuckets,
          depth = ui.treeDepth,
          samples = ui.treeSamples
        )
      )
