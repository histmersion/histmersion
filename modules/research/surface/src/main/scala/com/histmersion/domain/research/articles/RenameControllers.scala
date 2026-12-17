package com.histmersion
package domain.research.articles

import api.research.articles.{Article as WireArticle, Slug as WireSlug}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import operations.registry.{Caller, RequestedCreator}

final class RenameControllers(writing: WritingService):
  def rename(asked: WireSlug, rename: WireArticle.Rename, caller: Caller)(using
      Granted.ResearchWrite
  ): Either[Problems, WireArticle.Renamed] =
    for
      creator <- RequestedCreator.of(caller)
      slug <- Slug.parsed(Slug.Asked.lift.carried(asked)).left.map(PutControllers.refused)
      to <- Slug.stated(Slug.Asked.lift.carried(rename.to)).left.map(PutControllers.refused)
      done <- writing.rename(slug = slug, to = to, creator)
    yield WireArticle.Renamed(
      entity = WireArticle.Renamed.Entity.Article,
      from = WireSlug.lift.carried(done.from),
      to = WireSlug.lift.carried(done.to),
      rewritten = done.rewritten.map(WireSlug.lift.carried(_))
    )
