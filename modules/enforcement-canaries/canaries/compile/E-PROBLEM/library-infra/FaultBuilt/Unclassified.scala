package com.histmersion.domain.library.canary

import com.histmersion.domain.kernel.problem.Fault

final class Unclassified:
  def failed: Fault = Fault(Fault.Failure("java.io.IOException"), Some(Fault.Detail("disk full")))
