package com.histmersion
package server

import config.plugins.PluginsConfig
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.rights.Licence
import domain.kernel.time.{Period, Year}
import domain.media.assets.{Asset, NewFigure}
import domain.media.imports.{
  CollectionImport,
  ImportCheck,
  ImportProvider,
  ImportSnapshot,
  ImportTarget,
  MediaRecord,
  PluginRenditions
}
import kernel.boundary.text.Show.shown
import plugin.api.{
  Http as SpiHttp,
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
  Registry
}
import util.http.{Header, Http, Response, Status}
import util.nonempty.NonEmptyVector
import util.plugins.{PluginSet, ProviderCalled, Staged}
import util.plugins.guard.Guarded
import util.runtime.Live
import util.storage.Content

import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import org.ekrich.config.ConfigFactory

import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

abstract class RegisteredMediaContract extends FunSuite:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A

  private val plugin = Plugin.Info(Plugin.Info.Id("media-depicts"), Plugin.Info.Version("fixture"), Plugin.Spi.current)
  private val target = MediaStoreContract.first
  private val candidate = ImportTarget(
    target,
    Some(ImportCheck.Qid("Q1")),
    ImportTarget.Count(1),
    ImportTarget.Count(1),
    ImportTarget.Preference.Site,
    ImportTarget.Mapped.Yes,
    Set.empty
  )
  private val span = Period.from(start = Year(-500L), end = Year(300L)).toOption.get
  private val facts = ImportSnapshot.Facts(
    ImportSnapshot.Label("First"),
    candidate.qid,
    Some(Place.Point(Place.Lat(40.0), Place.Lon(34.6))),
    Some(span),
    Vector(MediaRecord.ExternalId(MediaRecord.ExternalId.Scheme("pleiades"), MediaRecord.ExternalId.Id("1")))
  )
  private val context = CollectionImport.Context(Map.empty, Map.empty, Map.empty, Map(target -> facts))
  private val item = MediaItem(
    MediaItem.Key("picture"),
    MediaItem.Title("Picture"),
    MediaItem.PageUrl("https://commons.wikimedia.org/page"),
    Some(MediaItem.ImageUrl("https://upload.wikimedia.org/picture.png")),
    Right(MediaRights(SpiLicence("cc0"), None, None, MediaRights.Credit("Museum")))
  )

  private def loaded[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  final private class Feed extends MediaCollection:
    private val seen: AtomicReference[Vector[MediaPlace]] = AtomicReference(Vector.empty)
    def places: Vector[MediaPlace] = seen.get()
    def title: MediaCollection.Title = MediaCollection.Title("Fixture")
    def role: MediaItem.Role = MediaItem.Role("image")
    override def matchRule: MediaMatchRule = MediaMatchRule.Own
    override def requestIntervalMs: MediaCollection.RequestIntervalMs = MediaCollection.RequestIntervalMs(0)
    override def asks: Set[MediaTarget] = Set(MediaTarget.Places, MediaTarget.Events)
    def search(place: MediaPlace, http: SpiHttp^): Either[Plugin.Failure, Vector[Either[Plugin.Failure, MediaItem]]] =
      Right(Vector.empty)
    override def searchTargets(places: Vector[MediaPlace], events: Vector[MediaEvent], http: SpiHttp^): MediaFound =
      seen.set(places)
      val id = MediaTarget.Id(MediaTarget.Places, MediaTarget.Id.Value.lift.carried(places.head.id))
      MediaFound(Vector(MediaUse(id, item, MediaUse.Rank(0))), Vector(id))

  private def adapter(
      world: MediaStoreContract.Fixture,
      feed: Feed,
      outbound: Http,
      policy: Licence.AllowList,
      names: Vector[Registry.Id] = Vector(Registry.Id("depicts"))
  ): RegisteredMedia^ =
    val generation = PluginSet.empty
      .modify(_.plugins)
      .setTo(Vector(PluginSet.Entry(plugin, PluginSet.Status.Registered)))
      .modify(_.media)
      .setTo(names.map(name => Staged.Contribution(plugin.id, name, feed)))
    val thumbnails = new NewFigure.Thumbnails:
      def thumbnail(figure: NewFigure): Either[Problems, NewFigure] = Right(figure)
    RegisteredMedia(
      Live.fixed(generation),
      PluginsConfig.of(ConfigFactory.empty, Map.empty),
      getClass.getClassLoader,
      Guarded(Duration.ofSeconds(5L), TestDefaults.clock, ProviderCalled.Journal.none),
      outbound,
      TestDefaults.clock,
      world.store,
      _ => Right(policy),
      PluginRenditions.Limit(1024L),
      MediaTrafficFixture.settings,
      MediaTrafficFixture.waiting,
      thumbnails
    )

  test("retained guarded collections project catalogue facts and commit with distinct provider and check names"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val calls = AtomicReference(Vector.empty[String])
      val outbound = Http.scripted(request =>
        val _ = calls.updateAndGet(_ :+ request.url.shown)
        Right(
          Response(
            Status(200),
            Vector(Header(Header.Name("Content-Type"), Header.Value("image/png"))),
            Content.from(Vector[Byte](1, 2, 3).iterator)
          )
        )
      )
      val feed = Feed()
      val service = adapter(world, feed, outbound, Licence.AllowList("cc0"))
      val description = loaded(service.describe(ImportProvider.Name("depictions")))
      assertEquals(description.selection, ImportTarget.Selection.Wikidata)
      assertEquals(description.provider.stored, Asset.Provider("wikimedia-commons"))
      val report = loaded(
        service.part(
          description.provider.check,
          Vector(candidate),
          context,
          CollectionImport.DryRun.Apply,
          ImportTarget.Refresh.Reuse,
          Creator.unrecorded
        )
      )
      assertEquals(report.written.map(_.saved.size), Some(1))
      assertEquals(report.failed, Vector.empty)
      val place = feed.places.head
      assertEquals(place.label, MediaPlace.Label("First"))
      assertEquals(place.wikidata.map(_.plain), Some("Q1"))
      assertEquals(place.lat.map(_.plain), Some(40.0))
      assertEquals(place.lon.map(_.plain), Some(34.6))
      assertEquals(place.period.map(p => (p.start.plain, p.end.plain)), Some((-500, 300)))
      assertEquals(place.ids.map((scheme, id) => (scheme.plain, id.plain)), Vector("pleiades" -> "1"))
      assertEquals(calls.get(), Vector("https://upload.wikimedia.org/picture.png"))
      assertEquals(loaded(world.imports.checks(description.provider.check)).map(_.target), Vector(target))
      assertEquals(world.imports.checks(description.provider.stored), Right(Vector.empty))
      assertEquals(loaded(world.store.known(description.provider.stored, Vector(Asset.Key("picture")))).size, 1)
    }

  test("host licence policy refuses a collection picture before any network call"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val outbound = Http.scripted(_ => throw AssertionError("a refused picture must not be downloaded"))
      val service = adapter(world, Feed(), outbound, Licence.AllowList("public-domain"))
      val report = loaded(
        service.part(
          Asset.Provider("depicts"),
          Vector(candidate),
          context,
          CollectionImport.DryRun.Apply,
          ImportTarget.Refresh.Reuse,
          Creator.unrecorded
        )
      )
      assertEquals(report.plan.kept, Vector.empty)
      assertEquals(report.written.map(_.saved), Some(Vector.empty))
      assertEquals(
        loaded(world.imports.checks(Asset.Provider("wikimedia-commons-depicts"))).map(_.found),
        Vector(ImportCheck.Count(0))
      )
      assert(service.describe(ImportProvider.Name("missing")).isLeft)
    }

  test("the original unknown-provider refusal retains the complete ordered catalogue without traffic or writes"):
    fixture { world =>
      val service = adapter(
        world,
        Feed(),
        Http.scripted(_ => throw AssertionError("an unknown provider must not send a request")),
        Licence.AllowList("cc0"),
        Vector(Registry.Id("zq-search"), Registry.Id("zq-own"))
      )
      val refused = service.resolve(ImportProvider.Name("zq-nothing")).left.toOption.getOrElse(fail("not refused"))
      val available =
        ImportProvider.known(Vector(ImportProvider.Name("zq-search"), ImportProvider.Name("zq-own"))).map(_.name)
      assertEquals(
        refused.toVector,
        Vector(ImportProvider.Problem.Unknown(ImportProvider.Name("zq-nothing"), available))
      )
      assertEquals(available.distinct, available)
      Vector("wikidata", "depicts", "europeana", "zq-own", "zq-search").foreach { name =>
        assert(available.map(_.shown).contains(name), name)
      }
      val text = MediaAnswers().wire(refused.toVector.head).text.shown
      assert(text.contains("'zq-nothing'"), text)
      assert(text.contains(available.map(_.shown).mkString(", ")), text)
      assertEquals(
        service.describe(ImportProvider.Name("commons")),
        Left(NonEmptyVector.one(ImportProvider.Problem.Unavailable(ImportProvider.Name("wikidata"))))
      )
      assertEquals(world.imports.checks(Asset.Provider("zq-own")), Right(Vector.empty))
      assertEquals(world.imports.checks(Asset.Provider("zq-search")), Right(Vector.empty))
    }
