package spike.other

import spike.inlinetrait.*

object Unwrap:
  def raw(title: Title): String = Title.unwrap(title)
