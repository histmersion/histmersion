package com.histmersion
package server

final class InMemoryBuiltinImportOracleSuite extends BuiltinImportOracleContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A =
    InMemoryMediaStoreSuite.fixture(use, BuiltinImportOracleContract.locations)
