package com.histmersion
package util.storage

final class RememberedFilesSuite extends FilesContractSuite("in memory"):
  def files(): Files = Files.inMemory(Location.Scratch)

  test("an in-memory store has no disk-space measurement"):
    assertEquals(files().usable, Right(None))

  test("an in-memory store cannot grant a process directory"):
    assert(files().directory(Key.Root)(()).isLeft)
