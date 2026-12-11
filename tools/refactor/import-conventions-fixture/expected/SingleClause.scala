package com.histmersion
package samples.single

import kernel.Token

import fixture.external.External

import scala.util.Try

final class SingleClause:
  def example: (Token, External, Try[String]) = (new Token, new External, Try("fixture"))
