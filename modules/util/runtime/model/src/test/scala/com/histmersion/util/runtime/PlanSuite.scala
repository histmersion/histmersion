package com.histmersion.util.runtime

import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.runtime.Plan.{Key, Name, Node, Problem}
import munit.FunSuite

final class PlanSuite extends FunSuite:
  private val pool = Node(Name("pool"), Vector.empty, Vector(Key("histmersion.db")))
  private val jobs = Node(Name("jobs"), Vector(Name("pool")), Vector(Key("histmersion.jobs")))
  private val http = Node(Name("http"), Vector.empty, Vector(Key("histmersion.http.proxy")))
  private val fetchers = Node(Name("fetchers"), Vector(Name("http"), Name("jobs")), Vector.empty)
  private val graph = Plan(Vector(fetchers, jobs, pool, http))

  test("the order builds every node after its dependencies, the declaration order kept otherwise"):
    assertEquals(graph.order, Right(Vector(Name("pool"), Name("jobs"), Name("http"), Name("fetchers"))))

  test("a changed key rebuilds the nodes that declare it and everything depending on them, in order"):
    assertEquals(
      graph.plan(Set(Key("histmersion.db.pool.max"))),
      Right(Vector(Name("pool"), Name("jobs"), Name("fetchers")))
    )
    assertEquals(graph.plan(Set(Key("histmersion.http"))), Right(Vector(Name("http"), Name("fetchers"))))
    assertEquals(graph.plan(Set(Key("histmersion.jobs"))), Right(Vector(Name("jobs"), Name("fetchers"))))

  test("a key no node declares rebuilds nothing; a sibling key is not a prefix"):
    assertEquals(graph.plan(Set(Key("histmersion.server.port"))), Right(Vector.empty))
    assertEquals(graph.plan(Set(Key("histmersion.dbx"))), Right(Vector.empty))
    assertEquals(graph.plan(Set.empty), Right(Vector.empty))

  test("keys overlap by whole segments, in both directions"):
    assert(Key("histmersion.db.url").overlaps(Key("histmersion.db")))
    assert(Key("histmersion").overlaps(Key("histmersion.db")))
    assert(Key("histmersion.db").overlaps(Key("histmersion.db")))
    assert(!Key("histmersion.dbx").overlaps(Key("histmersion.db")))

  test("a node named twice and a dependency nobody declares are refused together"):
    val refused = Plan(Vector(pool, pool, Node(Name("x"), Vector(Name("ghost")), Vector.empty))).order
    assertEquals(
      refused.left.map(_.toVector),
      Left(Vector(Problem.Duplicate(Name("pool")), Problem.Unknown(dependency = Name("ghost"), of = Name("x"))))
    )

  test("a cycle is refused with its path"):
    val a = Node(Name("a"), Vector(Name("b")), Vector.empty)
    val b = Node(Name("b"), Vector(Name("c")), Vector.empty)
    val c = Node(Name("c"), Vector(Name("a")), Vector.empty)
    assertEquals(
      Plan(Vector(pool, a, b, c)).order,
      Left(
        NonEmptyVector.one(
          Problem.Cycle(NonEmptyVector.one(Name("a")).appendedAll(Vector(Name("b"), Name("c"), Name("a"))))
        )
      )
    )
    val itself = Node(Name("self"), Vector(Name("self")), Vector.empty)
    assertEquals(
      Plan(Vector(itself)).plan(Set.empty),
      Left(NonEmptyVector.one(Problem.Cycle(NonEmptyVector.one(Name("self")).appended(Name("self")))))
    )
