package com.histmersion
package server

import api.media.imports.MediaImport
import domain.catalogue.gazetteer.Geocode
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.rights.Licence
import domain.kernel.time.{Period, Year}
import domain.media.assets.{Asset, Bytes, DisplayedPicture, MediaRole, Mime, NewFigure, PictureTarget, TargetFacts}
import domain.media.imports.{
  CollectionImport,
  ImportCheck,
  ImportReports,
  ImportSnapshot,
  ImportTarget,
  LicencePolicy,
  MediaImporter,
  MediaJobs,
  MediaMatch
}
import kernel.boundary.text.Show.shown

import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8

abstract class OwnImportContract extends FunSuite:
  import OwnImportContract.*

  protected def fixture[A](use: MediaStoreContract.Fixture => A): A

  private def loaded[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  private def requested(trace: String): Vector[String] =
    trace.linesIterator.filter(_.startsWith("GET ")).map(_.drop(4)).toVector

  private def tallied(tallies: Vector[MediaImport.Tally]): Int = tallies.map(_.n.shown.toInt).sum

  private def served(url: String): Bytes = Bytes.from(Vector[Byte](-1, -40, -1) ++ url.getBytes(UTF_8).toVector)

  test("an Own preview, place, event and refresh store, link and download exactly what they report"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val thumbnails = new NewFigure.Thumbnails:
        def thumbnail(figure: NewFigure): Either[Problems, NewFigure] =
          fail("Own collections do not convert thumbnails")
      val policy = LicencePolicy.of(Licence.AllowList("cc0,public-domain,cc-by,cc-by-sa"))
      val trace = MediaTraceFixture(world, thumbnails)
      val work = trace.providers
      val context = CollectionImport.Context(
        Map.empty,
        Map.empty,
        Map.empty,
        (places.map((id, label, qid) =>
          PictureTarget.Place(id) -> ImportSnapshot.Facts(label, Some(qid), None, None, Vector.empty)
        ) ++
          events.map((id, label, qid) =>
            PictureTarget.Event(id) -> ImportSnapshot.Facts(label, Some(qid), None, None, Vector.empty)
          )).toMap
      )
      val scenarios = Vector(
        (None, CollectionImport.DryRun.Preview, ImportTarget.Refresh.Reuse),
        (Some(petra), CollectionImport.DryRun.Apply, ImportTarget.Refresh.Reuse),
        (Some(fall), CollectionImport.DryRun.Apply, ImportTarget.Refresh.Reuse),
        (Some(petra), CollectionImport.DryRun.Apply, ImportTarget.Refresh.Refresh)
      )
      val creator = Creator.Automated(
        Creator.Part.Known(Creator.Plugin("zq-own")),
        Creator.Part.Known(Creator.Workflow("media-import")),
        Creator.Part.Known(Creator.Agent.Code),
        Creator.Part.Known(Creator.Surface.Internal)
      )
      var retained = Vector.empty[Asset]
      scenarios.foreach { scenario =>
        val query = ImportTarget.Query(
          provider,
          ImportTarget.Selection.Wikidata,
          scenario._1,
          ImportTarget.Limit(20),
          scenario._3,
          None
        )
        val selected = loaded(world.imports.targets(candidates, query))
        val part = loaded(work.part(provider, selected, context, scenario._2, scenario._3, creator))
        val pending = loaded(
          world.imports.targets(
            candidates,
            ImportTarget.Query(
              provider,
              ImportTarget.Selection.Wikidata,
              None,
              ImportTarget.Limit(20),
              ImportTarget.Refresh.Reuse,
              None
            )
          )
        )
        val report = new ImportReports(ServerAnswers(), ImportReports.Samples(5)).report(
          MediaJobs.Request(query, MediaJobs.Batch(20), scenario._2, creator = creator, requester = creator),
          MediaJobs.Report(Vector(part)),
          MediaImporter.Rule.Own,
          policy,
          context,
          pending = MediaImport.Count.of(pending),
          MediaImport.Count(0)
        )
        val saved = part.written.toVector.flatMap(_.saved)
        val downloads = saved
          .filter(_.change == Asset.Saved.Change.Inserted)
          .map(_.asset)
          .sortBy(_.figure.name)
        val urls = requested(trace.take())
        assertEquals(urls.headOption, Some("https://zq-own.example/batch"))
        assertEquals(
          report.dryRun,
          if scenario._2 == CollectionImport.DryRun.Preview then MediaImport.DryRun(literal = true)
          else MediaImport.DryRun(literal = false)
        )
        assertEquals(report.stored, MediaImport.Count.of(downloads))
        assertEquals(
          report.updated,
          MediaImport.Count.of(saved.filter(_.change == Asset.Saved.Change.Updated))
        )
        assertEquals(tallied(report.byLicence), report.files.shown.toInt)
        assertEquals(tallied(report.byRole), report.files.shown.toInt)
        assertEquals(report.targets, MediaImport.Count.of(selected))
        assertEquals(
          urls.drop(1).map(served).toSet,
          downloads.map(_.figure.bytes).toSet,
          "a picture is downloaded when it is first stored, and stored as downloaded"
        )
        assertEquals(urls.drop(1).size, downloads.size)
        val allowed = report.byLicence.filter(_.allowed == MediaImport.Flag(literal = true)).map(_.key.shown).toSet
        if scenario._2 == CollectionImport.DryRun.Preview then assertEquals(saved, Vector.empty)
        assertEquals(
          report.linked,
          MediaImport.Count.of(downloads.flatMap(asset => loaded(world.displays.links(asset.uid))))
        )
        downloads.foreach { asset =>
          assertEquals(asset.figure.sha256.shown, Bytes.sha256(asset.figure.bytes).shown)
          assert(asset.rights.statement.exists(statement => allowed(statement.shown)), asset.rights)
          assert(asset.rights.credit.nonEmpty, asset.rights)
          assertEquals(asset.thumbnail, None)
          assertEquals(asset.provenance.creator, creator)
          val links = loaded(world.displays.links(asset.uid))
          assertEquals(links.size, 1)
          assertEquals(
            links.head.rank,
            if keyOf(asset) == Asset.Key("pleiades_697725-anon") then DisplayedPicture.Rank(2)
            else DisplayedPicture.Rank(0)
          )
          assertEquals(
            links.head.property,
            Option
              .when(links.head.role == MediaRole.Image && links.head.target == petra)(DisplayedPicture.Property("P18"))
          )
        }
        if scenario._3 == ImportTarget.Refresh.Refresh then
          assertEquals(
            part.written.toVector.flatMap(_.saved).map(saved => saved.asset.uid -> saved.asset.figure).toSet,
            retained
              .filter(asset => keyOf(asset) != Asset.Key("fall_of_x-pd"))
              .map(asset => asset.uid -> asset.figure)
              .toSet
          )
        retained = retained ++ downloads
      }
      assertEquals(
        loaded(world.imports.checks(provider)).map(check => check.target -> check.found).toSet,
        Set(petra -> ImportCheck.Count(2), fall -> ImportCheck.Count(1))
      )
    }

  test("a searched preview stores nothing; its apply stores the downloaded picture with its metadata and rendition"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val thumbnails = new NewFigure.Thumbnails:
        def thumbnail(figure: NewFigure): Either[Problems, NewFigure] = Right(
          NewFigure(
            figure.name,
            Mime("image/jpeg"),
            Bytes.from(Vector[Byte](-1, -40, -1) ++ s"thumb:${figure.name.shown}:330".getBytes(UTF_8).toVector),
            Some(NewFigure.Width(330)),
            Some(NewFigure.Height(247))
          )
        )
      val trace = MediaTraceFixture(world, thumbnails)
      val provider = Asset.Provider("zq-search")
      val policy = LicencePolicy.of(Licence.AllowList("cc0,public-domain,cc-by,cc-by-sa"))
      val creator = Creator.Automated(
        Creator.Part.Known(Creator.Plugin("zq-own")),
        Creator.Part.Known(Creator.Workflow("media-import")),
        Creator.Part.Known(Creator.Agent.Code),
        Creator.Part.Known(Creator.Surface.Internal)
      )
      val snapshot = searched
      Vector(
        ("zq-search dry run", None, CollectionImport.DryRun.Preview, ImportTarget.Limit(3)),
        ("zq-search a place", Some(mycenae), CollectionImport.DryRun.Apply, ImportTarget.Limit(50))
      ).foreach { (heading, target, dryRun, limit) =>
        val query =
          ImportTarget.Query(provider, ImportTarget.Selection.Places, target, limit, ImportTarget.Refresh.Reuse, None)
        val selected = loaded(world.imports.targets(snapshot.candidates, query))
        val part = loaded(trace.providers.part(provider, selected, snapshot.context, dryRun, query.refresh, creator))
        val pending = loaded(
          world.imports.targets(
            snapshot.candidates,
            ImportTarget.Query(
              provider,
              ImportTarget.Selection.Places,
              None,
              ImportTarget.Limit(50),
              ImportTarget.Refresh.Reuse,
              None
            )
          )
        )
        val report = new ImportReports(ServerAnswers(), ImportReports.Samples(5)).report(
          MediaJobs.Request(query, MediaJobs.Batch(3), dryRun, creator = creator, requester = creator),
          MediaJobs.Report(Vector(part)),
          MediaImporter.Rule.Museum,
          policy,
          snapshot.context,
          pending = MediaImport.Count.of(pending),
          MediaImport.Count(0)
        )
        val urls = requested(trace.take())
        val searches = urls.filter(_.startsWith("https://zq-search.example/q?label="))
        assertEquals(report.targets, MediaImport.Count.of(selected))
        assertEquals(report.targets, MediaImport.Count.of(searches), heading)
        val saved = part.written.toVector.flatMap(_.saved).map(_.asset)
        assertEquals(report.stored, MediaImport.Count.of(saved), heading)
        assertEquals(urls.filterNot(searches.contains).map(served), saved.map(_.figure.bytes), heading)
        if dryRun == CollectionImport.DryRun.Preview then
          assertEquals(world.imports.checks(provider), Right(Vector.empty))
          assertEquals(world.pictures.known(provider, Vector(Asset.Key("s1"))), Right(Map.empty))
        else
          assertEquals(saved.size, 1)
          val asset = saved.head
          assertEquals(asset.figure.name.shown, "zq-search-s1-Zq_object_s1")
          assertEquals(asset.figure.sha256.shown, "09e4298a7183abd01eb3a063c566f75970cac598d9ace8b492cbce0b48ce2731")
          assertEquals(
            asset.thumbnail.map(_.bytes),
            Some(Bytes.from(Vector[Byte](-1, -40, -1) ++ "thumb:s1.jpg:330".getBytes(UTF_8).toVector))
          )
          assertEquals(asset.thumbnail.flatMap(_.width), Some(NewFigure.Width(330)))
          assertEquals(asset.thumbnail.flatMap(_.height), Some(NewFigure.Height(247)))
          assertEquals(asset.rights.statement.map(_.shown), Some("CC0-1.0"))
          assertEquals(asset.rights.author.map(_.shown), Some("Zq Museum"))
          assertEquals(asset.rights.credit.map(_.shown), Some("Zq object s1"))
          assertEquals(asset.period, locations(mycenae).period)
          assertEquals(asset.geometry.flatMap(_.position), locations(mycenae).geometry.flatMap(_.position))
          val links = loaded(world.displays.links(asset.uid))
          assertEquals(links.map(_.target), Vector(mycenae))
          assertEquals(links.map(_.role), Vector(MediaRole.Object))
          assertEquals(links.map(_.rank), Vector(DisplayedPicture.Rank(0)))
          assertEquals(links.flatMap(_.basis).map(_.shown), report.samples.map(_.basis.shown))
          assertEquals(
            loaded(world.imports.checks(provider)).map(check => (check.target, check.found, check.qid)),
            Vector((mycenae, ImportCheck.Count(1), None))
          )
      }
    }

  private def keyOf(asset: Asset): Asset.Key = asset.origin match
    case Asset.Origin.Provider(_, key, _, _) => key
    case Asset.Origin.Source(_, _, _)        => fail("expected an Own provider asset")

object OwnImportContract:
  private def mycenae: PictureTarget = PictureTarget.Place(PictureTarget.Id("pleiades_570491"))
  private def span(start: Year, end: Year): Option[Period] = Period.from(start = start, end = end).toOption
  private def searched: MediaJobs.Snapshot =
    val sites = Vector(
      (PictureTarget.Id("pleiades_570491"), ImportSnapshot.Label("Mycenae"), span(Year(-1600L), Year(-1100L))),
      (PictureTarget.Id("pleiades_697725"), ImportSnapshot.Label("Petra"), span(Year(-300L), Year(100L))),
      (PictureTarget.Id("pleiades_757208100"), ImportSnapshot.Label("Zygouries"), span(Year(-3000L), Year(-1100L))),
      (PictureTarget.Id("x_site"), ImportSnapshot.Label("X"), None),
      (PictureTarget.Id("geonames_146669"), ImportSnapshot.Label("Cyprus"), span(Year(-1200L), Year(-300L))),
      (PictureTarget.Id("geonames_390903"), ImportSnapshot.Label("Greece"), span(Year(-3000L), Year(-100L))),
      (PictureTarget.Id("geonames_248816"), ImportSnapshot.Label("Jordan"), span(Year(-3000L), Year(2000L))),
      (PictureTarget.Id("geonames_357994"), ImportSnapshot.Label("Egypt"), span(Year(-3100L), Year(-30L))),
      (PictureTarget.Id("geonames_163843"), ImportSnapshot.Label("Syria"), span(Year(-3000L), Year(1500L)))
    )
    val named = sites.map { (id, label, _) =>
      id -> Geocode.Key.ofLabel(Place.Label.lift.carried(label))
    }.toMap
    val candidates = sites.zipWithIndex.map { (site, index) =>
      ImportTarget(
        PictureTarget.Place(site._1),
        None,
        ImportTarget.Count(1),
        ImportTarget.Count(1),
        if index < 4 then ImportTarget.Preference.Site else ImportTarget.Preference.Other,
        ImportTarget.Mapped.Yes,
        Set.empty
      )
    }
    MediaJobs.Snapshot(
      candidates,
      CollectionImport.Context(
        sites.map((id, _, period) => PictureTarget.Place(id) -> MediaMatch.Place(id, Set(named(id)), period)).toMap,
        named.toVector.map((id, key) => key -> Set(id)).toMap,
        Map.empty,
        sites
          .map((id, label, period) =>
            PictureTarget.Place(id) -> ImportSnapshot.Facts(label, None, None, period, Vector.empty)
          )
          .toMap
      )
    )
  def provider: Asset.Provider = Asset.Provider("zq-own")
  def petra: PictureTarget = PictureTarget.Place(PictureTarget.Id("pleiades_697725"))
  def fall: PictureTarget = PictureTarget.Event(PictureTarget.Id("fall_of_x"))
  private def places = Vector(
    (PictureTarget.Id("pleiades_570491"), ImportSnapshot.Label("Mycenae"), ImportCheck.Qid("Q132564")),
    (PictureTarget.Id("pleiades_697725"), ImportSnapshot.Label("Petra"), ImportCheck.Qid("Q5788")),
    (PictureTarget.Id("x_site"), ImportSnapshot.Label("X"), ImportCheck.Qid("Q999")),
    (PictureTarget.Id("geonames_146669"), ImportSnapshot.Label("Cyprus"), ImportCheck.Qid("Q229")),
    (PictureTarget.Id("geonames_390903"), ImportSnapshot.Label("Greece"), ImportCheck.Qid("Q41"))
  )
  private def events = Vector(
    (PictureTarget.Id("battle_of_kadesh"), ImportSnapshot.Label("Battle of Kadesh"), ImportCheck.Qid("Q203729")),
    (PictureTarget.Id("fall_of_x"), ImportSnapshot.Label("Fall of X"), ImportCheck.Qid("Q404"))
  )
  private def candidates = places.zipWithIndex.map { (place, index) =>
    ImportTarget(
      PictureTarget.Place(place._1),
      Some(place._3),
      ImportTarget.Count(1),
      ImportTarget.Count(1),
      if index < 3 then ImportTarget.Preference.Site else ImportTarget.Preference.Other,
      ImportTarget.Mapped.Yes,
      Set.empty
    )
  } ++ events.map(event =>
    ImportTarget(
      PictureTarget.Event(event._1),
      Some(event._3),
      ImportTarget.Count(0),
      ImportTarget.Count(0),
      ImportTarget.Preference.Other,
      ImportTarget.Mapped.Yes,
      Set.empty
    )
  )
  def locations: Map[PictureTarget, TargetFacts.Location] = candidates
    .map(_.target -> TargetFacts.Location(Asset.Period.open, None))
    .toMap
    .updated(
      mycenae,
      TargetFacts.Location(
        Asset.Period.from(start = Some(Year(-1600L)), end = Some(Year(-1100L))).toOption.get,
        Some(Asset.Geometry.point(Place.Point(Place.Lat(37.73), Place.Lon(22.756))))
      )
    )
    .updated(
      petra,
      TargetFacts.Location(
        Asset.Period.from(start = Some(Year(-300L)), end = Some(Year(100L))).toOption.get,
        Some(Asset.Geometry.point(Place.Point(Place.Lat(30.33), Place.Lon(35.44))))
      )
    )
