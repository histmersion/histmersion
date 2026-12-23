package com.histmersion
package domain.catalogue.places

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import util.data.diagnostics.Figure

import munit.FunSuite

abstract class PlaceServiceContract extends FunSuite:
  protected def withService[A](use: PlaceService => A, referrers: Referrers = Referrers.none): A
  protected def withSourceReferrer[A](use: PlaceService => A): A
  protected def withPlaces[A](extra: Vector[Place])(use: PlaceService => A): A

  private def referred(problems: Problems): Option[(Place.Id, Place.Label, Set[(String, Int)])] =
    problems.toVector.collectFirst { case r: Place.Problem.Referred =>
      (
        r.id,
        r.label,
        r.refs
          .map(x => (Place.Problem.Reference.What.rawOf(x.what), Place.Problem.Reference.Count.rawOf(x.count)))
          .toSet
      )
    }

  protected val landId: Place.Id = Place.Id.lifted("zz_land")
  protected val hillId: Place.Id = Place.Id.lifted("zz_hill")
  protected val oldHillId: Place.Id = Place.Id.lifted("zz_old_hill")
  protected val noneId: Place.Id = Place.Id.lifted("zz_none")
  protected val dupId: Place.Id = Place.Id.lifted("zz_dup")
  protected val goneId: Place.Id = Place.Id.lifted("zz_gone")
  protected val takenId: Place.Id = Place.Id.lifted("zz_taken")
  protected val campId: Place.Id = Place.Id.lifted("zz_camp")

  private val web: Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))
  private val reason: Place.Override.Reason = Place.Override.Reason.lifted("a test reason")

  protected val landPeriod: Place.Period = Place.Period(start = Some(Year(-2000L)), end = Some(Year(-1000L)))
  protected val hillPeriod: Place.Period = Place.Period(start = Some(Year(-1650L)), end = Some(Year(-1180L)))

  test("an override rematerialises named findings and reset restores them"):
    withService { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = web
      def counts(answer: Place.OverrideChanged): (Int, Int, Int) =
        (
          Place.OverrideChanged.Count.rawOf(answer.findingsBefore),
          Place.OverrideChanged.Count.rawOf(answer.findingsAfter),
          Place.OverrideChanged.Count.rawOf(answer.unlocated)
        )
      assertEquals(
        places
          .setOverride(
            hillId,
            Place.OverrideEdit.Put(
              kind = None,
              period = Some((Some(Year(-2000L)), Some(Year(-1900L)))),
              reason = Some(reason),
              point = None
            )
          )
          .map(counts),
        Right((1, 0, 1))
      )
      assertEquals(places.counts(hillId).map(c => Place.Hit.Findings.rawOf(c.findings)), Right(0))
      assertEquals(places.setOverride(hillId, Place.OverrideEdit.Reset).map(counts), Right((0, 1, 0)))
      assertEquals(places.counts(hillId).map(c => Place.Hit.Findings.rawOf(c.findings)), Right(1))
    }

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

  test("the places figure counts every stored place"):
    withService { places =>
      assertEquals(places.counted, Right(Figure.Count(3L)))
    }

  test("search lists the gazetteer by findings, then label; q narrows by name and label; asOf filters by period"):
    withService { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      assertEquals(ids(places.search(search())), Right(Vector(hillId, landId, dupId)))
      assertEquals(ids(places.search(search(text = Some("Zzhill")))), Right(Vector(hillId)))
      assertEquals(
        places
          .search(search(text = Some("Zzhill")))
          .map(_.headOption.flatMap(_.matchedName).map(Place.Hit.MatchedName.rawOf)),
        Right(Some("Zzhill"))
      )
      assertEquals(ids(places.search(search(text = Some("zz")))), Right(Vector.empty))
      assertEquals(ids(places.search(search(asOf = Some(Year(-1300L))))), Right(Vector(hillId, landId, dupId)))
      assertEquals(ids(places.search(search(asOf = Some(Year(-900L))))), Right(Vector.empty))
      assertEquals(ids(places.search(search(limit = Some(1)))), Right(Vector(hillId)))
      assertEquals(
        places.search(search(text = Some("Zzhill"), asOf = Some(Year(-900L)))).map(_.size),
        Right(0)
      )
    }

  private def gazetteerPlace(id: String, label: String, importSource: Option[String]): Place =
    Place(
      id = Place.Id.lifted(id),
      label = Place.Label.lifted(label),
      importSource = importSource.map(s => Place.ImportSource.lifted(s))
    )

  test(
    "search ranks equal labels by gazetteer tier: the seed, then LPF, Wikidata, GeoNames, and limit cuts in that order"
  ):
    withPlaces(
      Vector(
        gazetteerPlace(id = "zz_a1", label = "Zzalex", importSource = Some("geonames")),
        gazetteerPlace(id = "zz_a2", label = "Zzalex", importSource = Some("wikidata")),
        gazetteerPlace(id = "zz_a3", label = "Zzalex", importSource = Some("lpf:pleiades")),
        gazetteerPlace(id = "zz_a4", label = "Zzalex", importSource = None)
      )
    ) { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      assertEquals(
        ids(places.search(search(text = Some("Zzalex")))),
        Right(Vector("zz_a4", "zz_a3", "zz_a2", "zz_a1").map(Place.Id.lifted))
      )
      assertEquals(
        ids(places.search(search(text = Some("Zzalex"), limit = Some(2)))),
        Right(Vector("zz_a4", "zz_a3").map(Place.Id.lifted))
      )
    }

  test("a short query matches by the gazetteer key, folding Latin diacritics and keeping other scripts' case"):
    withPlaces(
      Vector(
        gazetteerPlace(id = "zz_ur_latin", label = "Ūr", importSource = None),
        gazetteerPlace(id = "zz_ur_cyrillic", label = "Ур", importSource = None)
      )
    ) { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      assertEquals(ids(places.search(search(text = Some("ur")))), Right(Vector(Place.Id.lifted("zz_ur_latin"))))
      assertEquals(ids(places.search(search(text = Some("Ūr")))), Right(Vector(Place.Id.lifted("zz_ur_latin"))))
      assertEquals(ids(places.search(search(text = Some("Ур")))), Right(Vector(Place.Id.lifted("zz_ur_cyrillic"))))
    }

  test("a query's underscore and percent sign match themselves, not any character"):
    withPlaces(
      Vector(
        gazetteerPlace(id = "zz_u1", label = "Zz_a", importSource = None),
        gazetteerPlace(id = "zz_u2", label = "Zzxa", importSource = None),
        gazetteerPlace(id = "zz_p1", label = "Zz%b", importSource = None),
        gazetteerPlace(id = "zz_p2", label = "Zzxb", importSource = None)
      )
    ) { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      assertEquals(ids(places.search(search(text = Some("z_a")))), Right(Vector(Place.Id.lifted("zz_u1"))))
      assertEquals(ids(places.search(search(text = Some("z%b")))), Right(Vector(Place.Id.lifted("zz_p1"))))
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
        Right(Vector((Some(Place.Name.Lang("en")), Place.Description.Text.lifted("A hilltop site"))))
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
              Some(Place.Name.Lang("tr"))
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
      assertEquals(features(places.geo(Place.Geo(kind = None, time = Place.Geo.Time.Always, limit = None))), Right(3))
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

  test("add creates a local place with its names, period and extent; claimed ids are refused"):
    withService { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = web
      val added = places.add(
        Place.Add(
          id = campId,
          label = Place.Label.lifted("Zzcamp"),
          kind = Place.Kind.lifted("site"),
          point = Place.Point(lat = Place.Lat.lifted(39.9), lon = Place.Lon.lifted(36.4)),
          source = Place.Source.lifted("a survey map"),
          names = Vector(Place.Name.Value.lifted("Zzlager")),
          lang = Some(Place.Name.Lang("de")),
          period = Some(Place.Period(start = Some(Year(-1350L)), end = Some(Year(-1250L))))
        )
      )
      assertEquals(
        added.map(a => (a.id, a.label, Place.Kind.rawOf(a.kind), Place.Summary.Names.rawOf(a.names))),
        Right((campId, Place.Label.lifted("Zzcamp"), "site", "Zzcamp, Zzlager"))
      )
      assertEquals(added.map(a => (a.periodStart, a.periodEnd)), Right((Some(Year(-1350L)), Some(Year(-1250L)))))
      assertEquals(places.get(campId, None).map(_.place.id), Right(campId))
      assertEquals(
        places.footprints(campId, None).map(_.map(f => Place.Footprint.Role.rawOf(f.role))),
        Right(Vector("extent"))
      )
      val taken = places.add(
        Place.Add(
          id = hillId,
          label = Place.Label.lifted("Zzcamp"),
          kind = Place.Kind.lifted("site"),
          point = Place.Point(lat = Place.Lat.lifted(39.9), lon = Place.Lon.lifted(36.4)),
          source = Place.Source.lifted("a survey map"),
          names = Vector.empty,
          lang = None,
          period = None
        )
      )
      assertEquals(
        taken.left.toOption.map(_.toVector),
        Some(Vector(Place.Problem.Claimed(hillId, Place.Problem.Clash.Taken)))
      )
      val removed = places.add(
        Place.Add(
          id = goneId,
          label = Place.Label.lifted("Zzgone"),
          kind = Place.Kind.lifted("site"),
          point = Place.Point(lat = Place.Lat.lifted(39.9), lon = Place.Lon.lifted(36.4)),
          source = Place.Source.lifted("a survey map"),
          names = Vector.empty,
          lang = None,
          period = None
        )
      )
      assertEquals(
        removed.left.toOption.map(_.toVector),
        Some(Vector(Place.Problem.Claimed(goneId, Place.Problem.Clash.Removed)))
      )
      val oldKey = places.add(
        Place.Add(
          id = oldHillId,
          label = Place.Label.lifted("Zzold"),
          kind = Place.Kind.lifted("site"),
          point = Place.Point(lat = Place.Lat.lifted(39.9), lon = Place.Lon.lifted(36.4)),
          source = Place.Source.lifted("a survey map"),
          names = Vector.empty,
          lang = None,
          period = None
        )
      )
      assertEquals(
        oldKey.left.toOption.map(_.toVector),
        Some(
          Vector(
            Place.Problem.Claimed(
              oldHillId,
              Place.Problem.Clash.OldKeyOf(owner = Place.Malformed.lifted("zz_hill"))
            )
          )
        )
      )
    }

  test("name add upserts a manual name, remove deletes only hand-added names"):
    withService { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val en = Some(Place.Name.Lang("en"))
      val added = places.addName(hillId, Place.Name.Value.lifted("Zzhill Camp"), en)
      assertEquals(
        added.map(a => (a.added, a.changed, a.wasImported)),
        Right(
          (Place.NameChanged.Added.Added, Place.NameChanged.Changed.Changed, Place.NameChanged.WasImported.Local)
        )
      )
      val again = places.addName(hillId, Place.Name.Value.lifted("Zzhill Camp"), en)
      assertEquals(
        again.map(a => (a.added, a.changed, a.wasImported)),
        Right(
          (
            Place.NameChanged.Added.Added,
            Place.NameChanged.Changed.Unchanged,
            Place.NameChanged.WasImported.Local
          )
        )
      )
      val imported = places.addName(hillId, Place.Name.Value.lifted("Zzhill"), en)
      assertEquals(
        imported.map(a => (a.changed, a.wasImported)),
        Right((Place.NameChanged.Changed.Changed, Place.NameChanged.WasImported.Imported))
      )
      val removed = places.removeName(hillId, Place.Name.Value.lifted("Zzhill Höyük"), Some(Place.Name.Lang("tr")))
      assertEquals(
        removed.map(a => (a.added, a.changed, a.wasImported)),
        Right(
          (Place.NameChanged.Added.Kept, Place.NameChanged.Changed.Changed, Place.NameChanged.WasImported.Local)
        )
      )
      assertEquals(
        places.manualNames(Some(hillId)).map(_.map(n => Place.Name.Value.rawOf(n.name))),
        Right(Vector("Zzhill", "Zzhill Camp"))
      )
      val byHand = places.removeName(landId, Place.Name.Value.lifted("Zzland"), en)
      assertEquals(
        byHand.left.toOption.map(_.toVector),
        Some(
          Vector(
            Place.Problem.NameByHand(
              name = Place.Name.Value.lifted("Zzland"),
              id = landId,
              label = Place.Label.lifted("Zzland")
            )
          )
        )
      )
      val missingName = places.removeName(hillId, Place.Name.Value.lifted("Nope"), en)
      assertEquals(
        missingName.left.toOption.map(_.toVector.head),
        Some(
          Place.Problem.MissingName(
            id = hillId,
            label = Place.Label.lifted("Zzhill"),
            name = Place.Name.Value.lifted("Nope"),
            lang = en,
            langs = Vector.empty
          )
        )
      )
      val missing = places.removeName(noneId, Place.Name.Value.lifted("Nope"), en)
      assertEquals(missing.left.toOption.map(_.toVector), Some(Vector(Place.Problem.Missing(noneId))))
    }

  test("a name keeps its language, a name without one reads back as none, and a blank language is none"):
    withService { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val camp = Place.Name.Value.lifted("Zzhill Camp")
      val tell = Place.Name.Value.lifted("Zzhill Tell")
      val hoyuk = Place.Name.Value.lifted("Zzhill Höyük")
      val de = Place.Name.Lang.written(" DE ")
      val blank = Place.Name.Lang.written("   ")
      assertEquals(de, Some(Place.Name.Lang("de")))
      assertEquals(blank, None)
      assertEquals(places.addName(hillId, camp, de).map(_.lang), Right(de))
      assertEquals(
        places.addName(hillId, tell, None).map(a => (a.lang, a.changed)),
        Right((None, Place.NameChanged.Changed.Changed))
      )
      assertEquals(
        places.addName(hillId, tell, blank).map(a => (a.lang, a.changed)),
        Right((None, Place.NameChanged.Changed.Unchanged))
      )
      assertEquals(
        places.manualNames(Some(hillId)).map(_.map(n => (n.name, n.lang)).toSet),
        Right(Set((camp, de), (tell, None), (hoyuk, Some(Place.Name.Lang("tr")))))
      )
      assertEquals(
        places.removeName(hillId, tell, de).left.toOption.map(_.toVector),
        Some(
          Vector(
            Place.Problem.MissingName(
              id = hillId,
              label = Place.Label.lifted("Zzhill"),
              name = tell,
              lang = de,
              langs = Vector(None)
            )
          )
        )
      )
      assertEquals(places.removeName(hillId, tell, blank).map(_.lang), Right(None))
      assertEquals(places.manualNames(Some(hillId)).map(_.map(_.name).toSet), Right(Set(camp, hoyuk)))
    }

  test("a removal that misses names the languages the name has by hand, none first, then in code-point order"):
    withService { places =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val tell = Place.Name.Value.lifted("Zzhill Tell")
      val langs = Vector(Place.Name.Lang.written("la"), Place.Name.Lang.written("Grc"), None)
      langs.foreach(lang => assert(places.addName(hillId, tell, lang).isRight))
      assertEquals(
        places.removeName(hillId, tell, Place.Name.Lang.written("tr")).left.toOption.map(_.toVector),
        Some(
          Vector(
            Place.Problem.MissingName(
              id = hillId,
              label = Place.Label.lifted("Zzhill"),
              name = tell,
              lang = Some(Place.Name.Lang("tr")),
              langs = Vector(None, Some(Place.Name.Lang("grc")), Some(Place.Name.Lang("la")))
            )
          )
        )
      )
    }

  test("overrides set and merge per bound, a point replaces only a point, reset restores the source"):
    withService { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = web
      val pointOnly = places.setOverride(
        landId,
        Place.OverrideEdit.Put(
          kind = None,
          period = None,
          reason = Some(reason),
          point = Some(Place.Point(lat = Place.Lat.lifted(39.0), lon = Place.Lon.lifted(35.0)))
        )
      )
      assertEquals(
        pointOnly.left.toOption.map(_.toVector),
        Some(Vector(Place.Problem.PointOnly(id = landId, label = Place.Label.lifted("Zzland"))))
      )
      val noReason = places.setOverride(
        hillId,
        Place.OverrideEdit.Put(
          kind = None,
          period = None,
          reason = None,
          point = Some(Place.Point(lat = Place.Lat.lifted(39.25), lon = Place.Lon.lifted(35.55)))
        )
      )
      assertEquals(
        noReason.left.toOption.map(_.toVector),
        Some(Vector(Place.Problem.MissingField(Place.Malformed.lifted("reason"))))
      )
      val set = places.setOverride(
        hillId,
        Place.OverrideEdit.Put(
          kind = Some(Place.Kind.lifted("polity")),
          period = Some((Some(Year(-1500L)), Some(Year(-1100L)))),
          reason = Some(reason),
          point = None
        )
      )
      assertEquals(
        set.map(o =>
          (o.reset, Place.Kind.rawOf(o.kindBefore), Place.Kind.rawOf(o.kindAfter), o.periodBefore, o.periodAfter)
        ),
        Right(
          (
            Place.OverrideChanged.Reset.Set,
            "site",
            "polity",
            Some(hillPeriod),
            Some(Place.Period(start = Some(Year(-1500L)), end = Some(Year(-1100L))))
          )
        )
      )
      assertEquals(
        set.map(o =>
          (
            Place.OverrideChanged.Count.rawOf(o.findingsBefore),
            Place.OverrideChanged.Count.rawOf(o.findingsAfter),
            Place.OverrideChanged.Count.rawOf(o.unlocated)
          )
        ),
        Right((1, 1, 0))
      )
      val merged = places.setOverride(
        hillId,
        Place.OverrideEdit.Put(
          kind = None,
          period = Some((Some(Year(-1400L)), None)),
          reason = None,
          point = None
        )
      )
      assertEquals(
        merged.map(o => (Place.Kind.rawOf(o.kindBefore), o.periodAfter)),
        Right(("polity", Some(Place.Period(start = Some(Year(-1400L)), end = Some(Year(-1100L))))))
      )
      val moved = places.setOverride(
        hillId,
        Place.OverrideEdit.Put(
          kind = None,
          period = None,
          reason = Some(reason),
          point = Some(Place.Point(lat = Place.Lat.lifted(39.25), lon = Place.Lon.lifted(35.55)))
        )
      )
      assertEquals(
        moved.map(o => (o.latAfter.map(Place.Lat.rawOf), o.lonAfter.map(Place.Lon.rawOf))),
        Right((Some(39.25), Some(35.55)))
      )
      assertEquals(places.get(hillId, None).map(_.place.id), Right(hillId))
      val reset = places.setOverride(hillId, Place.OverrideEdit.Reset)
      assertEquals(
        reset.map(o =>
          (
            o.reset,
            Place.Kind.rawOf(o.kindAfter),
            o.periodAfter,
            o.latAfter.map(Place.Lat.rawOf),
            o.lonAfter.map(Place.Lon.rawOf)
          )
        ),
        Right((Place.OverrideChanged.Reset.Reset, "site", None, Some(40.0), Some(34.6)))
      )
      val noOverride = places.setOverride(hillId, Place.OverrideEdit.Reset)
      assertEquals(
        noOverride.left.toOption.map(_.toVector),
        Some(Vector(Place.Problem.NoOverride(id = hillId, label = Place.Label.lifted("Zzhill"))))
      )
      val missing = places.setOverride(noneId, Place.OverrideEdit.Reset)
      assertEquals(missing.left.toOption.map(_.toVector), Some(Vector(Place.Problem.Missing(noneId))))
    }

  test("merge moves the duplicate's rows and leaves an alias; self and unknown merges are refused"):
    withService { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val gone = places.merge(from = dupId, into = hillId)
      assertEquals(
        gone.map(g => (g.placeId, g.label, g.into, g.intoLabel)),
        Right((dupId, Place.Label.lifted("Zzduplicate"), Some(hillId), Some(Place.Label.lifted("Zzhill"))))
      )
      assertEquals(
        gone.map(g =>
          (
            Place.Gone.Count.rawOf(g.findingsBefore),
            Place.Gone.Count.rawOf(g.findingsAfter),
            Place.Gone.Count.rawOf(g.unlocated)
          )
        ),
        Right((1, 1, 0))
      )
      assertEquals(places.get(dupId, None).map(_.place.id), Right(hillId))
      assertEquals(
        places.merge(from = hillId, into = hillId).left.toOption.map(_.toVector.head),
        Some(
          Place.Problem.Inconsistent(
            Vector(Place.Malformed.lifted("from"), Place.Malformed.lifted("into"))
          )
        )
      )
      assertEquals(
        places.merge(from = noneId, into = hillId).left.toOption.map(_.toVector),
        Some(Vector(Place.Problem.Missing(noneId)))
      )
      assertEquals(
        places.merge(from = hillId, into = noneId).left.toOption.map(_.toVector),
        Some(Vector(Place.Problem.Missing(noneId)))
      )
    }

  test("remove refuses referred places, records the removal and blocks the id; a referrer's count is reported"):
    withService { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val referred = places.remove(hillId, Some(reason))
      assertEquals(
        referred.left.toOption.map(_.toVector),
        Some(
          Vector(
            Place.Problem.Referred(
              hillId,
              Place.Label.lifted("Zzhill"),
              Vector(
                Place.Problem.Reference(
                  Place.Problem.Reference.What.lifted("manual-names"),
                  Place.Problem.Reference.Count.lifted(1)
                ),
                Place.Problem.Reference(
                  Place.Problem.Reference.What.lifted("only-place-findings"),
                  Place.Problem.Reference.Count.lifted(1)
                )
              )
            )
          )
        )
      )
      val gone = places.remove(dupId, Some(reason))
      assertEquals(
        gone.map(g =>
          (g.placeId, g.into, Place.Gone.Count.rawOf(g.findingsBefore), Place.Gone.Count.rawOf(g.unlocated))
        ),
        Right((dupId, None, 0, 0))
      )
      assertEquals(
        places.get(dupId, None).left.toOption.map(_.toVector),
        Some(Vector(Place.Problem.Missing(dupId)))
      )
      assertEquals(
        places.remove(noneId, None).left.toOption.map(_.toVector),
        Some(Vector(Place.Problem.Missing(noneId)))
      )
    }
    val events = new Referrer:
      def label: Referrer.Label = Referrer.Label.lifted("events")
      def references(id: Place.Id)(using com.histmersion.domain.kernel.database.ReadTx): Either[Problems, Int] =
        Right(if id == dupId then 2 else 0)
      def renamed(from: Place.Id, to: Place.Id)(using
          com.histmersion.domain.kernel.database.WriteTx
      ): Either[Problems, Int] =
        Right(0)
      def merged(from: Place.Id, into: Place.Id)(using
          com.histmersion.domain.kernel.database.WriteTx
      ): Either[Problems, Int] =
        Right(0)
    withService(
      { places =>
        given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
        val refused = places.remove(dupId, None)
        assertEquals(
          refused.left.toOption.map(_.toVector),
          Some(
            Vector(
              Place.Problem.Referred(
                dupId,
                Place.Label.lifted("Zzduplicate"),
                Vector(
                  Place.Problem.Reference(
                    Place.Problem.Reference.What.lifted("events"),
                    Place.Problem.Reference.Count.lifted(2)
                  )
                )
              )
            )
          )
        )
      },
      referrers = Referrers(Vector(events))
    )

  test("rename moves every row to the new id and keeps the old one as an alias; claimed targets are refused"):
    withService(
      { places =>
        given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
        given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
        val newId = Place.Id.lifted("zz_hilltop")
        val renamed = places.rename(from = hillId, to = newId)
        assertEquals(
          renamed.map(r => (Place.Id.rawOf(r.from), Place.Id.rawOf(r.to), r.rewritten)),
          Right(("zz_hill", "zz_hilltop", Vector(Place.Renamed.Rewritten.lifted("bookmarks"))))
        )
        assertEquals(places.get(hillId, None).map(_.place.id), Right(newId))
        assertEquals(places.get(oldHillId, None).map(_.place.id), Right(newId))
        assertEquals(places.get(newId, None).map(_.place.id), Right(newId))
        assertEquals(
          places.children(landId, None).map(_.map(_.id)),
          Right(Vector(newId))
        )
        assertEquals(
          places.counts(newId).map(c => Place.Hit.Findings.rawOf(c.findings)),
          Right(1)
        )
        assertEquals(
          places.rename(from = newId, to = landId).left.toOption.map(_.toVector),
          Some(Vector(Place.Problem.AlreadyExists(landId)))
        )
        assertEquals(
          places.rename(from = newId, to = takenId).left.toOption.map(_.toVector),
          Some(Vector(Place.Problem.Aliased(id = takenId, aliasOf = landId)))
        )
        assertEquals(
          places.rename(from = noneId, to = campId).left.toOption.map(_.toVector),
          Some(Vector(Place.Problem.Missing(noneId)))
        )
      },
      referrers = Referrers(Vector(new Referrer:
        def label: Referrer.Label = Referrer.Label.lifted("bookmarks")
        def references(id: Place.Id)(using com.histmersion.domain.kernel.database.ReadTx): Either[Problems, Int] =
          Right(0)
        def renamed(from: Place.Id, to: Place.Id)(using
            com.histmersion.domain.kernel.database.WriteTx
        ): Either[Problems, Int] =
          Right(if from == hillId then 3 else 0)
        def merged(from: Place.Id, into: Place.Id)(using
            com.histmersion.domain.kernel.database.WriteTx
        ): Either[Problems, Int] =
          Right(0)))
    )

  test(
    "a place a finding names is referred to the sources referrer: removal is refused, a rename rewrites the finding (G102)"
  ):
    withSourceReferrer { places =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      assertEquals(
        places.remove(hillId, None).left.toOption.flatMap(referred),
        Some(
          (
            hillId,
            Place.Label.lifted("Zzhill"),
            Set(("sources", 1), ("manual-names", 1), ("only-place-findings", 1))
          )
        )
      )
      val newId = Place.Id.lifted("zz_hilltop")
      assertEquals(
        places.rename(from = hillId, to = newId).map(_.rewritten),
        Right(Vector(Place.Renamed.Rewritten.lifted("sources")))
      )
      assertEquals(
        places.counts(newId).map(c => Place.Hit.Findings.rawOf(c.findings)),
        Right(1),
        "the finding's place match followed the rename: no dangling reference"
      )
    }

object PlaceServiceContract:
  def candidates: Place.Search.Candidates = Place.Search.Candidates(200)
