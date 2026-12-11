package com.histmersion
package samples

import _root_.com.histmersion.kernel.Token
import samples.kernel.Nested

final class Shadowed:
  def example: (Token, Nested) = (new Token, new Nested)
