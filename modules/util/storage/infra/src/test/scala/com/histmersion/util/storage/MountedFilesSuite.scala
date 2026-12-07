package com.histmersion.util.storage

import java.nio.file.Files as Disk
import java.nio.file.Path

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

  test("directories are minted only for existing directories inside the mounted root"):
    val root = Disk.createTempDirectory("directory-root")
    val outside = Disk.createTempDirectory("directory-outside")
    val store: Files = Files.mount(Location.Scratch, Root.of(root.toString)).getOrElse(fail("no mounted root"))
    try
      val _ = Disk.createDirectories(root.resolve("inside"))
      val _ = Disk.createSymbolicLink(root.resolve("escape"), outside)
      val _ = Disk.createSymbolicLink(root.resolve("alias"), root.resolve("inside"))
      assertEquals(store.directory(Key.Root)(Location.Scratch), Right(Location.Scratch))
      assert(store.directory(Key("inside"))(()).isRight)
      assert(store.directory(Key("alias"))(()).isRight)
      assertEquals(
        store.directory(Key("escape"))(()).left.toOption.map(_.head),
        Some(StorageProblem.OutsideRoot(Location.Scratch, Key("escape")))
      )
      assert(store.directory(Key("absent"))(()).isLeft)
      assertEquals(store.write(Key("file"), Content.utf8("fixture")), Right(()))
      assert(store.directory(Key("file"))(()).isLeft)
      assert(Key.parsed("../outside").isLeft)
      assert(Key.parsed(outside.toString).isLeft)
    finally
      val _ = store.delete(Key.Root)
      val _ = Disk.deleteIfExists(outside)

  test("executable detection follows a bundled interpreter's version symlink"):
    val root = Disk.createTempDirectory("directory-executable")
    val store: Files = Files.mount(Location.Scratch, Root.of(root.toString)).getOrElse(fail("no mounted root"))
    try
      assertEquals(store.write(Key("bin/python3.13"), Content.utf8("fixture")), Right(()))
      assert(!store.executable(Key("bin/python3.13")))
      assert(root.resolve("bin/python3.13").toFile.setExecutable(true))
      val _ = Disk.createSymbolicLink(root.resolve("bin/python3"), Path.of("python3.13"))
      assert(store.executable(Key("bin/python3")))
      assert(!store.executable(Key("bin")))
    finally
      val _ = store.delete(Key.Root)

  test("replacing the mounted root with an outside symlink cannot expand its grant"):
    val root = Disk.createTempDirectory("directory-replaced")
    val outside = Disk.createTempDirectory("directory-replacement")
    val store: Files = Files.mount(Location.Scratch, Root.of(root.toString)).getOrElse(fail("no mounted root"))
    val _ = Disk.deleteIfExists(root)
    val _ = Disk.createSymbolicLink(root, outside)
    try
      assertEquals(
        store.directory(Key.Root)(()).left.toOption.map(_.head),
        Some(StorageProblem.OutsideRoot(Location.Scratch, Key.Root))
      )
    finally
      val _ = Disk.deleteIfExists(root)
      val _ = Disk.deleteIfExists(outside)
