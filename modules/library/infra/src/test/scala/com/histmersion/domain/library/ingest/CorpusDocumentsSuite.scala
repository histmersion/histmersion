package com.histmersion
package domain.library.ingest

import domain.kernel.problem.Problems
import util.storage.{Content, Files, Key, Location, Root, StorageProblem}

import munit.FunSuite

final class CorpusDocumentsSuite extends FunSuite:
  private def limit: Upload.Size = Upload.Size.lift.carried(Files.Count(16L))

  private def within(use: (Files, Root) => Unit): Unit =
    val result = Files.temporary(Location.Scratch) {
      val files = summon[Files]
      assertEquals(files.write(Key("papers/zz_paper.pdf"), Content.utf8("%PDF fixture")), Right(()))
      assertEquals(files.write(Key("papers/zz_large.pdf"), Content.utf8("x".repeat(17))), Right(()))
      use(files, files.path(Key.Root))
    }
    result.fold(problems => fail(problems.toString), identity)

  private def refusal(found: Either[Problems, Upload]): Option[String] =
    found.left.toOption.map(_.head match
      case Ingest.Problem.NoCorpus       => "no corpus"
      case Ingest.Problem.OutsideCorpus  => "outside"
      case Ingest.Problem.TooLarge(_, _) => "too large"
      case StorageProblem.Missing(_, _)  => "missing"
      case StorageProblem.NotAFile(_, _) => "not a file"
      case other                         => s"other: ${other.getClass.getSimpleName}")

  test("a file inside the corpus folder is read whole, named by its file name"):
    within { (_, root) =>
      val read = CorpusDocuments(Some(root), limit).read(Ingest.Corpus.Path("papers/zz_paper.pdf"))
      assertEquals(read.map(_.name), Right(Upload.Name("zz_paper.pdf")))
      assertEquals(
        read.map(found => Upload.Bytes.vector(found.bytes)),
        Right(Content.utf8("%PDF fixture").toBytes.toVector)
      )
    }

  test("a path that leaves the folder, a missing file and a file over the limit are refused before reading"):
    within { (_, root) =>
      val corpus = CorpusDocuments(Some(root), limit)
      assertEquals(refusal(corpus.read(Ingest.Corpus.Path("../outside.pdf"))), Some("outside"))
      assertEquals(refusal(corpus.read(Ingest.Corpus.Path("papers/../../outside.pdf"))), Some("outside"))
      assertEquals(refusal(corpus.read(Ingest.Corpus.Path("papers/none.pdf"))), Some("missing"))
      assertEquals(refusal(corpus.read(Ingest.Corpus.Path("papers/zz_large.pdf"))), Some("too large"))
    }

  test("without a corpus folder every path is refused, as is the port's default"):
    assertEquals(
      refusal(CorpusDocuments(None, limit).read(Ingest.Corpus.Path("papers/zz_paper.pdf"))),
      Some("no corpus")
    )
    assertEquals(refusal(Ingest.Corpus.none.read(Ingest.Corpus.Path("papers/zz_paper.pdf"))), Some("no corpus"))
