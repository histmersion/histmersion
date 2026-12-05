package com.histmersion.plugin.testkit

import com.histmersion.domain.kernel.problem.Outcome
import com.histmersion.plugin.api.{Plugin, Registry, SourceCollection, SourceFetcher}
import com.histmersion.util.plugins.{CopyLimit, PluginSet}
import java.time.{Clock, Duration, Instant, ZoneOffset}
import munit.FunSuite

final class PluginCollectionsSuite extends FunSuite:
  private val plugin = Plugin.Info.Id("testkit-probe")
  private val id = Registry.Id("probe-collection")
  private val site = PluginHarness.Site(
    Map.empty,
    Clock.fixed(Instant.parse("2026-12-06T12:00:00Z"), ZoneOffset.UTC),
    Duration.ofSeconds(5L),
    getClass.getClassLoader,
    PluginHarness.Host.none,
    CopyLimit(1048576L)
  )

  test("a registered collection exposes data options and reads through the real guard"):
    val answer = PluginHarness.run(plugin, PluginHarness.Block(""), HttpMode.offline, site) { harness =>
      assertEquals(harness.status, PluginSet.Status.Registered)
      val collection = harness.collection(id).fold(problems => fail(problems.toString), identity)
      assertEquals(collection.options.map(_.capabilities), Right(Set(SourceCollection.Capability.Read)))
      assertEquals(collection.reach, Right(()))
      val found = collection
        .search(SourceCollection.Query(Some(SourceCollection.Text("crafted")), Some(SourceCollection.Limit(1))))
        .fold(problems => fail(problems.toString), identity)
      assertEquals(found.map(_.id), Vector(SourceCollection.Id("1")))
      assertEquals(collection.item(SourceCollection.Id("1")), Right(found.headOption))
      assertEquals(collection.item(SourceCollection.Id("absent")), Right(None))
      assertEquals(collection.cover(SourceCollection.Id("1")), Right(None))
      assertEquals(
        collection.original(SourceCollection.Id("1"), None).map(_.bytes.plain.toVector),
        Right(Vector[Byte](1, 2, 3))
      )
      assertEquals(
        collection.search(SourceCollection.Query(None, Some(SourceCollection.Limit(0)))).left.map(_.head.outcome),
        Left(Outcome.Usage)
      )
      assertEquals(harness.requests, Vector.empty)
    }
    assertEquals(answer, Right(()))

  test("every write is refused before reaching a read-only collection"):
    val answer = PluginHarness.run(plugin, PluginHarness.Block(""), HttpMode.offline, site) { harness =>
      val collection = harness.collection(id).fold(problems => fail(problems.toString), identity)
      val found = collection.item(SourceCollection.Id("1")).toOption.flatten.getOrElse(fail("missing fixture"))
      val file = collection.original(found.id, None).fold(problems => fail(problems.toString), identity)
      val writes = Vector(
        collection.add(found.metadata, file).left.map(_.head.outcome).map(_ => ()),
        collection.replace(found.id, file).left.map(_.head.outcome),
        collection.update(found.id, found.metadata).left.map(_.head.outcome).map(_ => ()),
        collection.set(found.id, Vector.empty).left.map(_.head.outcome)
      )
      assertEquals(writes, Vector.fill(4)(Left(Outcome.Refused)))
      assertEquals(collection.item(found.id), Right(Some(found)))
    }
    assertEquals(answer, Right(()))

  test("a writable collection adds, replaces, updates and sets through the guarded testkit"):
    val answer = PluginHarness.run(plugin, PluginHarness.Block("write-back = true"), HttpMode.offline, site) {
      harness =>
        val collection = harness.collection(id).fold(problems => fail(problems.toString), identity)
        assertEquals(collection.options.map(_.capabilities), Right(SourceCollection.Capability.values.toSet))
        val found = collection.item(SourceCollection.Id("1")).toOption.flatten.getOrElse(fail("missing fixture"))
        val file = collection.original(found.id, None).fold(problems => fail(problems.toString), identity)
        val added = collection.add(found.metadata, file).fold(problems => fail(problems.toString), identity)
        assertEquals(added, SourceCollection.Id("added"))
        assertEquals(
          collection.update(added, found.metadata).map(_.map(_.name)),
          Right(Vector(SourceCollection.Name("title")))
        )
        assertEquals(
          collection.set(
            added,
            Vector(SourceCollection.Field(SourceCollection.Name("title"), SourceCollection.Value("Changed")))
          ),
          Right(())
        )
        assertEquals(
          collection.item(added).map(_.flatMap(_.metadata.title)),
          Right(Some(SourceFetcher.Work.Title("Changed")))
        )
        val replacement = SourceFetcher.File(
          SourceFetcher.File.Source("probe"),
          None,
          SourceFetcher.File.Bytes.of(IArray[Byte](4, 5)),
          SourceFetcher.File.Extension("epub"),
          None
        )
        assertEquals(collection.replace(added, replacement), Right(()))
        assertEquals(collection.original(added, None).map(_.bytes.plain.toVector), Right(Vector[Byte](4, 5)))
    }
    assertEquals(answer, Right(()))

  test("collection exceptions and linkage errors are contained; unknown or disabled collections stay absent"):
    val answer = PluginHarness.run(plugin, PluginHarness.Block(""), HttpMode.offline, site) { harness =>
      val collection = harness.collection(id).fold(problems => fail(problems.toString), identity)
      Vector("throw", "unlinked").foreach { value =>
        assertEquals(collection.item(SourceCollection.Id.of(value)).left.map(_.head.outcome), Left(Outcome.Fault))
      }
      assertEquals(
        harness.collection(Registry.Id("missing")).left.map(_.head),
        Left(TestkitProblem.NoCollection(Registry.Id("missing")))
      )
    }
    assertEquals(answer, Right(()))
    assertEquals(
      PluginHarness.run(plugin, PluginHarness.Block("enabled = false"), HttpMode.offline, site)(
        _.collection(id).left.map(_.head)
      ),
      Right(Left(TestkitProblem.NoCollection(id)))
    )
