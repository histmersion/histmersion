package com.histmersion
package server

final class PostgresBuiltinImportOracleSuite extends BuiltinImportOracleContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A =
    PostgresMediaStoreSuite.fixture(
      "builtin_import_oracle",
      BuiltinImportOracleContract.locations,
      ImportRows.builtins
    )(use)
