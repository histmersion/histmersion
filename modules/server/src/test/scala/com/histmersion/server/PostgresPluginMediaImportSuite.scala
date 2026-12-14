package com.histmersion
package server

final class PostgresPluginMediaImportSuite extends PluginMediaImportContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A =
    PostgresMediaStoreSuite.fixture("plugin_media_import")(use)
