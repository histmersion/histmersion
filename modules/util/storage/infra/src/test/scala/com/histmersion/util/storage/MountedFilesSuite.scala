package com.histmersion
package util.storage

import java.io.IOException
import java.nio.file.{Files as Disk, Path}
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.atomic.AtomicReference

final class MountedFilesSuite extends FilesContractSuite("mounted"):
  def files(): Files =
    val directory = Disk.createTempDirectory("files-contract")
    Files.mount(Location.Scratch, Root.of(directory.toString)).fold(problems => fail(problems.toString), identity)

  test("a temporary store removes its contents and root after the loan returns"):
    val result = Files.temporary(Location.Scratch) {
      val store = summon[Files]
      val written = store.write(Key("nested/file"), Content.utf8("fixture"))
      assertEquals(written, Right(()))
      store.path(Key.Root)
    }
    val root = result.getOrElse(fail("no temporary store"))
    assert(!Disk.exists(Path.of(root.text)))

  test("a temporary store removes its root when the loan encounters an I/O failure"):
    val reached = AtomicReference[Option[Root]](None)
    val result = Files.temporary(Location.Scratch) {
      val store = summon[Files]
      reached.set(Some(store.path(Key.Root)))
      throw IOException("fixture I/O failure")
    }
    assert(result.isLeft)
    val root = reached.get().getOrElse(fail("temporary store was never reached"))
    assert(!Disk.exists(Path.of(root.text)))

  test("a private write leaves a file only its owner can read, even over a readable one"):
    val directory = Disk.createTempDirectory("files-private")
    val store =
      Files.mount(Location.Credentials, Root.of(directory.toString)).fold(problems => fail(problems.toString), identity)
    val _ = Disk.write(directory.resolve("owner.key"), "old".getBytes("UTF-8"))
    val _ = Disk.setPosixFilePermissions(directory.resolve("owner.key"), PosixFilePermissions.fromString("rw-r--r--"))
    assertEquals(store.writePrivate(Key("owner.key"), Content.utf8("secret")), Right(()))
    assertEquals(
      PosixFilePermissions.toString(Disk.getPosixFilePermissions(directory.resolve("owner.key"))),
      "rw-------"
    )
    assertEquals(store.read(Key("owner.key")).map(_.text), Right("secret"))

  test("a mounted store reports its filesystem's usable bytes"):
    val directory = Disk.createTempDirectory("files-usable")
    val store =
      Files.mount(Location.Scratch, Root.of(directory.toString)).fold(problems => fail(problems.toString), identity)
    try
      val available =
        store.usable.fold(problems => fail(problems.toString), identity).getOrElse(fail("no disk measurement"))
      assert(Files.Count.rawOf(available) > 0L)
      assert(Files.Count.rawOf(available) <= Disk.getFileStore(directory).getTotalSpace)
    finally
      val _ = Disk.deleteIfExists(directory)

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

  test("a bounded listing skips a name no key can hold but counts it toward its limit"):
    val directory = Disk.createTempDirectory("files-listed")
    val _ = Disk.createFile(directory.resolve("back\\slash"))
    val _ = Disk.createFile(directory.resolve("plain"))
    val store = Files.existing(Location.Scratch, Root.of(directory.toString)).fold(p => fail(p.toString), identity)
    assertEquals(
      store.listed(Key.Root, Files.Count(2L)),
      Right(Files.Listing(Vector(Key("plain")), Files.Listing.Rest.Complete))
    )
    assertEquals(store.listed(Key.Root, Files.Count(1L)).map(_.rest), Right(Files.Listing.Rest.Truncated))
    assertEquals(store.delete(Key.Root), Right(()))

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
      val permissions = Disk.getPosixFilePermissions(root.resolve("bin/python3.13"))
      assertEquals(store.write(Key("bin/python3.13"), Content.utf8("replacement")), Right(()))
      assertEquals(Disk.getPosixFilePermissions(root.resolve("bin/python3.13")), permissions)
      assert(store.executable(Key("bin/python3.13")))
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
