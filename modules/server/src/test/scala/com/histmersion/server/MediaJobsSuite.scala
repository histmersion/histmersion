package com.histmersion
package server

final class MediaJobsSuite extends MediaJobsContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A = InMemoryMediaStoreSuite.fixture(use)
