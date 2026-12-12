package com.histmersion
package kernel.boundary.yaml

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
