package com.histmersion
package server

final class PostgresBuiltinImportSuite extends BuiltinImportContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A =
    PostgresMediaStoreSuite.fixture("builtin_import", BuiltinImportContract.locations, ImportRows.intact)(use)
