package com.histmersion.util.process

import com.histmersion.util.storage.Content

final class ScriptedProcessesSuite extends ProcessesContractSuite("scripted"):
  def processes: Processes = Processes.scripted { (_, arguments) =>
    arguments.toList match
      case List(_, script) if script == Argument("printf one; printf two >&2; exit 3") =>
        Right(Ran(ExitCode(3), Content.utf8("onetwo")))
      case _ => Right(Ran(ExitCode.Success, Content.utf8("a b|")))
  }
