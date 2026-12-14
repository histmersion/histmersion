package com.histmersion
package domain.kernel.problem

import scala.util.control.NoStackTrace

trait Problem:
  def outcome: Outcome

object Problem:
  final class Raised(val problems: Problems) extends RuntimeException, NoStackTrace
