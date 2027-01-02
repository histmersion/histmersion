package com.histmersion
package server

final class InMemoryPluginMediaImportSuite extends PluginMediaImportContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A = InMemoryMediaStoreSuite.fixture(use)
