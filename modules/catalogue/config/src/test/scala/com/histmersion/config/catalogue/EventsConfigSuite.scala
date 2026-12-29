package com.histmersion
package config.catalogue

import util.http.Url

import hearth.kindlings.sconfigderivation.ConfigDecodingError
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class EventsConfigSuite extends FunSuite:
  private def read(events: String): Either[ConfigDecodingError, EventsConfig] =
    EventsConfig.settings(ConfigFactory.parseString(s"histmersion { events { $events } }"))

  private def bundled: Either[ConfigDecodingError, EventsConfig] =
    read(
      """    timeout-seconds = 90
    min-year = -12000
    max-year = 499
    region = "-180,-90,180,90"
    merge-km = 60
    merge-years = 30
    default-limit = 100000
    corrections-limit = 50
    full-set-max = 500
    citing-articles = 10
    rederive-batch = 500
    gvp {
      url = "https://webservices.volcano.si.edu/geoserver/GVP-VOTW/ows"
      window-years = 1000
      page-size = 5000
      request-interval-ms = 1000
      region-min-vei = 0
      outside-min-vei = 4
      floor-year = -9700
    }
    noaa {
      url = "https://www.ngdc.noaa.gov/hazel/hazard-service/api/v1"
      page-size = 200
      request-interval-ms = 1000
      datasets = "earthquakes,volcanoes,tsunamis"
      region-min-magnitude = 0
      outside-min-magnitude = 6.5
    }
    wikidata {
      sparql-url = "https://query.wikidata.org/sparql"
      api-url = "https://www.wikidata.org/w/api.php"
      request-interval-ms = 60000
      api-interval-ms = 1000
      classes = "Q1261499:naval_battle,Q188055:siege,Q178561:battle,Q124734:revolt,Q131569:treaty,Q198:war,Q7692360:eruption,Q7944:earthquake,Q8070:tsunami,Q8068:flood,Q43059:drought,Q168247:famine,Q44512:epidemic"
      languages = "en,de,fr,it,es,pl,el,la,tr,ru,pt,ar,fa,hi,zh,ja,ko,mul"
      batch = 50
    }
    links {
      km = 150
      years = 100
      name-weight = 1.0
      finding-weight = 0.6
      min-score = 0.3
      min-name-chars = 5
      max-candidates = 12
      sources-per-name = 50
      near-findings = 12
      batch = 100
    }
    leads {
      km = 300
      years = 100
      article-km = 300
      large-vei = 5
      large-magnitude = 7.0
      article-limit = 15
    }
    site-types {
      batch = 50
      superclass-depth = 2
    }
    catalogues = [
      { id = "gvp", title = "Smithsonian Global Volcanism Program",
        licence = "Smithsonian Terms of Use (non-commercial use with attribution)",
        citation = "Global Volcanism Program, Volcanoes of the World (v. 5.x), Smithsonian Institution, compiled by Venzke, E. https://doi.org/10.5479/si.GVP.VOTW5-2024.5.2",
        home = "https://volcano.si.edu" },
      { id = "noaa", title = "NOAA NCEI Natural Hazards", licence = "public-domain",
        citation = "National Geophysical Data Center / World Data Service: NCEI/WDS Global Significant Earthquake, Tsunami and Volcano Databases. NOAA National Centers for Environmental Information. https://doi.org/10.7289/V5TD9V7K",
        home = "https://www.ngdc.noaa.gov/hazard/" },
      { id = "wikidata", title = "Wikidata", licence = "CC0-1.0",
        citation = "Wikidata (CC0), https://www.wikidata.org", home = "https://www.wikidata.org" }
    ]""".stripMargin
    )

  test(
    "the events block of the bundled reference.conf reads: every key of histmersion.events.* and the three catalogues"
  ):
    val config = bundled.fold(error => fail(error.getMessage), identity)
    assertEquals(config.timeoutSeconds, EventsConfig.TimeoutSeconds(90))
    assertEquals(config.minYear, EventsConfig.MinYear(-12000L))
    assertEquals(config.maxYear, EventsConfig.MaxYear(499L))
    assertEquals(config.region, EventsConfig.Region("-180,-90,180,90"))
    assertEquals(config.mergeKm, EventsConfig.MergeKm(60.0))
    assertEquals(config.mergeYears, EventsConfig.MergeYears(30L))
    assertEquals(config.defaultLimit, EventsConfig.DefaultLimit(100000))
    assertEquals(config.correctionsLimit, EventsConfig.CorrectionsLimit(50))
    assertEquals(config.fullSetMax, EventsConfig.FullSetMax(500))
    assertEquals(config.citingArticles, EventsConfig.CitingArticles(10))
    assertEquals(config.rederiveBatch, EventsConfig.RederiveBatch(500))
    assertEquals(config.gvp.url, Url("https://webservices.volcano.si.edu/geoserver/GVP-VOTW/ows"))
    assertEquals(config.gvp.windowYears, EventsConfig.Gvp.WindowYears(1000))
    assertEquals(config.gvp.pageSize, EventsConfig.Gvp.PageSize(5000))
    assertEquals(config.gvp.requestIntervalMs, EventsConfig.Gvp.RequestIntervalMs(1000))
    assertEquals(config.gvp.regionMinVei, EventsConfig.Gvp.RegionMinVei(0))
    assertEquals(config.gvp.outsideMinVei, EventsConfig.Gvp.OutsideMinVei(4))
    assertEquals(config.gvp.floorYear, EventsConfig.Gvp.FloorYear(-9700L))
    assertEquals(config.noaa.url, Url("https://www.ngdc.noaa.gov/hazel/hazard-service/api/v1"))
    assertEquals(config.noaa.datasets, EventsConfig.Noaa.Datasets("earthquakes,volcanoes,tsunamis"))
    assertEquals(config.noaa.outsideMinMagnitude, EventsConfig.Noaa.OutsideMinMagnitude(6.5))
    assertEquals(config.wikidata.sparqlUrl, Url("https://query.wikidata.org/sparql"))
    assertEquals(config.wikidata.apiUrl, Url("https://www.wikidata.org/w/api.php"))
    assertEquals(config.wikidata.requestIntervalMs, EventsConfig.Wikidata.RequestIntervalMs(60000))
    assertEquals(
      config.wikidata.languages,
      EventsConfig.Wikidata.Languages("en,de,fr,it,es,pl,el,la,tr,ru,pt,ar,fa,hi,zh,ja,ko,mul")
    )
    assertEquals(config.links.km, EventsConfig.Links.Km(150.0))
    assertEquals(config.links.years, EventsConfig.Links.Years(100L))
    assertEquals(config.links.nearFindings, EventsConfig.Links.NearFindings(12))
    assertEquals(config.links.maxCandidates, EventsConfig.Links.MaxCandidates(12))
    assertEquals(config.leads.km, EventsConfig.Leads.Km(300.0))
    assertEquals(config.leads.years, EventsConfig.Leads.Years(100L))
    assertEquals(config.leads.articleLimit, EventsConfig.Leads.ArticleLimit(15))
    assertEquals(config.siteTypes.batch, EventsConfig.SiteTypes.Batch(50))
    assertEquals(config.siteTypes.superclassDepth, EventsConfig.SiteTypes.SuperclassDepth(2))
    assertEquals(
      config.catalogues.map(c => (c.id, c.title, c.home)),
      Vector(
        (
          EventsConfig.Catalogue.Id("gvp"),
          EventsConfig.Catalogue.Title("Smithsonian Global Volcanism Program"),
          Url("https://volcano.si.edu")
        ),
        (
          EventsConfig.Catalogue.Id("noaa"),
          EventsConfig.Catalogue.Title("NOAA NCEI Natural Hazards"),
          Url("https://www.ngdc.noaa.gov/hazard/")
        ),
        (
          EventsConfig.Catalogue.Id("wikidata"),
          EventsConfig.Catalogue.Title("Wikidata"),
          Url("https://www.wikidata.org")
        )
      )
    )
    assert(
      config.catalogues.forall(c =>
        c.licence != EventsConfig.Catalogue.Licence("") && c.citation != EventsConfig.Catalogue.Citation("")
      )
    )

  test("a minimal block reads with only the required keys overridden"):
    val config = read(
      """timeout-seconds = 90, min-year = -12000, max-year = 499, region = "-180,-90,180,90",
        |merge-km = 60, merge-years = 30, default-limit = 100000, corrections-limit = 50, full-set-max = 500, citing-articles = 10,
        |rederive-batch = 500,
        |gvp { url = "https://example.test/gvp", window-years = 1000, page-size = 5000, request-interval-ms = 1000, region-min-vei = 0, outside-min-vei = 4, floor-year = -9700 },
        |noaa { url = "https://example.test/noaa", page-size = 200, request-interval-ms = 1000, datasets = "earthquakes", region-min-magnitude = 0, outside-min-magnitude = 6.5 },
        |wikidata { sparql-url = "https://example.test/sparql", api-url = "https://example.test/api", request-interval-ms = 60000, api-interval-ms = 1000, classes = "", languages = "en", batch = 50 },
        |links { km = 150, years = 100, name-weight = 1.0, finding-weight = 0.6, min-score = 0.3, min-name-chars = 5, max-candidates = 12, sources-per-name = 50, near-findings = 12, batch = 100 },
        |leads { km = 300, years = 100, article-km = 300, large-vei = 5, large-magnitude = 7.0, article-limit = 15 },
        |site-types { batch = 50, superclass-depth = 2 },
        |catalogues = [{ id = "gvp", title = "GVP", licence = "terms", citation = "cite", home = "https://example.test" }]""".stripMargin
    ).fold(error => fail(error.getMessage), identity)
    assertEquals(config.catalogues.map(_.id), Vector(EventsConfig.Catalogue.Id("gvp")))
