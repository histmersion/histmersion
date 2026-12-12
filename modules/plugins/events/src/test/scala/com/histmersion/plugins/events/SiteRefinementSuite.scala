package com.histmersion
package plugins.events

import plugin.api.{Plugin, Registry, Settings, SiteTypeRefiner, WikidataId}
import plugin.testkit.PluginHarness
import util.plugins.PluginSet

import munit.FunSuite

final class SiteRefinementSuite extends FunSuite:
  private val kit = CatalogueKit(getClass.getClassLoader)
  private val sites: Vector[SiteTypeRefiner.Site] = Vector(
    SiteTypeRefiner.Site(WikidataId("Q1"), Some(WikidataId("Q515"))),
    SiteTypeRefiner.Site(WikidataId("Q2"), None),
    SiteTypeRefiner.Site(WikidataId("Q3"), None),
    SiteTypeRefiner.Site(WikidataId("Q4"), None)
  )

  test("recorded refinement uses its API pace, ranks types and bounds superclass walks"):
    assertEquals(
      kit.run(
        Plugin.Info.Id("events-wikidata"),
        kit.replay("site-types"),
        PluginHarness.Block("site-types.request-interval-ms = 0")
      ) { harness =>
        val results = harness.refineSites(Registry.Id("wikidata"), sites).toOption.get
        assertEquals(
          results,
          Vector(
            SiteTypeRefiner.Result(WikidataId("Q1"), Some(SiteTypeRefiner.Kind.Sanctuary)),
            SiteTypeRefiner.Result(WikidataId("Q2"), Some(SiteTypeRefiner.Kind.Sanctuary)),
            SiteTypeRefiner.Result(WikidataId("Q3"), None)
          )
        )
        assertEquals(harness.requests.size, 3)
      },
      Right(())
    )

  test("zero superclass depth uses the import class after own classes"):
    assertEquals(
      kit.run(
        Plugin.Info.Id("events-wikidata"),
        kit.replay("site-types"),
        PluginHarness.Block("site-types { superclass-depth = 0, request-interval-ms = 0 }")
      ) { harness =>
        val results = harness.refineSites(Registry.Id("wikidata"), sites).toOption.get
        assertEquals(results.headOption.map(_.kind), Some(Some(SiteTypeRefiner.Kind.Settlement)))
        assertEquals(harness.requests.size, 1)
      },
      Right(())
    )

  test("invalid refinement settings prevent registration before any HTTP"):
    Vector("site-types.batch = 0", "site-types.superclass-depth = 2147483648").foreach { setting =>
      assertEquals(
        kit.run(
          Plugin.Info.Id("events-wikidata"),
          block = PluginHarness.Block.lift.carried(Settings.Text.of(setting))
        ) { harness =>
          harness.status match
            case PluginSet.Status.Failed(_)                              => ()
            case PluginSet.Status.Registered | PluginSet.Status.Disabled => fail("invalid settings were admitted")
          assertEquals(harness.requests, Vector.empty)
        },
        Right(())
      )
    }
