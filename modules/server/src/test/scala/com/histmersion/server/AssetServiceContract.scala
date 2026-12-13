package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.rights.{Attribution, Licence}
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.sources.{Put, Source, SourceService}
import domain.media.assets.{
  Asset,
  AssetService,
  Bytes,
  DisplayedPicture,
  DisplayService,
  MediaRole,
  Mime,
  Name,
  NewFigure,
  PictureService,
  PictureTarget,
  ProviderAsset,
  Rights,
  TargetFacts
}
import util.runtime.Scope

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import scala.caps.SharedCapability

abstract class AssetServiceContract extends FunSuite:
  import AssetServiceContract.*

  protected def withWorld[A](refusing: Boolean)(use: World => A): A

  private def admitted[A](refusing: Boolean = false)(work: World => Granted.MediaWrite ?=> A): A =
    withWorld(refusing) { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val _ = loaded(world.sources.put(key, written, creator))
      work(world)
    }

  private def loaded[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private def figures(world: World): Vector[Asset] = loaded(world.assets.figures(source))

  test("additive figures deduplicate names and hashes, preserve existing bytes and touch the source"):
    admitted() { world =>
      val before = loaded(world.sources.get(key))
      val first = figure(Name("a.png"), 1)
      val second = figure(Name("b.png"), 2)
      assertEquals(
        loaded(
          world.assets.addFigures(source, Vector(second, first, figure(Name("duplicate.png"), 1)), creator)
        ).accepted,
        AssetService.Count.Accepted(2)
      )
      val stored = figures(world)
      assertEquals(stored.map(_.figure), Vector(first, second))
      assertEquals(loaded(world.assets.show(stored.head.uid)).figure, first)
      assertEquals(loaded(world.assets.detail(source, first.name)).figure, first)
      val _ = loaded(world.assets.addFigures(source, Vector(figure(first.name, 3)), creator))
      assertEquals(figures(world).map(_.figure), Vector(first, second))
      assertEquals(figures(world).map(_.uid), stored.map(_.uid))
      assertEquals(figures(world).map(_.provenance.creator), Vector(creator, creator))
      assert(loaded(world.sources.get(key)).updated != before.updated)
    }

  test("replacement retains identity across a hash rename and changes bytes under a retained name"):
    admitted() { world =>
      val a = figure(Name("a.png"), 1)
      val b = figure(Name("b.png"), 2)
      val _ = loaded(world.assets.addFigures(source, Vector(a, b, figure(Name("gone.png"), 3)), creator))
      val original = figures(world)
      val uidA = original.find(_.figure.name == a.name).getOrElse(fail("no a")).uid
      val uidB = original.find(_.figure.name == b.name).getOrElse(fail("no b")).uid
      val moved = figure(Name("c.png"), 2)
      val changed = figure(a.name, 4)
      val _ = loaded(world.assets.replaceFigures(source, Vector(moved, changed), creator))
      assertEquals(figures(world).map(_.figure), Vector(changed, moved))
      assertEquals(loaded(world.assets.detail(source, changed.name)).uid, uidA)
      assertEquals(loaded(world.assets.detail(source, moved.name)).uid, uidB)
      original.filter(_.figure.name != Name("gone.png")).foreach { previous =>
        val name = if previous.figure.name == a.name then changed.name else moved.name
        assert(world.assets.patch(source, name, patch(previous), creator).isLeft)
      }
      assert(world.assets.detail(source, Name("gone.png")).isLeft)
      val _ = loaded(world.assets.replaceFigures(source, Vector.empty, creator))
      assertEquals(figures(world), Vector.empty)
    }

  test("one-sided patches preserve bounds, reject inversions atomically and reject stale revisions"):
    admitted() { world =>
      val figureA = figure(Name("a.png"), 1)
      val _ = loaded(world.assets.addFigures(source, Vector(figureA), creator))
      val original = loaded(world.assets.detail(source, figureA.name))
      val start = loaded(world.assets.patch(source, figureA.name, patch(original, start = Some(Year(-1600L))), creator))
      assertEquals(start.period.start, Some(Year(-1600L)))
      assertEquals(start.period.end, None)
      val end = loaded(world.assets.patch(source, figureA.name, patch(start, end = Some(Year(-1200L))), creator))
      assertEquals(end.period.start, Some(Year(-1600L)))
      assertEquals(end.period.end, Some(Year(-1200L)))
      assert(world.assets.patch(source, figureA.name, patch(original), creator).isLeft)
      val inverted = Asset.Patch(
        revision = end.revision,
        kind = Some(Asset.Kind.Map),
        caption = Some(Asset.Caption("Refused description")),
        statement = Some(Licence.Statement("CC-BY-4.0")),
        geometry = Some(Asset.Geometry("POINT(1 2)")),
        start = None,
        end = Some(Year(-1700L))
      )
      assert(world.assets.patch(source, figureA.name, inverted, creator).isLeft)
      val unchanged = loaded(world.assets.detail(source, figureA.name))
      assertEquals(unchanged.period, end.period)
      assertEquals(unchanged.caption, end.caption)
      assertEquals(unchanged.kind, end.kind)
      assertEquals(unchanged.geometry, end.geometry)
      assertEquals(unchanged.rights.statement, end.rights.statement)
      assertEquals(unchanged.revision, end.revision)
      assertEquals(unchanged.figure, original.figure)
      assertEquals(unchanged.provenance.creator, original.provenance.creator)
    }

  test("figure ordering uses code points under a linguistic database collation"):
    admitted() { world =>
      val ordered =
        Vector(Name("!.png"), Name("A.png"), Name("a.png"), Name("á.png"), Name("\ue000.png"), Name("𐎀.png"))
      val incoming = ordered.zipWithIndex.map((name, index) => figure(name, index))
      val _ = loaded(world.assets.addFigures(source, incoming.reverse, creator))
      assertEquals(figures(world).map(_.figure.name), ordered)
      assertEquals(figures(world).map(_.uid), figures(world).map(_.uid))
    }

  test("a source-touch refusal rolls back every inserted figure and the source's timestamp"):
    admitted(refusing = true) { world =>
      val before = loaded(world.sources.get(key))
      assert(
        world.assets.addFigures(source, Vector(figure(Name("a.png"), 1), figure(Name("b.png"), 2)), creator).isLeft
      )
      assertEquals(figures(world), Vector.empty)
      assertEquals(loaded(world.sources.get(key)).updated, before.updated)
    }

  test("missing sources and figures are refused; an empty additive upload remains empty"):
    admitted() { world =>
      assert(
        world.assets.addFigures(Asset.Source("zqmissing2000_source"), Vector(figure(Name("a.png"), 1)), creator).isLeft
      )
      assert(world.assets.detail(source, Name("absent.png")).isLeft)
      assertEquals(
        loaded(world.assets.addFigures(source, Vector.empty, creator)).accepted,
        AssetService.Count.Accepted(0)
      )
      assertEquals(figures(world), Vector.empty)
    }

  test(
    "provider refresh preserves identity, creator, kind and first location while replacing binary and rights fields"
  ):
    admitted() { world =>
      val first = provider(Asset.Provider("zq-provider"), Asset.Key("zq-picture"), 1)
      assertEquals(loaded(world.pictures.known(first.provider, Vector(first.key))), Map.empty)
      val inserted = loaded(world.pictures.save(first, place, None, creator))
      assertEquals(inserted.change, Asset.Saved.Change.Inserted)
      assertEquals(inserted.asset.geometry, locations(place).geometry)
      assertEquals(inserted.asset.period, locations(place).period)
      val next = provider(first.provider, first.key, 2)
      val updated = loaded(world.pictures.save(next, event, Some(inserted.asset.revision), Creator.Unknown(None)))
      assertEquals(updated.change, Asset.Saved.Change.Updated)
      assertEquals(updated.asset.uid, inserted.asset.uid)
      assertEquals(updated.asset.provenance.creator, creator)
      assertEquals(updated.asset.provenance.created, inserted.asset.provenance.created)
      assertEquals(updated.asset.kind, inserted.asset.kind)
      assertEquals(updated.asset.geometry, inserted.asset.geometry)
      assertEquals(updated.asset.period, inserted.asset.period)
      assertEquals(updated.asset.figure, next.figure)
      assertEquals(updated.asset.rights, next.rights)
      assertEquals(
        updated.asset.origin,
        Asset.Origin.Provider(next.provider, next.key, page = Some(next.page), original = next.original)
      )
      assertEquals(loaded(world.pictures.file(updated.asset.uid)), next.figure)
      assertEquals(
        loaded(world.pictures.known(first.provider, Vector(first.key))).get(first.key),
        Some(Asset.Known(updated.asset.uid, updated.asset.revision, next.rights))
      )
      assert(world.pictures.save(first, place, Some(inserted.asset.revision), creator).isLeft)
    }

  test("thumbnail setters and revoked-rights refresh retain original bytes and reject stale edits"):
    admitted() { world =>
      val first = provider(Asset.Provider("zq-provider"), Asset.Key("zq-picture"), 1)
      val inserted = loaded(world.pictures.save(first, place, None, creator)).asset
      assert(world.pictures.thumbnail(inserted.uid).isLeft)
      val thumbnail = figure(first.figure.name, 9)
      val pictured = loaded(world.pictures.setThumbnail(inserted.uid, inserted.revision, thumbnail, creator))
      assertEquals(loaded(world.pictures.thumbnail(inserted.uid)), thumbnail)
      val revoked =
        Rights(statement = Some(Licence.Statement("All rights reserved")), url = None, author = None, credit = None)
      val refreshed = loaded(world.pictures.refreshRights(inserted.uid, pictured.revision, revoked, creator))
      assertEquals(refreshed.figure, first.figure)
      assertEquals(refreshed.thumbnail, Some(thumbnail))
      assertEquals(refreshed.rights, revoked)
      assertEquals(refreshed.provenance.creator, inserted.provenance.creator)
      assert(world.pictures.setThumbnail(inserted.uid, inserted.revision, figure(first.figure.name, 8), creator).isLeft)
      assertEquals(loaded(world.pictures.thumbnail(inserted.uid)), thumbnail)
    }

  test("a source's figure and local covers fall back to their own bytes; missing targets publish no provider row"):
    admitted() { world =>
      val sourceFigure = figure(Name("source.png"), 5)
      val _ = loaded(world.assets.addFigures(source, Vector(sourceFigure), creator))
      assertEquals(loaded(world.pictures.thumbnail(figures(world).head.uid)), sourceFigure)
      Vector(Asset.Provider("calibre"), Asset.Provider("open-library")).foreach { owner =>
        val cover = provider(owner, Asset.Key("zq-cover"), 3)
        val saved = loaded(world.pictures.save(cover, PictureTarget.Source(source), None, creator)).asset
        assertEquals(saved.period, Asset.Period.open)
        assertEquals(saved.geometry, None)
        assertEquals(loaded(world.pictures.thumbnail(saved.uid)), cover.figure)
      }
      val refused = provider(Asset.Provider("zq-provider"), Asset.Key("zq-missing"), 4)
      assert(world.pictures.save(refused, PictureTarget.Event(PictureTarget.Id("zq_absent")), None, creator).isLeft)
      assertEquals(loaded(world.pictures.known(refused.provider, Vector(refused.key))), Map.empty)
    }

  test("competing rights refreshes from one revision commit exactly one edit"):
    admitted() { world =>
      val first = provider(Asset.Provider("zq-provider"), Asset.Key("zq-race"), 1)
      val saved = loaded(world.pictures.save(first, place, None, creator)).asset
      val a = Rights(Some(Licence.Statement("CC0-1.0")), None, None, Some(Attribution.Credit("First edit")))
      val b = Rights(Some(Licence.Statement("CC-BY-4.0")), None, None, Some(Attribution.Credit("Second edit")))
      val race = Race(world.pictures, summon[Granted.MediaWrite])
      val by = creator
      val results = Scope.supervisedWith(race) {
        val one = Scope.fork(race.pictures.refreshRights(saved.uid, saved.revision, a, by)(using race.authority))
        val two = Scope.fork(race.pictures.refreshRights(saved.uid, saved.revision, b, by)(using race.authority))
        Vector(one.join(), two.join())
      }
      assertEquals(results.count(_.isRight), 1)
      assertEquals(results.count(_.isLeft), 1)
      val stored = loaded(world.assets.show(saved.uid))
      assertEquals(results.flatMap(_.toOption).map(_.rights), Vector(stored.rights))
      assertEquals(stored.figure, first.figure)
    }

  test("display links upsert their metadata and retain a matching basis when none replaces it"):
    admitted() { world =>
      val _ = loaded(world.assets.addFigures(source, Vector(figure(Name("a.png"), 1)), creator))
      val stored = figures(world).head
      val link = DisplayedPicture(
        stored.uid,
        place,
        MediaRole.Image,
        Some(DisplayedPicture.Property("P18")),
        Some(DisplayedPicture.Item("Q1")),
        DisplayedPicture.Rank(1),
        Some(DisplayedPicture.Basis("own"))
      )
      assertEquals(loaded(world.displays.display(link, creator)), DisplayedPicture.Change.Inserted)
      val next = link
        .modify(_.property)
        .setTo(None)
        .modify(_.item)
        .setTo(Some(DisplayedPicture.Item("Q2")))
        .modify(_.rank)
        .setTo(DisplayedPicture.Rank(2))
        .modify(_.basis)
        .setTo(None)
      assertEquals(loaded(world.displays.display(next, creator)), DisplayedPicture.Change.Updated)
      val expected = next.modify(_.basis).setTo(link.basis)
      assertEquals(loaded(world.displays.links(stored.uid)), Vector(expected))
      assertEquals(loaded(world.displays.displayed(place, Some(MediaRole.Image))), Vector(expected))
      val refused = next.modify(_.target).setTo(PictureTarget.Event(PictureTarget.Id("zq_absent")))
      assert(world.displays.display(refused, creator).isLeft)
      assertEquals(loaded(world.displays.links(stored.uid)), Vector(expected))
    }

  test("source selection replaces only its role and preserves an existing link's rank, item and basis"):
    admitted() { world =>
      val _ =
        loaded(world.assets.addFigures(source, Vector(figure(Name("a.png"), 1), figure(Name("b.png"), 2)), creator))
      val a = figures(world).head
      val b = figures(world).last
      val existing = DisplayedPicture(
        a.uid,
        PictureTarget.Source(source),
        MediaRole.Cover,
        Some(DisplayedPicture.Property("P18")),
        Some(DisplayedPicture.Item("Q1")),
        DisplayedPicture.Rank(7),
        Some(DisplayedPicture.Basis("own"))
      )
      val _ = loaded(world.displays.display(existing, creator))
      val selected = loaded(
        world.displays
          .setSourcePicture(source, a.uid, MediaRole.Cover, Some(DisplayedPicture.Property("P279")), creator)
      )
      assertEquals(selected.rank, existing.rank)
      assertEquals(selected.item, existing.item)
      assertEquals(selected.basis, existing.basis)
      val retained = existing.modify(_.target).setTo(place)
      val _ = loaded(world.displays.display(retained, creator))
      val _ = loaded(world.displays.setSourcePicture(source, b.uid, MediaRole.Cover, None, creator))
      assertEquals(loaded(world.displays.sourcePicture(source, MediaRole.Cover)).map(_.uid), Some(b.uid))
      assertEquals(loaded(world.displays.links(a.uid)), Vector(retained))
      assertEquals(
        loaded(world.displays.displayed(PictureTarget.Source(source), Some(MediaRole.Cover))).map(_.asset),
        Vector(b.uid)
      )
    }

  test("conversion preserves displayed links to a renamed figure and cascades deleted figures"):
    admitted() { world =>
      val _ =
        loaded(world.assets.addFigures(source, Vector(figure(Name("a.png"), 1), figure(Name("b.png"), 2)), creator))
      val a = figures(world).head
      val b = figures(world).last
      val _ = loaded(
        world.displays
          .display(DisplayedPicture(a.uid, place, MediaRole.Image, None, None, DisplayedPicture.Rank(0), None), creator)
      )
      val _ = loaded(world.displays.setSourcePicture(source, b.uid, MediaRole.Illustration, None, creator))
      val moved = figure(Name("c.png"), 2)
      val _ = loaded(world.assets.replaceFigures(source, Vector(moved), creator))
      val selected =
        loaded(world.displays.sourcePicture(source, MediaRole.Illustration)).getOrElse(fail("no illustration"))
      assertEquals(selected.uid, b.uid)
      assertEquals(selected.figure, moved)
      assertEquals(loaded(world.displays.displayed(place, None)), Vector.empty)
      assert(world.displays.links(a.uid).isLeft)
      assert(world.displays.setSourcePicture(source, a.uid, MediaRole.Cover, None, creator).isLeft)
    }

  test("nested display lists keep code-point target order under the database's ICU collation"):
    admitted() { world =>
      val _ = loaded(world.assets.addFigures(source, Vector(figure(Name("a.png"), 1)), creator))
      val stored = figures(world).head
      orderedTargets.reverse.foreach { target =>
        val _ = loaded(
          world.displays.display(
            DisplayedPicture(stored.uid, target, MediaRole.Image, None, None, DisplayedPicture.Rank(0), None),
            creator
          )
        )
      }
      assertEquals(loaded(world.displays.links(stored.uid)).map(_.target), orderedTargets)
      assertEquals(loaded(world.displays.links(stored.uid)).map(_.target), orderedTargets)
    }

  test("concurrent source picture selections publish exactly one selected asset"):
    admitted() { world =>
      val _ =
        loaded(world.assets.addFigures(source, Vector(figure(Name("a.png"), 1), figure(Name("b.png"), 2)), creator))
      val a = figures(world).head
      val b = figures(world).last
      val race = SelectionRace(world.displays, summon[Granted.MediaWrite])
      val key = source
      val by = creator
      val results = Scope.supervisedWith(race) {
        val one =
          Scope.fork(race.displays.setSourcePicture(key, a.uid, MediaRole.Cover, None, by)(using race.authority))
        val two =
          Scope.fork(race.displays.setSourcePicture(key, b.uid, MediaRole.Cover, None, by)(using race.authority))
        Vector(one.join(), two.join())
      }
      assert(results.forall(_.isRight))
      val selected = loaded(world.displays.displayed(PictureTarget.Source(source), Some(MediaRole.Cover)))
      assertEquals(selected.size, 1)
      assert(Set(a.uid, b.uid).contains(selected.head.asset))
    }

object AssetServiceContract:
  final class Race(val pictures: PictureService, val authority: Granted.MediaWrite) extends SharedCapability
  final class SelectionRace(val displays: DisplayService, val authority: Granted.MediaWrite) extends SharedCapability

  final case class World(
      sources: SourceService,
      assets: AssetService,
      pictures: PictureService,
      displays: DisplayService
  )

  def place: PictureTarget = PictureTarget.Place(PictureTarget.Id("zq_place"))
  def event: PictureTarget = PictureTarget.Event(PictureTarget.Id("zq_event"))
  def orderedTargets: Vector[PictureTarget] = Vector(
    PictureTarget.Id("zq_A"),
    PictureTarget.Id("zq_a"),
    PictureTarget.Id("zq_á"),
    PictureTarget.Id("zq_\ue000"),
    PictureTarget.Id("zq_𐎀")
  ).map(PictureTarget.Place(_))

  def locations: Map[PictureTarget, TargetFacts.Location] = Map(
    place -> TargetFacts.Location(
      Asset.Period
        .from(start = Some(Year(-1600L)), end = Some(Year(-1200L)))
        .getOrElse(throw IllegalStateException("period")),
      Some(Asset.Geometry("POINT(34.5 40)"))
    ),
    event -> TargetFacts.Location(Asset.Period.open, Some(Asset.Geometry("POINT(35.5 39.2)")))
  ) ++ orderedTargets.map(_ -> TargetFacts.Location(Asset.Period.open, None)).toMap

  def provider(owner: Asset.Provider, key: Asset.Key, tag: Int): ProviderAsset =
    ProviderAsset(
      owner,
      key,
      figure(if tag == 1 then Name("provider.png") else Name("provider-next.png"), tag),
      None,
      if tag == 1 then Rights(Some(Licence.Statement("CC0-1.0")), None, None, None)
      else
        Rights(
          Some(Licence.Statement("CC-BY-4.0")),
          Some(Licence.Url("https://creativecommons.org/licenses/by/4.0/")),
          Some(Attribution.Author("Synthetic collection")),
          Some(Attribution.Credit("Synthetic credit"))
        )
      ,
      page = if tag == 1 then Asset.Url("https://example.test/picture") else Asset.Url("https://example.test/next"),
      original = if tag == 1 then Some(Asset.Url("https://example.test/original")) else None,
      kind = Some(if tag == 1 then Asset.Kind.Photo else Asset.Kind.Map)
    )

  def key: Citekey = Citekey("zqfig2001_tell")
  def source: Asset.Source = Asset.Source.lift.carried(key)
  def creator: Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))

  def figure(name: Name, tag: Int): NewFigure =
    NewFigure(name, Mime("image/png"), Bytes.from(Vector(tag.toByte, 42.toByte)), None, None)

  def patch(asset: Asset, start: Option[Year] = None, end: Option[Year] = None): Asset.Patch =
    Asset.Patch(
      revision = asset.revision,
      kind = Some(Asset.Kind.Plan),
      caption = Some(Asset.Caption("A plan")),
      statement = Some(Licence.Statement("CC0-1.0")),
      geometry = None,
      start = start,
      end = end
    )

  def written: Put = Put(
    title = Source.Title("Synthetic figures"),
    authors = Vector.empty,
    doi = None,
    year = None,
    venue = None,
    status = None,
    topics = Vector.empty,
    regions = Vector.empty,
    tags = Vector.empty,
    period = None,
    summary = None,
    body = None,
    notes = None,
    citedBy = None,
    influential = None,
    provenance = None,
    calibre = None,
    findings = Vector.empty,
    edges = Vector.empty
  )
