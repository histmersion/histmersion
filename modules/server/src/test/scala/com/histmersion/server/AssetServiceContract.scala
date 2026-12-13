package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.rights.Licence
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.sources.{Put, Source, SourceService}
import domain.media.assets.{Asset, AssetService, Bytes, Mime, Name, NewFigure}

import munit.FunSuite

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

object AssetServiceContract:
  final case class World(sources: SourceService, assets: AssetService)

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
