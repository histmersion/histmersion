package com.histmersion
package util.storage

import domain.kernel.problem.Problems

import munit.FunSuite

abstract class ReadableFilesContractSuite(twin: String) extends FunSuite:
  def seeded(entries: Vector[(Key, Content)]): Files

  private def problemOf[A](result: Either[Problems, A]): Option[StorageProblem] =
    result.left.toOption.map(_.head).collect { case problem: StorageProblem => problem }

  private def texts(entries: (Key, String)*): Files =
    seeded(entries.toVector.map((key, text) => key -> Content.utf8(text)))

  test(s"$twin: a seeded file reads back with its bytes, and a nested one too"):
    val store = texts(Key("a.md") -> "first", Key("deep/er/b.md") -> "second")
    assertEquals(store.read(Key("a.md")).map(_.text), Right("first"))
    assertEquals(store.read(Key("deep/er/b.md")).map(_.text), Right("second"))
    assertEquals(store.readable(Key("deep/er/b.md")), Right(()))
    assert(store.plain(Key("a.md")))
    assert(!store.plain(Key("deep")))

  test(s"$twin: a missing key is Missing, a directory is not a file, and both answer exists as they are"):
    val store = texts(Key("dir/inside") -> "x")
    assertEquals(problemOf(store.read(Key("nothing"))), Some(StorageProblem.Missing(store.location, Key("nothing"))))
    assertEquals(problemOf(store.read(Key("dir"))), Some(StorageProblem.NotAFile(store.location, Key("dir"))))
    assertEquals(problemOf(store.stat(Key("dir"))), Some(StorageProblem.NotAFile(store.location, Key("dir"))))
    assertEquals(store.stat(Key("nothing")), Right(None))
    assert(store.exists(Key("dir")))
    assert(store.exists(Key("dir/inside")))
    assert(!store.exists(Key("nothing")))

  test(s"$twin: a seeded listing answers the direct children, sorted, and nothing for a missing prefix"):
    val store = texts(Key("z") -> "x", Key("m/x") -> "x", Key("m/y/deep") -> "x", Key("a") -> "x")
    assertEquals(store.list(Key.Root), Right(Vector(Key("a"), Key("m"), Key("z"))))
    assertEquals(store.list(Key("m")), Right(Vector(Key("m/x"), Key("m/y"))))
    assertEquals(store.list(Key("none")), Right(Vector.empty))
    assertEquals(
      store.listed(Key("m"), Files.Count(1L)).map(_.rest),
      Right(Files.Listing.Rest.Truncated)
    )
    assertEquals(
      store.listed(Key("m"), Files.Count(2L)),
      Right(Files.Listing(Vector(Key("m/x"), Key("m/y")), Files.Listing.Rest.Complete))
    )

  test(s"$twin: a seeded range reads only its bytes and refuses a range past the end"):
    val store = texts(Key("ranged.txt") -> "abcdef")
    val key = Key("ranged.txt")
    assertEquals(store.readRange(key, Files.Offset(2L), Files.Count(3L)).map(_.text), Right("cde"))
    assertEquals(
      problemOf(store.readRange(key, Files.Offset(5L), Files.Count(2L))),
      Some(StorageProblem.InvalidRange(store.location, key))
    )

  test(s"$twin: a seeded file's size, stamp and digest hold across reads"):
    val store = texts(Key("digest") -> "a" * 100000)
    val key = Key("digest")
    val before = store.stat(key)
    assertEquals(before.map(_.map(_.size)), Right(Some(Files.Count(100000L))))
    assertEquals(
      store.sha256(key, Files.Count(65536L)),
      Right(Files.Digest("6d1cf22d7cc09b085dfc25ee1a1f3ae0265804c607bc2074ad253bcc82fd81ee"))
    )
    assertEquals(store.stat(key), before)
