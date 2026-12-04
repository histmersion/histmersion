package com.histmersion.util.process

import munit.FunSuite

abstract class ProcessesContractSuite(twin: String) extends FunSuite:
  def processes: Processes

  test(s"$twin: a run answers the exit code and the whole output, errors merged in"):
    val ran = processes.session(Tool("sh"))(
      summon[ProcessSession].run(Vector(Argument("-c"), Argument("printf one; printf two >&2; exit 3")))
    )
    assertEquals(ran.map(_.exit), Right(ExitCode(3)))
    assertEquals(ran.map(_.output.text), Right("onetwo"))
    assertEquals(ran.map(_.exit.verdict), Right(ExitCode.Verdict.NonZero))

  test(s"$twin: arguments reach the tool as they are, one each"):
    val ran = processes.session(Tool("sh"))(
      summon[ProcessSession].run(
        Vector(Argument("-c"), Argument("printf '%s|' \"$@\""), Argument("x"), Argument("a b"))
      )
    )
    assertEquals(ran.map(_.output.text), Right("a b|"))
    assertEquals(ran.map(_.exit), Right(ExitCode.Success))
