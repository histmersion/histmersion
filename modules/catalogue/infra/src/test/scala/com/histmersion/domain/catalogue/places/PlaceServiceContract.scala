package com.histmersion.domain.catalogue.places

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.Year
import munit.FunSuite

abstract class PlaceServiceContract extends FunSuite:
  protected def withService[A](use: PlaceService => A): A

  protected val landId: Place.Id = Place.Id.lifted("zz_land")
  protected val hillId: Place.Id = Place.Id.lifted("zz_hill")
  protected val oldHillId: Place.Id = Place.Id.lifted("zz_old_hill")
  protected val noneId: Place.Id = Place.Id.lifted("zz_none")

  protected val landPeriod: Place.Period = Place.Period(start = Some(Year(-2000L)), end = Some(Year(-1000L)))
  protected val hillPeriod: Place.Period = Place.Period(start = Some(Year(-1650L)), end = Some(Year(-1180L)))

  protected def search(
      text: Option[String] = None,
      asOf: Option[Year] = None,
      limit: Option[Int] = None
  ): Place.Search =
    Place.Search(
      text = text.map(t => Place.Search.Text.lifted(t)),
      asOf = asOf,
      limit = limit.map(l => Place.Search.Limit.lifted(l))
    )

  private def ids(found: Either[Problems, Vector[Place.Hit]]): Either[Problems, Vector[Place.Id]] =
    found.map(_.map(_.summary.id))

  test("search lists the gazetteer by findings, then label; q narrows by name and label; asOf filters by period"):
    withService { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      assertEquals(ids(places.search(search())), Right(Vector(hillId, landId)))
      assertEquals(ids(places.search(search(text = Some("Zzhill")))), Right(Vector(hillId)))
      assertEquals(
        places
          .search(search(text = Some("Zzhill")))
          .map(_.headOption.flatMap(_.matchedName).map(Place.Hit.MatchedName.rawOf)),
        Right(Some("Zzhill"))
      )
      assertEquals(ids(places.search(search(text = Some("zz")))), Right(Vector.empty))
      assertEquals(ids(places.search(search(asOf = Some(Year(-1300L))))), Right(Vector(hillId, landId)))
      assertEquals(ids(places.search(search(asOf = Some(Year(-900L))))), Right(Vector.empty))
      assertEquals(ids(places.search(search(limit = Some(1)))), Right(Vector(hillId)))
      assertEquals(
        places.search(search(text = Some("Zzhill"), asOf = Some(Year(-900L)))).map(_.size),
        Right(0)
      )
    }

  test("get returns the entry with its hierarchy, footprints, links and alias resolution; unknown ids are Missing"):
    withService { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val entry = places.get(hillId, None)
      assertEquals(entry.map(_.place.id), Right(hillId))
      assertEquals(entry.map(_.parents.map(_.id)), Right(Vector(landId)))
      assertEquals(entry.map(_.children), Right(Vector.empty))
      assertEquals(
        entry.map(_.footprints.map(f => (f.id, f.role, f.period, f.certainty))),
        Right(
          Vector(
            (
              Place.Footprint.Id.lifted(101),
              Place.Footprint.Role.lifted("extent"),
              hillPeriod,
              Some(Place.Footprint.Certainty.lifted("approximate"))
            )
          )
        )
      )
      assertEquals(
        entry.map(_.links.map(l => (l.scheme, l.externalId))),
        Right(
          Vector(
            (
              Place.Link.Scheme.lifted("wikidata"),
              Place.Link.ExternalId.lifted("Q42")
            )
          )
        )
      )
      assertEquals(
        entry.map(_.types.map(t => (t.typeLabel, t.period, t.citekey))),
        Right(Vector((Place.Type.TypeLabel.lifted("settlement"), hillPeriod, None)))
      )
      assertEquals(
        entry.map(_.descriptions.map(d => (d.lang, d.text))),
        Right(Vector((Place.Name.Lang.lifted("en"), Place.Description.Text.lifted("A hilltop site"))))
      )
      assertEquals(entry.map(_.findings), Right(Place.Hit.Findings.lifted(1)))
      assertEquals(entry.map(_.timeBasis), Right(Place.Entry.TimeBasis.Dated))
      assertEquals(places.get(oldHillId, None).map(_.place.id), Right(hillId))
      assertEquals(
        places.get(noneId, None).left.toOption.map(_.toVector),
        Some(Vector(Place.Problem.Missing(noneId)))
      )
    }

  test("children, tree and footprints follow the relations and the asOf period"):
    withService { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      assertEquals(places.children(landId, None).map(_.map(_.id)), Right(Vector(hillId)))
      assertEquals(places.children(hillId, None).map(_.map(_.id)), Right(Vector.empty))
      assertEquals(
        places.tree(landId, None, Some(PlaceService.DepthLimit.lifted(2))).map(_.map(r => (r.id, r.depth))),
        Right(Vector((landId, Place.TreeRow.Depth.lifted(0)), (hillId, Place.TreeRow.Depth.lifted(1))))
      )
      assertEquals(places.footprints(hillId, None).map(_.size), Right(1))
      assertEquals(places.footprints(hillId, Some(Year(-1300L))).map(_.size), Right(1))
      assertEquals(places.footprints(hillId, Some(Year(-1000L))).map(_.size), Right(0))
    }

  test("names, overrides and geo read what was stored"):
    withService { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val names = places.manualNames(None)
      assertEquals(
        names.map(_.map(n => (n.placeId, n.name, n.lang))),
        Right(
          Vector(
            (
              hillId,
              Place.Name.Value.lifted("Zzhill Höyük"),
              Place.Name.Lang.lifted("tr")
            )
          )
        )
      )
      assertEquals(places.manualNames(Some(landId)).map(_.size), Right(0))
      val over = places.overrides(None)
      assertEquals(
        over.map(_.map(o => (o.placeId, o.periodSet, o.reason))),
        Right(
          Vector(
            (
              hillId,
              OverrideView.PeriodSet.lifted(raw = true),
              Some(Place.Override.Reason.lifted("a test override"))
            )
          )
        )
      )
      val geo = places.geo(
        Place.Geo(kind = Some(Place.Kind.lifted("site")), time = Place.Geo.Time.At(Year(-1300L)), limit = None)
      )
      assert(
        geo.map(PlaceService.GeoJson.rawOf).toOption.exists(_.contains("\"id\":\"zz_hill\"")),
        "geo carries the site"
      )
      val regions =
        places.geo(Place.Geo(kind = Some(Place.Kind.lifted("region")), time = Place.Geo.Time.Always, limit = None))
      assert(
        regions.map(PlaceService.GeoJson.rawOf).toOption.exists(_.contains("\"id\":\"zz_land\"")),
        "geo carries the region"
      )
      assertEquals(places.counts(hillId).map(_.findings), Right(Place.Hit.Findings.lifted(1)))
    }

  test("counts read the findings, sources and events placed at the place and below it"):
    withService { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      assertEquals(
        places
          .counts(hillId)
          .map(c =>
            (
              Place.Hit.Findings.rawOf(c.findings),
              Place.Entry.Counts.Sources.rawOf(c.sources),
              Place.Entry.Counts.Events.rawOf(c.events),
              Place.Entry.Counts.Articles.rawOf(c.articles)
            )
          ),
        Right((1, 1, 1, 0))
      )
    }

  test("geo honours the limit and the window's pick"):
    withService { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      def features(geo: Either[Problems, PlaceService.GeoJson]): Either[Problems, Int] =
        geo.map(text => PlaceService.GeoJson.rawOf(text).split("\"type\":\"Feature\",\"properties\"").length - 1)
      assertEquals(features(places.geo(Place.Geo(kind = None, time = Place.Geo.Time.Always, limit = None))), Right(2))
      assertEquals(
        features(
          places.geo(Place.Geo(kind = None, time = Place.Geo.Time.Always, limit = Some(Place.Geo.Limit.lifted(1))))
        ),
        Right(1)
      )
      val latest = Place.Geo.Time.Within(
        Year(-1700L),
        Year(-1100L),
        Place.Geo.Time.Latest.lifted(raw = true)
      )
      val earliest = Place.Geo.Time.Within(
        Year(-1700L),
        Year(-1100L),
        Place.Geo.Time.Latest.lifted(raw = false)
      )
      assert(
        places
          .geo(Place.Geo(kind = None, time = latest, limit = None))
          .map(PlaceService.GeoJson.rawOf)
          .toOption
          .exists(_.contains("\"id\":\"zz_hill\"")),
        "geo at the window's latest edge carries the site"
      )
      assert(
        places
          .geo(Place.Geo(kind = None, time = earliest, limit = None))
          .map(PlaceService.GeoJson.rawOf)
          .toOption
          .exists(_.contains("\"id\":\"zz_hill\"")),
        "geo at the window's earliest edge carries the site"
      )
    }
