package com.histmersion
package server

final class PostgresMediaJobsSuite extends MediaJobsContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A =
    PostgresMediaStoreSuite.fixture("media_jobs")(use)
