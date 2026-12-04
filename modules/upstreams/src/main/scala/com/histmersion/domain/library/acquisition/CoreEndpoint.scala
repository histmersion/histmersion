package com.histmersion
package domain.library.acquisition
import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final case class CoreEndpoint(
    url: CoreEndpoint.Url,
    apiKey: CoreEndpoint.ApiKey,
    apiDownloads: CoreEndpoint.ApiDownloads = CoreEndpoint.ApiDownloads(2)
) derives ConfigReader:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def key: Option[CoreEndpoint.ApiKey] =
    (Option(apiKey).map((_).value.trim).filter(_.nonEmpty)).map(refactorValue => CoreEndpoint.ApiKey(refactorValue))

object CoreEndpoint:

  type Url = Url.T
  @tolerated(LintRule.Derives, "pending G18 (derives instead of hand-written givens)")
  object Url extends Newtype[String, Pure]:
    given ConfigReader[Url] = summon[ConfigReader[String]].emap(Url.either)
  type ApiKey = ApiKey.T
  @tolerated(LintRule.Derives, "pending G18 (derives instead of hand-written givens)")
  object ApiKey extends Newtype[String, Pure]:
    given ConfigReader[ApiKey] = summon[ConfigReader[String]].emap(ApiKey.either)
  type ApiDownloads = ApiDownloads.T
  object ApiDownloads extends Newtype[Int, Pure]:
    extension (n: ApiDownloads) def atMost: Int = math.max(0, n.value)
