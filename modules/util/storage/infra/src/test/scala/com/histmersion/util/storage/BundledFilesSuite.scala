package com.histmersion
package util.storage

import domain.kernel.problem.Problems

import java.net.URLClassLoader
import java.nio.file.Files as Disk
import java.time.Instant

final class BundledFilesSuite extends ReadableFilesContractSuite("bundled"):
  private def loader(entries: Vector[(String, Content)]): ClassLoader =
    val directory = Disk.createTempDirectory("files-bundled")
    entries.foreach { (name, content) =>
      val file = directory.resolve(name)
      val _ = Disk.createDirectories(file.getParent)
      val _ = Disk.write(file, Array.from(content.toBytes))
    }
    URLClassLoader(Array(directory.toUri.toURL), null)

  private def bundle(entries: Vector[(Key, Content)]): Vector[(String, Content)] =
    entries.map((key, content) => s"bundle/${key.text}" -> content) :+
      ("bundle/index.txt" -> Content.utf8(entries.map((key, _) => key.text).mkString("", "\n", "\n")))

  def seeded(entries: Vector[(Key, Content)]): Files =
    Files
      .bundled(Location.Scratch, loader(bundle(entries)), Key("bundle"))
      .fold(problems => fail(problems.toString), identity)

  private def problemOf[A](result: Either[Problems, A]): Option[StorageProblem] =
    result.left.toOption.map(_.head).collect { case problem: StorageProblem => problem }

  test("a bundled store refuses every change and keeps its contents"):
    val store = seeded(Vector(Key("kept.md") -> Content.utf8("kept"), Key("dir/inner.md") -> Content.utf8("inner")))
    val key = Key("kept.md")
    val readOnly = Some(StorageProblem.ReadOnly(store.location, key))
    assertEquals(problemOf(store.write(key, Content.utf8("changed"))), readOnly)
    assertEquals(problemOf(store.append(key, Content.utf8("more"))), readOnly)
    assertEquals(problemOf(store.delete(key)), readOnly)
    assertEquals(problemOf(store.deleteEmpty(key)), readOnly)
    assertEquals(problemOf(store.move(from = key, to = Key("moved.md"))), readOnly)
    assertEquals(problemOf(store.touch(key, Instant.EPOCH)), readOnly)
    assertEquals(problemOf(store.reserve(key = key, pending = Key("kept.part"))(Right(()))), readOnly)
    assertEquals(
      problemOf(store.reservations(Right(()))),
      Some(StorageProblem.ReadOnly(store.location, Key.Root))
    )
    assertEquals(
      problemOf(store.temporary(())),
      Some(StorageProblem.ReadOnly(store.location, Key.Root))
    )
    assertEquals(store.read(key).map(_.text), Right("kept"))
    assertEquals(store.list(Key.Root), Right(Vector(Key("dir"), key)))
    assertEquals(store.usable, Right(None))
    assert(!store.executable(key))

  test("a bundle without its index is Missing, and so is one whose index names an absent file"):
    assertEquals(
      problemOf(Files.bundled(Location.Scratch, loader(Vector.empty), Key("bundle"))),
      Some(StorageProblem.Missing(Location.Scratch, Key("bundle/index.txt")))
    )
    val absent = loader(
      Vector("bundle/index.txt" -> Content.utf8("present.md\nabsent.md\n"), "bundle/present.md" -> Content.utf8("p"))
    )
    assertEquals(
      problemOf(Files.bundled(Location.Scratch, absent, Key("bundle"))),
      Some(StorageProblem.Missing(Location.Scratch, Key("bundle/absent.md")))
    )

  test("a bundled store names its files by the resources they come from"):
    val store = seeded(Vector(Key("a.md") -> Content.utf8("a")))
    assertEquals(store.path(Key("a.md")), Root("resource:bundle/a.md"))
