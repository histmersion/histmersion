package com.histmersion
package util.runtime

import munit.FunSuite

import java.time.Duration

final class OwnedWorkSuite extends FunSuite:
  test("owned work is interrupted and its cleanup finishes before stop returns"):
    Scope.supervised {
      val began = Signal[Unit]()
      val cleaned = Signal[Unit]()
      val never = Signal[Unit]()
      val work = OwnedWork.start {
        began.complete(())
        try never.await(Duration.ofDays(1))
        finally cleaned.complete(())
      }
      assertEquals(began.await(Duration.ofSeconds(2)), Some(()))
      assertEquals(work.stop(Duration.ofSeconds(2)), OwnedWork.Stopped.WithinGrace)
      assertEquals(cleaned.value, Some(()))
      work.answer match
        case Some(OwnedWork.Answer.Interrupted) => ()
        case other                              => fail(other.toString)
    }

  test("a work item already complete keeps its result"):
    Scope.supervised {
      val done = Signal[Unit]()
      val work = OwnedWork.start {
        done.complete(())
        7
      }
      assertEquals(done.await(Duration.ofSeconds(2)), Some(()))
      assertEquals(work.stop(Duration.ofSeconds(2)), OwnedWork.Stopped.WithinGrace)
      work.answer match
        case Some(OwnedWork.Answer.Completed(value)) => assertEquals(value, 7)
        case other                                   => fail(other.toString)
    }
