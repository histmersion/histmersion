package com.histmersion
package server

import domain.catalogue.events.Event
import domain.catalogue.maptiles.{MapTileService, TileCoord, TileFeatures, TileGrid}
import domain.catalogue.places.{CatalogueState, PictureEquivalentsService, Place}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.rights.{Attribution, Licence}
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.sources.SourceService
import domain.media.assets.{
  Asset,
  AssetService,
  CardPicture,
  CardService,
  DisplayedPicture,
  DisplayService,
  MediaMapLayer,
  MediaRole,
  Name,
  NewFigure,
  PictureService,
  PictureTarget,
  ProviderAsset,
  Rights,
  TargetFacts
}
import kernel.boundary.json.Uuid
import util.database.SharedTransactor
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import scala.caps.SharedCapability

abstract class CardServiceContract extends FunSuite, SharedCapability:
  import CardServiceContract.*
  private given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
  protected def fixture[A](use: World => A): A
  private def loaded[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private def save(
      world: World,
      key: Asset.Key,
      target: PictureTarget,
      role: MediaRole,
      rank: DisplayedPicture.Rank,
      thumbnail: Option[NewFigure] = Some(thumb),
      item: Option[DisplayedPicture.Item] = None
  )(using Granted.MediaWrite): Asset =
    val saved = loaded(world.pictures.save(provider(key, thumbnail), target, None, Creator.unrecorded)).asset
    val _ = loaded(
      world.displays.display(DisplayedPicture(saved.uid, target, role, None, item, rank, None), Creator.unrecorded)
    )
    saved

  private def cards(
      world: World,
      target: PictureTarget = own,
      limit: Paging.Size = Paging.Size(20)
  ): Vector[CardPicture] =
    loaded(world.cards.cards(target, PictureEquivalentsService.Kilometres(3.0), limit))

  test("place cards prefer roles, own pictures before equivalents, rank and UID with one row per asset"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val equivalent = save(world, Asset.Key("eq"), nearby, MediaRole.Image, DisplayedPicture.Rank(0))
      val local = save(world, Asset.Key("own"), own, MediaRole.Image, DisplayedPicture.Rank(9))
      val shared = save(world, Asset.Key("shared"), nearby, MediaRole.Image, DisplayedPicture.Rank(0))
      val _ = loaded(
        world.displays.display(
          DisplayedPicture(shared.uid, own, MediaRole.Plan, None, None, DisplayedPicture.Rank(0), None),
          Creator.unrecorded
        )
      )
      assertEquals(
        cards(world).map(card => card.picture.uid -> card.role),
        Vector(local.uid -> MediaRole.Image, equivalent.uid -> MediaRole.Image, shared.uid -> MediaRole.Plan)
      )
      assertEquals(cards(world, limit = Paging.Size(1)).map(_.picture.uid), Vector(local.uid))
      assertEquals(cards(world).head.picture.width, Some(NewFigure.Width(33)))
      assertEquals(cards(world).head.picture.rights, rights)
    }

  test("aliases and exact item matches contribute while non-thumbnail place pictures stay out"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val alias = save(world, Asset.Key("alias"), former, MediaRole.Plan, DisplayedPicture.Rank(0))
      val item = save(
        world,
        Asset.Key("item"),
        other,
        MediaRole.Image,
        DisplayedPicture.Rank(0),
        item = Some(DisplayedPicture.Item("Q1"))
      )
      val _ = save(world, Asset.Key("unrelated"), other, MediaRole.Image, DisplayedPicture.Rank(0))
      val _ = save(world, Asset.Key("unthumbed"), own, MediaRole.Image, DisplayedPicture.Rank(0), thumbnail = None)
      assertEquals(cards(world).map(_.picture.uid), Vector(item.uid, alias.uid))
    }

  test("equal-role cards use rank and then UID rather than the picture's name"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val laterRank = save(world, Asset.Key("A"), own, MediaRole.Image, DisplayedPicture.Rank(2))
      val firstTie = save(world, Asset.Key("é"), own, MediaRole.Image, DisplayedPicture.Rank(1))
      val secondTie = save(world, Asset.Key("Z"), own, MediaRole.Image, DisplayedPicture.Rank(1))
      val ties = Vector(firstTie.uid, secondTie.uid).sortWith(_.precedes(_))
      assertEquals(cards(world).map(_.picture.uid), ties :+ laterRank.uid)
    }

  test("event cards retain role order and source cards keep original-figure thumbnail fallback"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val plan = save(world, Asset.Key("event-plan"), event, MediaRole.Plan, DisplayedPicture.Rank(0))
      val image = save(world, Asset.Key("event-image"), event, MediaRole.Image, DisplayedPicture.Rank(9))
      assertEquals(cards(world, event).map(_.picture.uid), Vector(image.uid, plan.uid))
      val _ = loaded(world.sources.put(Citekey("zq_card"), AssetServiceContract.written, Creator.unrecorded))
      val _ = loaded(
        world.assets.addFigures(
          Asset.Source("zq_card"),
          Vector(AssetServiceContract.figure(Name("figure.png"), 7)),
          Creator.unrecorded
        )
      )
      val figure = loaded(world.assets.detail(Asset.Source("zq_card"), Name("figure.png")))
      val _ = loaded(
        world.displays
          .setSourcePicture(Asset.Source("zq_card"), figure.uid, MediaRole.Illustration, None, Creator.unrecorded)
      )
      assertEquals(
        cards(world, PictureTarget.Source(Asset.Source("zq_card"))).map(card => card.picture.uid -> card.role),
        Vector(figure.uid -> MediaRole.Illustration)
      )
      assertEquals(cards(world, PictureTarget.Place(PictureTarget.Id("missing"))), Vector.empty)
    }

  test("card reads join uncommitted owner writes and observe rollback without publishing a partial card"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val before = cards(world)
      val refused = NonEmptyVector.one(Asset.Problem.MissingSource(Asset.Source("rollback")))
      val result = world.transactions.atomically {
        val saved = save(world, Asset.Key("rollback"), own, MediaRole.Image, DisplayedPicture.Rank(0))
        assertEquals(cards(world).map(_.picture.uid), Vector(saved.uid))
        Left(refused)
      }
      assertEquals(result, Left(refused))
      assertEquals(cards(world), before)
    }

  private def query: MapTileService.Query = MapTileService.Query(
    MapTileService.Layer.Media,
    TileCoord.Zoom(0),
    TileCoord.Column(0L),
    TileCoord.Row(0L)
  )

  private def cut(
      world: World,
      asked: MapTileService.Query = query,
      limit: TileGrid.MaxPoints = TileGrid.MaxPoints(600)
  ): TileFeatures =
    val coordinate =
      TileCoord
        .of(z = asked.zoom, x = asked.column, y = asked.row, maximum = TileCoord.Zoom(11))
        .getOrElse(fail("no coordinate"))
    loaded(world.layer.cut(asked, coordinate, TestLibraryDefaults.tileSettings.grid.modify(_.points).setTo(limit)))

  test("media tiles expose picture metadata and inclusive time, kind, provider and licence filters"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val saved = save(world, Asset.Key("mapped"), own, MediaRole.Image, DisplayedPicture.Rank(0))
      val point = cut(world).points.head
      val properties = point.properties.toMap
      assertEquals(cut(world).points.size, 1)
      assertEquals(
        properties(TileFeatures.Key.Uid),
        TileFeatures.Value.Text(TileFeatures.Text.lift.carried(Uuid.written(saved.uid)))
      )
      assertEquals(properties(TileFeatures.Key.AssetName), TileFeatures.Value.Text(TileFeatures.Text("mapped")))
      assertEquals(properties(TileFeatures.Key.Kind), TileFeatures.Value.Text(TileFeatures.Text("photo")))
      assertEquals(properties(TileFeatures.Key.PeriodStart), TileFeatures.Value.Whole(TileFeatures.Whole(-1600L)))
      assertEquals(properties(TileFeatures.Key.PeriodEnd), TileFeatures.Value.Whole(TileFeatures.Whole(-1200L)))
      assertEquals(properties(TileFeatures.Key.Credit), TileFeatures.Value.Text(TileFeatures.Text("Credit")))
      assert(properties.contains(TileFeatures.Key.ThumbUrl))
      assert(!properties.contains(TileFeatures.Key.Undated))
      val edge = query.modify(_.events.filter.from).setTo(Some(Year(-1200L)))
      assertEquals(cut(world, edge), cut(world))
      assertEquals(cut(world, edge.modify(_.events.filter.from).setTo(Some(Year(-1199L)))).points, Vector.empty)
      assertEquals(cut(world, query.modify(_.events.kind).setTo(Some(Event.Query.Kind("map")))).points, Vector.empty)
      assertEquals(cut(world, query.modify(_.provider).setTo(Some(TileFeatures.Text("commons")))), cut(world))
      assertEquals(cut(world, query.modify(_.provider).setTo(Some(TileFeatures.Text("source")))).points, Vector.empty)
      assertEquals(cut(world, query.modify(_.license).setTo(Some(TileFeatures.Text("CC-BY-4.0")))), cut(world))
      assertEquals(cut(world, query.modify(_.license).setTo(Some(TileFeatures.Text("none")))).points, Vector.empty)
    }

  test("dense media tiles conserve counts and finite date midpoints without expanding picture metadata"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      Vector(Asset.Key("one"), Asset.Key("two"), Asset.Key("three")).foreach { key =>
        val _ = save(world, key, own, MediaRole.Image, DisplayedPicture.Rank(0))
      }
      val grouped = cut(world, limit = TileGrid.MaxPoints(1)).points
      assertEquals(grouped.size, 1)
      val properties = grouped.head.properties.toMap
      assertEquals(properties(TileFeatures.Key.Count), TileFeatures.Value.Whole(TileFeatures.Whole(3L)))
      assertEquals(properties(TileFeatures.Key.MidLo), TileFeatures.Value.Real(TileFeatures.Real(-1400.0)))
      assertEquals(properties(TileFeatures.Key.MidHi), TileFeatures.Value.Real(TileFeatures.Real(-1400.0)))
      assert(!properties.contains(TileFeatures.Key.Uid))
      assertEquals(cut(world).points.size, 3)
    }

  test("media tile tags invalidate after committed writes and preserve the cache across rollback"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val before = loaded(world.tiles.tile(query))
      val saved = save(world, Asset.Key("fresh"), own, MediaRole.Image, DisplayedPicture.Rank(0))
      val after = loaded(world.tiles.tile(query))
      assertNotEquals(before.etag, after.etag)
      assertNotEquals(before.bytes, after.bytes)
      assertEquals(
        loaded(world.tiles.tile(query.modify(_.ifNoneMatch).setTo(Some(after.etag)))).status,
        MapTileService.Status.NotModified
      )
      val refused = NonEmptyVector.one(Asset.Problem.Missing(saved.uid))
      val result = world.transactions.atomically {
        val _ = save(world, Asset.Key("refused"), own, MediaRole.Image, DisplayedPicture.Rank(0))
        assertEquals(cut(world).points.size, 2)
        Left(refused)
      }
      assertEquals(result, Left(refused))
      assertEquals(loaded(world.tiles.tile(query)).etag, after.etag)
      assertEquals(loaded(world.tiles.tile(query)).bytes, after.bytes)
    }

  test("an unchanged display write preserves the media tag and picture bytes"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val saved = save(world, Asset.Key("repeated"), own, MediaRole.Image, DisplayedPicture.Rank(0))
      val before = loaded(world.tiles.tile(query))
      val _ = loaded(
        world.displays.display(
          DisplayedPicture(saved.uid, own, MediaRole.Image, None, None, DisplayedPicture.Rank(0), None),
          Creator.unrecorded
        )
      )
      val after = loaded(world.tiles.tile(query))
      assertEquals(after.bytes, before.bytes)
      assertEquals(after.etag, before.etag)
    }

  test("rights and thumbnail writes invalidate tiles and refresh card dimensions"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val saved = save(world, Asset.Key("updated"), own, MediaRole.Image, DisplayedPicture.Rank(0))
      val before = loaded(world.tiles.tile(query))
      val refreshed = loaded(
        world.pictures.refreshRights(
          saved.uid,
          saved.revision,
          rights.modify(_.statement).setTo(Some(Licence.Statement("CC0"))),
          Creator.unrecorded
        )
      )
      val changed = loaded(world.tiles.tile(query))
      assertNotEquals(changed.etag, before.etag)
      assertNotEquals(changed.bytes, before.bytes)
      assertEquals(cards(world).head.picture.rights.statement, Some(Licence.Statement("CC0")))
      val _ = loaded(
        world.pictures.setThumbnail(
          saved.uid,
          refreshed.revision,
          thumb.modify(_.width).setTo(Some(NewFigure.Width(19))),
          Creator.unrecorded
        )
      )
      val resized = loaded(world.tiles.tile(query))
      assertNotEquals(resized.etag, changed.etag)
      assertEquals(resized.bytes, changed.bytes)
      assertEquals(cards(world).head.picture.width, Some(NewFigure.Width(19)))
    }

  test("polar figures with open dates enter filtered tiles and deletion invalidates them"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val source = Asset.Source("zq_polar")
      val name = Name("polar.png")
      val _ = loaded(world.sources.put(Citekey("zq_polar"), AssetServiceContract.written, Creator.unrecorded))
      val _ = loaded(
        world.assets.addFigures(source, Vector(AssetServiceContract.figure(name, 7)), Creator.unrecorded)
      )
      val before = loaded(world.tiles.tile(query))
      val figure = loaded(world.assets.detail(source, name))
      val _ = loaded(
        world.assets.patch(
          source,
          name,
          Asset.Patch(
            figure.revision,
            kind = Some(Some(Asset.Kind.Figure)),
            caption = None,
            statement = None,
            geometry = Some(Some(Asset.Geometry.point(Place.Point(lat = Place.Lat(90.0), lon = Place.Lon(180.0))))),
            start = None,
            end = Some(Some(Year(-1200L)))
          ),
          Creator.unrecorded
        )
      )
      val changed = loaded(world.tiles.tile(query))
      assertNotEquals(changed.etag, before.etag)
      val properties = cut(world).points.head.properties.toMap
      assertEquals(properties(TileFeatures.Key.PeriodEnd), TileFeatures.Value.Whole(TileFeatures.Whole(-1200L)))
      assert(!properties.contains(TileFeatures.Key.PeriodStart))
      assert(!properties.contains(TileFeatures.Key.ThumbUrl))
      assertEquals(cut(world, query.modify(_.events.filter.from).setTo(Some(Year(-1200L)))).points.size, 1)
      assertEquals(cut(world, query.modify(_.events.filter.from).setTo(Some(Year(-1199L)))).points, Vector.empty)
      assertEquals(cut(world, query.modify(_.provider).setTo(Some(TileFeatures.Text("source")))).points.size, 1)
      val _ = loaded(world.assets.replaceFigures(source, Vector.empty, Creator.unrecorded))
      val removed = loaded(world.tiles.tile(query))
      assertNotEquals(removed.etag, changed.etag)
      assertEquals(removed.bytes, before.bytes)
    }

object CardServiceContract:
  final case class World(
      cards: CardService,
      sources: SourceService,
      assets: AssetService,
      pictures: PictureService,
      displays: DisplayService,
      transactions: SharedTransactor,
      layer: MediaMapLayer,
      tiles: MapTileService
  )
  def own: PictureTarget = PictureTarget.Place(PictureTarget.Id("zz_card"))
  def nearby: PictureTarget = PictureTarget.Place(PictureTarget.Id("zz_nearby"))
  def former: PictureTarget = PictureTarget.Place(PictureTarget.Id("zz_former"))
  def other: PictureTarget = PictureTarget.Place(PictureTarget.Id("zz_other"))
  def event: PictureTarget = PictureTarget.Event(PictureTarget.Id("zz_event"))
  def locations: Map[PictureTarget, TargetFacts.Location] =
    Vector(own, nearby, former, other, event)
      .map(
        _ -> TargetFacts.Location(
          Asset.Period
            .from(start = Some(Year(-1600L)), end = Some(Year(-1200L)))
            .getOrElse(throw AssertionError("no period")),
          Some(Asset.Geometry.point(Place.Point(lat = Place.Lat(40.0), lon = Place.Lon(34.6))))
        )
      )
      .toMap
  def catalogue: CatalogueState = CatalogueState(
    places = Vector(own, nearby)
      .map(target => Place.Id.lift.carried(target.key))
      .map(id =>
        id -> Place(
          id,
          Place.Label("Card Site"),
          Place.Kind("site"),
          Some(Place.Geometry("""{"type":"Point","coordinates":[0,0]}"""))
        )
      )
      .toMap,
    aliases = Map(Place.Alias.Alias("zz_former") -> Place.Id("zz_card")),
    links = Vector(
      Place.Link(
        Place.Id("zz_card"),
        Place.Link.Scheme("wikidata"),
        Place.Link.ExternalId("Q1"),
        Place.Link.Relation("exact_match"),
        Place.Link.ImportSource("fixture"),
        Place.Link.ImportRef("fixture"),
        None
      )
    )
  )
  def thumb: NewFigure = AssetServiceContract
    .figure(Name("thumb.png"), 1)
    .modify(_.width)
    .setTo(Some(NewFigure.Width(33)))
    .modify(_.height)
    .setTo(Some(NewFigure.Height(16)))
  def rights: Rights = Rights(
    Some(Licence.Statement("CC-BY-4.0")),
    Some(Licence.Url("https://example.test/licence")),
    Some(Attribution.Author("Author")),
    Some(Attribution.Credit("Credit"))
  )
  def provider(key: Asset.Key, thumbnail: Option[NewFigure]): ProviderAsset = ProviderAsset(
    Asset.Provider("commons"),
    key,
    AssetServiceContract
      .figure(Name.lift.carried(key), 3)
      .modify(_.width)
      .setTo(Some(NewFigure.Width(100)))
      .modify(_.height)
      .setTo(Some(NewFigure.Height(50))),
    thumbnail,
    rights,
    Asset.Url("https://example.test/picture"),
    None,
    Some(Asset.Kind.Photo)
  )
