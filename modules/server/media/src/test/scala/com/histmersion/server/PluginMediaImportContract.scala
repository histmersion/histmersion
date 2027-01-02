package com.histmersion
package server

import domain.catalogue.gazetteer.Geocode
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.rights.Licence
import domain.kernel.time.{Period, Year}
import domain.media.assets.{Asset, DisplayedPicture, MediaRole, PictureTarget}
import domain.media.imports.{
  CollectionImport,
  ImportCheck,
  ImportTarget,
  LicencePolicy,
  MediaImporter,
  MediaMatch,
  PluginCollection
}
import plugin.api.{
  Http,
  Licence as SpiLicence,
  MediaCollection,
  MediaCompleted,
  MediaEvent,
  MediaFound,
  MediaItem,
  MediaMatchRule,
  MediaPlace,
  MediaRights,
  MediaTarget,
  MediaUse,
  Period as SpiPeriod,
  Plugin,
  Registry,
  Year as SpiYear
}
import util.plugins.{ProviderCalled, Staged}
import util.plugins.guard.{Guarded, PluginCall}

import hearth.kindlings.optics.syntax.*
import munit.{Assertions, FunSuite}

import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

abstract class PluginMediaImportContract extends FunSuite:
  import MediaStoreContract.{first, picture, provider, second}

  protected def fixture[A](use: MediaStoreContract.Fixture => A): A

  private val id = Plugin.Info.Id("fixture-media")
  private val place = MediaPlace(MediaPlace.Id("zz_first"), MediaPlace.Label("First"))
  private val event = MediaEvent(MediaEvent.Id("zz_second"), MediaEvent.Label("Second"))
  private val item = MediaItem(
    MediaItem.Key("picture"),
    MediaItem.Title("Picture"),
    MediaItem.PageUrl("https://example.test/picture"),
    Some(MediaItem.ImageUrl("https://example.test/picture.png")),
    Right(MediaRights(SpiLicence("cc0"), None, None, MediaRights.Credit("Museum")))
  )
  private val context = CollectionImport.Context(Map.empty, Map.empty, Map.empty)
  private def target(value: PictureTarget): ImportTarget = ImportTarget(
    value,
    Some(ImportCheck.Qid("Q1")),
    ImportTarget.Count(0),
    ImportTarget.Count(0),
    ImportTarget.Preference.Other,
    ImportTarget.Mapped.Yes,
    Set.empty
  )
  private def loaded[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  final private class Feed(
      rule: MediaMatchRule,
      rights: MediaRights = MediaRights(SpiLicence("cc0"), None, None, MediaRights.Credit("Museum")),
      supplied: MediaItem = item,
      earlier: Vector[Either[Plugin.Failure, MediaItem]] = Vector.empty
  ) extends MediaCollection:
    private val searched: AtomicReference[Vector[MediaPlace.Id]] = AtomicReference(Vector.empty)
    private val completed: AtomicReference[Vector[MediaItem.Key]] = AtomicReference(Vector.empty)
    def searches: Vector[MediaPlace.Id] = searched.get()
    def completions: Vector[MediaItem.Key] = completed.get()
    def title: MediaCollection.Title = MediaCollection.Title("Fixture")
    def role: MediaItem.Role = MediaItem.Role("image")
    override def matchRule: MediaMatchRule = rule
    override def asks: Set[MediaTarget] = rule match
      case MediaMatchRule.Own => Set(MediaTarget.Places, MediaTarget.Events)
      case MediaMatchRule.Museum | MediaMatchRule.Map(_) | MediaMatchRule.PlaceIds(_) => Set(MediaTarget.Places)
    override def roles: Set[MediaItem.Role] = Set(role, MediaItem.Role("plan"))
    override def requestIntervalMs: MediaCollection.RequestIntervalMs = MediaCollection.RequestIntervalMs(0)
    def search(place: MediaPlace, http: Http^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
      val _ = searched.updateAndGet(_ :+ place.id)
      if place.id == MediaPlace.Id("refused") then Left(Plugin.Failure.Refused(Plugin.Failure.Reason("blocked")))
      else if place.id == MediaPlace.Id("broken-item") then
        Right(Vector(Left(Plugin.Failure.Refused(Plugin.Failure.Reason("blocked")))))
      else Right(earlier :+ Right(supplied))
    override def searchTargets(places: Vector[MediaPlace], events: Vector[MediaEvent], http: Http^): MediaFound =
      val asked = Vector(
        MediaTarget.Id(MediaTarget.Places, MediaTarget.Id.Value("zz_first")),
        MediaTarget.Id(MediaTarget.Events, MediaTarget.Id.Value("zz_second"))
      )
      MediaFound(
        Vector(
          MediaUse(asked.head, supplied, MediaUse.Rank(2), Some(MediaUse.Statement("P18"))),
          MediaUse(
            asked.head,
            supplied.modify(_.role).setTo(Some(MediaItem.Role("plan"))),
            MediaUse.Rank(5),
            Some(MediaUse.Statement("P3311"))
          )
        ),
        asked,
        unanswered = Set(asked.last),
        read = MediaFound.Read(2),
        notTaken = Vector(MediaFound.NotTaken("not a file"))
      )
    override def completeAll(items: Vector[MediaItem], http: Http^): MediaCompleted =
      val _ = completed.updateAndGet(_ ++ items.map(_.key))
      MediaCompleted(items.map(item => item.key -> item.modify(_.rights).setTo(Right(rights))).toMap)

  private def rig(feed: Feed): (PluginCollection^, Vector[Asset.Key] => Unit) =
    val guard = Guarded(Duration.ofSeconds(5), TestDefaults.clock, ProviderCalled.Journal.none)
    val called = guard.media(Staged.Contribution(id, Registry.Id("fixture"), feed))
    val http = new Http:
      def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] = Left(
        Plugin.Failure.Unreachable
      )
    val downloaded = AtomicReference(Vector.empty[Asset.Key])
    val renditions = new PluginCollection.Renditions:
      def download(item: MediaItem): Either[Problems, CollectionImport.Downloaded] =
        val _ = downloaded.updateAndGet(_ :+ Asset.Key.lift.carried(item.key))
        Right(CollectionImport.Downloaded(picture.figure, None))
    val places = Vector(
      place,
      MediaPlace(MediaPlace.Id("refused"), MediaPlace.Label("Refused")),
      MediaPlace(MediaPlace.Id("broken-item"), MediaPlace.Label("Broken")),
      MediaPlace(MediaPlace.Id("later"), MediaPlace.Label("Later"))
    )
    (
      PluginCollection(
        id,
        called,
        loaded(called.describe),
        http,
        PluginCollection.Facts(
          places.map(place => PictureTarget.Place(PictureTarget.Id.lift.carried(place.id)) -> place).toMap,
          Map(second -> event)
        ),
        renditions
      ),
      expected => Assertions.assertEquals(downloaded.get(), expected)
    )

  test("Own imports retain statement ranks, rejudge completions and checkpoint only answered targets"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val feed = Feed(MediaMatchRule.Own)
      val (collection, downloads) = rig(feed)
      val importer =
        MediaImporter(MediaImporter.Rule.Own, LicencePolicy.of(Licence.AllowList("cc0")), MediaImporter.Limit(3), None)
      val work = CollectionImport(importer, collection, world.store, provider = provider, checkProvider = provider)
      val report = loaded(
        work.run(
          Vector(target(first), target(second)),
          context,
          CollectionImport.DryRun.Apply,
          ImportTarget.Refresh.Reuse,
          Creator.unrecorded
        )
      )
      assertEquals(report.written.map(_.saved.size), Some(1))
      assertEquals(report.found.read, CollectionImport.Read(2))
      assertEquals(report.found.notTaken, Vector(CollectionImport.NotTaken("not a file")))
      assertEquals(report.found.asked.map(_.target), Vector(first, second))
      val links = loaded(world.displays.displayed(first, None))
      assertEquals(links.map(_.role).toSet, Set(MediaRole.Image, MediaRole.Plan))
      assertEquals(links.map(_.rank).toSet, Set(DisplayedPicture.Rank(2), DisplayedPicture.Rank(5)))
      assertEquals(loaded(world.imports.checks(provider)).map(_.target), Vector(first))
      assertEquals(feed.completions, Vector(item.key))
      downloads(Vector(picture.key))
    }

  test("unreadable plugin rights retain the provider failure for reports and review"):
    fixture { world =>
      val failure = Plugin.Failure.Invalid(Plugin.Failure.Field("rights"))
      val feed = Feed(MediaMatchRule.Own, supplied = item.modify(_.rights).setTo(Left(failure)))
      val (collection, downloads) = rig(feed)
      val found = loaded(collection.search(Vector(target(first), target(second))))
      assertEquals(found.statements.head.use.record.rights.left.toOption, Some(PluginCall.Problem.Failed(id, failure)))
      downloads(Vector.empty)
      assertEquals(world.imports.checks(provider), Right(Vector.empty))
    }

  test("searched imports rank kept pictures after rejecting earlier provider records"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val dates = SpiPeriod.from(start = SpiYear(-500), end = SpiYear(-400)).getOrElse(fail("fixture dates"))
      val good = item
        .modify(_.period)
        .setTo(Some(dates))
        .modify(_.geography)
        .setTo(
          Vector(MediaItem.Geography.Field("site") -> MediaItem.Geography.Value("Athens"))
        )
      val refused = good
        .modify(_.key)
        .setTo(MediaItem.Key("refused-rights"))
        .modify(_.rights)
        .setTo(
          Right(MediaRights(SpiLicence("all-rights-reserved"), None, None, MediaRights.Credit("Museum")))
        )
      val feed = Feed(MediaMatchRule.Museum, supplied = good, earlier = Vector(Right(refused)))
      val (collection, downloads) = rig(feed)
      val key = Geocode.Key.ofLabel(Place.Label("Athens"))
      val period = Period.from(start = Year(-500L), end = Year(-400L)).getOrElse(fail("domain dates"))
      val context = CollectionImport.Context(
        Map(first -> MediaMatch.Place(PictureTarget.Id("zz_first"), Set(key), Some(period))),
        Map(key -> Set(PictureTarget.Id("zz_first"))),
        Map.empty
      )
      val importer = MediaImporter(
        MediaImporter.Rule.Museum,
        LicencePolicy.of(Licence.AllowList("cc0")),
        MediaImporter.Limit(3),
        None
      )
      val report = loaded(
        CollectionImport(importer, collection, world.store, provider = provider, checkProvider = provider).run(
          Vector(target(first)),
          context,
          CollectionImport.DryRun.Apply,
          ImportTarget.Refresh.Reuse,
          Creator.unrecorded
        )
      )
      assertEquals(report.plan.decisions.size, 2)
      assertEquals(report.plan.kept.map(_.use.record.key), Vector(picture.key))
      assertEquals(loaded(world.displays.displayed(first, None)).map(_.rank), Vector(DisplayedPicture.Rank(0)))
      assertEquals(loaded(world.imports.checks(provider)).map(_.qid), Vector(None))
      downloads(Vector(picture.key))
    }

  test("invalid plugin dates are reported rather than silently made undated"):
    fixture { world =>
      val invalid = SpiPeriod.from(SpiYear(0), SpiYear(10)).getOrElse(fail("fixture period"))
      val feed = Feed(MediaMatchRule.Own, supplied = item.modify(_.period).setTo(Some(invalid)))
      val (collection, downloads) = rig(feed)
      val found = loaded(collection.search(Vector(target(first), target(second))))
      assertEquals(found.statements, Vector.empty)
      assertEquals(found.failed.size, 2)
      downloads(Vector.empty)
      assertEquals(world.imports.checks(provider), Right(Vector.empty))
    }

  test("dry runs neither complete plugin records nor download or publish them"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val feed = Feed(MediaMatchRule.Own)
      val (collection, downloads) = rig(feed)
      val importer =
        MediaImporter(MediaImporter.Rule.Own, LicencePolicy.of(Licence.AllowList("cc0")), MediaImporter.Limit(3), None)
      val report = loaded(
        CollectionImport(importer, collection, world.store, provider = provider, checkProvider = provider).run(
          Vector(target(first), target(second)),
          context,
          CollectionImport.DryRun.Preview,
          ImportTarget.Refresh.Reuse,
          Creator.unrecorded
        )
      )
      assertEquals(report.plan.kept.size, 2)
      assertEquals(feed.completions, Vector.empty)
      downloads(Vector.empty)
      assertEquals(world.imports.checks(provider), Right(Vector.empty))
    }

  test("a licence withdrawn during completion is refused before download"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val feed = Feed(
        MediaMatchRule.Own,
        MediaRights(SpiLicence("all-rights-reserved"), None, None, MediaRights.Credit("Museum"))
      )
      val (collection, downloads) = rig(feed)
      val importer =
        MediaImporter(MediaImporter.Rule.Own, LicencePolicy.of(Licence.AllowList("cc0")), MediaImporter.Limit(3), None)
      val report = loaded(
        CollectionImport(importer, collection, world.store, provider = provider, checkProvider = provider).run(
          Vector(target(first), target(second)),
          context,
          CollectionImport.DryRun.Apply,
          ImportTarget.Refresh.Reuse,
          Creator.unrecorded
        )
      )
      assertEquals(report.failed.size, 2)
      downloads(Vector.empty)
      assertEquals(world.store.known(provider, Vector(picture.key)), Right(Map.empty))
      assertEquals(loaded(world.imports.checks(provider)).map(_.found), Vector(ImportCheck.Count.of(Vector.empty)))
    }

  test("collections sharing stored Commons pictures retain independent checkpoints"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val (collection, downloads) = rig(Feed(MediaMatchRule.Own))
      val importer =
        MediaImporter(MediaImporter.Rule.Own, LicencePolicy.of(Licence.AllowList("cc0")), MediaImporter.Limit(3), None)
      val check = Asset.Provider("commons-depicts")
      val report = loaded(
        CollectionImport(importer, collection, world.store, provider = provider, checkProvider = check).run(
          Vector(target(first), target(second)),
          context,
          CollectionImport.DryRun.Apply,
          ImportTarget.Refresh.Reuse,
          Creator.unrecorded
        )
      )
      assertEquals(report.written.map(_.saved.size), Some(1))
      assertEquals(loaded(world.store.known(provider, Vector(picture.key))).size, 1)
      assertEquals(world.imports.checks(provider), Right(Vector.empty))
      assertEquals(loaded(world.imports.checks(check)).map(_.target), Vector(first))
      downloads(Vector(picture.key))
    }

  test("provider and per-item access refusals stop searched batches without checkpoints"):
    Vector(PictureTarget.Id("refused"), PictureTarget.Id("broken-item")).foreach { refused =>
      fixture { world =>
        val feed = Feed(MediaMatchRule.Museum)
        val (collection, downloads) = rig(feed)
        val found = loaded(
          collection.search(
            Vector(target(PictureTarget.Place(refused)), target(PictureTarget.Place(PictureTarget.Id("later"))))
          )
        )
        assertEquals(feed.searches, Vector(MediaPlace.Id.lift.carried(refused)))
        assertEquals(found.asked.map(_.target), Vector(PictureTarget.Place(refused)))
        assertEquals(found.answered, Vector.empty)
        assert(found.failed.nonEmpty)
        downloads(Vector.empty)
        assertEquals(world.imports.checks(provider), Right(Vector.empty))
      }
    }
