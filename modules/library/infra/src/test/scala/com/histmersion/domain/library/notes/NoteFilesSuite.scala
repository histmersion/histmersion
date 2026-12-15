package com.histmersion
package domain.library.notes

import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.notes.stored.NoteYaml
import domain.library.sources.Body
import domain.media.assets.{Bytes, Name, NewFigure}
import util.storage.{Content, Files, Key, Location}

import munit.FunSuite

final class NoteFilesSuite extends FunSuite:
  private def loaded[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private def loader(files: Files): NoteFiles^ =
    val measure = new NewFigure.Measure:
      def file(name: Name, bytes: Bytes): NewFigure.File = NewFigure.File(name, bytes, None, None)
    NoteFiles(files, NoteYaml(), measure, Bytes.Limit(10L))

  private def fixture[A](use: Files => A): Unit =
    val _ = use(Files.inMemory(Location.Scratch))
    val _ = loaded(Files.temporary(Location.Scratch)(use(summon[Files])))

  private def note: Key = Key("wiki/sources/zq_note.md")

  test("md_path loads the normalized body and bounded image figures before publication"):
    fixture { files =>
      loaded(files.write(note, Content.utf8("---\ntitle: A note\nmd_path: 'md/converted/paper.md'\n---\nNotes.")))
      loaded(files.write(Key("md/converted/paper.md"), Content.utf8("# A note\n![A](figures/a%20b.png)\n")))
      loaded(files.write(Key("md/converted/figures/z.png"), Content.utf8("last")))
      loaded(files.write(Key("md/converted/figures/a b.png"), Content.utf8("first")))
      loaded(files.write(Key("md/converted/figures/too-big.jpg"), Content.utf8("12345678901")))
      loaded(files.write(Key("md/converted/figures/empty.png"), Content.utf8("")))
      loaded(files.write(Key("md/converted/figures/readme.txt"), Content.utf8("text")))
      val prepared = loaded(loader(files).read(note, NoteFiles.Overwrite.Safe))
      assertEquals(prepared.source.citekey, Citekey("zq_note"))
      assertEquals(prepared.source.put.body, Some(Body.Text("![A](assets/a-b.png)")))
      assertEquals(prepared.figures.map(_.name), Vector(Name("a-b.png"), Name("z.png")))
      assertEquals(prepared.figures.map(figure => Bytes.vector(figure.bytes).size), Vector(5, 4))
      assert(prepared.source.edited.nonEmpty)
    }

  test("a missing md_path uses the source's conventional figures directory without a scan"):
    fixture { files =>
      loaded(files.write(note, Content.utf8("---\ncitekey: zq_other\ntitle: Other\n---\nNotes.")))
      loaded(files.write(Key("md/zq_other/figures/map.png"), Content.utf8("map")))
      loaded(files.write(Key("md/zq_note/figures/wrong.png"), Content.utf8("wrong")))
      val prepared = loaded(loader(files).read(note, NoteFiles.Overwrite.Replace))
      assertEquals(prepared.source.citekey, Citekey("zq_other"))
      assertEquals(prepared.source.put.body, None)
      assertEquals(prepared.source.edited, None)
      assertEquals(prepared.figures.map(_.name), Vector(Name("map.png")))
    }

  test("an absent converted body and figures directory leave the prepared note usable"):
    fixture { files =>
      loaded(files.write(note, Content.utf8("---\ntitle: Missing scan\nmd_path: md/absent/paper.md\n---\nNotes.")))
      val prepared = loaded(loader(files).read(note, NoteFiles.Overwrite.Replace))
      assertEquals(prepared.source.put.body, None)
      assertEquals(prepared.figures, Vector.empty)
    }

  test("unframed notes and md_path traversal fail without interpreting a substitute grammar"):
    fixture { files =>
      loaded(files.write(note, Content.utf8("unframed")))
      assertEquals(
        loader(files).read(note, NoteFiles.Overwrite.Replace).left.map(_.toVector),
        Left(Vector(SourceNote.Problem.Unframed))
      )
      loaded(files.write(note, Content.utf8("---\ntitle: Outside\nmd_path: ../outside.md\n---\nNotes.")))
      assertEquals(
        loader(files).read(note, NoteFiles.Overwrite.Replace).left.map(_.toVector),
        Left(Vector(NoteFiles.Problem.InvalidPath))
      )
    }
