package com.histmersion
package server

final class InMemoryRegisteredMediaSuite extends RegisteredMediaContract:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A = InMemoryMediaStoreSuite.fixture(use)
