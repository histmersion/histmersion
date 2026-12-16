package com.histmersion
package util.data.exchange

import munit.FunSuite

final class ApplyStateSuite extends FunSuite:
  test("compare and set accepts exactly a matching running state and a terminal destination"):
    ApplyState.values.toVector.foreach { current =>
      ApplyState.values.toVector.foreach { expected =>
        ApplyState.values.toVector.foreach { to =>
          val permitted = current == ApplyState.Running && expected == current && to != ApplyState.Running
          assertEquals(current.swapped(expected, to), Option.when(permitted)(to))
        }
      }
    }

  test("every state is reachable and terminal states cannot exit or accept a late worker result"):
    ApplyState.values.toVector.foreach { state =>
      assertEquals(state.terminal, state != ApplyState.Running)
      if state.terminal then
        assertEquals(ApplyState.Running.swapped(expected = ApplyState.Running, to = state), Some(state))
        ApplyState.values.toVector.foreach { to =>
          assertEquals(state.swapped(expected = state, to = to), None)
          assertEquals(state.swapped(expected = ApplyState.Running, to = to), None)
        }
    }
