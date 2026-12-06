package com.histmersion.util.storage

import java.nio.file.{Files as Disk, Path}

final class MountedFilesSuite extends FilesContractSuite("mounted"):
  def files(): Files =
    val directory = Disk.createTempDirectory("files-contract")
    Files.mount(Location.Scratch, Root.of(directory.toString)).fold(problems => fail(problems.toString), identity)

  test("an existing directory opens as it is; a missing one is refused and not made"):
    val directory = Disk.createTempDirectory("files-existing")
    val present = Root.of(directory.toString)
    val missing = Root.of(directory.resolve("absent").toString)
    assertEquals(Files.existing(Location.Scratch, present).map(_.list(Key.Root)), Right(Right(Vector.empty)))
    assertEquals(
      Files.existing(Location.Scratch, missing).left.map(_.toVector),
      Left(Vector(StorageProblem.Absent(Location.Scratch, missing)))
    )
    assert(!Disk.exists(directory.resolve("absent")))

  test("rooted operations refuse symlink files, ancestors and move targets"):
    val parent = Disk.createDirectories(Path.of("target/storage-links").toAbsolutePath)
    val directory = Disk.createTempDirectory(parent, "root-")
    val outside = Disk.createTempDirectory(parent, "outside-")
    val _ = Disk.writeString(outside.resolve("book"), "crafted outside")
    val _ = Disk.createSymbolicLink(directory.resolve("linked"), outside)
    val _ = Disk.createSymbolicLink(directory.resolve("book"), outside.resolve("book"))
    val files = Files
      .existing(Location.PluginRoot, Root.of(directory.toString))
      .fold(problems => fail(problems.toString), identity)
    def linked(key: Key): StorageProblem = StorageProblem.Linked(Location.PluginRoot, key)
    assertEquals(files.read(Key("book")).left.map(_.head), Left(linked(Key("book"))))
    assertEquals(files.read(Key("linked/book")).left.map(_.head), Left(linked(Key("linked/book"))))
    assertEquals(files.write(Key("linked/new"), Content.utf8("new")).left.map(_.head), Left(linked(Key("linked/new"))))
    assertEquals(files.list(Key("linked")).left.map(_.head), Left(linked(Key("linked"))))
    assert(!files.exists(Key("book")))
    assertEquals(files.write(Key("source"), Content.utf8("source")), Right(()))
    assertEquals(files.move(Key("source"), Key("linked/new")).left.map(_.head), Left(linked(Key("linked/new"))))
    assertEquals(files.read(Key("source")).map(_.text), Right("source"))
    assertEquals(Disk.readString(outside.resolve("book")), "crafted outside")
    assert(!Disk.exists(outside.resolve("new")))
