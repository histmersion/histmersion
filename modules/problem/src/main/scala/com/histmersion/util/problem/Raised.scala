package com.histmersion
package util.problem

import Text.sentences

final class Raised(val problems: Problems)
    extends RuntimeException(problems.sentences.mkString("; "), null, false, false)
