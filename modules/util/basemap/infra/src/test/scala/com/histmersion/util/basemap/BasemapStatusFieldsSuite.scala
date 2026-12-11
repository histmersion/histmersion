package com.histmersion.util.basemap

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.http.{Http, Response}
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.optics.syntax.*
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

final class BasemapStatusFieldsSuite extends FunSuite:
  private def obtained[E, A](result: Either[E, A]): A = result match
    case Right(found)  => found
    case Left(problem) => fail(problem.toString)

  final private class Space(store: BasemapStore^, answer: Either[Problems, Option[BasemapStore.Bytes]])
      extends BasemapStore:
    export store.{usable as _, *}
    def usable: Either[Problems, Option[BasemapStore.Bytes]] = answer

  private def service(store: BasemapStore, site: BasemapService.Site): BasemapService =
    val fetch = HttpBasemapFetch(
      Http.scripted(_ => fail("status must not contact a provider")),
      BasemapServiceContract.grants,
      Response.Largest(1024L),
      Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
      PmTiles.ByteCount(1024L)
    )
    BasemapService(store, fetch, site, BasemapServiceContract.sampler)

  test("status carries exact 64-bit free bytes and configured focus regions"):
    val memory = StorageBasemapStore.inMemory
    val store = new Space(memory, Right(Some(BasemapStore.Bytes(5000000000L))))
    val site = BasemapServiceContract.site
      .modify(_.focusRegions)
      .setTo(
        Vector(
          obtained(Basemap.Focus.region(Basemap.Text("aegean 20,34,30,42"))),
          obtained(Basemap.Focus.region(Basemap.Text("levant 32,29,39,38")))
        )
      )
    val status = obtained(service(store, site).status(running = None))
    assertEquals(status.freeBytes, Basemap.Status.FreeBytes(5000000000L))
    assertEquals(
      status.regions,
      Vector(
        Basemap.Region(Basemap.Focus.Name("aegean"), Basemap.Status.Bbox("20.0,34.0,30.0,42.0")),
        Basemap.Region(Basemap.Focus.Name("levant"), Basemap.Status.Bbox("32.0,29.0,39.0,38.0"))
      )
    )
    assertEquals(status.hints, Vector.empty)
    assertEquals(memory.list, Right(Vector.empty))

  test("an in-memory store reports zero when free disk space is unavailable"):
    val status = obtained(service(StorageBasemapStore.inMemory, BasemapServiceContract.site).status(running = None))
    assertEquals(status.freeBytes, Basemap.Status.FreeBytes(0L))

  test("legacy archive metadata produces the original style omissions and hint order"):
    val store = StorageBasemapStore.inMemory
    assertEquals(store.write(Basemap.Layer.Vector, BasemapServiceContract.archive), Right(()))
    val status = obtained(service(store, BasemapServiceContract.site).status(running = None))
    assertEquals(
      status.styles.map(_.missing),
      Vector(
        Vector("boundaries", "landuse", "places", "roads").map(Basemap.Text.lifted),
        Vector(Basemap.Text("landuse"))
      )
    )
    assertEquals(status.hints.size, 3)
    assert(status.hints.map(Basemap.Status.Hints.rawOf).exists(_.startsWith("The vector layer was fetched before")))
    assertEquals(store.write(Basemap.Layer.Labels, BasemapServiceContract.archive), Right(()))
    val labeled = obtained(service(store, BasemapServiceContract.site).status(running = None))
    assertEquals(labeled.hints.size, 2)
    assert(!labeled.hints.map(Basemap.Status.Hints.rawOf).exists(_.contains("are not downloaded")))

  test("free-space failures report a known problem without a filesystem path"):
    val store = new Space(
      StorageBasemapStore.inMemory,
      Left(
        NonEmptyVector.one(
          Basemap.Problem.UnreadablePath(
            Basemap.Text("/private/cache"),
            Basemap.Text("cannot inspect /private/cache")
          )
        )
      )
    )
    val result = service(store, BasemapServiceContract.site).status(running = None)
    assert(result.isLeft)
    result.left.foreach(_.toVector.foreach {
      case Basemap.Problem.UnreadablePath(at, damage) =>
        assert(!Basemap.Text.rawOf(at).contains("/private"))
        assert(!Basemap.Text.rawOf(damage).contains("/private"))
        assert(Basemap.Text.rawOf(damage).contains("free disk space"))
      case problem => fail(problem.toString)
    })
