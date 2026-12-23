package com.histmersion
package server

final class InMemoryBuiltinImportSuite extends BuiltinImportContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A =
    InMemoryMediaStoreSuite.fixture(use, BuiltinImportContract.locations)
