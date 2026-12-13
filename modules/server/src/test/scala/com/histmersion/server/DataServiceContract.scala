package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.data.ReindexPort
import domain.library.sources.{ArticleMentions, Body, Put, Source, SourceService}
import util.data.registry.DataService
import util.identity.Ids

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.util.Random

abstract class DataServiceContract extends FunSuite:
  import DataServiceContract.*

  protected def withWorld[A](use: World => A): A

  private def fixture[A](use: World => A): A = withWorld { world =>
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    Vector(Citekey("zz_second"), Citekey("zz_first")).foreach { key =>
      world.put(key, put, creator).fold(problems => fail(problems.toString), _ => ())
    }
    world.rename(Citekey("zz_first"), Citekey("zz_moved"), creator).fold(problems => fail(problems.toString), _ => ())
    use(world)
  }

  private def read(world: World): ReindexPort.Snapshot =
    world.service
      .snapshot()(using Granted.SettingsRead(Principal.Local))
      .fold(problems => fail(problems.toString), identity)

  test("detached owner snapshots retain aliases and provenance and dispatch the real reindex task"):
    fixture { world =>
      val before = read(world)
      assertEquals(before.rows.map(_.source.citekey), Vector(Citekey("zz_moved"), Citekey("zz_second")))
      assertEquals(before.aliases, Vector(Source.Alias(Citekey("zz_first"), Citekey("zz_moved"))))
      assert(before.rows.forall(_.source.creator == creator))
      val written = world.service
        .write(
          expected = before,
          change = ReindexPort.Change(Vector(Citekey("zz_first"))),
          creator = creator
        )(using Granted.SettingsWrite(Principal.Local))
        .fold(problems => fail(problems.toString), identity)
      assertEquals(written.rows.map(_.source), before.rows.map(_.source))
      assertEquals(written.aliases, before.aliases)
      assertEquals(written.rows.map(_.scan), before.rows.map(_.scan))
      assertNotEquals(written.rows.headOption.map(_.body), before.rows.headOption.map(_.body))
      assertEquals(read(world), written)
    }

  test("a refusal after the first owner write rolls the entire batch back"):
    fixture { world =>
      val before = read(world)
      val written = world.service.write(
        expected = before,
        change = ReindexPort.Change(Vector(Citekey("zz_moved"), Citekey("zz_missing"))),
        creator = creator
      )(using Granted.SettingsWrite(Principal.Local))
      assertEquals(written.left.map(_.toVector), Left(Vector(Source.Problem.Missing(Citekey("zz_missing")))))
      assertEquals(read(world), before)
    }

  test("a change through the owning source service refuses a stale detached write"):
    fixture { world =>
      val before = read(world)
      world
        .put(Citekey("zz_second"), put.modify(_.title).setTo(Source.Title("A concurrent title")), creator)(using
          Granted.LibraryWrite(Principal.Local)
        )
        .fold(problems => fail(problems.toString), _ => ())
      val changed = read(world)
      val written = world.service.write(
        expected = before,
        change = ReindexPort.Change(Vector(Citekey("zz_moved"))),
        creator = creator
      )(using Granted.SettingsWrite(Principal.Local))
      assertEquals(written.left.map(_.toVector), Left(Vector(ReindexPort.Refusal.Stale)))
      assertEquals(read(world), changed)
    }

object DataServiceContract:
  trait World:
    def service: DataService[ReindexPort.Snapshot, ReindexPort.Change]
    def put(citekey: Citekey, put: Put, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Source]
    def rename(citekey: Citekey, to: Citekey, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Unit]

  def creator: Creator = Creator.Manual(Creator.Part.Unrecorded)

  def put: Put = SourceReferralContract.written
    .modify(_.body)
    .setTo(
      Some(Body.Text("A long first paragraph with a substantial amount of text.\n\nAnother paragraph has more text.\n"))
    )

  def site: SourceService.Site = SourceService.Site(
    clock = TestComposition.clock,
    passages = TestComposition.passages,
    fullText = Body.Length(60000),
    chunk = Body.Length(4000),
    mentions = ArticleMentions.none,
    ids = Ids(TestComposition.clock, Random(81)),
    origin = TestComposition.origin
  )
