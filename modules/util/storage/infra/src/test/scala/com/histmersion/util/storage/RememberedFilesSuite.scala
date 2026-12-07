package com.histmersion.util.storage

final class RememberedFilesSuite extends FilesContractSuite("in memory"):
  def files(): Files = Files.inMemory(Location.Scratch)

  test("an in-memory store cannot grant a process directory"):
    assert(files().directory(Key.Root)(()).isLeft)
