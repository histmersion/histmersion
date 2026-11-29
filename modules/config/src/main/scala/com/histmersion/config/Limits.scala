package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.Config)
final case class Limits(
    maxPage: Limits.MaxPage,
    search: Limits.Search,
    findings: Limits.Findings,
    snippetChars: Limits.SnippetChars,
    chunkChars: Limits.ChunkChars,
    reindexChars: Limits.ReindexChars,
    uploadBytes: Limits.UploadBytes,
    inlineBytes: Limits.InlineBytes,
    assetBytes: Limits.AssetBytes,
    fullTextChars: Limits.FullTextChars,
    coverageSources: Limits.CoverageSources,
    passages: PassageLimits
) derives ConfigReader:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def snippetWords: Limits.SnippetWords = Limits.SnippetWords(math.max(1, snippetChars.value / 6))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def page(limit: Option[PageSize], dflt: PageSize): PageSize =
    val cap = math.max(1, maxPage.value)
    PageSize.applyUnsafe(
      limit.map(_.value).filter(_ > 0).map(_.min(cap)).getOrElse(math.max(1, dflt.value).min(cap))
    )

object Limits:
  type SnippetWords = SnippetWords.T
  object SnippetWords extends Newtype[Int, Pure]

  type MaxPage = MaxPage.T
  object MaxPage extends Newtype[Int, Pure]
  type Search = Search.T
  object Search extends Newtype[Int, Pure]
  type Findings = Findings.T
  object Findings extends Newtype[Int, Pure]
  type SnippetChars = SnippetChars.T
  object SnippetChars extends Newtype[Int, Pure]
  type ChunkChars = ChunkChars.T
  object ChunkChars extends Newtype[Int, Pure]
  type ReindexChars = ReindexChars.T
  object ReindexChars extends Newtype[Long, Pure]
  type UploadBytes = UploadBytes.T
  object UploadBytes extends Newtype[Long, Pure]
  type InlineBytes = InlineBytes.T
  object InlineBytes extends Newtype[Long, Pure]
  type AssetBytes = AssetBytes.T
  object AssetBytes extends Newtype[Long, Pure]
  type FullTextChars = FullTextChars.T
  object FullTextChars extends Newtype[Int, Pure]
  type CoverageSources = CoverageSources.T
  object CoverageSources extends Newtype[Int, Pure]
