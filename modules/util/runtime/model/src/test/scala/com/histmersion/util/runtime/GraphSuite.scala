package com.histmersion
package util.runtime

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector
import util.runtime.Plan.{Key, Name}

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability

final class GraphSuite extends FunSuite:
  import GraphSuite.Dialler

  final private case class Settings(pool: Int, label: String)

  final private case class Pool(size: Int, serial: Int)

  final private case class Client(pool: Pool, label: String)

  final private class Ticking(start: Instant, step: Duration, onTick: Int -> Unit) extends Clock:
    private val ticks = AtomicReference(0)
    def getZone: ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock = this
    def instant(): Instant =
      val tick = ticks.updateAndGet(_ + 1)
      onTick(tick)
      start.plus(step.multipliedBy(tick.toLong))

  final private class World(
      clock: Clock = Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), ZoneOffset.UTC),
      val busy: AtomicReference[Set[Int]] = AtomicReference(Set.empty[Int])
  ):
    val released: AtomicReference[Vector[String]] = AtomicReference(Vector.empty)
    val serials = AtomicReference(0)
    val graph: Graph[Settings, Graph.Unlent] = Graph(Settings(pool = 4, label = "first"), clock)
    given Hot.Release[Pool]:
      def release(pool: Pool): Unit = { val _ = released.updateAndGet(_ :+ s"pool ${pool.serial}") }
      override def use(pool: Pool): Hot.Use = if busy.get().contains(pool.serial) then Hot.Use.Busy else Hot.Use.Idle
    given Hot.Release[Client] =
      Hot.Release.idle { service =>
        val _ = released.updateAndGet(_ :+ s"service ${service.label}")
      }

    def reload(settings: Settings, changed: Set[Key]): Either[Problems, Graph.Reload] =
      graph.reload(settings, changed, Duration.ZERO)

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

  private def ticket: Graph.Ticket =
    Graph.Ticket.lift.carried(Id.of[GraphSuite](UUID.fromString("00000000-0000-0000-0000-000000000001")))

  test("queued work retains its generation until its execution bracket ends, even on failure"):
    val world = World()
    val pool = world.poolNode
    val service = world.serviceNode(pool)
    assert(world.graph.retain(ticket).isRight)
    assert(world.reload(Settings(pool = 4, label = "second"), Set(Key("histmersion.service.label"))).isRight)
    assertEquals(world.released.get(), Vector.empty)
    val _ = intercept[IllegalStateException] {
      world.graph.retained(ticket) {
        assertEquals(service.value.label, "first")
        assertEquals(world.graph.config.label, "first")
        throw IllegalStateException("scripted execution failure")
      }
    }
    assertEquals(world.released.get(), Vector("service first"))
    world.graph.retained(ticket)(assertEquals(service.value.label, "second"))
    world.graph.close()

  test("forgetting queued work releases it once and a restored ticket captures the current generation"):
    val world = World()
    val pool = world.poolNode
    val service = world.serviceNode(pool)
    assert(world.graph.retain(ticket).isRight)
    assert(world.reload(Settings(pool = 4, label = "second"), Set(Key("histmersion.service.label"))).isRight)
    world.graph.forgetQueued()
    world.graph.forgetQueued()
    world.graph.forget(ticket)
    assertEquals(world.released.get(), Vector("service first"))
    assert(world.graph.retain(ticket).isRight)
    world.graph.retained(ticket)(assertEquals(service.value.label, "second"))
    world.graph.close()

  test("replacing and closing queued work balances every retention and refuses a closed graph"):
    val world = World()
    val pool = world.poolNode
    val service = world.serviceNode(pool)
    assert(world.graph.retain(ticket).isRight)
    assert(world.graph.retain(ticket).isRight)
    assert(world.reload(Settings(pool = 4, label = "second"), Set(Key("histmersion.service.label"))).isRight)
    assertEquals(world.released.get(), Vector.empty)
    world.graph.close()
    assertEquals(world.released.get().count(_ == "service first"), 1)
    assertEquals(world.released.get().count(_ == "service second"), 1)
    assert(world.graph.retain(ticket).isLeft)
    val _ = service

  test("a stale receipt cannot release a replacement and retaining does not run resource cleanup"):
    val world = World()
    val pool = world.poolNode
    val service = world.serviceNode(pool)
    val first = world.graph.retain(ticket).getOrElse(fail("the first retention was refused"))
    assert(world.reload(Settings(pool = 4, label = "second"), Set(Key("histmersion.service.label"))).isRight)
    val next = world.graph.retain(ticket).getOrElse(fail("the next retention was refused"))
    assert(first != next)
    assertEquals(world.released.get(), Vector.empty)
    world.graph.forget(ticket, first)
    assertEquals(world.released.get(), Vector("service first"))
    assert(world.reload(Settings(pool = 4, label = "third"), Set(Key("histmersion.service.label"))).isRight)
    world.graph.forget(ticket, first)
    assertEquals(world.released.get(), Vector("service first"))
    world.graph.retained(ticket)(assertEquals(service.value.label, "second"))
    assertEquals(world.released.get(), Vector("service first", "service second"))
    world.graph.close()

  test("queued admission does not wait for a reload's blocked component build"):
    val clock = Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), ZoneOffset.UTC)
    val graph = Graph[Settings, Graph.Unlent](Settings(pool = 4, label = "first"), clock)
    val building = Signal[Unit]()
    val proceed = Signal[Unit]()
    val admitted = Signal[Graph.Receipt]()
    val hot = graph
      .node[Settings](Name("held"), Vector.empty, Vector(Key("histmersion.service"))) { current =>
        if current.config.label == "second" then
          building.complete(())
          if proceed.await(Duration.ofSeconds(30)).isEmpty then fail("the reload was not released")
        Right(current.config)
      }(using Hot.Release.nothing[Settings], summon[Graph.Unlent])
      .getOrElse(fail("the node was refused"))
    Scope.supervised {
      val reload =
        Scope.fork(graph.reload(Settings(pool = 4, label = "second"), Set(Key("histmersion.service")), Duration.ZERO))
      assert(building.await(Duration.ofSeconds(15)).isDefined)
      val queued = Scope.fork {
        val receipt = graph.retain(ticket).getOrElse(fail("the admission was refused"))
        admitted.complete(receipt)
        receipt
      }
      val arrived = admitted.await(Duration.ofSeconds(15))
      proceed.complete(())
      assert(arrived.isDefined, "admission waited on component I/O while holding its caller's transaction")
      val _ = queued.join()
      assert(reload.join().isRight)
      graph.retained(ticket)(assertEquals(hot.value.label, "first"))
    }
    graph.close()

  test("a reload rebuilds the changed node and its dependents, carries the rest, releases the old"):
    val world = World()
    val pool = world.poolNode
    val service = world.serviceNode(pool)
    assert(world.reload(Settings(pool = 4, label = "second"), Set(Key("histmersion.service.label"))).isRight)
    world.graph.pinned(assertEquals(service.value, Client(Pool(size = 4, serial = 1), "second")))
    assertEquals(world.released.get(), Vector("service first"))
    assert(world.reload(Settings(pool = 8, label = "second"), Set(Key("histmersion.db.pool.max"))).isRight)
    world.graph.pinned(assertEquals(service.value, Client(Pool(size = 8, serial = 2), "second")))
    assertEquals(world.released.get(), Vector("service first", "pool 1", "service second"))

  test("a key no node declares publishes the new config and rebuilds nothing"):
    val world = World()
    val pool = world.poolNode
    val before = world.graph.generation
    assert(world.reload(Settings(pool = 9, label = "x"), Set(Key("histmersion.server.port"))).isRight)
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
      assert(world.reload(Settings(pool = 8, label = "first"), Set(Key("histmersion.db"))).isRight)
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
    assertEquals(world.reload(Settings(pool = 8, label = "bad"), Set(Key("histmersion"))), Left(refusal))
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
      intercept[IllegalStateException](world.reload(Settings(pool = 8, label = "boom"), Set(Key("histmersion"))))
    assertEquals(world.released.get(), Vector("pool 2"))
    assert(world.reload(Settings(pool = 8, label = "fine"), Set(Key("histmersion"))).isRight)
    world.graph.pinned(assertEquals(throwing.value, Client(Pool(size = 8, serial = 3), "fine")))

  test("a node named twice, or reading a node it did not declare, is refused"):
    val world = World()
    import world.given
    val pool = world.poolNode
    assert(
      world.graph.node[Pool](Name("pool"), Vector.empty, Vector.empty)(_ => Right(Pool(size = 1, serial = 1))).isLeft
    )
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
        .foreach(round => assert(world.reload(Settings(pool = round, label = "x"), Set(Key("histmersion.db"))).isRight))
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
      world.reload(Settings(pool = 1, label = "x"), Set.empty),
      Left(NonEmptyVector.one(Graph.Problem.Closed))
    )

  test("a superseded value still in use is reported draining, and released once it is idle"):
    val world = World()
    val pool = world.poolNode
    val _ = world.busy.updateAndGet(_ + 1)
    val reloaded = world.reload(Settings(pool = 8, label = "first"), Set(Key("histmersion.db")))
    val first = Hot.Draining(node = Name("pool"), generation = Generation.Number.after(Generation.Number.first))
    assertEquals(reloaded.map(_.draining), Right(Vector(first)))
    assertEquals(world.graph.draining, Vector(first))
    assertEquals(world.released.get(), Vector.empty)
    world.graph.pinned(assertEquals(pool.value, Pool(size = 8, serial = 2)))
    val _ = world.busy.updateAndGet(_ - 1)
    assertEquals(world.graph.draining, Vector.empty)
    assertEquals(world.released.get(), Vector("pool 1"))

  test("a reload waits for a busy value up to its drain time, then reports it"):
    val start = Instant.parse("2026-12-04T10:00:00Z")
    val world = World(Ticking(start = start, step = Duration.ofMillis(5), onTick = _ => ()))
    val _ = world.poolNode
    val _ = world.busy.updateAndGet(_ + 1)
    val reloaded =
      world.graph.reload(Settings(pool = 8, label = "first"), Set(Key("histmersion.db")), Duration.ofMillis(30))
    assertEquals(reloaded.map(_.draining.map(_.node)), Right(Vector(Name("pool"))))
    assertEquals(world.released.get(), Vector.empty)

  test("a reload's wait ends as soon as the busy value is idle, and it is released"):
    val start = Instant.parse("2026-12-04T10:00:00Z")
    val busy = AtomicReference(Set.empty[Int])
    val clock =
      Ticking(start = start, step = Duration.ofMillis(5), onTick = tick => if tick == 3 then busy.set(Set.empty))
    val world = World(clock, busy)
    val _ = world.poolNode
    busy.set(Set(1))
    val reloaded =
      world.graph.reload(Settings(pool = 8, label = "first"), Set(Key("histmersion.db")), Duration.ofDays(1))
    assertEquals(reloaded.map(_.draining), Right(Vector.empty))
    assertEquals(world.released.get(), Vector("pool 1"))

  test("a rebuilt node's publish hook runs in the new generation; its refusals are the reload's notes"):
    val world = World()
    import world.given
    val seen = AtomicReference(Vector.empty[Pool])
    val refusal: Problems = NonEmptyVector.one(Graph.Problem.Closed)
    val pool = world.graph
      .node[Pool](
        Name("pool"),
        Vector.empty,
        Vector(Key("histmersion.db")),
        new Hot.Publish[Pool]:
          def published(value: Pool)(using Hot.Pinned): Either[Problems, Unit] =
            val _ = seen.updateAndGet(_ :+ value)
            if value.size > 10 then Left(refusal) else Right(())
      )(building => Right(Pool(size = building.config.pool, serial = world.serials.updateAndGet(_ + 1))))
      .getOrElse(fail("the pool was refused"))
    val _ = world.serviceNode(pool)
    assertEquals(seen.get(), Vector.empty)
    assertEquals(
      world.reload(Settings(pool = 8, label = "x"), Set(Key("histmersion.service"))).map(_.notes),
      Right(Vector.empty)
    )
    assertEquals(seen.get(), Vector.empty)
    assertEquals(
      world.reload(Settings(pool = 8, label = "x"), Set(Key("histmersion.db"))).map(_.notes),
      Right(Vector.empty)
    )
    assertEquals(seen.get(), Vector(Pool(size = 8, serial = 2)))
    assertEquals(
      world.reload(Settings(pool = 12, label = "x"), Set(Key("histmersion.db"))).map(_.notes),
      Right(refusal.toVector)
    )
    world.graph.pinned(assertEquals(pool.value, Pool(size = 12, serial = 3)))

  test("a live value reads the node in the current generation at each use; a fixed one never changes"):
    val world = World()
    val live = Live.of(world.graph, world.poolNode)
    assertEquals(live.current, Pool(size = 4, serial = 1))
    assertEquals(
      world.reload(Settings(pool = 8, label = "x"), Set(Key("histmersion.db"))).map(_.rebuilt),
      Right(Vector(Name("pool")))
    )
    assertEquals(live.current, Pool(size = 8, serial = 2))
    assertEquals(Live.fixed(Pool(size = 1, serial = 0)).current, Pool(size = 1, serial = 0))

  test("a build sees the value it replaces and the changed keys it declared; a first build sees neither"):
    val world = World()
    import world.given
    val seen = AtomicReference(Vector.empty[(Option[Pool], Set[Key])])
    val _ = world.graph
      .node[Pool](Name("pool"), Vector.empty, Vector(Key("histmersion.db")))(building =>
        val _ = seen.updateAndGet(_ :+ (building.previous -> building.changed))
        Right(Pool(size = building.config.pool, serial = world.serials.updateAndGet(_ + 1)))
      )
      .getOrElse(fail("the pool was refused"))
    assert(
      world.reload(Settings(pool = 8, label = "x"), Set(Key("histmersion.db.max"), Key("histmersion.web"))).isRight
    )
    assertEquals(
      seen.get(),
      Vector(None -> Set.empty[Key], Some(Pool(size = 4, serial = 1)) -> Set(Key("histmersion.db.max")))
    )

  test("a retained live value stays in its caller's pin while new readers see a reload"):
    val world = World()
    val live = Live.of(world.graph, world.poolNode)
    world.graph.pinned {
      assertEquals(live.retained, Pool(size = 4, serial = 1))
      assert(world.reload(Settings(pool = 8, label = "after"), Set(Key("histmersion.db"))).isRight)
      assertEquals(live.retained, Pool(size = 4, serial = 1))
      assertEquals(live.current, Pool(size = 8, serial = 2))
      assertEquals(world.released.get(), Vector.empty)
    }
    assertEquals(world.released.get(), Vector("pool 1"))

  test("the capability a reload lends reaches the builds as a context parameter"):
    val dialled = AtomicReference(0)
    val graph: Graph[Settings, Dialler^{}] = Graph(
      Settings(pool = 1, label = "first"),
      Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), ZoneOffset.UTC)
    )
    given Hot.Release[Pool] = Hot.Release.nothing
    val lent = Dialler(dialled)
    val pool = graph
      .node[Pool](Name("pool"), Vector.empty, Vector(Key("histmersion.db")))(building =>
        dialler ?=> Right(Pool(size = building.config.pool, serial = dialler.dial()))
      )(using summon[Hot.Release[Pool]], lent)
      .getOrElse(fail("the pool was refused"))
    assert(graph.reload(Settings(pool = 2, label = "x"), Set(Key("histmersion.db")), Duration.ZERO)(using lent).isRight)
    graph.pinned(assertEquals(pool.value, Pool(size = 2, serial = 2)))

object GraphSuite:
  final private class Dialler(dialled: AtomicReference[Int]) extends SharedCapability:
    def dial(): Int = dialled.updateAndGet(_ + 1)
