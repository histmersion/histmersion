package com.histmersion
package samples.rendering

import kernel.Token
import samples.kernel.Nested

final class Shadowed:
  def example: (Token, Nested) = (new Token, new Nested)
