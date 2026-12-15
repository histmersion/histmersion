package com.histmersion
package domain.research.articles

import domain.kernel.entity.Id
import util.data.exchange.Bundle
import util.identity.Record

final case class ArticlePlan(
    local: ArticlePlan.Text,
    incoming: ArticlePlan.Text,
    retained: Vector[ArticlePlan.Version],
    offered: Set[Bundle.Digest]
):
  def outcome: ArticlePlan.Outcome =
    import ArticlePlan.Outcome
    if local.digest == incoming.digest then Outcome.Same
    else if retained.exists(_.text.digest == incoming.digest) then Outcome.Keep
    else if offered.contains(local.digest) then Outcome.Forward
    else
      retained
        .filter(version => offered.contains(version.text.digest))
        .sortWith((one, other) =>
          if one.at == other.at then other.uid.precedes(one.uid)
          else summon[Ordering[Article.Time]].gt(one.at, other.at)
        )
        .headOption match
        case None          => Outcome.NoBase
        case Some(version) =>
          val result = TextMerge(base = version.text.body, left = local.body, right = incoming.body).result
          result.body match
            case Some(body) => Outcome.Merged(body, version.text.digest)
            case None       => Outcome.Conflict(version.text.digest, result)

object ArticlePlan:
  final case class Text(body: Article.Body, digest: Bundle.Digest)
  final case class Version(uid: Id[Record], at: Article.Time, text: Text)

  enum Outcome derives CanEqual:
    case Same, Keep, Forward, NoBase
    case Merged(body: Article.Body, base: Bundle.Digest)
    case Conflict(base: Bundle.Digest, result: TextMerge.Result)
