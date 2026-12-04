package com.histmersion.util.storage

import java.nio.file.Files as Disk

final class MountedFilesSuite extends FilesContractSuite("mounted"):
  def files(): Files =
    val directory = Disk.createTempDirectory("files-contract")
    Files.mount(Location.Scratch, Root.of(directory.toString)).fold(problems => fail(problems.toString), identity)
