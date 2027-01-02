package com.histmersion
package server

final class PostgresImportsSurfaceSuite extends ImportsSurfaceContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A =
    PostgresMediaStoreSuite.fixture("imports_surface")(use)
