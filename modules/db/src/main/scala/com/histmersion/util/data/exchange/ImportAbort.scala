package com.histmersion
package util.data.exchange
import com.histmersion.util.problem.Problem
import com.histmersion.util.problem.Text.sentence

import io.github.iltotore.iron.constraint.any.Pure

final class ImportAbort(val problems: List[Problem]) extends RuntimeException(problems.map(_.sentence).mkString("; "))
