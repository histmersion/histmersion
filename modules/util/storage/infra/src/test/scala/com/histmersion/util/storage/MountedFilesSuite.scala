package com.histmersion.util.storage

import java.nio.file.Files as Disk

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
