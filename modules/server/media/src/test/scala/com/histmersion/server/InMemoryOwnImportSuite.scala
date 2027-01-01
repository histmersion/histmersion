package com.histmersion
package server

final class InMemoryOwnImportSuite extends OwnImportContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A =
    InMemoryMediaStoreSuite.fixture(use, OwnImportContract.locations)
