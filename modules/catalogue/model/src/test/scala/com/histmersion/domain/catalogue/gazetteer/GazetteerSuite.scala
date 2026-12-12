package com.histmersion.domain.catalogue.gazetteer

import com.histmersion.domain.catalogue.places.{CatalogueState, Place}
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.Year
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class GazetteerSuite extends FunSuite:
  private val site: GazetteerService.Site = GazetteerService.Site(
    placeholderMin = Geocode.PlaceholderMin.lifted(2),
    openStartWindowYears = Gazetteer.DefaultOpenStartWindowYears,
    pointAreaKinds = Gazetteer.DefaultPointAreaKinds.toSet,
    batch = GazetteerService.BatchSize.lifted(100)
  )

  private val web: Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))

  private def record(
      ref: String,
      id: String,
      label: String,
      kind: String,
      geom: Option[String] = None,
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
      geometry = geom.map(g => Gazetteer.GazGeometry.GeoJson(Gazetteer.GazGeometry.GeoJson.Text.lifted(g))),
      span = Place.Period(start = None, end = None),
      names = names.toVector.map((n, l) =>
        Gazetteer.GazName(name = Gazetteer.GazName.Name.lifted(n), lang = Gazetteer.GazName.Lang.written(l))
      ),
      links = links,
      relations = Vector.empty,
      source = None,
      properties = None,
      descriptions = Vector.empty,
      itemClass = None
    )

  test("ExternalId.parse accepts prefixed ids and URIs, rejects the rest"):
    val wd = Gazetteer.ExternalId.parse(Gazetteer.ExternalId.Reference.lifted("wd:Q42"))
    assertEquals(wd.map(_.scheme), Some(Gazetteer.LinkScheme.Wikidata))
    assertEquals(wd.map(w => Gazetteer.ExternalId.Id.rawOf(w.externalId)), Some("Q42"))
    assertEquals(
      Gazetteer.ExternalId
        .parse(Gazetteer.ExternalId.Reference.lifted("https://www.geonames.org/6942148/hattusa.html"))
        .map(_.scheme),
      Some(Gazetteer.LinkScheme.Geonames)
    )
    assertEquals(
      Gazetteer.ExternalId.parse(Gazetteer.ExternalId.Reference.lifted("gn:6942148")).map(_.scheme),
      Some(Gazetteer.LinkScheme.Geonames)
    )
    assertEquals(Gazetteer.ExternalId.parse(Gazetteer.ExternalId.Reference.lifted("Q42")), None)
    assertEquals(Gazetteer.ExternalId.parse(Gazetteer.ExternalId.Reference.lifted("wd:nope")), None)
    val parsed = Gazetteer.ExternalId.parse(Gazetteer.ExternalId.Reference.lifted("tgn:7000001")).get
    assertEquals(Place.Id.rawOf(Gazetteer.ExternalId.placeIdOf(parsed)), "tgn_7000001")
    assertEquals(Gazetteer.ExternalId.Key.rawOf(Gazetteer.ExternalId.keyOf(parsed)), "tgn:7000001")

  test("the dataset slug folds case, punctuation and extensions; placeIdFor slugs the ref"):
    assertEquals(
      Gazetteer.datasetSlug(Gazetteer.SourceInfo.File.lifted("ZzGaz_Hittite.jsonld.gz")),
      Gazetteer.DatasetName.lifted("zzgaz_hittite")
    )
    assertEquals(
      Place.Id.rawOf(
        Gazetteer.placeIdFor(
          None,
          Gazetteer.GazRecord.Ref.lifted("Kultepe/Kultepe 1"),
          Gazetteer.DatasetName.lifted("zzgaz_kultepe")
        )
      ),
      "lpf_zzgaz_kultepe_kultepe_1"
    )

  test("validity marks a silent start unknown for non-lpf sources within the window"):
    val span = Place.Period(start = None, end = Some(Year(-1200L)))
    val geonames = Gazetteer.sourceKey(Gazetteer.Kind.Geonames)
    val lpf = Gazetteer.sourceKey(Gazetteer.Kind.Lpf, Some(Gazetteer.DatasetName.lifted("zzgaz_kultepe")))
    val v = Gazetteer.validity(geonames, span, Gazetteer.DefaultOpenStartWindowYears)
    assertEquals(v.from, Some(Year(-1500L)))
    assertEquals(v.to, Some(Year(-1200L)))
    assertEquals(Place.StartUnknown.rawOf(v.startUnknown), true)
    val l = Gazetteer.validity(lpf, span, Gazetteer.DefaultOpenStartWindowYears)
    assertEquals(l.from, None)
    assertEquals(Place.StartUnknown.rawOf(l.startUnknown), false)

  test("point-area sources drop point-only regions and polities"):
    val geonames = Gazetteer.sourceKey(Gazetteer.Kind.Geonames)
    val point = record(
      ref = "1",
      id = "geonames_1",
      label = "Zzpoint",
      kind = "region",
      geom = Some("""{"type":"Point","coordinates":[34.0,39.0]}""")
    )
    val poly = record(
      ref = "2",
      id = "geonames_2",
      label = "Zzpoly",
      kind = "region",
      geom = Some("""{"type":"Polygon","coordinates":[[[30,36],[40,36],[40,42],[30,42],[30,36]]]}""")
    )
    assert(Gazetteer.dropsPointArea(geonames, point, Gazetteer.DefaultPointAreaKinds.toSet))
    assert(!Gazetteer.dropsPointArea(geonames, poly, Gazetteer.DefaultPointAreaKinds.toSet))

  test("geocode keys fold case, accents, apostrophes and separators"):
    assertEquals(Geocode.Key.rawOf(Geocode.key("Hattusas")), "hattusas")
    assertEquals(Geocode.Key.rawOf(Geocode.key("The  KulTEPE")), "kultepе".replace('е', 'e'))
    assertEquals(Geocode.Key.rawOf(Geocode.key("Bogazkoy (Hattusa)")), "bogazkoy")
    val attempts = Geocode.attempts(Geocode.Attempt.Name.lifted("North Hattusa, in Bogazkoy"))
    assert(attempts.nonEmpty)
    assert(attempts.exists(_.approx.isDefined))

  test("importBatch creates places, names and links, and records the seen refs"):
    val state = AtomicReference(CatalogueState.empty)
    val service = GazetteerService.InMemory(state, site)
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    given Creator = web
    val hattusa = record(
      ref = "6942148",
      id = "geonames_6942148",
      label = "Hattusa",
      kind = "site",
      geom = Some("""{"type":"Point","coordinates":[34.616,39.629]}"""),
      names = Vector("Hattusa" -> "en", "Hattusa" -> "tr", "Bogazkoy" -> "tr"),
      own = Some(Gazetteer.ExternalId(Gazetteer.LinkScheme.Geonames, Gazetteer.ExternalId.Id.lifted("6942148")))
    )
    val karatepe = record(
      ref = "6942149",
      id = "geonames_6942149",
      label = "Karatepe",
      kind = "site",
      geom = Some("""{"type":"Point","coordinates":[36.5,37.1]}"""),
      names = Vector("Karatepe" -> "en"),
      links = Vector(
        Gazetteer.GazLink(
          Gazetteer.ExternalId(Gazetteer.LinkScheme.Geonames, Gazetteer.ExternalId.Id.lifted("6942148")),
          Gazetteer.LinkMatch.IsPartOf
        )
      )
    )
    val counts = service.importBatch(
      Gazetteer.sourceKey(Gazetteer.Kind.Geonames),
      Gazetteer.LoadCounts.Version.lifted("fixture-1"),
      Vector(hattusa, karatepe),
      GazetteerService.LoadApply.Apply
    )
    val loaded = counts.fold(ps => fail(ps.toString), identity)
    assertEquals(Gazetteer.Count.rawOf(loaded.records), 2L)
    assertEquals(Gazetteer.Count.rawOf(loaded.created), 2L)
    assertEquals(Gazetteer.Count.rawOf(loaded.namesAdded), 4L)
    assertEquals(Gazetteer.Count.rawOf(loaded.linksAdded), 2L)
    assert(state.get().places.contains(Place.Id.lifted("geonames_6942148")))
    assertEquals(
      state.get().seenRefs.get(Gazetteer.SourceInfo.Key.rawOf(Gazetteer.sourceKey(Gazetteer.Kind.Geonames))),
      Some(Set("6942148", "6942149"))
    )

  test("importText upserts seed places and reports dangling part_of links"):
    val state = AtomicReference(CatalogueState.empty)
    val service = GazetteerService.InMemory(state, site)
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    given Creator = web
    val parent = record(
      ref = "kultepe",
      id = "lpf_zzgaz-kultepe_kultepe",
      label = "Kultepe",
      kind = "site",
      names = Vector("Kultepe" -> "en")
    )
    val child = record(
      ref = "kultepe-warrior",
      id = "lpf_zzgaz-kultepe_kultepe-warrior",
      label = "Kultepe Warrior",
      kind = "site",
      names = Vector("Kultepe Warrior" -> "en"),
      links = Vector(
        Gazetteer.GazLink(
          Gazetteer.ExternalId(Gazetteer.LinkScheme.Geonames, Gazetteer.ExternalId.Id.lifted("6942148")),
          Gazetteer.LinkMatch.IsPartOf
        )
      )
    )
    val result = service.importText(None, GazetteerService.Dataset.Seed, Vector(parent, child))
    val imported = result.fold(ps => fail(ps.toString), identity)
    assertEquals(Gazetteer.Count.rawOf(imported.places), 2L)
    assertEquals(Gazetteer.Count.rawOf(imported.names), 2L)
    assertEquals(Gazetteer.Count.rawOf(imported.relations), 0L)
    assertEquals(
      imported.failed.map(Gazetteer.Message.rawOf),
      Vector("lpf_zzgaz-kultepe_kultepe-warrior: no such parent 'geonames_6942148'")
    )
    assert(state.get().relations.isEmpty)

  test("geocode resolves a name to a placed point"):
    val state = AtomicReference(CatalogueState.empty)
    val service = GazetteerService.InMemory(state, site)
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    given Creator = web
    val hattusa = record(
      ref = "6942148",
      id = "geonames_6942148",
      label = "Hattusa",
      kind = "site",
      geom = Some("""{"type":"Point","coordinates":[34.616,39.629]}"""),
      names = Vector("Hattusa" -> "en")
    )
    val _ = service.importBatch(
      Gazetteer.sourceKey(Gazetteer.Kind.Geonames),
      Gazetteer.LoadCounts.Version.lifted("fixture-1"),
      Vector(hattusa),
      GazetteerService.LoadApply.Apply
    )
    val resolved = service.geocode(
      Geocode.Attempt.Name.lifted("Hattusa"),
      Geocode.KindHint.Site,
      None,
      Geocode.PlaceholderMin.lifted(2)
    )
    val found = resolved.fold(ps => fail(ps.toString), identity).getOrElse(fail("no resolution"))
    assertEquals(found.placeId, Place.Id.lifted("geonames_6942148"))
    assertEquals(Place.Label.rawOf(found.label), "Hattusa")
    assert(Geocode.Description.rawOf(found.describe).contains("Hattusa"))

  test("sources list pins the manifest, then the lpf drops"):
    val state = AtomicReference(CatalogueState.empty)
    val service = GazetteerService.InMemory(state, site)
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    val files = new Gazetteer.Files:
      private val geonamesFile = Gazetteer.Extract.File.lifted("geonames-fixture.ndjson.gz")
      def manifest: Either[Problems, Gazetteer.Manifest] = Right(
        Gazetteer.Manifest(
          Vector(
            Gazetteer.Extract(
              name = Gazetteer.Extract.Name.lifted("geonames"),
              file = geonamesFile,
              sha256 =
                Gazetteer.Extract.Sha256.lifted("20af2b1dd68f5bce2a5c9ea67bb06862038a7e007eb2d7872a4dfdb763954e5b"),
              bytes = Gazetteer.Extract.Bytes.lifted(438L),
              features = Gazetteer.Extract.Features.lifted(2L),
              version = Gazetteer.Extract.Version.lifted("fixture-1"),
              title = Gazetteer.Extract.Title.lifted("GeoNames fixture"),
              licence = Gazetteer.Extract.Licence.lifted("CC-BY"),
              attribution = None,
              url = None
            )
          )
        )
      )
      def manifestAt: Gazetteer.Files.Where = Gazetteer.Files.Where.lifted("/data/gazetteer/extracts.json")
      def extractsWhere: Gazetteer.Files.Where = Gazetteer.Files.Where.lifted("/cache/gazetteer")
      def extractAt(file: Gazetteer.Extract.File): Option[Gazetteer.Files.Where] =
        Option.when(Gazetteer.Extract.File.rawOf(file) == "geonames-fixture.ndjson.gz")(
          Gazetteer.Files.Where.lifted("/cache/gazetteer/geonames-fixture.ndjson.gz")
        )
      def extractExpectedWhere(file: Gazetteer.Extract.File): Gazetteer.Files.Where =
        Gazetteer.Files.Where.lifted(s"/cache/gazetteer/${Gazetteer.Extract.File.rawOf(file)}")
      def extractBytes(file: Gazetteer.Extract.File): Either[Problems, Option[Gazetteer.Files.Blob]] = Right(None)
      def fetchExtract(url: Gazetteer.Extract.Url, file: Gazetteer.Extract.File): Either[Problems, Unit] = Right(())
      def dropWhere: Gazetteer.Files.Where = Gazetteer.Files.Where.lifted("/data/gazetteer/lpf")
      def dropFiles: Either[Problems, Vector[Gazetteer.Files.DroppedFile]] = Right(
        Vector(
          Gazetteer.Files.DroppedFile(
            name = Gazetteer.Files.Name.lifted("zzgaz_kultepe.tsv"),
            where = Gazetteer.Files.Where.lifted("/data/gazetteer/lpf/zzgaz_kultepe.tsv"),
            blob = Gazetteer.Files.Blob(
              bytes = Vector.empty[Byte],
              sha256 = Gazetteer.Extract.Sha256.lifted("0"),
              size = Gazetteer.Count.lifted(0)
            )
          )
        )
      )
      def seedWhere: Gazetteer.Files.Where = Gazetteer.Files.Where.lifted("/data/places")
      def seedEntries: Either[Problems, Vector[Gazetteer.Files.SeedEntry]] = Right(Vector.empty)
      def seedBytes(relative: Gazetteer.Files.Relative): Either[Problems, Gazetteer.Files.Blob] = Right(
        Gazetteer.Files.Blob(
          bytes = Vector.empty[Byte],
          sha256 = Gazetteer.Extract.Sha256.lifted("0"),
          size = Gazetteer.Count.lifted(0)
        )
      )
    val listed = service.sources(files).fold(ps => fail(ps.toString), identity)
    assertEquals(listed.map(i => Gazetteer.SourceInfo.Key.rawOf(i.key)), Vector("geonames", "lpf:zzgaz_kultepe"))
    assertEquals(listed.head.present, Gazetteer.SourceInfo.Present.Present)
    assertEquals(listed(1).present, Gazetteer.SourceInfo.Present.Present)
    assertEquals(listed.head.pinnedVersion.map(Gazetteer.SourceInfo.PinnedVersion.rawOf), Some("fixture-1"))
