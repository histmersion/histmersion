package com.histmersion.domain.library.ingest

import com.histmersion.domain.library.Citekey
import com.histmersion.util.storage.{Content, Files, Key, Location, Root}
import scala.collection.immutable.ArraySeq
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class OriginalsSuite extends FunSuite:
  private def check(mounted: Boolean)(use: (Files, Files, Originals) => Unit): Unit =
    val originals =
      if mounted then
        Files.mount(Location.IngestOriginals, Root("target/l1ingest-originals-test")).getOrElse(fail("no mount"))
      else Files.inMemory(Location.IngestOriginals)
    val acquired =
      if mounted then Files.mount(Location.Spool, Root("target/l1ingest-acquired-test")).getOrElse(fail("no mount"))
      else Files.inMemory(Location.Spool)
    assertEquals(originals.delete(Key.Root), Right(()))
    assertEquals(acquired.delete(Key.Root), Right(()))
    use(originals, acquired, StoredOriginals(originals = originals, acquired = acquired))

  private def upload(name: Upload.Name): Upload =
    Upload(name, Upload.Bytes.lift.carried(Bytes.of("a fixture")))

  private object Bytes extends Newtype[ArraySeq[Byte], Pure]:
    def of(text: String): T = carry(ArraySeq.unsafeWrapArray(Array.from(Content.utf8(text).toBytes)))

  Vector(false, true).foreach { mounted =>
    test(s"hash naming, extension sanitising, reuse and download; mounted=$mounted"):
      check(mounted) { (files, _, originals) =>
        val file = upload(Upload.Name("../../A.PDF"))
        val sha = originals.digest(file).getOrElse(fail("no digest"))
        val first = originals.store(file, sha).getOrElse(fail("no original"))
        assertEquals(first.key.name, Key("57627bf933ef3685822344008f05e3969969a0822398bc5952f54780eda8d972.pdf"))
        assertEquals(originals.store(file, sha), Right(first))
        assertEquals(files.list(Key.Root), Right(Vector(first.key)))
        assertEquals(originals.read(sha).map(_.map(_.bytes.size)), Right(Some(file.bytes.size)))
        assertEquals(
          originals.store(upload(Upload.Name("file.too-long-extension")), sha).map(_.key.name),
          Right(Key("57627bf933ef3685822344008f05e3969969a0822398bc5952f54780eda8d972.bin"))
        )
      }

    test(s"cleanup lists files for former keys, and leaves nested acquired directories alone; mounted=$mounted"):
      check(mounted) { (files, acquired, originals) =>
        val file = upload(Upload.Name("paper.pdf"))
        val sha = originals.digest(file).getOrElse(fail("no digest"))
        val stored = originals.store(file, sha).getOrElse(fail("no original"))
        assertEquals(acquired.write(Key("zqa_old/paper.pdf"), Content.utf8("fetched")), Right(()))
        assertEquals(acquired.write(Key("zqa_old/nested/keep"), Content.utf8("other")), Right(()))
        val plan: Vector[Originals.File] =
          originals.files(Some(sha), Vector(Citekey("zqa_old"))).fold(problems => fail(problems.toString), identity)
        assertEquals(plan.map(_.key), Vector(stored.key, Key("zqa_old/paper.pdf"), Key("zqa_old")))
        val failed = originals.remove(plan)
        assertEquals(failed.map(_.file.key), Vector(Key("zqa_old")))
        assert(!files.exists(stored.key))
        assert(!acquired.exists(Key("zqa_old/paper.pdf")))
        assert(acquired.exists(Key("zqa_old/nested/keep")))
      }
  }
