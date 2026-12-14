package com.histmersion
package server

final class PostgresRegisteredMediaSuite extends RegisteredMediaContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A =
    PostgresMediaStoreSuite.fixture("registered_media")(use)
