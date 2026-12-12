package com.histmersion.config.library

import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.acquisition.{Scholarly, Work}
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class DiscoveryConfigSuite extends FunSuite:
  private def root(extra: String) = ConfigFactory
    .parseString(extra)
    .withFallback(ConfigFactory.parseString("""histmersion {
      limits.max-page = 500
      acquire {
        contact-email = ""
        openalex.url = "https://api.openalex.org"
        crossref.url = "https://api.crossref.org"
        unpaywall.url = "https://api.unpaywall.org/v2"
        semantic-scholar { url = "https://api.semanticscholar.org/graph/v1", api-key = "" }
        wikipedia.url = "https://en.wikipedia.org/w/api.php"
        retraction-watch.csv-url = "https://example.org/retraction_watch.csv"
        defaults {
          search-limit = 25
          min-year = 1900
          followups-limit = 100
          archive-rows = 8
          well-cited-at = 50
          low-cited-at = 3
          stale-before = 2018
          title-match-at = 0.6
        }
      }
    }"""))
    .resolve()

  test("discovery reads its defaults and the upstreams their addresses; a blank contact is none"):
    val discovery = DiscoveryConfig.settings(root(""))
    assertEquals(discovery.map(_.since), Right(Year(1900L)))
    assertEquals(discovery.map(_.searchLimit), Right(Scholarly.Limit(25)))
    assertEquals(discovery.map(_.assessment.wellCited), Right(Work.Count(50)))
    val upstreams = DiscoveryConfig.scholarly(root(""))
    assertEquals(upstreams.map(_.openalex), Right(Scholarly.Address("https://api.openalex.org")))
    assertEquals(upstreams.map(_.contact), Right(None))
    assertEquals(
      DiscoveryConfig.scholarly(root("""histmersion.acquire.contact-email = "oracle@example.org"""")).map(_.contact),
      Right(Some(Scholarly.Contact("oracle@example.org")))
    )

  test("a search limit below one is refused"):
    assert(DiscoveryConfig.settings(root("histmersion.acquire.defaults.search-limit = 0")).isLeft)
