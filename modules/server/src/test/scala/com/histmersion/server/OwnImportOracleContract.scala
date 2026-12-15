package com.histmersion
package server

import api.media.imports.MediaImport
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.rights.Licence
import domain.kernel.time.Year
import domain.media.assets.{Asset, DisplayedPicture, MediaRole, NewFigure, PictureTarget, TargetFacts}
import domain.media.imports.{
  CollectionImport,
  ImportCheck,
  ImportReports,
  ImportSnapshot,
  ImportTarget,
  LicencePolicy,
  MediaImporter,
  MediaJobs,
  PluginCollection,
  PluginRenditions
}
import kernel.boundary.text.Show.shown
import plugin.api.{
  Http,
  Licence as SpiLicence,
  MediaCollection,
  MediaEvent,
  MediaFound,
  MediaItem,
  MediaMatchRule,
  MediaPlace,
  MediaRights,
  MediaTarget,
  MediaUse,
  Plugin,
  Registry,
  Text
}
import util.plugins.{ProviderCalled, Staged}
import util.plugins.guard.Guarded

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

import scala.io.Source

abstract class OwnImportOracleContract extends FunSuite:
  import OwnImportOracleContract.*

  protected def fixture[A](use: MediaStoreContract.Fixture => A): A

  private def loaded[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  private def original: Vector[MediaImport.Report] =
    val source = Source.fromResource("oracle/media/imports.txt")
    val body = try source.mkString
    finally source.close()
    body.split("(?m)^## ").toVector.filter(_.startsWith("zq-own ")).map { section =>
      readFromString[MediaImport.Report](section.drop(section.indexOf("report: ") + 8).trim)
    }

  final private class Own extends MediaCollection:
    def title: MediaCollection.Title = MediaCollection.Title("Zq own pictures")
    def role: MediaItem.Role = MediaItem.Role("image")
    override def matchRule: MediaMatchRule = MediaMatchRule.Own
    override def asks: Set[MediaTarget] = Set(MediaTarget.Places, MediaTarget.Events)
    override def requestIntervalMs: MediaCollection.RequestIntervalMs = MediaCollection.RequestIntervalMs(0)
    def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
      Right(Vector.empty)
    override def searchTargets(places: Vector[MediaPlace], events: Vector[MediaEvent], http: Http^): MediaFound =
      val placeUses = places.flatMap { place =>
        val target = MediaTarget.Id(MediaTarget.Places, MediaTarget.Id.Value.lift.carried(place.id))
        Vector(
          MediaUse(
            target,
            item(place.id.plain + "-by", "CC BY 4.0", Some(MediaRights.Author("Zq")), None),
            MediaUse.Rank(0),
            Some(MediaUse.Statement("P18")),
            note = Some(MediaUse.Note("its own picture"))
          ),
          MediaUse(
            target,
            item(place.id.plain + "-nc", "CC BY-NC 4.0", Some(MediaRights.Author("Zq")), Some(MediaItem.Role("plan"))),
            MediaUse.Rank(1)
          ),
          MediaUse(
            target,
            item(place.id.plain + "-anon", "cc-by-sa-4.0", None, Some(MediaItem.Role("locator-map"))),
            MediaUse.Rank(2)
          )
        )
      }
      val eventUses = events.map { event =>
        MediaUse(
          MediaTarget.Id(MediaTarget.Events, MediaTarget.Id.Value.lift.carried(event.id)),
          item(event.id.plain + "-pd", "https://creativecommons.org/publicdomain/mark/1.0/", None, None),
          MediaUse.Rank(0),
          basis = Some(MediaUse.Basis("the event's own item"))
        )
      }
      MediaFound(
        placeUses ++ eventUses,
        places.map(place => MediaTarget.Id(MediaTarget.Places, MediaTarget.Id.Value.lift.carried(place.id))) ++
          events.map(event => MediaTarget.Id(MediaTarget.Events, MediaTarget.Id.Value.lift.carried(event.id))),
        read = MediaFound.Read.of(placeUses.size + eventUses.size),
        notTaken = Vector(MediaFound.NotTaken("a statement the plugin did not take"))
      )

    private def item(
        key: String,
        licence: String,
        author: Option[MediaRights.Author],
        role: Option[MediaItem.Role]
    ): MediaItem =
      MediaItem(
        MediaItem.Key.of(key),
        MediaItem.Title.of(s"Zq picture $key"),
        MediaItem.PageUrl.of(s"https://zq-own.example/page/$key"),
        Some(MediaItem.ImageUrl.of(s"https://zq-own.example/img/$key.jpg")),
        Right(MediaRights(SpiLicence.of(licence), None, author, MediaRights.Credit.of(s"Zq picture $key, $licence"))),
        role = role
      )

  test("the original Own preview, place, event and refresh retain every report and stored projection"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val expected = original
      assertEquals(expected.size, 4)
      val requests = AtomicReference(Vector.empty[String])
      val http = new Http:
        def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] =
          val _ = requests.updateAndGet(_ :+ url.plain)
          val body = Vector[Byte](-1, -40, -1) ++ url.plain.getBytes(UTF_8).toVector
          Right(
            Http.Answer(
              Http.Answer.Status(200),
              Map(Http.Header.Name("content-type") -> Http.Header.Value.Text("image/jpeg")),
              Http.Answer.Body.of(Text.bytes(body))
            )
          )
      val called = Guarded(Duration.ofSeconds(5L), TestComposition.clock, ProviderCalled.Journal.none)
        .media(Staged.Contribution(Plugin.Info.Id("zq-own"), Registry.Id("zq-own"), Own()))
      val thumbnails = new NewFigure.Thumbnails:
        def thumbnail(figure: NewFigure): Either[Problems, NewFigure] =
          fail("Own collections do not convert thumbnails")
      val bridge = PluginCollection(
        Plugin.Info.Id("zq-own"),
        called,
        loaded(called.describe),
        http,
        PluginCollection.Facts(
          places
            .map((id, label, _) =>
              PictureTarget
                .Place(id) -> MediaPlace(MediaPlace.Id.lift.carried(id), MediaPlace.Label.lift.carried(label))
            )
            .toMap,
          events
            .map((id, label, _) =>
              PictureTarget
                .Event(id) -> MediaEvent(MediaEvent.Id.lift.carried(id), MediaEvent.Label.lift.carried(label))
            )
            .toMap
        ),
        PluginRenditions(
          called,
          provider,
          http,
          PluginRenditions.Limit(1024L),
          PluginRenditions.Fallback.None,
          thumbnails,
          MediaMatchRule.Own
        )
      )
      val policy = LicencePolicy.of(Licence.AllowList("cc0,public-domain,cc-by,cc-by-sa"))
      val work = CollectionImport(
        MediaImporter(MediaImporter.Rule.Own, policy, MediaImporter.Limit(3), None),
        bridge,
        world.store,
        provider,
        provider
      )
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
      scenarios.zip(expected).foreach { (scenario, expected) =>
        requests.set(Vector.empty)
        val query = ImportTarget.Query(
          provider,
          ImportTarget.Selection.Wikidata,
          scenario._1,
          ImportTarget.Limit(20),
          scenario._3,
          None
        )
        val selected = loaded(world.imports.targets(candidates, query))
        val part = loaded(work.run(selected, context, scenario._2, scenario._3, creator))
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
          MediaJobs.Request(query, MediaJobs.Batch(20), scenario._2, creator, creator),
          MediaJobs.Report(Vector(part)),
          MediaImporter.Rule.Own,
          policy,
          context,
          MediaImport.Count.of(pending),
          MediaImport.Count(0)
        )
        assertEquals(report, expected)
        val downloads = part.written.toVector
          .flatMap(_.saved)
          .filter(_.change == Asset.Saved.Change.Inserted)
          .map(_.asset)
          .sortBy(_.figure.name)
        assertEquals(
          requests.get(),
          downloads.map(asset => s"https://zq-own.example/img/${keyOf(asset).shown}.jpg")
        )
        downloads.foreach { asset =>
          val row = originalRow(keyOf(asset))
          assertEquals(asset.figure.name.shown, row("name").flatMap(_.asString).get)
          assertEquals(asset.figure.sha256.shown, row("sha256").flatMap(_.asString).get)
          assertEquals(asset.figure.mime.shown, row("mime").flatMap(_.asString).get)
          assertEquals(asset.rights.statement.map(_.shown), row("license").flatMap(_.asString))
          assertEquals(asset.rights.credit.map(_.shown), row("credit").flatMap(_.asString))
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

  private def keyOf(asset: Asset): Asset.Key = asset.origin match
    case Asset.Origin.Provider(_, key, _, _) => key
    case Asset.Origin.Source(_, _, _)        => fail("expected an Own provider asset")

  private def originalRow(key: Asset.Key): JsonObject =
    val source = Source.fromResource("oracle/media/imports.txt")
    val rows = try source.getLines().filter(_.startsWith("{ \"author\"")).toVector
    finally source.close()
    rows
      .map(line => readFromString[Json](line))
      .flatMap(_.asObject)
      .find(row =>
        row("provider")
          .flatMap(_.asString)
          .contains("zq-own") && row("provider_key").flatMap(_.asString).contains(key.shown)
      )
      .getOrElse(fail(s"no original Own row ${key.shown}"))

object OwnImportOracleContract:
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
      petra,
      TargetFacts.Location(
        Asset.Period.from(start = Some(Year(-300L)), end = Some(Year(100L))).toOption.get,
        Some(Asset.Geometry.point(Place.Point(Place.Lat(30.33), Place.Lon(35.44))))
      )
    )
