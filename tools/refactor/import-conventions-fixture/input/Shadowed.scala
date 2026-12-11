package com.histmersion
package samples.rendering

import com.histmersion.kernel.Token
import com.histmersion.samples.kernel.Nested

final class Shadowed:
  def example: (Token, Nested) = (new Token, new Nested)
