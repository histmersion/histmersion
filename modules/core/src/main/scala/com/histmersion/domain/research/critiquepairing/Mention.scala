package com.histmersion
package domain.research.critiquepairing

import com.histmersion.util.text.LinkSyntax

enum Mention derives CanEqual:
  case Strong, Weak, Conflict

object Mention:
  export LinkSyntax.Target as Key
