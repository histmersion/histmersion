package com.histmersion
package server

final class PostgresOwnImportOracleSuite extends OwnImportOracleContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A =
    PostgresMediaStoreSuite.fixture("own_import_oracle", OwnImportOracleContract.locations, ImportRows.own)(use)
