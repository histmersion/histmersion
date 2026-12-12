package com.histmersion.domain.library.canary

import com.histmersion.domain.kernel.problem.Fault

final class Unclassified:
  def failed(asked: Option[Int]): Option[Fault] =
    asked.map(_ => Fault(Fault.Failure("java.io.IOException"), Some(Fault.Detail("disk full"))))
