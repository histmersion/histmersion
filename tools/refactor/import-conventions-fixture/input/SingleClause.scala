package com.histmersion.samples.single

import scala.util.Try
import com.histmersion.kernel.Token
import fixture.external.External

final class SingleClause:
  def example: (Token, External, Try[String]) = (new Token, new External, Try("fixture"))
