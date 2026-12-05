package com.histmersion.util.storage

import com.histmersion.util.runtime.Scope
import java.time.Duration
import java.util.concurrent.{CountDownLatch, TimeUnit}
import munit.FunSuite
import scala.annotation.tailrec

final class WatcherSuite extends FunSuite:
  import Watcher.{Seen, Step}

  private def holding(text: String): Seen = Seen.Holding(Content.utf8(text))

  private def steps(start: Seen, seen: Vector[Seen]): Vector[Step] =
    @tailrec def loop(state: Watcher.State, rest: List[Seen], taken: Vector[Step]): Vector[Step] =
      rest match
        case Nil          => taken
        case now :: later =>
          val (next, step) = Watcher.step(state, now)
          loop(next, later, taken :+ step)
    loop(Watcher.started(start), seen.toList, Vector.empty)

  test("a file that does not change is quiet"):
    assertEquals(steps(holding("a"), Vector(holding("a"), holding("a"))), Vector(Step.Quiet, Step.Quiet))

  test("a change fires once, after it held still for one more period"):
    val seen = Vector(holding("b"), holding("b"), holding("b"))
    assertEquals(steps(holding("a"), seen), Vector(Step.Quiet, Step.Changed, Step.Quiet))

  test("a file written in steps fires once, for its last state"):
    val seen = Vector(holding("b"), holding("bc"), holding("bcd"), holding("bcd"), holding("bcd"))
    assertEquals(steps(holding("a"), seen), Vector(Step.Quiet, Step.Quiet, Step.Quiet, Step.Changed, Step.Quiet))

  test("a change undone before it settles fires nothing"):
    assertEquals(steps(holding("a"), Vector(holding("b"), holding("a"), holding("a"))), Vector.fill(3)(Step.Quiet))

  test("a file created or removed is a change"):
    assertEquals(steps(Seen.Missing, Vector(holding("a"), holding("a"))), Vector(Step.Quiet, Step.Changed))
    assertEquals(steps(holding("a"), Vector(Seen.Missing, Seen.Missing)), Vector(Step.Quiet, Step.Changed))

  test("the watcher reads the file through Files, and calls back once the change has settled"):
    val changed = CountDownLatch(1)
    val (written, settled, seen) = Scope.supervised {
      val files = Files.inMemory(Location.UserConfig)
      val key = Key("histmersion.conf")
      val first = files.write(key, Content.utf8("a = 1"))
      val watcher = Watcher(files, key)
      watcher.watch(Duration.ofMillis(10L))(() => changed.countDown())
      val second = files.write(key, Content.utf8("a = 2"))
      (Vector(first, second), changed.await(5L, TimeUnit.SECONDS), watcher.seen)
    }
    assertEquals(written, Vector(Right(()), Right(())))
    assert(settled, "the change was not reported")
    assert(seen.exists(_.same(Seen.Holding(Content.utf8("a = 2")))))
