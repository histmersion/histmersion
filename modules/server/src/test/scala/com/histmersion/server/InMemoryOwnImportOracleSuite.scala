package com.histmersion
package server

final class InMemoryOwnImportOracleSuite extends OwnImportOracleContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A =
    InMemoryMediaStoreSuite.fixture(use, OwnImportOracleContract.locations)
