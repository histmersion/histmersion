package com.histmersion
package util.storage

import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import java.util.concurrent.atomic.AtomicReference

abstract class FilesContractSuite(twin: String) extends ReadableFilesContractSuite(twin):
  def files(): Files

  def seeded(entries: Vector[(Key, Content)]): Files =
    val store = files()
    entries.foreach((key, content) => assertEquals(store.write(key, content), Right(())))
    store

  private def chunks(text: String): Files.Chunks =
    val remaining = AtomicReference[Option[Content]](Some(Content.utf8(text)))
    new Files.Chunks:
      def next(): Either[Problems, Option[Content]] = Right(remaining.getAndSet(None))

  test(s"$twin: a reservation group publishes every file and cleans its pending files"):
    val store = files()
    assertEquals(
      store.reservations {
        val group = summon[Files.Reservations]
        for
          _ <- group.stage(Key("one"), Key("one.part"), chunks("first"))
          _ <- group.stage(Key("two"), Key("two.part"), chunks("second"))
          _ = assert(!store.exists(Key("one")))
          _ <- group.publish()
          _ = assertEquals(store.read(Key("two")).map(_.text), Right("second"))
        yield ()
      },
      Right(())
    )
    assertEquals(store.list(Key.Root), Right(Vector(Key("one"), Key("two"))))
    assertEquals(store.read(Key("one")).map(_.text), Right("first"))

  test(s"$twin: a refused write rolls back every published reservation"):
    val store = files()
    val failure: Problems = NonEmptyVector.one(StorageProblem.Missing(store.location, Key("missing")))
    assertEquals(
      store.reservations {
        val group = summon[Files.Reservations]
        for
          _ <- group.stage(Key("one"), Key("one.part"), chunks("first"))
          _ <- group.stage(Key("two"), Key("two.part"), chunks("second"))
          _ <- group.publish()
          result <- Left(failure)
        yield result
      },
      Left(failure)
    )
    assertEquals(store.list(Key.Root), Right(Vector.empty))

  test(s"$twin: a late publication race rolls back earlier files and retains the winner"):
    val store = files()
    assert(
      store.reservations {
        val group = summon[Files.Reservations]
        for
          _ <- group.stage(Key("one"), Key("one.part"), chunks("first"))
          _ <- group.stage(Key("two"), Key("two.part"), chunks("second"))
          _ <- store.write(Key("two"), Content.utf8("winner"))
          _ <- group.publish()
        yield ()
      }.isLeft
    )
    assertEquals(store.list(Key.Root), Right(Vector(Key("two"))))
    assertEquals(store.read(Key("two")).map(_.text), Right("winner"))

  test(s"$twin: an exception after publication cleans reservations and preserves a replacement"):
    val store = files()
    val _ = intercept[IllegalArgumentException] {
      store.reservations {
        val group = summon[Files.Reservations]
        for
          _ <- group.stage(Key("one"), Key("one.part"), chunks("first"))
          _ <- group.stage(Key("two"), Key("two.part"), chunks("second"))
          _ <- group.publish()
          _ <- store.write(Key("one"), Content.utf8("replacement"))
        yield throw IllegalArgumentException("late write failure")
      }
    }
    assertEquals(store.list(Key.Root), Right(Vector(Key("one"))))
    assertEquals(store.read(Key("one")).map(_.text), Right("replacement"))

  test(s"$twin: a failed chunk stream removes every pending reservation"):
    val store = files()
    val failure: Problems = NonEmptyVector.one(StorageProblem.Missing(store.location, Key("missing")))
    val broken = new Files.Chunks:
      def next(): Either[Problems, Option[Content]] = Left(failure)
    assertEquals(
      store.reservations {
        val group = summon[Files.Reservations]
        for
          _ <- group.stage(Key("one"), Key("one.part"), chunks("first"))
          _ <- group.stage(Key("two"), Key("two.part"), broken)
          _ <- group.publish()
        yield ()
      },
      Left(failure)
    )
    assertEquals(store.list(Key.Root), Right(Vector.empty))

  test(s"$twin: reservation destinations and pending paths cannot overlap"):
    val store = files()
    assert(store.reservations(summon[Files.Reservations].stage(Key("a"), Key("a/b"), chunks("refused"))).isLeft)
    assert(store.reservations(summon[Files.Reservations].stage(Key("a/b"), Key("a"), chunks("refused"))).isLeft)
    assert(
      store.reservations {
        val group = summon[Files.Reservations]
        for
          _ <- group.stage(Key("one"), Key("one.part"), chunks("first"))
          _ <- group.stage(Key("one/child"), Key("two.part"), chunks("refused"))
        yield ()
      }.isLeft
    )
    assertEquals(store.list(Key.Root), Right(Vector.empty))

  test(s"$twin: a reserved archive publishes once without replacing an existing file"):
    val store = files()
    val key = Key("archive.dump")
    val pending = Key("archive.dump.part")
    assertEquals(
      store.reserve(key = key, pending = pending) {
        assert(!store.exists(key))
        assert(store.exists(pending))
        assert(store.reserve(key = key, pending = pending)(Right(())).isLeft)
        val reservation = summon[Files.Reservation]
        for
          _ <- reservation.write(Content.utf8("PGDMP fixture"))
          _ <- reservation.publish()
        yield ()
      },
      Right(())
    )
    assertEquals(store.read(key).map(_.text), Right("PGDMP fixture"))
    assert(!store.exists(pending))
    assert(store.reserve(key = key, pending = pending)(Right(())).isLeft)

  test(s"$twin: a failed reservation removes its partial file and never publishes"):
    val store = files()
    val key = Key("failed.dump")
    val pending = Key("failed.dump.part")
    val refused: Either[Problems, Unit] =
      Left(NonEmptyVector.one(StorageProblem.Missing(store.location, Key("missing"))))
    assertEquals(
      store.reserve(key = key, pending = pending) {
        summon[Files.Reservation].write(Content.utf8("partial")).flatMap(_ => refused)
      },
      refused
    )
    assert(!store.exists(key))
    assert(!store.exists(pending))

  test(s"$twin: publication refuses a target created after reservation"):
    val store = files()
    val key = Key("raced.dump")
    val pending = Key("raced.dump.part")
    assert(
      store
        .reserve(key = key, pending = pending) {
          val reservation = summon[Files.Reservation]
          for
            _ <- reservation.write(Content.utf8("new"))
            _ <- store.write(key, Content.utf8("winner"))
            _ <- reservation.publish()
          yield ()
        }
        .isLeft
    )
    assertEquals(store.read(key).map(_.text), Right("winner"))
    assert(!store.exists(pending))

  test(s"$twin: SHA-256 covers more than one bounded read"):
    val store = files()
    val key = Key("digest")
    assertEquals(store.write(key, Content.utf8("a" * 100000)), Right(()))
    assertEquals(
      store.sha256(key, Files.Count(65536L)),
      Right(Files.Digest("6d1cf22d7cc09b085dfc25ee1a1f3ae0265804c607bc2074ad253bcc82fd81ee"))
    )

  private def problemOf[A](result: Either[Problems, A]): Option[StorageProblem] =
    result.left.toOption.map(_.head).collect { case problem: StorageProblem => problem }

  test(s"$twin: an empty-only deletion preserves a directory with children"):
    val store = files()
    assertEquals(store.write(Key("empty-only/keep"), Content.utf8("fixture")), Right(()))
    assert(store.plain(Key("empty-only/keep")))
    assert(!store.plain(Key("empty-only")))
    assert(store.deleteEmpty(Key("empty-only")).isLeft)
    assert(store.exists(Key("empty-only/keep")))
    assertEquals(store.deleteEmpty(Key("empty-only/keep")), Right(()))
    assertEquals(store.deleteEmpty(Key("empty-only")), Right(()))

  test(s"$twin: what is written reads back, and a write replaces"):
    val store = files()
    assertEquals(store.write(Key("a/b.txt"), Content.utf8("one")), Right(()))
    assertEquals(store.write(Key("a/b.txt"), Content.utf8("two")), Right(()))
    assertEquals(store.read(Key("a/b.txt")).map(_.text), Right("two"))
    assertEquals(store.readable(Key("a/b.txt")), Right(()))

  test(s"$twin: append creates a log, preserves earlier bytes and refuses directories"):
    val store = files()
    assertEquals(store.append(Key("logs/converter.log"), Content.utf8("first\n")), Right(()))
    assertEquals(store.append(Key("logs/converter.log"), Content.utf8("second\n")), Right(()))
    assertEquals(store.read(Key("logs/converter.log")).map(_.text), Right("first\nsecond\n"))
    assert(store.append(Key("logs"), Content.utf8("refused")).isLeft)

  test(s"$twin: a missing key is Missing, a directory is not a file"):
    val store = files()
    assertEquals(problemOf(store.read(Key("nothing"))), Some(StorageProblem.Missing(store.location, Key("nothing"))))
    assertEquals(
      problemOf(store.readable(Key("nothing"))),
      Some(StorageProblem.Missing(store.location, Key("nothing")))
    )
    assertEquals(store.write(Key("dir/inside"), Content.utf8("x")), Right(()))
    assertEquals(problemOf(store.read(Key("dir"))), Some(StorageProblem.NotAFile(store.location, Key("dir"))))
    assertEquals(problemOf(store.readable(Key("dir"))), Some(StorageProblem.NotAFile(store.location, Key("dir"))))
    assertEquals(
      problemOf(store.write(Key("dir"), Content.utf8("x"))),
      Some(StorageProblem.NotAFile(store.location, Key("dir")))
    )
    assert(store.exists(Key("dir")))
    assert(!store.exists(Key("nothing")))

  test(s"$twin: list answers the direct children, sorted, and nothing for a missing prefix"):
    val store = files()
    List(Key("z"), Key("m/x"), Key("m/y/deep"), Key("a")).foreach(key =>
      assertEquals(store.write(key, Content.utf8("x")), Right(()))
    )
    assertEquals(store.list(Key.Root), Right(Vector(Key("a"), Key("m"), Key("z"))))
    assertEquals(store.list(Key("m")), Right(Vector(Key("m/x"), Key("m/y"))))
    assertEquals(store.list(Key("none")), Right(Vector.empty))

  test(s"$twin: a bounded listing answers every child within its limit and says when it stopped short"):
    val store = files()
    List(Key("c"), Key("a/x"), Key("b/y/deep")).foreach(key =>
      assertEquals(store.write(key, Content.utf8("x")), Right(()))
    )
    assertEquals(
      store.listed(Key.Root, Files.Count(3L)),
      Right(Files.Listing(Vector(Key("a"), Key("b"), Key("c")), Files.Listing.Rest.Complete))
    )
    assertEquals(
      store.listed(Key("b"), Files.Count(5L)),
      Right(Files.Listing(Vector(Key("b/y")), Files.Listing.Rest.Complete))
    )
    val bounded = store.listed(Key.Root, Files.Count(2L)).getOrElse(fail("no bounded listing"))
    assertEquals(bounded.rest, Files.Listing.Rest.Truncated)
    assertEquals(bounded.children.size, 2)
    assert(bounded.children.forall(Vector(Key("a"), Key("b"), Key("c")).contains))
    assertEquals(
      store.listed(Key.Root, Files.Count(0L)).map(_.rest),
      Right(Files.Listing.Rest.Truncated)
    )
    assertEquals(
      store.listed(Key("none"), Files.Count(2L)),
      Right(Files.Listing(Vector.empty, Files.Listing.Rest.Complete))
    )

  test(s"$twin: delete removes a file or a whole tree, and a missing key is no problem"):
    val store = files()
    assertEquals(store.write(Key("t/a"), Content.utf8("a")), Right(()))
    assertEquals(store.write(Key("t/b/c"), Content.utf8("c")), Right(()))
    assertEquals(store.delete(Key("t")), Right(()))
    assert(!store.exists(Key("t/b/c")))
    assertEquals(store.delete(Key("t")), Right(()))

  test(s"$twin: move carries a file or a tree to its new key"):
    val store = files()
    assertEquals(store.write(Key("from/x"), Content.utf8("x")), Right(()))
    assertEquals(store.move(Key("from"), Key("to/here")), Right(()))
    assertEquals(store.read(Key("to/here/x")).map(_.text), Right("x"))
    assert(!store.exists(Key("from")))
    assertEquals(
      problemOf(store.move(Key("from"), Key("to"))),
      Some(StorageProblem.Missing(store.location, Key("from")))
    )

  test(s"$twin: a temporary directory is lent for its block and gone after it"):
    val store = files()
    val seen = store.temporary {
      val lent = summon[Files]
      val _ = lent.write(Key("scratch"), Content.utf8("s"))
      lent.read(Key("scratch")).map(_.text)
    }
    assertEquals(seen, Right(Right("s")))
    assertEquals(store.list(Key.Root), Right(Vector.empty))

  test(s"$twin: a range reads only its bytes and refuses a range past the end"):
    val store = files()
    val key = Key("ranged.txt")
    assertEquals(store.write(key, Content.utf8("abcdef")), Right(()))
    assertEquals(store.readRange(key, Files.Offset(2L), Files.Count(3L)).map(_.text), Right("cde"))
    assertEquals(
      problemOf(store.readRange(key, Files.Offset(5L), Files.Count(2L))),
      Some(StorageProblem.InvalidRange(store.location, key))
    )

  test(s"$twin: replacing a file invalidates its stamp even at the same size"):
    val store = files()
    val key = Key("stamp.txt")
    assertEquals(store.write(key, Content.utf8("one")), Right(()))
    val before = store.stat(key)
    assertEquals(store.write(key, Content.utf8("two")), Right(()))
    assertNotEquals(store.stat(key), before)

  test(s"$twin: a failed chunk producer leaves the previous file intact"):
    val store = files()
    val key = Key("atomic.txt")
    assertEquals(store.write(key, Content.utf8("previous")), Right(()))
    val chunks = new Files.Chunks:
      def next(): Either[Problems, Option[Content]] =
        Left(NonEmptyVector.one(StorageProblem.InvalidRange(store.location, key)))
    assertEquals(problemOf(store.writeChunks(key, chunks)), Some(StorageProblem.InvalidRange(store.location, key)))
    assertEquals(store.read(key).map(_.text), Right("previous"))

  test(s"$twin: a failed streaming producer leaves the previous file intact"):
    val store = files()
    val key = Key("streamed.bin")
    assertEquals(store.write(key, Content.utf8("before")), Right(()))
    val failure = NonEmptyVector.one(StorageProblem.InvalidRange(store.location, key))
    val producer = new Files.Producer:
      def produce(writer: Files.Writer^): Either[Problems, Unit] =
        writer.append(Content.utf8("partial")).flatMap(_ => Left(failure))
    assertEquals(store.writeStreaming(key, producer), Left(failure))
    assertEquals(store.read(key).map(_.text), Right("before"))
    assertEquals(store.list(Key.Root), Right(Vector(key)))

  test(s"$twin: a streaming producer publishes all chunks together"):
    val store = files()
    val producer = new Files.Producer:
      def produce(writer: Files.Writer^): Either[Problems, Unit] =
        writer.append(Content.utf8("one")).flatMap(_ => writer.append(Content.utf8("two")))
    assertEquals(store.writeStreaming(Key("streamed.bin"), producer), Right(()))
    assertEquals(store.read(Key("streamed.bin")).map(_.text), Right("onetwo"))
