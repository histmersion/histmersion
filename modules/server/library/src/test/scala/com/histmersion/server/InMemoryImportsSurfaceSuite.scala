package com.histmersion
package server

final class InMemoryImportsSurfaceSuite extends ImportsSurfaceContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A = InMemoryMediaStoreSuite.fixture(use)
