package com.histmersion.domain.library.notes

import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.citations.Edge
import com.histmersion.domain.library.sources.Source
import munit.FunSuite

final class LinkedSuite extends FunSuite:
  private def input(to: Edge.Name, kind: Edge.Kind): Edge.Input = Edge.Input(to = to, kind = kind, from = None)

  test("a note's links to citekeys are references; its own citekey and repeats are dropped; other links are topics"):
    val linked = Linked.of(
      citekey = Citekey("zqalpha1990_tell"),
      notes = Some(
        Source.Notes(
          "See [[zqbeta2001_cove|the cove]], [[zqbeta2001_cove]], [[zqalpha1990_tell]], [[bronze_age]] and [[Bronze_Age]]."
        )
      ),
      topics = Vector(Source.Topic("Bronze_age")),
      supersededBy = None
    )
    assertEquals(linked.edges, Vector(input(Edge.Name("zqbeta2001_cove"), Edge.Kind.References)))
    assertEquals(linked.topics, Vector(Source.Topic("Bronze_age")))

  test("superseded_by, then the relation topics, then the links; a link no citekey shape fits becomes a topic"):
    val linked = Linked.of(
      citekey = Citekey("zqalpha1990_tell"),
      notes = Some(Source.Notes("[[zqgamma1975_kings]] and [[late_bronze_collapse]]")),
      topics = Vector(Source.Topic("refutes_zqgamma1975_kings"), Source.Topic("walls")),
      supersededBy = Some(Edge.Name("zqbeta2001_cove"))
    )
    assertEquals(
      linked.edges,
      Vector(
        input(Edge.Name("zqbeta2001_cove"), Edge.Kind.SupersededBy),
        input(Edge.Name("zqgamma1975_kings"), Edge.Kind.Refutes),
        input(Edge.Name("zqgamma1975_kings"), Edge.Kind.References)
      )
    )
    assertEquals(
      linked.topics,
      Vector(Source.Topic("refutes_zqgamma1975_kings"), Source.Topic("walls"), Source.Topic("late_bronze_collapse"))
    )

  test("a note with no body links nothing"):
    assertEquals(
      Linked.of(Citekey("zqalpha1990_tell"), None, Vector.empty, None),
      Linked(Vector.empty, Vector.empty)
    )
