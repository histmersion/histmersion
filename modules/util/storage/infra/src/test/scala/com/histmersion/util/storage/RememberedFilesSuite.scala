package com.histmersion.util.storage

final class RememberedFilesSuite extends FilesContractSuite("in memory"):
  def files(): Files = Files.inMemory(Location.Scratch)
