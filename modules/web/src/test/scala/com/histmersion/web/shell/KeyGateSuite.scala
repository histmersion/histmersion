package com.histmersion.web.shell

import com.histmersion.api.kernel.problem.{Error, Outcome, Problem}
import com.histmersion.api.settings.instance.Session
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.web.kernel.request.{Fetcher, Loaded}
import munit.FunSuite

final class KeyGateSuite extends FunSuite:
  private def access: Problem.Group = Problem.Group("access")

  private def refused(group: Problem.Group, problem: Problem.Case): Error =
    Error(Outcome.Refused, NonEmptyVector.one(Problem(group, problem, Problem.Text("refused"))))

  test("the gate shows when the server needs the key or refused the one given, and for nothing else"):
    assert(KeyGate.needed(refused(access, Problem.Case("KeyRequired"))))
    assert(KeyGate.needed(refused(access, Problem.Case("WrongKey"))))
    assert(!KeyGate.needed(refused(access, Problem.Case("RefusedNetwork"))))
    assert(!KeyGate.needed(refused(Problem.Group("settings"), Problem.Case("KeyRequired"))))

  test("the page is locked only by a session the server would not open without the key"):
    assert(Shell.locked(Loaded.Failed(refused(access, Problem.Case("KeyRequired")))))
    assert(!Shell.locked(Loaded.Failed(refused(access, Problem.Case("UnknownHost")))))
    assert(!Shell.locked(Loaded.Idle: Loaded[Session]))
    assert(!Shell.locked(Loaded.Unreachable(None): Loaded[Session]))

  test("an opened session reloads the page; a refusal asks again"):
    assertEquals(KeyGate.after(Fetcher.Answer.Answered(204, "")), KeyGate.State.Opened)
    assertEquals(KeyGate.after(Fetcher.Answer.Answered(403, "")), KeyGate.State.Refused)
    assertEquals(KeyGate.after(Fetcher.Answer.Unreachable), KeyGate.State.Unreachable)
    assertEquals(KeyGate.notice(KeyGate.State.Refused), "The server refused the key: enter it again.")
    assertEquals(KeyGate.notice(KeyGate.State.Asking), "")
