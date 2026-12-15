package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryState}
import domain.library.sources.{Deletion, Samples, Source, SourceService}
import domain.media.assets.{Asset, AssetService, DisplayService, MediaRole, Mime, Name, PictureTarget}
import domain.media.covers.{CoverCandidates, CoverChoice}
import domain.media.imports.{ImportCheck, ImportService}
import util.database.SharedTransactor
import util.identity.Record
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.Instant

abstract class CoverCandidatesContract extends FunSuite:
  import CoverCandidatesContract.*

  protected def fixture[A](use: World => A): A

  private def loaded[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  test(
    "Calibre candidates include identifier-free sources and preserve the original numeric-id filter and total order"
  ):
    fixture { world =>
      val selected = loaded(world.candidates.calibre(query))
      assertEquals(selected.map(_.source), localNames)
      assertEquals(
        selected.map(_.calibre),
        Vector(
          Some(CoverCandidates.Calibre("42")),
          Some(CoverCandidates.Calibre("99")),
          Some(CoverCandidates.Calibre("7"))
        )
      )
      assertEquals(selected.last.isbn, None)
      assertEquals(selected.last.oclc, None)
      assertEquals(
        loaded(world.candidates.calibre(query.modify(_.limit).setTo(CoverCandidates.Limit(1)))).map(_.source),
        localNames.take(1)
      )
      assertEquals(loaded(world.candidates.covers(query)).map(_.source), names)
    }

  test("Calibre selection ignores remote checkpoints and excludes selected covers unless refreshed"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val source = localNames.head
      val _ = loaded(
        world.imports
          .checked(Asset.Provider("open-library"), PictureTarget.Source(source), ImportCheck.Count(0), None, creator)
      )
      assertEquals(loaded(world.candidates.calibre(query)).map(_.source), localNames)
      val _ =
        loaded(world.assets.addFigures(source, Vector(AssetServiceContract.figure(Name("cover.png"), 1)), creator))
      val figure = loaded(world.assets.figures(source)).head
      val _ = loaded(world.displays.setSourcePicture(source, figure.uid, MediaRole.Cover, None, creator))
      assertEquals(loaded(world.candidates.calibre(query)).map(_.source), localNames.tail)
      assertEquals(loaded(world.candidates.calibre(query.modify(_.only).setTo(Some(source)))), Vector.empty)
      assertEquals(
        loaded(world.candidates.calibre(query.modify(_.refresh).setTo(CoverCandidates.Refresh.Refresh))).map(_.source),
        localNames
      )
    }

  test("Calibre source candidates join publication in the ambient transaction and observe rollback"):
    fixture { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val before = loaded(world.candidates.calibre(query))
      val refusal = NonEmptyVector.one(Asset.Problem.MissingSource(Asset.Source("refused")))
      val result = world.transactions.atomically {
        for
          _ <- world.sources.put(
            Citekey("zq_new_local"),
            AssetServiceContract.written.modify(_.calibre).setTo(Some(Source.CalibreId("12"))),
            creator
          )
          selected <- world.candidates.calibre(query.modify(_.only).setTo(Some(Asset.Source("zq_new_local"))))
          _ = assertEquals(selected.map(_.calibre), Vector(Some(CoverCandidates.Calibre("12"))))
          stopped <- Left(refusal)
        yield stopped
      }
      assertEquals(result, Left(refusal))
      assertEquals(loaded(world.candidates.calibre(query)), before)
    }

  test("cover keys retain the first binary identifier and totally order source names"):
    fixture { world =>
      assertEquals(loaded(world.candidates.covers(query)).map(_.source), names)
      val first = loaded(world.candidates.covers(query)).head
      assertEquals(first.isbn, Some(CoverChoice.Isbn("978-1")))
      assertEquals(first.oclc, Some(CoverChoice.Oclc("(OCoLC)00042")))
      assertEquals(loaded(world.candidates.covers(query))(1).isbn, Some(CoverChoice.Isbn("\uE000")))
      assertEquals(
        loaded(world.candidates.covers(query.modify(_.limit).setTo(CoverCandidates.Limit(2)))).map(_.source),
        names.take(2)
      )
      assertEquals(
        loaded(world.candidates.covers(query.modify(_.limit).setTo(CoverCandidates.Limit(0)))).map(_.source),
        names.take(1)
      )
      assertEquals(loaded(world.candidates.illustrations(query)), Vector.empty)
    }

  test("cover reuse skips selected and checked sources while explicit retries and refresh keep their distinct rules"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val source = names.head
      val _ = loaded(
        world.imports
          .checked(Asset.Provider("open-library"), PictureTarget.Source(source), ImportCheck.Count(0), None, creator)
      )
      assertEquals(loaded(world.candidates.covers(query)).map(_.source), names.tail)
      val only = query.modify(_.only).setTo(Some(source))
      assertEquals(loaded(world.candidates.covers(only)).map(_.source), Vector(source))
      val _ =
        loaded(world.assets.addFigures(source, Vector(AssetServiceContract.figure(Name("cover.png"), 1)), creator))
      val picture = loaded(world.assets.figures(source)).head
      val _ = loaded(world.displays.setSourcePicture(source, picture.uid, MediaRole.Cover, None, creator))
      assertEquals(loaded(world.candidates.covers(only)), Vector.empty)
      assertEquals(
        loaded(world.candidates.covers(only.modify(_.refresh).setTo(CoverCandidates.Refresh.Refresh))).map(_.source),
        Vector(source)
      )
      assertEquals(
        loaded(world.candidates.covers(query.modify(_.refresh).setTo(CoverCandidates.Refresh.Refresh))).map(_.source),
        names
      )
    }

  test("only Open Library source checkpoints suppress cover candidates"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val _ = loaded(
        world.imports
          .checked(Asset.Provider("calibre"), PictureTarget.Source(names.head), ImportCheck.Count(1), None, creator)
      )
      assertEquals(loaded(world.candidates.covers(query)).map(_.source), names)
    }

  test("illustrations select image-bearing sources once and preserve binary ordering and independent roles"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      names.reverse.foreach { source =>
        val _ = loaded(
          world.assets.addFigures(
            source,
            Vector(
              AssetServiceContract.figure(Name("first.png"), 1),
              AssetServiceContract.figure(Name("second.png"), 2)
            ),
            creator
          )
        )
      }
      assertEquals(loaded(world.candidates.illustrations(query)), names)
      val source = names.head
      val picture = loaded(world.assets.figures(source)).head
      val _ = loaded(world.displays.setSourcePicture(source, picture.uid, MediaRole.Cover, None, creator))
      val _ = loaded(
        world.imports
          .checked(Asset.Provider("open-library"), PictureTarget.Source(source), ImportCheck.Count(1), None, creator)
      )
      assertEquals(loaded(world.candidates.illustrations(query)), names)
      val _ = loaded(world.displays.setSourcePicture(source, picture.uid, MediaRole.Illustration, None, creator))
      assertEquals(loaded(world.candidates.illustrations(query)), names.tail)
      assertEquals(
        loaded(world.candidates.illustrations(query.modify(_.refresh).setTo(CoverCandidates.Refresh.Refresh))),
        names
      )
      assertEquals(loaded(world.candidates.illustrations(query.modify(_.only).setTo(Some(source)))), Vector.empty)
    }

  test("exact candidate filters exclude aliases, unknown sources and identifier-free sources"):
    fixture { world =>
      assertEquals(
        loaded(world.candidates.covers(query.modify(_.only).setTo(Some(Asset.Source("zq_alias"))))),
        Vector.empty
      )
      assertEquals(
        loaded(world.candidates.covers(query.modify(_.only).setTo(Some(Asset.Source("zq_missing"))))),
        Vector.empty
      )
      assertEquals(
        loaded(world.candidates.covers(query.modify(_.only).setTo(Some(Asset.Source("zq_no_key"))))),
        Vector.empty
      )
      val source = names.last
      val keys = loaded(world.candidates.covers(query.modify(_.only).setTo(Some(source)))).head
      assertEquals(keys.isbn, None)
      assertEquals(keys.oclc, Some(CoverChoice.Oclc("00073")))
    }

  test("illustration candidates require image MIME and bound the ordered eligible sources"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val text = AssetServiceContract
        .figure(Name("not-image.bin"), 1)
        .modify(_.mime)
        .setTo(Mime("application/octet-stream"))
      val _ = loaded(world.assets.addFigures(names.head, Vector(text), creator))
      assertEquals(loaded(world.candidates.illustrations(query)), Vector.empty)
      names.tail.reverse.foreach { source =>
        val _ =
          loaded(world.assets.addFigures(source, Vector(AssetServiceContract.figure(Name("figure.png"), 2)), creator))
      }
      assertEquals(
        loaded(world.candidates.illustrations(query.modify(_.limit).setTo(CoverCandidates.Limit(2)))),
        names.tail.take(2)
      )
    }

  test("candidate reads join the ambient transaction and observe its rollback"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val before = loaded(world.candidates.covers(query))
      val refusal = NonEmptyVector.one(Asset.Problem.MissingSource(Asset.Source("zq_refusal")))
      val result = world.transactions.atomically {
        for
          _ <- world.imports.checked(
            Asset.Provider("open-library"),
            PictureTarget.Source(names.head),
            ImportCheck.Count(0),
            None,
            creator
          )
          selected <- world.candidates.covers(query)
          _ = assertEquals(selected.map(_.source), names.tail)
          refused <- Left(refusal)
        yield refused
      }
      assertEquals(result, Left(refusal))
      assertEquals(loaded(world.candidates.covers(query)), before)
    }

  test("OCLC identifiers follow source identity through rename and are counted and removed on deletion"):
    fixture { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      val source = names.last
      val renamed =
        loaded(world.sources.rename(citekey = Citekey.lift.parsed(source).toOption.get, Citekey("zq_renamed"), creator))
      val selected = loaded(
        world.candidates.covers(query.modify(_.only).setTo(Some(Asset.Source.lift.carried(renamed.source.citekey))))
      )
      assertEquals(selected.map(_.oclc), Vector(Some(CoverChoice.Oclc("00073"))))
      val deleted = loaded(world.sources.delete(renamed.source.citekey, Deletion.Mode.Apply, creator))
      assert(
        deleted.report.counts.exists(count => count.part == Deletion.Part.Identifiers && count.rows == Deletion.Rows(1))
      )
      assertEquals(loaded(world.candidates.covers(query)).map(_.source), names.init)
    }

object CoverCandidatesContract:
  final case class World(
      candidates: CoverCandidates,
      sources: SourceService,
      assets: AssetService,
      displays: DisplayService,
      imports: ImportService,
      transactions: SharedTransactor
  )

  def creator: Creator = Creator.Unknown(job = None)
  def names: Vector[Asset.Source] = Vector(
    Asset.Source("zq_a-"),
    Asset.Source("zq_a."),
    Asset.Source("zq_a0"),
    Asset.Source("zq_aa"),
    Asset.Source("zq_z")
  )
  def localNames: Vector[Asset.Source] = Vector(names.head, names(2), Asset.Source("zq_no_key"))
  def query: CoverCandidates.Query =
    CoverCandidates.Query(None, CoverCandidates.Refresh.Reuse, CoverCandidates.Limit(100))

  def library: LibraryState =
    val sources = (names :+ Asset.Source("zq_no_key")).zipWithIndex.map { (key, index) =>
      Samples.bare
        .modify(_.citekey)
        .setTo(Citekey.lift.parsed(key).toOption.get)
        .modify(_.uid)
        .setTo(Id.v7[Record](Instant.parse("2026-12-05T09:00:01Z"), Id.Random(high = index.toLong + 3L, low = 20L)))
        .modify(_.sha256)
        .setTo(None)
        .modify(_.calibre)
        .setTo(
          Vector(
            Some(Source.CalibreId("42")),
            Some(Source.CalibreId(" 9 ")),
            Some(Source.CalibreId("99")),
            Some(Source.CalibreId("١٢")),
            None,
            Some(Source.CalibreId("7"))
          )(index)
        )
    }
    LibraryState.empty
      .modify(_.sources)
      .setTo(sources.map(source => source.citekey -> source).toMap)
      .modify(_.renamed)
      .setTo(Map(Citekey("zq_alias") -> sources.head.citekey))
      .modify(_.isbns)
      .setTo(
        sources
          .take(names.size - 1)
          .map(source => source.uid -> Vector(Source.Isbn("9781"), Source.Isbn("978-1"), Source.Isbn("978-1")))
          .toMap
      )
      .modify(_.isbns)
      .using(_.updated(sources(1).uid, Vector(Source.Isbn("\uD800\uDC00"), Source.Isbn("\uE000"))))
      .modify(_.oclcs)
      .setTo(
        Map(
          sources.head.uid -> Vector(Source.Oclc("00099"), Source.Oclc("(OCoLC)00042")),
          sources(names.size - 1).uid -> Vector(Source.Oclc("00073"))
        )
      )
