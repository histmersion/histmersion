package com.histmersion
package domain.research.articles

import api.research.articles.{Article as WireArticle, Slug as WireSlug}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems

final class DeleteControllers(writing: WritingService):
  def delete(asked: WireSlug)(using Granted.ResearchWrite): Either[Problems, WireArticle.Deleted] =
    for
      slug <- Slug.parsed(Slug.Asked.lift.carried(asked)).left.map(PutControllers.refused)
      gone <- writing.delete(slug)
    yield WireArticle.Deleted(slug = WireSlug.lift.carried(gone), deleted = WireArticle.Deleted.Done(literal = true))
