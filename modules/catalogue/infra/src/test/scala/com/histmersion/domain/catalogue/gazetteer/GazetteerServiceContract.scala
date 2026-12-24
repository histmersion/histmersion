package com.histmersion
package domain.catalogue.gazetteer

import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.time.Year
import util.http.{Http, Response, Status, Url}
import util.plugins.Grants
import util.storage.Files as StorageFiles
import util.storage.{Content, Key, Location}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

abstract class GazetteerServiceContract extends FunSuite:
  protected def withService[A](use: (GazetteerService, Gazetteer.Files) => A): A

  protected val site: GazetteerService.Site = GazetteerService.Site(
    placeholderMin = Geocode.PlaceholderMin.lifted(4),
    openStartWindowYears = Gazetteer.WindowYears.lifted(0),
    pointAreaKinds = Set.empty,
    batch = GazetteerService.BatchSize.lifted(500)
  )

  protected val geonames: Gazetteer.SourceKey = Gazetteer.sourceKey(Gazetteer.Kind.Geonames)
  protected val version: Gazetteer.LoadCounts.Version = Gazetteer.LoadCounts.Version.lifted("fixture-1")

  protected val creator: Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))

  protected val pointGeom: String = """{"type":"Point","coordinates":[34.6,40]}"""
  protected val polygonGeom: String =
    """{"type":"Polygon","coordinates":[[[30,36],[40,36],[40,42],[30,42],[30,36]]]}"""
  protected val openSpan: Place.Period = Place.Period(start = Some(Year(-2000L)), end = Some(Year(-1000L)))

  protected def geoJson(text: String): Gazetteer.GazGeometry =
    Gazetteer.GazGeometry.GeoJson(Gazetteer.GazGeometry.GeoJson.Text.lifted(text))

  protected def record(
      ref: String,
      id: String,
      label: String,
      kind: String,
      geom: Option[String] = None,
      span: Place.Period = Place.Period(start = None, end = None),
      names: Vector[(String, String)] = Vector.empty,
      links: Vector[Gazetteer.GazLink] = Vector.empty,
      own: Option[Gazetteer.ExternalId] = None
  ): Gazetteer.GazRecord =
    Gazetteer.GazRecord(
      ref = Gazetteer.GazRecord.Ref.lifted(ref),
      own = own,
      placeId = Place.Id.lifted(id),
      label = Gazetteer.GazRecord.Label.lifted(label),
      kind = Gazetteer.GazRecord.Kind.lifted(kind),
      geometry = geom.map(geoJson),
      span = span,
      names = names.map((name, lang) =>
        Gazetteer.GazName(name = Gazetteer.GazName.Name.lifted(name), lang = Gazetteer.GazName.Lang.written(lang))
      ),
      links = links,
      relations = Vector.empty,
      source = None,
      properties = None,
      descriptions = Vector.empty,
      itemClass = None
    )

  protected def externalId(scheme: Gazetteer.LinkScheme, id: String): Gazetteer.ExternalId =
    Gazetteer.ExternalId(scheme = scheme, externalId = Gazetteer.ExternalId.Id.lifted(id))

  private def keyOf(name: String): Key =
    Key.lift.parsed(Gazetteer.Files.Name.lifted(name)).toOption.getOrElse(Key.Root)

  protected def gazetteerFiles(
      manifest: String = """{"extracts":[]}""",
      drops: Vector[(String, String)] = Vector.empty,
      extractFiles: Map[String, String] = Map.empty,
      grants: Grants = Grants.none,
      answerStatus: Status = Status(200),
      answerBody: String = ""
  ): Gazetteer.Files =
    val folder = StorageFiles.inMemory(Location.GazetteerFolder)
    val extracts = StorageFiles.inMemory(Location.GazetteerExtracts)
    val drop = StorageFiles.inMemory(Location.GazetteerDrop)
    val seed = StorageFiles.inMemory(Location.GazetteerSeed)
    val _ = folder.write(Key("manifest.json"), Content.utf8(manifest))
    drops.foreach((name, body) => drop.write(keyOf(name), Content.utf8(body)))
    extractFiles.foreach((name, body) => extracts.write(keyOf(name), Content.utf8(body)))
    StorageGazetteerFiles(
      manifestKey = Gazetteer.Files.Name.lifted("manifest.json"),
      folder = folder,
      extracts = extracts,
      drop = drop,
      seed = seed,
      http = Http.scripted(request => Right(Response(answerStatus, request.headers, Content.utf8(answerBody)))),
      grants = grants
    )

  protected def manifestWithGeonames: String =
    """{"extracts":[{"name":"geonames","file":"geonames-fixture.ndjson.gz","sha256":"20af","bytes":438,"features":3,"version":"fixture-1","title":"GeoNames fixture","licence":"CC-BY","url":"https://example.com/geonames-fixture.ndjson.gz"}]}"""

  private def sha256hex(text: String): String =
    MessageDigest
      .getInstance("SHA-256")
      .digest(text.getBytes(StandardCharsets.UTF_8))
      .map(b => f"${b & 0xff}%02x")
      .mkString

  private def countOf(counts: Gazetteer.LoadCounts) =
    (
      Gazetteer.Count.rawOf(counts.records),
      Gazetteer.Count.rawOf(counts.created),
      Gazetteer.Count.rawOf(counts.namesAdded),
      Gazetteer.Count.rawOf(counts.linksAdded)
    )

  test("sources lists the pinned manifest extracts and the drop folder files"):
    withService { (service, _) =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val files = gazetteerFiles(manifest = manifestWithGeonames, drops = Vector("zz_kultepe.tsv" -> "a\tb\n"))
      val listed = service.sources(files).map(_.map(s => Gazetteer.SourceInfo.Key.rawOf(s.key) -> s).toMap)
      assertEquals(listed.map(_.keySet), Right(Set("geonames", "lpf:zz_kultepe")))
      listed.foreach { byKey =>
        val geonamesInfo = byKey("geonames")
        assertEquals(geonamesInfo.kind, Gazetteer.Kind.Geonames)
        assertEquals(geonamesInfo.present, Gazetteer.SourceInfo.Present.Absent)
        assertEquals(geonamesInfo.pinnedVersion.map(Gazetteer.SourceInfo.PinnedVersion.rawOf), Some("fixture-1"))
        val lpf = byKey("lpf:zz_kultepe")
        assertEquals(lpf.kind, Gazetteer.Kind.Lpf)
        assertEquals(lpf.present, Gazetteer.SourceInfo.Present.Present)
      }
    }

  test("importBatch creates a place with its names and links; a re-import changes nothing"):
    withService { (service, _) =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = creator
      val rec = record(
        ref = "1001",
        id = "geonames_1001",
        label = "Zzalpha",
        kind = "site",
        geom = Some(pointGeom),
        span = openSpan,
        names = Vector("Zzalpha" -> "en"),
        own = Some(externalId(Gazetteer.LinkScheme.Wikidata, "Q1001"))
      )
      val _ = service.beginImport(geonames, GazetteerService.LoadApply.Apply)
      val first = service.importBatch(geonames, version, Vector(rec), GazetteerService.LoadApply.Apply)
      assertEquals(first.map(countOf), Right((1L, 1L, 1L, 1L)))
      val second = service.importBatch(geonames, version, Vector(rec), GazetteerService.LoadApply.Apply)
      assertEquals(second.map(counts => (countOf(counts), counts.unchanged)), Right(((1L, 0L, 0L, 0L), true)))
    }

  test("an owned place refreshes from a changed record, then becomes unchanged"):
    withService { (service, _) =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = creator
      val first = record(ref = "1001", id = "geonames_1001", label = "Zzalpha", kind = "site", geom = Some(pointGeom))
      val changed = first.modify(_.label).setTo(Gazetteer.GazRecord.Label.lifted("Zz updated"))
      assert(service.beginImport(geonames, GazetteerService.LoadApply.Apply).isRight)
      assert(service.importBatch(geonames, version, Vector(first), GazetteerService.LoadApply.Apply).isRight)
      assertEquals(
        service
          .importBatch(geonames, version, Vector(changed), GazetteerService.LoadApply.Apply)
          .map(counts => Gazetteer.Count.rawOf(counts.placesChanged)),
        Right(1L)
      )
      assert(
        service.importBatch(geonames, version, Vector(changed), GazetteerService.LoadApply.Apply).toOption.get.unchanged
      )
    }

  test("a sweep keeps every batch in one import, and the next import remains unchanged"):
    withService { (service, _) =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = creator
      val records = Vector(
        record(
          ref = "1001",
          id = "geonames_1001",
          label = "Zzalpha",
          kind = "site",
          geom = Some(pointGeom),
          names = Vector("Zzalpha" -> "en")
        ),
        record(
          ref = "1002",
          id = "geonames_1002",
          label = "Zzbeta",
          kind = "site",
          geom = Some(pointGeom),
          names = Vector("Zzbeta" -> "en")
        )
      )
      assert(service.beginImport(geonames, GazetteerService.LoadApply.Apply).isRight)
      records.foreach { rec =>
        assert(service.importBatch(geonames, version, Vector(rec), GazetteerService.LoadApply.Apply).isRight)
      }
      val firstSweep = service.sweepImport(geonames, version, GazetteerService.LoadApply.Apply).toOption.get
      assertEquals(Gazetteer.Count.rawOf(firstSweep.placesRemoved), 0L)
      assertEquals(Gazetteer.Count.rawOf(firstSweep.namesRemoved), 0L)
      assert(service.beginImport(geonames, GazetteerService.LoadApply.Apply).isRight)
      records.foreach { rec =>
        val again = service.importBatch(geonames, version, Vector(rec), GazetteerService.LoadApply.Apply).toOption.get
        assert(again.unchanged)
      }
      val repeatedSweep = service.sweepImport(geonames, version, GazetteerService.LoadApply.Apply).toOption.get
      assertEquals(Gazetteer.Count.rawOf(repeatedSweep.placesRemoved), 0L)
      assertEquals(Gazetteer.Count.rawOf(repeatedSweep.namesRemoved), 0L)
    }

  test("imported relations are restored after all batches, protect other sources and report dangling parents"):
    withService { (service, _) =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = creator
      val parent = record(ref = "parent", id = "geonames_parent", label = "Zz parent", kind = "region")
      val child = record(ref = "child", id = "geonames_child", label = "Zz child", kind = "site")
        .modify(_.relations)
        .setTo(Vector(Gazetteer.GazRecord.Relation(parent.placeId)))
      val records = Vector(parent, child)
      assertEquals(
        service
          .importRelations(geonames, records, GazetteerService.LoadApply.DryRun)
          .map(result => Gazetteer.Count.rawOf(result.relations)),
        Right(1L)
      )
      assert(service.beginImport(geonames, GazetteerService.LoadApply.Apply).isRight)
      records.foreach { rec =>
        assert(service.importBatch(geonames, version, Vector(rec), GazetteerService.LoadApply.Apply).isRight)
      }
      assertEquals(
        service
          .importRelations(geonames, records, GazetteerService.LoadApply.Apply)
          .map(result => Gazetteer.Count.rawOf(result.relations)),
        Right(1L)
      )
      val foreign = Gazetteer.SourceInfo.Key.lifted("another-source")
      assertEquals(
        service
          .importRelations(foreign, records, GazetteerService.LoadApply.Apply)
          .map(result => Gazetteer.Count.rawOf(result.relations)),
        Right(0L)
      )
      val dangling =
        child.modify(_.relations).setTo(Vector(Gazetteer.GazRecord.Relation(Place.Id.lifted("missing-parent"))))
      val refused = service.importRelations(geonames, Vector(dangling), GazetteerService.LoadApply.Apply).toOption.get
      assertEquals(Gazetteer.Count.rawOf(refused.relations), 0L)
      assert(refused.failed.nonEmpty)
    }

  test("a name with a language and one without both land, and a re-import matches both"):
    withService { (service, _) =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = creator
      val rec = record(
        ref = "1002",
        id = "geonames_1002",
        label = "Zzbeta",
        kind = "site",
        geom = Some(pointGeom),
        span = openSpan,
        names = Vector("Zzbeta" -> "en", "Zzbeta" -> "", "Zzbetaville" -> "  ")
      )
      val _ = service.beginImport(geonames, GazetteerService.LoadApply.Apply)
      val first = service.importBatch(geonames, version, Vector(rec), GazetteerService.LoadApply.Apply)
      assertEquals(first.map(countOf), Right((1L, 1L, 3L, 0L)))
      val second = service.importBatch(geonames, version, Vector(rec), GazetteerService.LoadApply.Apply)
      assertEquals(second.map(counts => (countOf(counts), counts.unchanged)), Right(((1L, 0L, 0L, 0L), true)))
    }

  test("a dry-run batch reports the changes but persists nothing"):
    withService { (service, _) =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = creator
      val rec = record(
        ref = "1001",
        id = "geonames_1001",
        label = "Zzalpha",
        kind = "site",
        geom = Some(pointGeom),
        span = openSpan,
        names = Vector("Zzalpha" -> "en")
      )
      val _ = service.beginImport(geonames, GazetteerService.LoadApply.Apply)
      val dry = service.importBatch(geonames, version, Vector(rec), GazetteerService.LoadApply.DryRun)
      assertEquals(dry.map(c => Gazetteer.Count.rawOf(c.created)), Right(1L))
      val applied = service.importBatch(geonames, version, Vector(rec), GazetteerService.LoadApply.Apply)
      assertEquals(applied.map(c => Gazetteer.Count.rawOf(c.created)), Right(1L))
    }

  test("sweepImport removes the rows the source no longer reports"):
    withService { (service, _) =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = creator
      val r1 =
        record(ref = "1001", id = "geonames_1001", label = "Zzalpha", kind = "site", names = Vector("Zzalpha" -> "en"))
      val r2 = record(
        ref = "1002",
        id = "geonames_1002",
        label = "Zzbeta",
        kind = "site",
        names = Vector("Zzbeta" -> "en"),
        own = Some(externalId(Gazetteer.LinkScheme.Wikidata, "Q1002"))
      )
      val _ = service.beginImport(geonames, GazetteerService.LoadApply.Apply)
      val _ = service.importBatch(geonames, version, Vector(r1, r2), GazetteerService.LoadApply.Apply)
      val _ = service.beginImport(geonames, GazetteerService.LoadApply.Apply)
      val _ = service.importBatch(geonames, version, Vector(r1), GazetteerService.LoadApply.Apply)
      val swept = service.sweepImport(geonames, version, GazetteerService.LoadApply.Apply)
      assertEquals(
        swept.map(c =>
          (
            Gazetteer.Count.rawOf(c.placesRemoved),
            Gazetteer.Count.rawOf(c.namesRemoved),
            Gazetteer.Count.rawOf(c.linksRemoved)
          )
        ),
        Right((1L, 1L, 1L))
      )
    }

  test("rows a gone plugin's gazetteer imported survive an import and sweep of another source"):
    withService { (service, _) =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = creator
      val gone = Gazetteer.SourceInfo.Key.lifted("zq-gone")
      val theirs = record(
        ref = "z1",
        id = "zq-gone_z1",
        label = "Zzgone",
        kind = "site",
        names = Vector("Zzgone" -> "en"),
        own = Some(externalId(Gazetteer.LinkScheme.Wikidata, "Q9001"))
      )
      val ours =
        record(ref = "1001", id = "geonames_1001", label = "Zzalpha", kind = "site", names = Vector("Zzalpha" -> "en"))
      val _ = service.beginImport(gone, GazetteerService.LoadApply.Apply)
      val imported = service.importBatch(gone, version, Vector(theirs), GazetteerService.LoadApply.Apply)
      assertEquals(imported.map(countOf), Right((1L, 1L, 1L, 1L)))
      val _ = service.beginImport(geonames, GazetteerService.LoadApply.Apply)
      val _ = service.importBatch(geonames, version, Vector(ours), GazetteerService.LoadApply.Apply)
      val swept = service.sweepImport(geonames, version, GazetteerService.LoadApply.Apply)
      assertEquals(swept.map(c => Gazetteer.Count.rawOf(c.placesRemoved)), Right(0L))
      val again = service.importBatch(gone, version, Vector(theirs), GazetteerService.LoadApply.Apply)
      assertEquals(again.map(_.unchanged), Right(true))
    }

  test("importText upserts places and part_of relations; dangling parents are reported"):
    withService { (service, _) =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = creator
      val parent = record(
        ref = "whg:1",
        id = "whg_1",
        label = "Zzparent",
        kind = "region",
        geom = Some(polygonGeom),
        span = openSpan,
        names = Vector("Zzparent" -> "en")
      )
      val child = record(
        ref = "whg:2",
        id = "zz_child",
        label = "Zzchild",
        kind = "site",
        geom = Some(pointGeom),
        span = openSpan,
        names = Vector("Zzchild" -> "en"),
        links = Vector(
          Gazetteer.GazLink(id = externalId(Gazetteer.LinkScheme.Whg, "1"), relation = Gazetteer.LinkMatch.IsPartOf),
          Gazetteer.GazLink(id = externalId(Gazetteer.LinkScheme.Whg, "999"), relation = Gazetteer.LinkMatch.IsPartOf)
        )
      )
      val result = service.importText(None, GazetteerService.Dataset.Local, Vector(parent, child))
      assertEquals(
        result.map(r =>
          (
            Gazetteer.Count.rawOf(r.places),
            Gazetteer.Count.rawOf(r.names),
            Gazetteer.Count.rawOf(r.relations),
            r.failed.size
          )
        ),
        Right((2L, 2L, 1L, 1))
      )
    }

  test("buildHierarchy wires points inside polygons and counts both"):
    withService { (service, _) =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = creator
      val region = record(
        ref = "whg:1",
        id = "zz_region",
        label = "Zzregion",
        kind = "region",
        geom = Some(polygonGeom),
        span = openSpan
      )
      val sitePlace = record(
        ref = "whg:2",
        id = "zz_site",
        label = "Zzsite",
        kind = "site",
        geom = Some(pointGeom),
        span = openSpan
      )
      val _ = service.importText(None, GazetteerService.Dataset.Local, Vector(region, sitePlace))
      val hierarchy = service.buildHierarchy()
      assertEquals(
        hierarchy.map(h =>
          (
            Gazetteer.Count.rawOf(h.edgesCreated),
            Gazetteer.Count.rawOf(h.polygonPlaces),
            Gazetteer.Count.rawOf(h.pointPlaces)
          )
        ),
        Right((1L, 1L, 1L))
      )
    }

  test("rebuild links findings to places by geometry"):
    withService { (service, _) =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = creator
      val point = record(
        ref = "whg:3",
        id = "zz_rebuild_point",
        label = "Zzrebuild",
        kind = "site",
        geom = Some(pointGeom),
        span = openSpan
      )
      val _ = service.importText(None, GazetteerService.Dataset.Local, Vector(point))
      val rebuilt = service.rebuild(GazetteerService.ToleranceKm.lifted(10.0))
      assertEquals(
        rebuilt.map(r =>
          (
            Gazetteer.Count.rawOf(r.links),
            Gazetteer.Count.rawOf(r.byGeometry),
            Gazetteer.Count.rawOf(r.byName),
            Gazetteer.Count.rawOf(r.located),
            Gazetteer.Count.rawOf(r.unlocated),
            Gazetteer.Count.rawOf(r.places)
          )
        ),
        Right((1L, 1L, 0L, 1L, 0L, 1L))
      )
    }

  test("geocode resolves a name to the place that carries it"):
    withService { (service, _) =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = creator
      val hill = record(
        ref = "whg:4",
        id = "zz_geo",
        label = "Zzhill",
        kind = "site",
        geom = Some(pointGeom),
        span = openSpan,
        names = Vector("Zzhill" -> "en")
      )
      val _ = service.importText(None, GazetteerService.Dataset.Local, Vector(hill))
      val resolved = service.geocode(
        Geocode.Attempt.Name.lifted("Zzhill"),
        Geocode.KindHint.Site,
        None,
        Geocode.PlaceholderMin.lifted(4)
      )
      assertEquals(resolved.map(_.map(r => Place.Id.rawOf(r.placeId))), Right(Some("zz_geo")))
    }

  test("seed versions roundtrip"):
    withService { (service, _) =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val name = GazetteerService.SeedName.lifted("gazetteer")
      assertEquals(service.seedVersion(name), Right(None))
      val _ = service.setSeedVersion(name, GazetteerService.SeedVersion.lifted(7))
      assertEquals(service.seedVersion(name).map(_.map(GazetteerService.SeedVersion.rawOf)), Right(Some(7)))
    }

  test("fetchExtract downloads within the host policy, verifies the bytes, and refuses outside hosts"):
    val body = "hello-bytes"
    val url = Gazetteer.Extract.Url.lifted("https://example.com/geonames-fixture.ndjson.gz")
    val file = Gazetteer.Extract.File.lifted("geonames-fixture.ndjson.gz")
    val grants = Grants(
      Vector(Url("https://example.com/geonames-fixture.ndjson.gz").host.get),
      Vector.empty,
      Vector.empty,
      Vector.empty
    )
    val files = gazetteerFiles(grants = grants, answerStatus = Status(200), answerBody = body)
    assertEquals(files.fetchExtract(url, file), Right(()))
    assert(files.extractAt(file).isDefined)
    assertEquals(
      files
        .extractBytes(file)
        .map(_.map(b => (Gazetteer.Extract.Sha256.rawOf(b.sha256), Gazetteer.Count.rawOf(b.size)))),
      Right(Some((sha256hex(body), body.length.toLong)))
    )
    val refused = gazetteerFiles(grants = Grants.none).fetchExtract(url, file)
    assertEquals(
      refused.left.toOption.flatMap(_.toVector.headOption).collect { case p: GazetteerService.Problem.FetchRefused =>
        Gazetteer.Extract.Url.rawOf(p.url)
      },
      Some("https://example.com/geonames-fixture.ndjson.gz")
    )

  test("a fresh catalogue reports zeros for prune, pending types and reclip; replaceLand counts the geometries"):
    withService { (service, _) =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      assertEquals(
        service
          .prunePointAreas(
            geonames,
            Set.empty,
            GazetteerService.BatchSize.lifted(500),
            GazetteerService.LoadApply.Apply
          )
          .map(Gazetteer.Count.rawOf),
        Right(0L)
      )
      assertEquals(service.siteTypesPending().map(Gazetteer.Count.rawOf), Right(0L))
      assertEquals(service.reclip().map(Gazetteer.Count.rawOf), Right(0L))
      assertEquals(
        service
          .replaceLand(Vector(Gazetteer.GazGeometry.GeoJson.Text.lifted(polygonGeom)))
          .map(Gazetteer.Count.rawOf),
        Right(1L)
      )
    }

  test("the land seed and the clip round trip: replaceLand lands the geometries, reclip re-clips the polities"):
    withService { (service, _) =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = creator
      assertEquals(
        service
          .replaceLand(Vector(Gazetteer.GazGeometry.GeoJson.Text.lifted(polygonGeom)))
          .map(Gazetteer.Count.rawOf),
        Right(1L)
      )
      val polity = record(
        ref = "2001",
        id = "geonames_2001",
        label = "Zzpolity",
        kind = "polity",
        geom = Some(polygonGeom)
      )
      val _ = service.beginImport(geonames, GazetteerService.LoadApply.Apply)
      val imported = service.importBatch(geonames, version, Vector(polity), GazetteerService.LoadApply.Apply)
      assert(imported.isRight, imported.toString)
      assertEquals(service.reclip().map(Gazetteer.Count.rawOf), Right(1L))
      assertEquals(service.reclip().map(Gazetteer.Count.rawOf), Right(1L), "reclip is idempotent")
    }
