package com.histmersion.util.runtime

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.runtime.Plan.{Key, Name}
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class GraphSuite extends FunSuite:
  final private case class Settings(pool: Int, label: String)

  final private case class Pool(size: Int, serial: Int)

  final private case class Client(pool: Pool, label: String)

  final private class World:
    val released = AtomicReference(Vector.empty[String])
    val serials = AtomicReference(0)
    val graph: Graph[Settings] = Graph(Settings(pool = 4, label = "first"))
    given Hot.Release[Pool] = pool => { val _ = released.updateAndGet(_ :+ s"pool ${pool.serial}") }
    given Hot.Release[Client] = service => { val _ = released.updateAndGet(_ :+ s"service ${service.label}") }

    def poolNode: Hot[Pool] =
      graph
        .node[Pool](Name("pool"), Vector.empty, Vector(Key("histmersion.db")))(building =>
          Right(Pool(size = building.config.pool, serial = serials.updateAndGet(_ + 1)))
        )
        .getOrElse(fail("the pool was refused"))

    def serviceNode(pool: Hot[Pool]): Hot[Client] =
      graph
        .node[Client](Name("service"), Vector(pool), Vector(Key("histmersion.service")))(building =>
          Right(Client(pool = building(pool), label = building.config.label))
        )
        .getOrElse(fail("the service was refused"))

  test("nodes are built from the config and their dependencies' values"):
    val world = World()
    val pool = world.poolNode
    val service = world.serviceNode(pool)
    world.graph.pinned {
      assertEquals(service.value, Client(Pool(size = 4, serial = 1), "first"))
      assertEquals(world.graph.config, Settings(pool = 4, label = "first"))
    }

  test("a reload rebuilds the changed node and its dependents, carries the rest, releases the old"):
    val world = World()
    val pool = world.poolNode
    val service = world.serviceNode(pool)
    assert(world.graph.reload(Settings(pool = 4, label = "second"), Set(Key("histmersion.service.label"))).isRight)
    world.graph.pinned(assertEquals(service.value, Client(Pool(size = 4, serial = 1), "second")))
    assertEquals(world.released.get(), Vector("service first"))
    assert(world.graph.reload(Settings(pool = 8, label = "second"), Set(Key("histmersion.db.pool.max"))).isRight)
    world.graph.pinned(assertEquals(service.value, Client(Pool(size = 8, serial = 2), "second")))
    assertEquals(world.released.get(), Vector("service first", "pool 1", "service second"))

  test("a key no node declares publishes the new config and rebuilds nothing"):
    val world = World()
    val pool = world.poolNode
    val before = world.graph.generation
    assert(world.graph.reload(Settings(pool = 9, label = "x"), Set(Key("histmersion.server.port"))).isRight)
    assert(world.graph.generation != before)
    world.graph.pinned {
      assertEquals(pool.value, Pool(size = 4, serial = 1))
      assertEquals(world.graph.config, Settings(pool = 9, label = "x"))
    }
    assertEquals(world.released.get(), Vector.empty)

  test("a pinned user keeps its generation: the old value stays until it lets go"):
    val world = World()
    val pool = world.poolNode
    world.graph.pinned {
      assert(world.graph.reload(Settings(pool = 8, label = "first"), Set(Key("histmersion.db"))).isRight)
      assertEquals(pool.value, Pool(size = 4, serial = 1))
      assertEquals(world.graph.config.pool, 4)
      assertEquals(world.released.get(), Vector.empty)
      world.graph.pinned(assertEquals(pool.value, Pool(size = 8, serial = 2)))
    }
    assertEquals(world.released.get(), Vector("pool 1"))
    world.graph.pinned(assertEquals(pool.value, Pool(size = 8, serial = 2)))

  test("a failed build publishes nothing and releases what the reload had built"):
    val world = World()
    import world.given
    val pool = world.poolNode
    val refusal: Problems = NonEmptyVector.one(Graph.Problem.Closed)
    val failing = world.graph
      .node[Client](Name("failing"), Vector(pool), Vector(Key("histmersion.service")))(building =>
        if building.config.label == "bad" then Left(refusal) else Right(Client(building(pool), building.config.label))
      )
      .getOrElse(fail("refused"))
    val before = world.graph.generation
    assertEquals(world.graph.reload(Settings(pool = 8, label = "bad"), Set(Key("histmersion"))), Left(refusal))
    assertEquals(world.graph.generation, before)
    assertEquals(world.released.get(), Vector("pool 2"))
    world.graph.pinned(assertEquals(failing.value, Client(Pool(size = 4, serial = 1), "first")))

  test("an exception in a build releases what the reload had built, and the graph goes on"):
    val world = World()
    import world.given
    val pool = world.poolNode
    val throwing = world.graph
      .node[Client](Name("throwing"), Vector(pool), Vector(Key("histmersion.service")))(building =>
        if building.config.label == "boom" then throw IllegalStateException("boom")
        else Right(Client(building(pool), building.config.label))
      )
      .getOrElse(fail("refused"))
    val _ =
      intercept[IllegalStateException](world.graph.reload(Settings(pool = 8, label = "boom"), Set(Key("histmersion"))))
    assertEquals(world.released.get(), Vector("pool 2"))
    assert(world.graph.reload(Settings(pool = 8, label = "fine"), Set(Key("histmersion"))).isRight)
    world.graph.pinned(assertEquals(throwing.value, Client(Pool(size = 8, serial = 3), "fine")))

  test("a node named twice, or reading a node it did not declare, is refused"):
    val world = World()
    import world.given
    val pool = world.poolNode
    assert(world.graph.node[Pool](Name("pool"), Vector.empty, Vector.empty)(_ => Right(Pool(1, 1))).isLeft)
    val _ = intercept[IllegalArgumentException](
      world.graph.node[Client](Name("sneaky"), Vector.empty, Vector.empty)(building =>
        Right(Client(building(pool), "x"))
      )
    )

  test("no pinned reader ever holds a released value while reloads run beside it"):
    val world = World()
    val pool = world.poolNode
    val readers = Scope.supervised {
      val forks = Vector.fill(8)(Scope.fork {
        Vector
          .fill(500)(world.graph.pinned {
            val seen = pool.value
            !world.released.get().contains(s"pool ${seen.serial}")
          })
          .forall(identity)
      })
      Vector
        .range(0, 200)
        .foreach(round =>
          assert(world.graph.reload(Settings(pool = round, label = "x"), Set(Key("histmersion.db"))).isRight)
        )
      forks.map(_.join())
    }
    assertEquals(readers, Vector.fill(8)(true))
    assertEquals(world.released.get().size, 200)

  test("close releases everything, and a closed graph refuses reloads and nodes"):
    val world = World()
    val pool = world.poolNode
    val _ = world.serviceNode(pool)
    world.graph.close()
    assertEquals(world.released.get().toSet, Set("pool 1", "service first"))
    assertEquals(
      world.graph.reload(Settings(pool = 1, label = "x"), Set.empty),
      Left(NonEmptyVector.one(Graph.Problem.Closed))
    )
