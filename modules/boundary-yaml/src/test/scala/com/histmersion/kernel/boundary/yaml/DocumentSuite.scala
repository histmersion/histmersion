package com.histmersion
package kernel.boundary.yaml

import kernel.boundary.yaml.Document.Scalar
import kernel.boundary.yaml.Yaml.{Field, Key, Mapping}

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class DocumentSuite extends FunSuite:
  import YamlSuite.{Body, Label, Text}

  private def written: Text =
    Mapping(
      Vector(
        Field.of(Key("citekey"), Label("zqalpha1990_tell")),
        Field.of(Key("doi"), Option.empty[Label]),
        Field.of(Key("authors"), Vector(Label("Zqauthor, Ann"), Label("Zqwriter, Bo"))),
        Field.of(Key("year"), Option(1990L)),
        Field.of(Key("calibre_id"), Option(Label("2712"))),
        Field.of(
          Key("findings"),
          Vector(
            Mapping(Vector(Field.of(Key("claim"), Label("the walls")), Field.of(Key("lat"), Option(40.25)))),
            Mapping(Vector(Field.of(Key("claim"), Label("tin")), Field.of(Key("lat"), Option.empty[Double])))
          )
        )
      )
    ).note[Text, Body, Pure](Some(Body("Notes on [[zqbeta2001_cove]].")))

  test("a written note is read back: its fields, null as absent, a quoted number as text, the findings and the body"):
    val note = Document.note[Text, Body](written).getOrElse(fail("no front matter read"))
    assertEquals(note.front.get[Label](Key("citekey")), Some(Label("zqalpha1990_tell")))
    assertEquals(note.front.get[Label](Key("doi")), None)
    assertEquals(
      note.front.get[Vector[Label]](Key("authors")),
      Some(Vector(Label("Zqauthor, Ann"), Label("Zqwriter, Bo")))
    )
    assertEquals(note.front.get[Long](Key("year")), Some(1990L))
    assertEquals(note.front.get[Label](Key("calibre_id")), Some(Label("2712")))
    assertEquals(note.front.get[Long](Key("calibre_id")), Some(2712L))
    assertEquals(
      note.front
        .documents(Key("findings"))
        .map(finding => (finding.get[Label](Key("claim")), finding.get[Double](Key("lat")))),
      Vector((Some(Label("the walls")), Some(40.25)), (Some(Label("tin")), None))
    )
    assertEquals(note.body, Some(Body("Notes on [[zqbeta2001_cove]].")))

  test("a text with no front matter, an unclosed one or broken YAML has no note; an empty one has no fields"):
    assertEquals(Document.note[Text, Body](Text("# Just a heading\n")), None)
    assertEquals(Document.note[Text, Body](Text("---\ntitle: x\n")), None)
    assertEquals(Document.note[Text, Body](Text("---\ntitle: [unclosed\n---\n")), None)
    val empty = Document.note[Text, Body](Text("﻿---\n---\n\n"))
    assertEquals(empty.map(note => (note.front.get[Label](Key("title")), note.body)), Some((None, None)))

  test("a text with control characters, which the writer dumps as binary, is read back as the text written"):
    val venue = Label("\u0098The \u009cjournal")
    val written = Mapping(Vector(Field.of(Key("venue"), venue))).note[Text, Body, Pure](None)
    assert(Text.written(written).contains("!!binary"), Text.written(written))
    assertEquals(Document.note[Text, Body](written).flatMap(_.front.get[Label](Key("venue"))), Some(venue))

  test("a YAML tag naming a Java class is refused, not constructed"):
    assertEquals(Document.note[Text, Body](Text("---\nx: !!java.io.File [\"/\"]\n---\n")), None)

  test("nested mappings expose typed entries in key order and omit unreadable values"):
    val note = Document
      .note[Text, Body](Text("---\nreasons:\n  z: last\n  a: first\n  absent: null\n  list: []\n---\n"))
      .getOrElse(fail("no note"))
    assertEquals(
      note.front.mapping(Key("reasons")).map(_.entries[Label]),
      Some(Vector(Key("a") -> Label("first"), Key("z") -> Label("last")))
    )
    assertEquals(note.front.mapping(Key("missing")), None)
    assertEquals(note.front.mapping(Key("reasons")).flatMap(_.mapping(Key("a"))), None)

  test("plain documents distinguish empty state, malformed syntax and non-mapping roots"):
    Vector(Text(""), Text("# undecided\n"), Text("null"), Text("{}")).foreach { text =>
      assertEquals(Document.read(text).map(_.keys), Right(Vector.empty))
    }
    assertEquals(Document.read(Text("x: [")), Left(Document.Refused.Syntax))
    assertEquals(Document.read(Text("!!java.io.File ['/']")), Left(Document.Refused.Syntax))
    assertEquals(Document.read(Text("[]")), Left(Document.Refused.Mapping))
    assertEquals(Document.read(Text("scalar")), Left(Document.Refused.Mapping))

  test("plain document keys retain null fields and scalars retain empty text"):
    val document = Document
      .read(Text("z: null\na: ''\nn: 7\nb: true\nmap: {}\n"))
      .fold(problem => fail(problem.toString), identity)
    assertEquals(document.keys, Vector(Key("a"), Key("b"), Key("map"), Key("n"), Key("z")))
    assert(!document.present(Key("z")))
    assert(document.present(Key("a")))
    assertEquals(document.get[Scalar](Key("a")), Some(Scalar("")))
    assertEquals(document.get[Scalar](Key("n")), Some(Scalar("7")))
    assertEquals(document.get[Scalar](Key("b")), Some(Scalar("true")))
    assertEquals(document.get[Scalar](Key("map")), None)
    assertEquals(document.get[Text](Key("a")), None)
