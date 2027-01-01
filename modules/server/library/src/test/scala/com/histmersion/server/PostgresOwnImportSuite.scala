package com.histmersion
package server

final class PostgresOwnImportSuite extends OwnImportContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A =
    PostgresMediaStoreSuite.fixture("own_import", OwnImportContract.locations, ImportRows.intact)(use)
