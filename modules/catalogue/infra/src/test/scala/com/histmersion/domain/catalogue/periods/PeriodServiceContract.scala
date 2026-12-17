package com.histmersion.domain.catalogue.periods

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.util.data.diagnostics.Figure
import munit.FunSuite

abstract class PeriodServiceContract extends FunSuite:
  protected def withService[A](use: PeriodService => A): A

  private val web: Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))

  private def spanned(start: Year, end: Year): Period =
    Period.from(start = start, end = end).getOrElse(fail("no period"))

  private def period(
      id: HistoricalPeriod.Id,
      label: HistoricalPeriod.Label,
      start: Year,
      end: Year,
      region: Option[HistoricalPeriod.Region] = None,
      parent: Option[HistoricalPeriod.Id] = None,
      preset: Option[PresetRegion] = None,
      authority: Option[HistoricalPeriod.Authority] = None
  ): HistoricalPeriod =
    HistoricalPeriod(
      id = id,
      label = label,
      authority = authority,
      period = spanned(start = start, end = end),
      region = region,
      parentId = parent,
      preset = preset
    )

  private def search(
      text: Option[PeriodSearch.Text] = None,
      region: Option[PeriodSearch.Region] = None,
      from: Option[Year] = None,
      to: Option[Year] = None
  ): PeriodSearch = PeriodSearch(text = text, region = region, from = from, to = to)

  private def ids(rows: Either[Problems, Vector[HistoricalPeriod]]): Either[Problems, Vector[HistoricalPeriod.Id]] =
    rows.map(_.map(_.id))

  private def zzAuth: HistoricalPeriod =
    period(HistoricalPeriod.Id("zz_auth"), HistoricalPeriod.Label("Zzq chronology"), Year(-3000L), Year(-500L))
  private def zzBronze: HistoricalPeriod =
    period(
      HistoricalPeriod.Id("zz_bronze"),
      HistoricalPeriod.Label("Zzq Bronze Age"),
      Year(-3000L),
      Year(-1200L),
      region = Some(HistoricalPeriod.Region("Zzqland")),
      parent = Some(HistoricalPeriod.Id("zz_auth"))
    )
  private def zzLba: HistoricalPeriod =
    period(
      HistoricalPeriod.Id("zz_lba"),
      HistoricalPeriod.Label("Zzq Late Bronze Age"),
      Year(-1600L),
      Year(-1200L),
      region = Some(HistoricalPeriod.Region("Zzqland")),
      parent = Some(HistoricalPeriod.Id("zz_bronze"))
    )
  private def zzIron: HistoricalPeriod =
    period(
      HistoricalPeriod.Id("zz_iron"),
      HistoricalPeriod.Label("Zzq Iron Age"),
      Year(-1200L),
      Year(-500L),
      parent = Some(HistoricalPeriod.Id("zz_auth"))
    )

  test("written rows are read back: get, children ordered by span, search, placement"):
    withService { periods =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val written = periods.write(Vector(zzAuth, zzBronze, zzLba, zzIron), Dataset.Local)(using web)
      assertEquals(written.map(_.toString), Right(PeriodService.Count.of(Vector(1, 2, 3, 4)).toString))
      assertEquals(
        periods.get(HistoricalPeriod.Id("zz_bronze")).map(_.label),
        Right(HistoricalPeriod.Label("Zzq Bronze Age"))
      )
      assertEquals(
        periods.get(HistoricalPeriod.Id("zz_none")).left.toOption.map(_.toVector),
        Some(Vector(HistoricalPeriod.Problem.Missing(HistoricalPeriod.Id("zz_none"))))
      )
      assertEquals(
        ids(periods.children(HistoricalPeriod.Id("zz_auth"))),
        Right(Vector(HistoricalPeriod.Id("zz_bronze"), HistoricalPeriod.Id("zz_iron")))
      )
      assertEquals(
        ids(periods.children(HistoricalPeriod.Id("zz_bronze"))),
        Right(Vector(HistoricalPeriod.Id("zz_lba")))
      )
      assertEquals(
        ids(periods.search(search())),
        Right(
          Vector(
            HistoricalPeriod.Id("zz_bronze"),
            HistoricalPeriod.Id("zz_auth"),
            HistoricalPeriod.Id("zz_lba"),
            HistoricalPeriod.Id("zz_iron")
          )
        )
      )
      assertEquals(
        ids(periods.search(search(text = Some(PeriodSearch.Text("bronze"))))),
        Right(Vector(HistoricalPeriod.Id("zz_bronze"), HistoricalPeriod.Id("zz_lba")))
      )
      assertEquals(
        ids(periods.search(search(region = Some(PeriodSearch.Region("zzqland"))))),
        Right(Vector(HistoricalPeriod.Id("zz_bronze"), HistoricalPeriod.Id("zz_lba")))
      )
      assertEquals(
        ids(periods.search(search(from = Some(Year(-1500L)), to = Some(Year(-1300L))))),
        Right(Vector(HistoricalPeriod.Id("zz_bronze"), HistoricalPeriod.Id("zz_auth"), HistoricalPeriod.Id("zz_lba")))
      )
      assertEquals(
        ids(periods.search(search(text = Some(PeriodSearch.Text("iron"))))),
        Right(Vector(HistoricalPeriod.Id("zz_iron")))
      )
      assertEquals(
        periods.placement(
          Vector(HistoricalPeriod.Id("zz_lba"), HistoricalPeriod.Id("zz_auth"), HistoricalPeriod.Id("zz_none"))
        ),
        Right(
          Map(
            HistoricalPeriod.Id("zz_lba") -> Some(HistoricalPeriod.Id("zz_bronze")),
            HistoricalPeriod.Id("zz_auth") -> None
          )
        )
      )
    }

  test("a rewrite keeps the preset the stored row has when the new row has none"):
    withService { periods =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val first = period(
        HistoricalPeriod.Id("zz_p"),
        HistoricalPeriod.Label("Zzq preset"),
        Year(-2000L),
        Year(-1000L),
        preset = Some(PresetRegion.Aegean)
      )
      val before = periods.figures.fold(problems => fail(problems.toString), identity)
      val _ = periods.write(Vector(first), Dataset.Seed)(using web)
      assertEquals(periods.presetCount.map(_.toString), Right(PeriodService.Count.counted(1).toString))
      val after = periods.figures.fold(problems => fail(problems.toString), identity)
      assertEquals(before.presets, Figure.Count(0L))
      assertEquals(after.presets, Figure.Count(1L))
      assert(summon[Ordering[Figure.Count]].gt(after.periods, before.periods))
      assert(summon[Ordering[Figure.Count]].gteq(after.periods, after.presets))
      val rewritten = period(
        HistoricalPeriod.Id("zz_p"),
        HistoricalPeriod.Label("Zzq preset renamed"),
        Year(-1900L),
        Year(-1100L)
      )
      val _ = periods.write(Vector(rewritten), Dataset.Local)(using web)
      val found = periods.get(HistoricalPeriod.Id("zz_p"))
      assertEquals(found.map(_.label), Right(HistoricalPeriod.Label("Zzq preset renamed")))
      assertEquals(found.map(_.preset), Right(Some(PresetRegion.Aegean)))
      assertEquals(periods.presetCount.map(_.toString), Right(PeriodService.Count.counted(1).toString))
    }

  test("a row whose parent is nowhere is refused"):
    withService { periods =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val orphan = period(
        HistoricalPeriod.Id("zz_orphan"),
        HistoricalPeriod.Label("Zzq orphan"),
        Year(-100L),
        Year(-50L),
        parent = Some(HistoricalPeriod.Id("zz_gone"))
      )
      val refused = periods.write(Vector(orphan), Dataset.Local)(using web)
      assertEquals(
        refused.left.toOption.map(_.toVector),
        Some(
          Vector(HistoricalPeriod.Problem.Orphaned(HistoricalPeriod.Id("zz_orphan"), HistoricalPeriod.Id("zz_gone")))
        )
      )
      assertEquals(ids(periods.search(search())), Right(Vector.empty))
    }

  test("retainPresets clears the presets of the ids it is not given and counts them"):
    withService { periods =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val kept = period(
        HistoricalPeriod.Id("zz_kept"),
        HistoricalPeriod.Label("Zzq kept"),
        Year(-2000L),
        Year(-1000L),
        preset = Some(PresetRegion.Aegean)
      )
      val lost = period(
        HistoricalPeriod.Id("zz_lost"),
        HistoricalPeriod.Label("Zzq lost"),
        Year(-2000L),
        Year(-1000L),
        preset = Some(PresetRegion.Iran)
      )
      val plain =
        period(HistoricalPeriod.Id("zz_plain"), HistoricalPeriod.Label("Zzq plain"), Year(-2000L), Year(-1000L))
      val _ = periods.write(Vector(kept, lost, plain), Dataset.Seed)(using web)
      val cleared = periods.retainPresets(Vector(HistoricalPeriod.Id("zz_kept"), HistoricalPeriod.Id("zz_plain")))
      assertEquals(cleared.map(_.toString), Right(PeriodService.Count.counted(1).toString))
      assertEquals(periods.get(HistoricalPeriod.Id("zz_lost")).map(_.preset), Right(None))
      assertEquals(periods.get(HistoricalPeriod.Id("zz_kept")).map(_.preset), Right(Some(PresetRegion.Aegean)))
      assertEquals(periods.presetCount.map(_.toString), Right(PeriodService.Count.counted(1).toString))
    }

  test("deleteSeedExcept removes only the seed rows it is not given, and re-parents their children"):
    withService { periods =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val seedRoot =
        period(HistoricalPeriod.Id("zz_root"), HistoricalPeriod.Label("Zzq seed root"), Year(-3000L), Year(-500L))
      val seedChild = period(
        HistoricalPeriod.Id("zz_child"),
        HistoricalPeriod.Label("Zzq seed child"),
        Year(-2000L),
        Year(-1000L),
        parent = Some(HistoricalPeriod.Id("zz_root"))
      )
      val local = period(
        HistoricalPeriod.Id("zz_local"),
        HistoricalPeriod.Label("Zzq local"),
        Year(-900L),
        Year(-800L),
        parent = Some(HistoricalPeriod.Id("zz_root"))
      )
      val _ = periods.write(Vector(seedRoot, seedChild), Dataset.Seed)(using web)
      val _ = periods.write(Vector(local), Dataset.Local)(using web)
      val removed = periods.deleteSeedExcept(Vector(HistoricalPeriod.Id("zz_local")))
      assertEquals(removed.map(_.toString), Right(PeriodService.Count.counted(2).toString))
      assertEquals(ids(periods.search(search())), Right(Vector(HistoricalPeriod.Id("zz_local"))))
      assertEquals(periods.get(HistoricalPeriod.Id("zz_local")).map(_.parentId), Right(None))
    }

  test("the seed version is kept by name and overwritten"):
    withService { periods =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val name = PeriodService.SeedName("periods")
      assertEquals(periods.seedVersion(name), Right(None))
      assertEquals(periods.setSeedVersion(name, PeriodService.SeedVersion(3)), Right(()))
      assertEquals(periods.seedVersion(name), Right(Some(PeriodService.SeedVersion(3))))
      assertEquals(periods.setSeedVersion(name, PeriodService.SeedVersion(4)), Right(()))
      assertEquals(periods.seedVersion(name), Right(Some(PeriodService.SeedVersion(4))))
    }

  test("periods alike in start and label come by id, whatever order they were written in"):
    withService { periods =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      def tie(id: HistoricalPeriod.Id, label: HistoricalPeriod.Label) =
        period(id, label, Year(-3101L), Year(-1200L))
      val _ = periods.write(
        Vector(
          tie(HistoricalPeriod.Id("zzt_b"), HistoricalPeriod.Label("Zzt Bronze Age")),
          tie(HistoricalPeriod.Id("zzt_a"), HistoricalPeriod.Label("Zzt Bronze Age"))
        ),
        Dataset.Seed
      )(using web)
      val _ = periods.write(
        Vector(
          tie(HistoricalPeriod.Id("zzt_d"), HistoricalPeriod.Label("Zzt Bronze Age 2")),
          tie(HistoricalPeriod.Id("zzt_c"), HistoricalPeriod.Label("Zzt Bronze Age 2"))
        ),
        Dataset.Seed
      )(using web)
      val read = ids(periods.search(search(text = Some(PeriodSearch.Text("Zzt")))))
      assertEquals(
        read,
        Right(
          Vector(
            HistoricalPeriod.Id("zzt_a"),
            HistoricalPeriod.Id("zzt_b"),
            HistoricalPeriod.Id("zzt_c"),
            HistoricalPeriod.Id("zzt_d")
          )
        )
      )
      assertEquals(
        ids(periods.search(search(text = Some(PeriodSearch.Text("Zzt"))))),
        read,
        "the same order on every read"
      )
      val root =
        period(HistoricalPeriod.Id("zzt_root"), HistoricalPeriod.Label("Zzt root"), Year(-4000L), Year(-1000L))
      val _ = periods.write(Vector(root), Dataset.Seed)(using web)
      val _ = periods.write(
        Vector(
          period(
            HistoricalPeriod.Id("zzt_y"),
            HistoricalPeriod.Label("Zzt part"),
            Year(-3101L),
            Year(-1200L),
            parent = Some(HistoricalPeriod.Id("zzt_root"))
          ),
          period(
            HistoricalPeriod.Id("zzt_x"),
            HistoricalPeriod.Label("Zzt part"),
            Year(-3101L),
            Year(-1200L),
            parent = Some(HistoricalPeriod.Id("zzt_root"))
          )
        ),
        Dataset.Seed
      )(using web)
      assertEquals(
        ids(periods.children(HistoricalPeriod.Id("zzt_root"))),
        Right(Vector(HistoricalPeriod.Id("zzt_x"), HistoricalPeriod.Id("zzt_y")))
      )
    }

  test("the label search treats `_` and `%` as literal characters"):
    withService { periods =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val root =
        period(HistoricalPeriod.Id("zzr_root"), HistoricalPeriod.Label("Zzq_root"), Year(-3000L), Year(-1000L))
      val other =
        period(HistoricalPeriod.Id("zzr_other"), HistoricalPeriod.Label("Zzq_other"), Year(100L), Year(200L))
      val percent = period(HistoricalPeriod.Id("zz%r"), HistoricalPeriod.Label("Zz%r"), Year(1L), Year(2L))
      val _ = periods.write(Vector(root, other, percent), Dataset.Seed)(using web)
      assertEquals(
        ids(periods.search(search(text = Some(PeriodSearch.Text("ZZQ_"))))),
        Right(Vector(HistoricalPeriod.Id("zzr_root"), HistoricalPeriod.Id("zzr_other")))
      )
      assertEquals(
        ids(periods.search(search(text = Some(PeriodSearch.Text("zzq_oth"))))),
        Right(Vector(HistoricalPeriod.Id("zzr_other")))
      )
      assertEquals(ids(periods.search(search(text = Some(PeriodSearch.Text("ZZ_R"))))), Right(Vector.empty))
      assertEquals(
        ids(periods.search(search(text = Some(PeriodSearch.Text("%"))))),
        Right(Vector(HistoricalPeriod.Id("zz%r")))
      )
      assertEquals(
        ids(periods.search(search(text = Some(PeriodSearch.Text("  "))))),
        Right(Vector(HistoricalPeriod.Id("zzr_root"), HistoricalPeriod.Id("zz%r"), HistoricalPeriod.Id("zzr_other")))
      )
    }

  test("placement names every stored id with its parent; a re-run is idempotent and a re-parent sticks"):
    withService { periods =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val _ = periods.write(Vector(zzAuth, zzBronze, zzLba, zzIron), Dataset.Local)(using web)
      assertEquals(
        periods.placement(
          Vector(HistoricalPeriod.Id("zz_lba"), HistoricalPeriod.Id("zz_auth"), HistoricalPeriod.Id("zz_none"))
        ),
        Right(
          Map(
            HistoricalPeriod.Id("zz_lba") -> Some(HistoricalPeriod.Id("zz_bronze")),
            HistoricalPeriod.Id("zz_auth") -> None
          )
        )
      )
      assertEquals(periods.placement(Vector.empty), Right(Map.empty))
      val before = ids(periods.search(search()))
      val reparented =
        period(
          HistoricalPeriod.Id("zz_lba"),
          HistoricalPeriod.Label("Zzq Late Bronze Age"),
          Year(-1600L),
          Year(-1200L),
          parent = Some(HistoricalPeriod.Id("zz_auth"))
        )
      val _ = periods.write(Vector(reparented), Dataset.Local)(using web)
      assertEquals(ids(periods.search(search())), before, "the re-run added no row")
      assertEquals(
        periods.get(HistoricalPeriod.Id("zz_lba")).map(_.parentId),
        Right(Some(HistoricalPeriod.Id("zz_auth")))
      )
    }

  test("a batch that puts a child before its parent is refused; parents first is written"):
    withService { periods =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val parent =
        period(HistoricalPeriod.Id("zz_parent"), HistoricalPeriod.Label("Zzq parent"), Year(-3000L), Year(-500L))
      val child = period(
        HistoricalPeriod.Id("zz_child"),
        HistoricalPeriod.Label("Zzq child"),
        Year(-2000L),
        Year(-1000L),
        parent = Some(HistoricalPeriod.Id("zz_parent"))
      )
      val refused = periods.write(Vector(child, parent), Dataset.Local)(using web)
      assertEquals(
        refused.left.toOption.map(_.toVector),
        Some(
          Vector(HistoricalPeriod.Problem.Orphaned(HistoricalPeriod.Id("zz_child"), HistoricalPeriod.Id("zz_parent")))
        )
      )
      assertEquals(ids(periods.search(search())), Right(Vector.empty))
      val written = periods.write(Vector(parent, child), Dataset.Local)(using web)
      assertEquals(written.map(_.toString), Right(PeriodService.Count.of(Vector(1, 2)).toString))
      assertEquals(
        periods.get(HistoricalPeriod.Id("zz_child")).map(_.parentId),
        Right(Some(HistoricalPeriod.Id("zz_parent")))
      )
    }
